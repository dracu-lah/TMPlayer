package com.tmplayer.data

import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private const val TAG = "WatchCache"

/** The few TDLib file calls the watch cache needs, behind an interface so the rules can be tested. */
interface TdFiles {
    suspend fun currentFileId(chatId: Long, messageId: Long, storedFileId: Int): Int
    suspend fun deleteFile(fileId: Int)
    suspend fun localDownloadedBytes(fileId: Int): Long
    suspend fun localPathAnyway(fileId: Int): String?

    /**
     * The file of a stored row in this run of TDLib, or null while that cannot be shown
     * ([Td.provenFileId]). The default is for a fake whose ids never move.
     */
    suspend fun provenFileId(chatId: Long, messageId: Long, storedFileId: Int, sizeBytes: Long): Int? =
        currentFileId(chatId, messageId, storedFileId)

    /** The real thing, through [Td]. */
    object Live : TdFiles {
        override suspend fun currentFileId(chatId: Long, messageId: Long, storedFileId: Int) =
            Td.currentFileId(chatId, messageId, storedFileId)
        override suspend fun deleteFile(fileId: Int) = Td.deleteFile(fileId, why = null)
        override suspend fun localDownloadedBytes(fileId: Int) = Td.localDownloadedBytes(fileId)
        override suspend fun localPathAnyway(fileId: Int) = Td.localPathAnyway(fileId)
        override suspend fun provenFileId(chatId: Long, messageId: Long, storedFileId: Int, sizeBytes: Long) =
            Td.provenFileId(chatId, messageId, storedFileId, sizeBytes)
    }
}

/** How much playing may leave behind. */
sealed interface CacheRule {
    /**
     * One video: the next one played replaces it. The TV, a full phone and Low storage mode, where a copy of last
     * night's video nobody asked to keep is a gigabyte of a small disk spent on nothing.
     */
    data object OneVideo : CacheRule

    /**
     * As many videos as fit under [capBytes], the least recently played going first. The desktop,
     * where there is disk to spare and playing a film again without fetching it is worth having.
     */
    data class UnderCap(val capBytes: Long) : CacheRule

    /**
     * As many as the disk has room to spare for ([CacheShelf.recentCap]), the least recently played
     * going first, and [OneVideo] once it has none. A phone, where the video left half way is often
     * the one gone back to after another.
     */
    data class WhileRoom(val freeBytes: Long, val totalBytes: Long) : CacheRule
}

/**
 * The videos playing left behind: who claims the disk, who gives it up, and what to do about the
 * copies nothing has a record of. One set of rules for Android and the desktop.
 *
 * A download is a video the viewer asked to keep. A cached video is one that landed only because
 * somebody pressed Play, and [rule] says how many of those there may be. [claim] runs from the
 * player for every video it opens, episodes it moved on to by itself included, so a binge never
 * leaves a series behind. [sweep] takes the bytes nothing has a record of.
 *
 * [strays] covers bytes with no record at all. TDLib keeps files in a directory this app owns, and
 * anything in there that is not a download and not a cached video we know about is a stray: named
 * from its own file name, measured from disk, and deletable like anything else. That is the
 * difference between gigabytes the viewer can see and get rid of, and gigabytes simply missing.
 *
 * Three kinds of file always survive: the video being played, anything the viewer downloaded, and
 * anything the download queue is fetching this moment.
 *
 * @param filesRoot TDLib's files directory, asked each time, since a storage move changes it.
 * @param busy the file ids the download queue holds; [OfflineDownloads] in the app.
 * @param playing the file ids a player has open right now.
 * @param rule how much may be cached, asked at each claim so a changed setting applies at once.
 * @param sparePlaying whether [evictAllBut] and [clearAll] also leave alone every file in
 *   [playing]. The desktop does; Android has always relied on the claim of the video now playing
 *   alone, and keeps doing so. [UnderCap][CacheRule.UnderCap] eviction spares them regardless.
 */
