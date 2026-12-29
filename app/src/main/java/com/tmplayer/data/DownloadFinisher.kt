package com.tmplayer.data

import com.tmplayer.i18n.L
import com.tmplayer.platform.JobFailures
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * The last stage of a download: taking the finished file out of TDLib's cache and into the
 * Downloads folder, where nothing but the viewer deletes it.
 *
 * Run by [DownloadService] once TDLib says the file is whole, and by nothing else, so a video
 * reaches the Downloads list one way only. Kept free of the service, with TDLib and the player
 * behind parameters, so the order of what it does can be tested against real directories.
 *
 * The order is the point. The file moves first; the record is written with its new path only once
 * it is there; the cache record goes after that; TDLib is told last. A move counts as done only once
 * its record is written: otherwise the new copy goes (a renamed file goes back), the download fails
 * and Try again repeats it. A process killed between a rename and its record leaves the file in
 * Downloads and nothing in the cache: the next attempt records it ([orphan]).
 *
 * The record is the owner's ([AccountOwner]): once the file is in place it is written to that
 * profile's keys even after a switch ([AccountAddress]), and only then is a copied source let go.
 * A switch before the move starts ends it, with nothing moved.
 *
 * @param downloadsDir where downloads go, asked each time in case the storage location moved.
 * @param completePath where TDLib has a file, only once all of it is there.
 * @param isPlaying whether a player has the file open, which holds the move: a player streaming
 *   the file would lose it, and moving an open file is refused outright on some file systems.
 * @param maySave whether Telegram still lets this message be kept, asked just before the move.
 * @param tree the folder the viewer picked for downloads (HX57), when one is chosen and can be
 *   reached right now; null otherwise, and the file goes to [downloadsDir] as it always did, which
 *   is also where a download lands while a picked folder cannot be reached.
 */