class WatchCacheRules(
    private val settings: SettingsStore,
    private val filesRoot: () -> File,
    private val td: TdFiles = TdFiles.Live,
    private val busy: () -> Set<Int> = { OfflineDownloads.active.value.keys },
    private val playing: () -> Set<Int> = { emptySet() },
    private val now: () -> Long = System::currentTimeMillis,
    private val rule: suspend () -> CacheRule = { CacheRule.OneVideo },
    private val sparePlaying: Boolean = true,
    /**
     * The open profile's turn (HX88). A sweep or a clear is the open profile's, over [filesRoot]
     * (its own TDLib folder); it stops the moment another profile is open, before its walk and
     * before each delete, so it never walks one profile's folder against another's records.
     */
    private val stamp: () -> AccountStamp = { Accounts.stamp },
    /**
     * The TDLib folder of the profile a sweep works for, from that profile's own folder name,
     * never from whatever folder is current (in a switch the next profile's is pointed at before
     * the open one changes). Null: [filesRoot], as before (one profile, the desktop).
     */
    private val rootFor: ((AccountStamp) -> File)? = null,
    /** Whether a sweep of [AccountStamp] may still act: its profile open and no switch under way. */
    private val mayAct: (AccountStamp) -> Boolean = { owner -> owner == stamp() && OwnedSessions.mayAct(owner, current = owner) },
) {
    /**
     * Held for the whole of a claim, because stepping through a series overlaps two of them.
     *
     * A claim is a read of the cached list followed by deletes decided from it, and the player
     * starts the next episode before the last has finished: without the lock, episode N's claim
     * could delete the video episode N+1 had just started. Claims queue.
     */
    private val claiming = Mutex()

    /**
     * The files of claims that have not finished yet, spared by every eviction.
     *
     * The lock alone orders two claims but does not stop the second from deleting the first's
     * video, since by then the record is simply another cached video that is not the one being
     * kept. Backing out of one episode straight into another would lose the bytes now on screen.
     */
    private val inFlight = java.util.Collections.synchronizedSet(mutableSetOf<Int>())

    /**
     * Records [item] (playing as [fileId], which may differ from the id it was listed with) as a
     * cached video, then applies [rule]: under [CacheRule.OneVideo] every other cached video goes,
     * under [CacheRule.UnderCap] the least recently played go until the rest fit. Idempotent:
     * opening the same video twice claims it twice and deletes nothing more.
     */
    suspend fun claim(item: MediaItem, chatTitle: String, fileId: Int = item.fileId) =
        claimAll(listOf(item to fileId), chatTitle)

    /**
     * [claim] for one video held in several files: the byte pieces of a video cut to fit
     * Telegram's limit ([SplitPieces]), each with the id it plays as. Every piece is recorded, and
     * under either rule all of them are kept together, as the one video the cache now holds.
     */
    suspend fun claimAll(pieces: List<Pair<MediaItem, Int>>, chatTitle: String) = owned { claiming.withLock {
        if (pieces.isEmpty()) return@withLock
        val ids = pieces.mapTo(HashSet()) { it.second }
        inFlight += ids
        try {
            for ((item, fileId) in pieces) {
                val kept = runCatchingCancellable { settings.isKeptDownload(item.chatId, item.messageId) }.getOrDefault(false)
                // A download is not cache and must never be recorded as it: the next claim would
                // delete a video the viewer chose to keep.
                if (!kept) { val _ = runCatchingCancellable { settings.rememberCachedVideo(item.copy(fileId = fileId), chatTitle) }.logFailure("WatchCacheRules", "settings.rememberCachedVideo") }
            }
            when (val current = rule()) {
                CacheRule.OneVideo -> evictAllBut(ids)
                is CacheRule.UnderCap -> evictOverCap(current.capBytes, ids)
                is CacheRule.WhileRoom -> evictWhileRoom(current, ids, stillToLoad(pieces))
            }
        } finally {
            inFlight -= ids
        }
    } }

    /** What the videos being claimed have yet to put on the disk, each file once. */
    private suspend fun stillToLoad(pieces: List<Pair<MediaItem, Int>>): Long =
        pieces.distinctBy { it.second }.sumOf { (item, fileId) -> (item.sizeBytes - bytesOf(fileId)).coerceAtLeast(0) }

    /**
     * As the profile open when the work started (HX88): every delete after checks it is still
     * that profile's turn ([deleteAndForget]), the claim path's too.
     */
    private suspend fun <T> owned(block: suspend () -> T): T =
        if (kotlinx.coroutines.currentCoroutineContext()[AccountOwner] != null) block() else withContext(AccountOwner(stamp())) { block() }

    /** The profile of the work under way: its [AccountOwner], or the one open now. */
    private suspend fun ownerNow(): AccountStamp = kotlinx.coroutines.currentCoroutineContext()[AccountOwner]?.stamp ?: stamp()

    /**
     * Deletes every cached video except [keepFileId], and forgets the records once they are gone.
     *
     * A record is only dropped when the bytes actually went. TDLib can refuse a delete, and a
     * record removed for a file still on disk loses track of those bytes for good.
     *
     * A record whose file cannot be proven ([resolve]) deletes nothing and is forgotten: its bytes
     * were due to go anyway, and a later sweep takes them as a stray.
     */
    suspend fun evictAllBut(keepFileId: Int) = evictAllBut(setOf(keepFileId))

    /** [evictAllBut] keeping every one of [keepFileIds]: the pieces of one video cut into several. */
    suspend fun evictAllBut(keepFileIds: Set<Int>): Unit = owned { evictAllButOwned(keepFileIds) }

    private suspend fun evictAllButOwned(keepFileIds: Set<Int>) {
        val cached = runCatchingCancellable { settings.cachedVideosNow() }.getOrDefault(emptyList())
        if (cached.isEmpty()) return
        val busyNow = busy()
        val playingNow = if (sparePlaying) playing() else emptySet()
        if (cached.all { it.fileId in keepFileIds }) return
        val kept = kept() ?: return
        val keptIds = kept.fileIds
        for (record in cached) {
            if (record.fileId in keepFileIds) continue
            // A paused download that was also played: its part file is the queue's, whatever id
            // [busy] holds for it.
            if ((record.chatId to record.messageId) in kept.queued) continue
            val fileId = resolve(record)
            if (fileId == null) {
                if (record.fileId in busyNow || record.fileId in inFlight || record.fileId in playingNow) continue
                // After the lookup, which suspends.
                if (!mayAct(ownerNow())) return
                val _ = runCatchingCancellable { settings.forgetCachedVideo(record.chatId, record.messageId) }.logFailure("WatchCacheRules", "settings.forgetCachedVideo")
                continue
            }
            if (fileId in keepFileIds) continue
            if (fileId in busyNow || fileId in inFlight || fileId in playingNow) continue
            if (forgetIfDownloaded(record)) continue
            // The same file downloaded from another message: the record stays, since it is still
            // the cached copy as far as this chat is concerned, and the file stays with the download.
            if (fileId in keptIds) continue
            deleteAndForget(record, fileId, "another video was played, and one is kept")
        }
    }

    /**
     * [CacheRule.WhileRoom]. A record not proven for [UNPROVEN_KEPT_MS] is let go of, file untouched:
     * nothing else on a phone does once more than one video is kept, and it would hold [sweep] off.
     * [toLoad] is what the video being opened will still take of the free space.
     */
    private suspend fun evictWhileRoom(rule: CacheRule.WhileRoom, keepFileIds: Set<Int>, toLoad: Long) {
        val cached = runCatchingCancellable { settings.cachedVideosNow() }.getOrDefault(emptyList())
        // By file: one video forwarded into two chats has two records and one copy on the disk.
        val held = HashMap<Int, Long>()
        for (record in cached) {
            val fileId = resolve(record)
            if (fileId != null) {
                held[fileId] = bytesOf(fileId)
            } else if (record.fileId !in keepFileIds && now() - record.updatedAt > UNPROVEN_KEPT_MS) {
                if (!mayAct(ownerNow())) return
                val _ = runCatchingCancellable { settings.forgetCachedVideo(record.chatId, record.messageId) }.logFailure("WatchCacheRules", "settings.forgetCachedVideo")
            }
        }
        val cap = CacheShelf.recentCap(rule.totalBytes, rule.freeBytes - toLoad, held.values.sum())
        if (cap <= 0) {
            val mb = 1_000_000
            Logger.i(TAG, "One played video is kept: little room, ${rule.freeBytes / mb} MB free of ${rule.totalBytes / mb} MB")
            evictAllBut(keepFileIds)
        } else {
            val _ = evictOverCap(cap, keepFileIds)
        }
    }

    /**
     * Deletes the least recently played cached videos until what is left fits under [capBytes].
     *
     * The size counted is what is on disk, not the video's full size, so a film abandoned ten
     * minutes in costs what it actually takes. What cannot be deleted (the one being kept, one
     * playing, one the queue is fetching, one in a claim) still counts towards the cap, so the
     * others make room for it rather than the cap being quietly exceeded.
     *
     * @return how many bytes went.
     */
    suspend fun evictOverCap(capBytes: Long, keepFileId: Int? = null): Long =
        evictOverCap(capBytes, listOfNotNull(keepFileId).toSet())

    /** [evictOverCap] sparing every one of [keepFileIds]. */
    suspend fun evictOverCap(capBytes: Long, keepFileIds: Set<Int>): Long = owned { evictOverCapOwned(capBytes, keepFileIds) }

    private suspend fun evictOverCapOwned(capBytes: Long, keepFileIds: Set<Int>): Long {
        val cached = runCatchingCancellable { settings.cachedVideosNow() }.getOrDefault(emptyList())
        if (cached.isEmpty()) return 0L
        val kept = kept() ?: return 0L
        val spared = (busy() + playing() + inFlight.toSet() + kept.fileIds + keepFileIds).toMutableSet()
        val byId = mutableMapOf<Int, ResumeRecord>()
        val held = mutableListOf<CacheShelf.Held>()
        for (record in cached) {
            if (forgetIfDownloaded(record)) continue
            // Unproven: not counted, never chosen, and its record is kept.
            val fileId = resolve(record) ?: continue
            if (record.fileId in keepFileIds || (record.chatId to record.messageId) in kept.queued) spared += fileId
            byId[fileId] = record
            held += CacheShelf.Held(fileId, bytesOf(fileId), record.updatedAt)
        }
        var freed = 0L
        for (fileId in lruVictims(held, capBytes, spared)) {
            val record = byId[fileId] ?: continue
            freed += deleteAndForget(record, fileId, "recently played videos passed ${capBytes / 1_000_000} MB")
        }
        return freed
    }

    /**
     * One file on disk nothing in the app has a name for. [bytes] is what it takes on the disk
     * ([StorageLedger.sizeOf]), [length] its length, which is what Telegram's size is matched with.
     */
    data class Stray(val path: String, val bytes: Long, val modifiedAt: Long, val length: Long = bytes) {

        /** The file's own name, which is the only identifying thing about it. */
        val fileName: String get() = File(path).name

        /**
         * Something to call it, taken from the file itself.
         *
         * TDLib names a file after the one on Telegram where it knows the name, and after nothing
         * in particular where it does not, so many are called things like "75". A row headed "75"
         * reads as a name the viewer ought to recognise; "Cached video" says plainly that there is
         * nothing to recognise. The file name goes on the line below either way.
         */
        val title: String
            get() {
                val stem = fileName.substringBeforeLast('.').replace('_', ' ').trim()
                return if (stem.any { it.isLetter() }) stem else L.downloadsCachedVideo
            }
    }

    /**
     * Video files under TDLib's directory that are neither a download nor a cached video we know.
     *
     * @param knownPaths the local paths of everything the app can name, asked of TDLib by the
     *   caller: only it knows which records are worth resolving.
     */
    fun strays(knownPaths: Set<String>, owner: AccountStamp = stamp()): List<Stray> =
        straysIn(rootFor?.invoke(owner) ?: filesRoot(), knownPaths)

    /** Removes one stray from the disk. TDLib refetches it if the video is ever played again. */
    fun forget(stray: Stray, owner: AccountStamp = stamp()): Boolean {
        // Only while the profile whose folder it is in is open and no switch is under way (HX88).
        if (!mayAct(owner)) return false
        val folder = (rootFor?.invoke(owner) ?: filesRoot()).absoluteFile
        if (!File(stray.path).absoluteFile.startsWith(folder)) return false
        return runCatching { File(stray.path).delete() }.getOrDefault(false)
    }

    /**
     * Takes the videos nothing owns, without being asked, and under [CacheRule.UnderCap] brings the
     * cache back under its cap.
     *
     * Only strays otherwise. A record the app can name is the cache's or the viewer's, and both of
     * those are decided by [claim]; this is for the bytes that have no record at all. Anything a
     * download is fetching this moment is accounted for and left alone, or the queue would find
     * its own part-loaded file deleted underneath it.
     *
     * Every known file must answer with a path first. A stray is defined by absence, so an id
     * TDLib will not resolve is indistinguishable from a video nobody owns: sweeping on a partial
     * answer would delete the viewer's own downloads. A sweep skipped costs a little disk until
     * the next one; a sweep guessed costs a video. Nothing written in the last ten minutes counts
     * either, since a file being fetched is touched with every chunk.
     *
     * The stored queue counts as known beside [busy], since a sweep can run before it was read
     * back. A record or queued video whose file cannot be proven, or a list that cannot be read,
     * stops the sweep. So a video whose message was deleted on Telegram holds the sweep off while
     * anything still names it: a cached record is forgotten by the next video played on the phone
     * and TV, or by clearing the cache; a download's record or a queued row only by removing it.
     *
     * @return how many bytes went.
     */
    suspend fun sweep(): Long = withContext(Dispatchers.IO) {
        val owner = stamp()
        // Not while a switch is under way, and the folder of the profile this sweep is for,
        // resolved from that profile, never the one a switch is opening.
        if (!mayAct(owner)) return@withContext 0L
        val folder = rootFor?.invoke(owner) ?: filesRoot()
        val capped = (rule() as? CacheRule.UnderCap)?.let { evictOverCap(it.capBytes) } ?: 0L
        // A download with a path is in the Downloads folder, not in TDLib's: TDLib was told to let
        // go of it, so it has no path to give, and asking would make the sweep give up every time.
        // A list that cannot be read is not an empty one: its videos would all look like strays.
        val history = runCatchingCancellable { settings.downloadHistory.first() }.getOrNull()
        val cached = history?.let { runCatchingCancellable { settings.cachedVideosNow() }.getOrNull() }
        val queued = cached?.let { runCatchingCancellable { settings.downloadQueueNow() }.getOrNull() }
        if (history == null || cached == null || queued == null) return@withContext skipped("a list could not be read", capped)
        val records = history.filter { it.localPath == null } + cached
        // Resolved against this session. A saved id that cannot be proven would leave the video
        // it names unaccounted for, and an unaccounted video is what this deletes.
        val known = buildList {
            for (record in records) add(resolve(record) ?: return@withContext skipped("a record's file is not proven", capped))
            for (request in queued) {
                add(
                    proven(request.chatId, request.messageId, request.fileId, request.sizeBytes)
                        ?: return@withContext skipped("a queued file is not proven", capped),
                )
            }
            addAll(busy())
        }.distinct()
        val accounted = known.mapNotNull { runCatchingCancellable { td.localPathAnyway(it) }.getOrNull() }
        if (accounted.size != known.size) return@withContext skipped("a known file has no path", capped)

        // Asked last, after the slow resolving above, so a video opened while that ran is spared.
        // Best effort: a path TDLib will not give yet is covered by the age rule below.
        val open = playing().mapNotNull { runCatchingCancellable { td.localPathAnyway(it) }.getOrNull() }
        val settled = now() - STRAY_MIN_AGE_MS
        var freed = capped
        // Another profile opened while the records were resolved: its folder and its records are
        // not this sweep's, and nothing is walked or deleted.
        if (!mayAct(owner)) return@withContext skipped("another profile opened", capped)
        var gone = 0
        for (stray in straysIn(folder, (accounted + open).toSet())) {
            if (!mayAct(owner)) break
            if (stray.modifiedAt > settled) continue
            if (forget(stray, owner)) {
                freed += stray.bytes
                gone++
            }
        }
        Logger.i(TAG, "Sweep: $gone stray file(s), ${freed - capped} bytes")
        freed
    }

    /**
     * Empties the cache: every cached video that is not a download, and the strays beside them.
     * Downloads and whatever the queue is fetching are left alone.
     *
     * @return how many bytes went.
     */
    suspend fun clearAll(): Long = withContext(Dispatchers.IO) {
        val owner = stamp()
        if (!mayAct(owner)) return@withContext 0L
        val kept = kept() ?: return@withContext 0L
        val keptIds = kept.fileIds
        // On the message too, because one video can hold two file ids.
        val keptMessages = kept.downloaded + kept.queued
        val busyNow = busy()
        val playingNow = if (sparePlaying) playing() else emptySet()
        var freed = 0L
        for (record in runCatchingCancellable { settings.cachedVideosNow() }.getOrDefault(emptyList())) {
            if (!mayAct(owner)) return@withContext freed
            val fileId = resolve(record)
            // After the lookup, which suspends: never the next profile's file of that id.
            if (!mayAct(owner)) return@withContext freed
            if (record.fileId in keptIds || record.fileId in busyNow || record.fileId in playingNow) continue
            if ((record.chatId to record.messageId) in keptMessages) continue
            if (fileId == null) {
                // As in [evictAllBut]: nothing deleted, the sweep below may take it.
                if (record.fileId !in inFlight) { val _ = runCatchingCancellable { settings.forgetCachedVideo(record.chatId, record.messageId) }.logFailure("WatchCacheRules", "settings.forgetCachedVideo") }
                continue
            }
            if (fileId in keptIds || fileId in busyNow || fileId in playingNow) continue
            freed += deleteAndForget(record, fileId, "the recently played videos were cleared")
        }
        // The seek bar's own storyboard frames of the videos played go with them (TP1).
        val _ = runCatching { PreviewStore.clear(owner.folder) }
        freed + sweep()
    }

    /**
     * The saved id belongs to the session that wrote it. After a restart it can name nothing, a
     * thumbnail or somebody else's video: a delete or a "this file is known" decided from it hits
     * the wrong file and leaves the real one with no name. So it counts only when proven, else
     * null: nothing is deleted on its word.
     */
    private suspend fun resolve(record: ResumeRecord): Int? =
        proven(record.chatId, record.messageId, record.fileId, record.sizeBytes)

    private suspend fun proven(chatId: Long, messageId: Long, fileId: Int, sizeBytes: Long): Int? = try {
        td.provenFileId(chatId, messageId, fileId, sizeBytes)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Logger.w(TAG, "A file could not be checked", failure)
        null
    }

    private fun skipped(why: String, freed: Long): Long {
        Logger.i(TAG, "Sweep skipped: $why")
        return freed
    }

    /** [keptFiles] as this profile's records stand. */
    private suspend fun kept(): KeptFiles? = keptFiles(settings) { chat, message, file, size -> proven(chat, message, file, size) }

    /**
     * Downloaded since it was cached: it belongs to the viewer now, so the cache lets go of the
     * record without touching the file. True when that is what happened.
     */
    private suspend fun forgetIfDownloaded(record: ResumeRecord): Boolean {
        val downloaded = runCatchingCancellable { settings.isKeptDownload(record.chatId, record.messageId) }.getOrDefault(false)
        if (downloaded) { val _ = runCatchingCancellable { settings.forgetCachedVideo(record.chatId, record.messageId) }.logFailure("WatchCacheRules", "settings.forgetCachedVideo") }
        return downloaded
    }

    private suspend fun bytesOf(fileId: Int): Long =
        runCatchingCancellable { td.localDownloadedBytes(fileId) }.getOrDefault(0L)

    /** Deletes, then forgets the record only if the bytes really went. Returns the bytes freed. */
    private suspend fun deleteAndForget(record: ResumeRecord, fileId: Int, why: String): Long {
        // Only for the profile the work is for, while it is open and no switch is under way.
        if (!mayAct(ownerNow())) return 0L
        val held = bytesOf(fileId)
        // Again after the read, which suspends: the live client may be the next profile's by now.
        if (!mayAct(ownerNow())) return 0L
        val _ = runCatchingCancellable { td.deleteFile(fileId) }.logFailure("WatchCacheRules", "deleteFile")
        if (bytesOf(fileId) > 0) return 0L
        Logger.i(TAG, "Deleted file $fileId, ${held / 1_000_000} MB: $why")
        val _ = runCatchingCancellable { settings.forgetCachedVideo(record.chatId, record.messageId) }.logFailure("WatchCacheRules", "settings.forgetCachedVideo")
        return held
    }

    companion object {
        /** Nothing touched more recently than this is a stray: it may be arriving or playing. */
        const val STRAY_MIN_AGE_MS = 10 * 60_000L

        /** How long [CacheRule.WhileRoom] keeps the record of a video Telegram does not show any more. */
        const val UNPROVEN_KEPT_MS = 7 * 24 * 60 * 60_000L

        /**
         * The directories a video can be in.
         *
         * Photos, thumbnails, profile photos and stickers are deliberately absent: they are small,
         * deleting them makes the browse grid grey for no gain, and Settings has its own button
         * for the viewer who wants that space anyway. `temp` is here because a watch abandoned part
         * way leaves its bytes there, and half a video is still half a gigabyte.
         */
        val MEDIA_DIRECTORIES = listOf("videos", "documents", "animations", "video_notes", "temp")

        /** [strays] against a directory rather than a running app, so the walk can be tested. */
        fun straysIn(root: File, knownPaths: Set<String>): List<Stray> {
            if (!root.isDirectory) return emptyList()
            val known = knownPaths.map(::canonical).toSet()
            return MEDIA_DIRECTORIES
                .map { File(root, it) }
                .filter { it.isDirectory }
                .flatMap { directory -> directory.walkTopDown().maxDepth(3).toList() }
                .filter { it.isFile && it.length() > 0 && canonical(it.absolutePath) !in known }
                .map { Stray(it.absolutePath, StorageLedger.sizeOf(it), it.lastModified(), it.length()) }
                .sortedByDescending { it.bytes }
        }

        /**
         * Which cached videos to delete, oldest played first, so that what is left fits [capBytes].
         *
         * Everything in [held] counts towards the cap; only what is not in [spared] may be chosen.
         * When the spared files alone exceed the cap, every other one goes and the cap stays
         * exceeded until they are let go, which is the honest outcome: deleting the video on
         * screen to honour a number is not.
         */
        fun lruVictims(held: List<CacheShelf.Held>, capBytes: Long, spared: Set<Int>): List<Int> {
            val unique = held.distinctBy { it.fileId }
            var total = unique.sumOf { it.bytes.coerceAtLeast(0) }
            if (total <= capBytes) return emptyList()
            val victims = mutableListOf<Int>()
            for (candidate in unique.filter { it.fileId !in spared }.sortedBy { it.updatedAt }) {
                if (total <= capBytes) break
                victims += candidate.fileId
                total -= candidate.bytes.coerceAtLeast(0)
            }
            return victims
        }

        /**
         * One spelling for one file, so two names for the same path cannot disagree.
         *
         * An Android app's data directory is reachable as both `/data/data/<package>` and
         * `/data/user/0/<package>`, and TDLib may still spell a cached file with the directory's
         * old name, now a link. Comparing the strings would make every file the app owns look like
         * a video nobody owns: a download counted as cache, and a download deleted.
         */
        private fun canonical(path: String): String = runCatching { File(path).canonicalPath }.getOrDefault(path)
    }
}

/** What an eviction must leave alone: downloads and the queue, each by message and by file. */
class KeptFiles(
    val fileIds: Set<Int>,
    val downloaded: Set<Pair<Long, Long>>,
    val queued: Set<Pair<Long, Long>>,
) {
    /** Whether the cached [record], whose file is [fileId] in this run, is one of them. */
    fun holds(record: ResumeRecord, fileId: Int): Boolean {
        val message = record.chatId to record.messageId
        return message in downloaded || message in queued || fileId in fileIds
    }
}

/**
 * Null when a list cannot be read, and nothing is deleted then.
 *
 * Files as well as messages, because one remote video forwarded into two chats is one file in
 * TDLib: a record from the chat it was watched in must not spend the copy the viewer downloaded, or
 * queued, from the other. A download from before the Downloads folder is still TDLib's file, under
 * the id the message answers with now, and so is a queued part file after a restart, so both are
 * asked for ([prove]) beside the stored ones.
 */
suspend fun keptFiles(
    settings: SettingsStore,
    prove: suspend (chatId: Long, messageId: Long, fileId: Int, sizeBytes: Long) -> Int?,
): KeptFiles? {
    val history = runCatchingCancellable { settings.downloadHistory.first() }.getOrNull() ?: return null
    val queued = runCatchingCancellable { settings.downloadQueueNow() }.getOrNull() ?: return null
    // All at once: an unanswered question costs its time limit once, not once a row.
    val proven = coroutineScope {
        history.filter { it.localPath == null }
            .map { async { runCatchingCancellable { prove(it.chatId, it.messageId, it.fileId, it.sizeBytes) }.getOrNull() } } +
            queued.map { async { runCatchingCancellable { prove(it.chatId, it.messageId, it.fileId, it.sizeBytes) }.getOrNull() } }
    }.awaitAll()
    return KeptFiles(
        fileIds = history.map { it.fileId }.toSet() + proven.filterNotNull(),
        downloaded = history.map { it.chatId to it.messageId }.toSet(),
        queued = queued.map { it.chatId to it.messageId }.toSet(),
    )
}