class DownloadFinisher(
    private val settings: SettingsStore,
    private val downloadsDir: () -> File,
    private val td: TdFiles = TdFiles.Live,
    private val completePath: suspend (Int) -> String? = { Td.localFilePath(it) },
    private val isPlaying: (Int) -> Boolean = WatchCache::isPlaying,
    private val maySave: suspend (chatId: Long, messageId: Long) -> Boolean = { chat, message ->
        Td.mayKeepDownload(chat, message)
    },
    private val pollMs: Long = POLL_MS,
    private val tree: () -> TreeTarget? = { null },
    private val noteDownload: suspend (MediaItem, chatTitle: String, path: String) -> Unit =
        { item, chat, path -> settings.noteDownload(item, chat, path) },
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val openProfile: () -> AccountStamp = { Accounts.stamp },
    private val stillNames: suspend (DownloadRequest, provenIn: Long?) -> Boolean = Td::stillNames,
) {
    /** A picked folder as the finisher writes to it; [DownloadService] wires the real one. */
    interface TreeTarget {
        /** The folder's name for a message. */
        val label: String

        /** Room left on the folder's drive, or null when it cannot be asked. */
        fun freeBytes(): Long?

        /** Copies [source] in under [name], checked whole, and returns the new document's string. */
        suspend fun put(source: File, name: String, onProgress: (done: Long, total: Long) -> Unit): String

        /** Takes away a document [put] just made, whose record could not be written. */
        fun discard(uri: String) {}
    }

    /** How a finish ended. */
    sealed interface Outcome {
        /** In the Downloads folder as [file], and recorded there. */
        data class Moved(val file: File) : Outcome

        /** In the picked folder as the document [uri], and recorded there. */
        data class MovedToTree(val uri: String) : Outcome

        /** Still in the cache, untouched, with [reason] for the row. Try again repeats the move. */
        data class Failed(val reason: String) : Outcome
    }

    /**
     * Waits for any player to let go of the file, then moves it into the Downloads folder.
     *
     * [onHeld] is called once if the move has to wait, so the notification can say "Finishes when
     * playback stops"; [onProgress] hears the bytes in place so far. The row in [OfflineDownloads]
     * is kept in [OfflineDownloads.Stage.Moving] throughout.
     */
    suspend fun finish(
        request: DownloadRequest,
        onHeld: () -> Unit = {},
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> },
        provenIn: Long? = FileIdScope.generation,
    ): Outcome = try {
        finishUnsafe(request, onHeld, onProgress, provenIn)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Throwable) {
        // HX69: this used to catch IOException only, so a SecurityException from a revoked folder,
        // an IllegalStateException from a provider or an OutOfMemoryError from a copy went on to
        // the service's scope and ended the process. Every failure now ends as a row that says
        // what happened, with the file still whole in the cache for Try again.
        failed(request, failure)
    }

    private suspend fun finishUnsafe(
        request: DownloadRequest,
        onHeld: () -> Unit,
        onProgress: (done: Long, total: Long) -> Unit,
        provenIn: Long?,
    ): Outcome {
        val fileId = request.fileId
        val owner = currentCoroutineContext()[AccountOwner]?.stamp
        val rows = currentCoroutineContext()[OfflineDownloads.Rows]?.generation
        val ownerKeys = owner?.let { AccountAddress(it.folder) } ?: EmptyCoroutineContext
        if (isPlaying(fileId)) {
            OfflineDownloads.ifRows(rows) { OfflineDownloads.moving(fileId, heldByPlayer = true, of = request) }
            onHeld()
            while (isPlaying(fileId)) delay(pollMs)
        }
        OfflineDownloads.ifRows(rows) { OfflineDownloads.moving(fileId, of = request) }

        // Asked again at the last moment, since a channel can turn on "restrict saving content"
        // while its video sits in the queue. Refused, the file stays where it is: TDLib's cache,
        // which treats it like any watched video and evicts it in time.
        if (!maySave(request.chatId, request.messageId)) {
            return Outcome.Failed(ContentProtection.NOT_SAVABLE)
        }

        // After a new client the number can be another video's: its file is not this one's.
        val theirs = stillNames(request, provenIn)
        val path = if (theirs) runCatching { completePath(fileId) }.getOrNull() else null
        // Asked under another profile, or before its database was made anew: the file id, and the
        // path just answered for it, mean another video now.
        if ((owner != null && owner != openProfile()) || OfflineDownloads.ifRows(rows) { true } == null) {
            throw CancellationException("another profile is open")
        }
        val source = path?.let(::File)?.takeIf { it.isFile }
            ?: return adopt(request, path?.let { File(it).name }.orEmpty(), ownerKeys, provenIn)
                ?: Outcome.Failed(if (theirs) NOT_FOUND else L.errorsFileMoved)
        val name = DownloadFiles.safeName(request.title, request.fileName.ifBlank { source.name })
        val progress = paced(request, rows, onProgress)
        tree()?.let { picked -> return finishIntoTree(request, fileId, source, name, picked, ownerKeys, progress, provenIn) }
        val target = DownloadFiles.moveIntoDownloads(
            source,
            downloadsDir(),
            name,
            // A card can say nothing at all, which is not the same as full.
            freeBytes = { dir -> dir.usableSpace.takeIf { dir.totalSpace > 0 } },
            // Recorded at the size it landed at, which is what the file is checked against later:
            // the size a message advertises can be an estimate.
            placed = { landed ->
                withContext(ownerKeys) {
                    record(request.item().copy(sizeBytes = landed.length()), request, landed.absolutePath)
                }
            },
            onProgress = progress,
        )
        withContext(NonCancellable) { letGo(request, fileId, ownerKeys, provenIn) }
        return Outcome.Moved(target)
    }

    /** Records the file an earlier, killed move left in Downloads, or null when there is none. */
    private suspend fun adopt(
        request: DownloadRequest,
        sourceName: String,
        ownerKeys: CoroutineContext,
        provenIn: Long?,
    ): Outcome? {
        val left = orphan(settings, downloadsDir(), request, sourceName) ?: return null
        withContext(NonCancellable) {
            withContext(ownerKeys) { record(request.item().copy(sizeBytes = left.length()), request, left.absolutePath) }
            letGo(request, request.fileId, ownerKeys, provenIn)
        }
        return Outcome.Moved(left)
    }

    /** What follows a record in Downloads: the counts, and the cache's and TDLib's hold on the video. */
    private suspend fun letGo(request: DownloadRequest, fileId: Int, ownerKeys: CoroutineContext, provenIn: Long?) {
        // Counted first, so the sponsor line's rule (the third download) reads it when the moment comes.
        val _ = runCatchingCancellable { settings.noteSupportDownloadFinished() }.logFailure("DownloadFinisher", "settings.noteSupportDownloadFinished")
        val landedAt = System.currentTimeMillis()
        val _ = runCatching { SupportReminder.downloadFinished(landedAt) }
        SponsorMoments.downloadFinished(landedAt)
        DownloadsLanded.note()
        // Played before it was downloaded: the cache's record of it would have the next play
        // delete a file that is no longer the cache's.
        withContext(ownerKeys) {
            val _ = runCatchingCancellable { settings.forgetCachedVideo(request.chatId, request.messageId) }.logFailure("DownloadFinisher", "settings.forgetCachedVideo")
        }
        // Gone from the cache path already; this keeps TDLib's own figures honest rather than
        // waiting for it to notice. Nothing asks TDLib to stream this file again: the index is
        // asked first everywhere.
        // Only for the profile whose file it is (HX88).
        if (stillNames(request, provenIn) && runCatching { OwnedSessions.ensure() }.isSuccess) { val _ = runCatchingCancellable { td.deleteFile(fileId) }.logFailure("DownloadFinisher", "deleteFile"); com.tmplayer.platform.Logger.i("DownloadFinisher", "Telegram's copy of file $fileId let go: it is in Downloads now") }
    }

    /**
     * A copy's bytes, passed to the row and [onProgress] at most twice a second and once when
     * whole: a picked folder reports every buffer, and each report redraws the notifications.
     */
    private fun paced(request: DownloadRequest, rows: Long?, onProgress: (done: Long, total: Long) -> Unit): (Long, Long) -> Unit {
        var last: Long? = null
        return { done, total ->
            val now = nowMs()
            val before = last
            if (done >= total || before == null || now - before >= PROGRESS_MS) {
                last = now
                OfflineDownloads.ifRows(rows) { OfflineDownloads.moving(request.fileId, movedBytes = done, of = request) }
                onProgress(done, total)
            }
        }
    }

    /**
     * Writes the download's record, once more if the store fails the first time. A second failure
     * is thrown, so the move is undone and the row fails.
     */
    private suspend fun record(item: MediaItem, request: DownloadRequest, path: String) {
        try {
            noteDownload(item, request.chatTitle, path)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            delay(pollMs)
            try {
                noteDownload(item, request.chatTitle, path)
            } catch (failure: IOException) {
                // Wrapped: a store that cannot open its temporary file throws FileNotFoundException,
                // which must not read as the video missing. A full disk is still found in the cause.
                throw IOException("Could not record the download", failure)
            }
        }
    }

    /**
     * The row's sentence for [failure], and the log of it. The move that failed has already taken
     * its own part file away ([DownloadFiles.moveIntoDownloads], [DownloadTree.put]), so what is
     * left is the whole file in the cache and a card that offers Try again.
     *
     * @param inTree whether the failed copy was into a picked folder.
     * @param sizeBytes the size the picked folder was asked to take.
     * @param label the picked folder's name for the full-drive sentence, null when it is unknown.
     */
    private fun failed(
        request: DownloadRequest,
        failure: Throwable,
        inTree: Boolean = false,
        sizeBytes: Long = 0L,
        label: String? = null,
    ): Outcome.Failed {
        val chain = generateSequence(failure) { it.cause }.take(8).toList()
        val reason = when {
            failure is OutOfMemoryError -> MOVE_FAILED_MEMORY
            chain.any { it is SecurityException } -> MOVE_FAILED_PERMISSION
            chain.any { it is IOException && DownloadRelocation.isNoSpace(it) } ->
                if (!label.isNullOrBlank()) L.storageAndroidNoSpace(label, StorageRelocationPlan.size(sizeBytes)) else L.errorsNoSpace
            failure is FileNotFoundException && !inTree -> NOT_FOUND
            failure is IOException -> MOVE_FAILED
            else -> MOVE_FAILED_UNEXPECTED
        }
        if (reason == MOVE_FAILED_UNEXPECTED) {
            // Not a disk, a folder or the memory refusing, so a bug or a device quirk: kept for
            // Send logs and, when the viewer allows it, reported. Nothing here ends the process.
            JobFailures.handle("DownloadFinisher", failure)
        } else {
            val _ = runCatching { Logger.w(TAG, "Could not finish ${request.fileId}: ${failure.message}", failure) }
        }
        return Outcome.Failed(reason)
    }

    /**
     * [finish]'s second half when downloads go to a picked folder: the copy is written and checked
     * before anything else changes, the record then holds the document, and only then are the
     * cache's file and TDLib's copy let go. A failure of the copy leaves the file whole in the cache
     * for Try again, and the folder without a partial copy; a record that cannot be written takes
     * the new document away again and fails the same way.
     */
    private suspend fun finishIntoTree(
        request: DownloadRequest,
        fileId: Int,
        source: File,
        name: String,
        picked: TreeTarget,
        ownerKeys: CoroutineContext,
        onProgress: (done: Long, total: Long) -> Unit,
        provenIn: Long?,
    ): Outcome {
        val size = source.length()
        val free = runCatching { picked.freeBytes() }.getOrNull()
        if (free != null && free < size) {
            return Outcome.Failed(L.storageAndroidNoSpace(picked.label, StorageRelocationPlan.size(size - free)))
        }
        val uri = try {
            picked.put(source, name, onProgress)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            // A source that vanished mid copy is the file missing, not the folder.
            if (failure is FileNotFoundException && !source.exists()) return Outcome.Failed(NOT_FOUND)
            return failed(request, failure, inTree = true, sizeBytes = size, label = runCatching { picked.label }.getOrNull())
        }
        return withContext(NonCancellable) {
            try {
                withContext(ownerKeys) { record(request.item().copy(sizeBytes = size), request, uri) }
            } catch (failure: Throwable) {
                // Only while the source is whole: otherwise the document is the one copy left.
                if (source.isFile && source.length() == size) {
                    val _ = runCatching { picked.discard(uri) }.logFailure(TAG, "discard")
                }
                if (failure is CancellationException) throw failure
                return@withContext failed(request, failure)
            }
            letGo(request, fileId, ownerKeys, provenIn)
            val _ = runCatching { source.delete() }
            Outcome.MovedToTree(uri)
        }
    }

    companion object {
        /** How often a held move looks to see whether the player has gone. */
        const val POLL_MS = 500L

        /** The least time between two reports of a copy's progress. */
        const val PROGRESS_MS = 500L

        val NOT_FOUND: String get() = L.downloadsFinishedFileMissing
        val MOVE_FAILED: String get() = L.downloadsMoveFailed
        val MOVE_FAILED_MEMORY: String get() = L.downloadsMoveFailedMemory
        val MOVE_FAILED_PERMISSION: String get() = L.downloadsMoveFailedPermission
        val MOVE_FAILED_UNEXPECTED: String get() = L.downloadsMoveFailedUnexpected
        private const val TAG = "DownloadFinisher"

        /**
         * The file a move of [request] left in [dir] with no record: its name, its exact size, and
         * recorded by no profile and not among [claimed]. Null when there is none, or the records
         * cannot be read.
         */
        suspend fun orphan(
            settings: SettingsStore,
            dir: File,
            request: DownloadRequest,
            sourceName: String = "",
            claimed: List<File> = emptyList(),
        ): File? {
            val recorded = runCatchingCancellable { settings.downloadPathsOfEveryProfileNow() }.getOrNull() ?: return null
            val name = DownloadFiles.safeName(request.title, request.fileName.ifBlank { sourceName })
            return DownloadFiles.unrecorded(dir, name, request.sizeBytes, recorded + claimed.map { it.absolutePath })
        }
    }
}
