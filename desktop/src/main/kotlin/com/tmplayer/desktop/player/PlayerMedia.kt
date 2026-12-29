package com.tmplayer.desktop.player

import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.KeptFiles
import com.tmplayer.data.keptFiles
import com.tmplayer.data.CacheShelf
import com.tmplayer.data.Accounts
import com.tmplayer.data.MessageLookup
import com.tmplayer.data.TelegramQualities
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.ContentProtection
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.EpisodeNeighbours
import com.tmplayer.data.EpisodeSteps
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.desktop.DesktopPaths
import com.tmplayer.data.Failures
import com.tmplayer.data.errorMessage
import com.tmplayer.desktop.DesktopServices
import com.tmplayer.desktop.DesktopWatchCache
import com.tmplayer.desktop.DownloadIndex
import com.tmplayer.desktop.RoomOnDisk
import com.tmplayer.desktop.ui.LowStorageQuestion
import com.tmplayer.player.LowStorageStreams
import com.tmplayer.player.LowStorageWindow
import com.tmplayer.data.LocalFileAvailability
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaName
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.ResumeRecord
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.Td
import com.tmplayer.data.valueOrNull
import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import dev.g000sha256.tdl.dto.OptionValueString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.openani.mediamp.source.MediaData
import org.openani.mediamp.source.UriMediaData
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** The episodes either side of the one playing, and what to call them: see [EpisodeNeighbours]. */
typealias Episodes = EpisodeSteps

/**
 * Where a [PlayerScreen] gets its bytes and its neighbours: Telegram in the app, a folder on disk
 * in the dev harness. Everything else about playback is the same code for both.
 */
interface PlayerMedia {
    val item: MediaItem
    val chatTitle: String

    /** The file as mediamp should open it. Throws with a message a viewer can read. */
    suspend fun open(): MediaData

    /** The episodes either side of this one. */
    suspend fun episodes(): Episodes

    /** True while this video is part of a Play all or Shuffle run (WP-32): the press is the request to play on, whatever Autoplay says. */
    val playsAll: Boolean get() = false

    /**
     * The TDLib file the stream reads now (a stale id found again, Telegram's lighter copy, a
     * joined video's first piece), for dropping its stalled download ([com.tmplayer.data.Td.dropStalledDownload]);
     * 0 for a file that is not Telegram's.
     */
    val playingFileId: Int get() = 0

    /**
     * Where this video's intro, recap and credits are, for the skip button: asked of the online
     * lookups once per video, and empty without asking anybody when they are off. A file on disk
     * (the dev harness) has none, since nothing names it the way a lookup needs.
     */
    suspend fun skipTimes(): List<com.tmplayer.online.SkipSegment> = emptyList()

    /** The same kind of source, for another episode. */
    fun episode(other: MediaItem): PlayerMedia

    /** How much of the file is on disk, 0 to 1; null where that means nothing (a local file). */
    val downloaded: StateFlow<Float?>

    /**
     * True while the bytes coming down are a download the viewer asked for, rather than the
     * watch cache filling for playback. Only then does the player say "downloaded"; otherwise it
     * says caching, so nobody reads the cache as a download they never started.
     */
    val isDownload: Boolean get() = false

    suspend fun tdlibVersion(): String?

    /** The viewer left this video: stop what was only fetched for it. */
    fun release()

    /** Whether the menu offers Copy link and Download: only a Telegram video has either. */
    val fromTelegram: Boolean get() = false

    /** The t.me link to the message, or null where the chat gives none (private groups, a file). */
    suspend fun messageLink(): String? = null

    /**
     * Whether the menu offers Save to Downloads and Open in another app: false for a chat with
     * "restrict saving content", whose videos may be watched here and nothing more. It can turn
     * false after [open], once Telegram has been asked about a video the caller knew little of.
     */
    val savable: StateFlow<Boolean> get() = NO_RESTRICTION

    /** Queues the whole file to be kept, and says what happened in words for a notice. */
    fun download(): String = L.playerDownloadOnlyTelegram

    /**
     * The whole file on disk, for Open in another app: the download in the Downloads folder, or
     * TDLib's complete copy. Null while any of it is still to come.
     */
    suspend fun localFile(): java.io.File? = null

    /**
     * The OpenSubtitles hash of this video, for an online subtitle search: from the whole file
     * when it is on the disk, else null and the search goes by name.
     */
    suspend fun onlineHash(): String? =
        localFile()?.let { withContext(Dispatchers.IO) { com.tmplayer.online.MovieHash.of(it) } }

    /**
     * What [open] is doing while it takes its time, for the loading screen ("Downloading the
     * whole video: 42 %"); null when there is nothing to say beyond the screen's own words.
     */
    val preparing: StateFlow<String?> get() = NOTHING_TO_SAY

    /**
     * What to tell the viewer as the video starts, once [open] has returned: for a video cut into
     * byte pieces with one missing, "Part 4 of 7 is not in this chat, so the video plays up to it."
     */
    val notice: String? get() = null

    /** True when the video stops short of its end (a missing piece), so its end marks nothing watched. */
    val incomplete: Boolean get() = false
}

private val NOTHING_TO_SAY: StateFlow<String?> = MutableStateFlow(null)
private val NO_RESTRICTION: StateFlow<Boolean> = MutableStateFlow(true)

/** Which Telegram files a player currently has open, so a late cancel never stops a new playback. */
internal object ActiveStreams {
    private val open = ConcurrentHashMap<Int, Int>()

    /** The open files that are read from the network, which other downloads step aside for. */
    private val streamed = ConcurrentHashMap<Int, Int>()

    fun opened(fileId: Int, streaming: Boolean = false) {
        open.merge(fileId, 1, Int::plus)
        if (streaming) {
            streamed.merge(fileId, 1, Int::plus)
            com.tmplayer.data.StreamingPlays.begin(fileId)
        }
    }

    fun closed(fileId: Int) {
        open.computeIfPresent(fileId) { _, n -> (n - 1).takeIf { it > 0 } }
        if (streamed.containsKey(fileId)) {
            streamed.computeIfPresent(fileId) { _, n -> (n - 1).takeIf { it > 0 } }
            com.tmplayer.data.StreamingPlays.end(fileId)
        }
    }
    fun isOpen(fileId: Int): Boolean = open.containsKey(fileId)
    fun openIds(): Set<Int> = open.keys.toSet()
}

private val background = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.tmplayer.platform.JobFailures.handler("PlayerMedia"))

/**
 * A video in a Telegram chat, streamed through TDLib, or fetched whole first when [downloadFirst]
 * (Settings, "Download the whole video first") says so.
 */
class TelegramPlayerMedia(
    override val item: MediaItem,
    override val chatTitle: String = "",
    private val downloads: DownloadRunner? = null,
    private val cache: DesktopWatchCache? = null,
    internal val downloadFirst: suspend () -> Boolean = { DesktopServices.settings.downloadBeforePlayingNow() },
    /** The download of a message, from the index, when it is whole in the Downloads folder. */
    private val indexed: suspend (chatId: Long, messageId: Long) -> File? = { chatId, messageId ->
        DownloadIndex.fileFor(DesktopServices.settings, chatId, messageId)
    },
    /**
     * The Play all or Shuffle press this video started or carries on (WP-32): taken from the grid's press once,
     * then handed to the next video's player by [episode], so the run follows its own order whatever the
     * "Play the chat in order" setting says.
     */
    private val run: com.tmplayer.data.PlayAll.Request? = com.tmplayer.data.PlayAll.take(item.chatId, item.messageId),
    /** The list this video was opened from, where its order is its own ([com.tmplayer.data.SourceOrder]). */
    private val sourceOrder: List<MediaItem> = com.tmplayer.data.SourceOrder.take(item.chatId, item.messageId),
) : PlayerMedia {

    override val fromTelegram: Boolean get() = true

    override val playsAll: Boolean get() = run != null && run.mode != com.tmplayer.data.PlayAll.Mode.Off

    /** The pages a chat's Shuffle has read, kept for the whole run (data only, see [com.tmplayer.data.PlayAll.ShufflePool]). */
    private var shufflePool: com.tmplayer.data.PlayAll.ShufflePool? = run?.pool

    private val _savable = MutableStateFlow(item.canBeSaved)
    override val savable: StateFlow<Boolean> = _savable.asStateFlow()

    /** The file played straight off the disk, counted open in [ActiveStreams] until [release]. */
    @Volatile
    private var openedFromDisk: Int? = null

    private val _downloaded = MutableStateFlow<Float?>(null)
    override val downloaded: StateFlow<Float?> = _downloaded.asStateFlow()
    private var watcher: Job? = null

    /** The file in the Downloads folder this is playing from, when it is a download. */
    @Volatile
    private var downloadFile: File? = null

    /** The TDLib file id as this session knows it, once [open] has asked. */
    @Volatile
    private var playingId: Int = item.fileId

    override val isDownload: Boolean get() = downloadFile != null || OfflineDownloads.isDownloading(playingId)

    override val playingFileId: Int get() = playingId

    /** True once [open] ran, and [playingId] is Telegram's answer rather than the stored id. */
    @Volatile
    private var opened = false

    /** The profile this video was asked for under. */
    private val owner = Accounts.stamp

    override suspend fun open(): MediaData {
        // An item rebuilt from a saved record (Continue watching, Downloads) carries no word on
        // the chat's setting, so Telegram is asked once, off the path to the first frame.
        if (item.canBeSaved) {
            background.launch { if (!Td.maySave(item.chatId, item.messageId)) _savable.value = false }
        }
        // A download plays from the Downloads folder (B3.5), before TDLib is asked anything: it is
        // not in TDLib's cache at all any more, and it plays with no connection.
        // A video cut into byte pieces plays joined, whatever is kept of any one piece.
        // A RAR, a 7z or a ZIP volume handed over (a link, Continue watching): what it is and why
        // it cannot play, rather than a decoder failure on bytes that are not a video.
        com.tmplayer.data.Archives.blockedOnOpen(item.fileName, item.mimeType, item.sizeBytes, item.caption)?.let { throw IOException(it) }
        joinedPieces()?.let { return openJoined(it) }
        indexed(item.chatId, item.messageId)?.let { file ->
            downloadFile = file
            _downloaded.value = 1f
            return UriMediaData(file.absolutePath)
        }
        ensureRoom()
        val session = Td.awaitAuthorizedSession()
        // A Telegram copy (CP80) is asked for by its height, so a stale id finds the same copy.
        val fileId = Td.currentFileId(item.chatId, item.messageId, item.fileId, item.playingQuality)
        playingId = fileId
        opened = true
        watchDownload(fileId)
        val streamsLow = startLowStorageIfOn(fileId)
        // The player claims the cache for every video it opens (the phone's rule): this one is
        // the cached video now, and the one before it goes, unless either is a download.
        cache?.let { c -> background.launch { val _ = runCatching { c.claim(item, chatTitle, fileId) } } }
        // Fetching the whole film first is exactly what Low storage mode is there to avoid.
        if (!streamsLow && Td.localFileAvailability(fileId) != LocalFileAvailability.Complete &&
            runCatching { downloadFirst() }.getOrDefault(false)
        ) {
            fetchWhole(fileId)
        }
        // A finished file plays straight off the disk, through mpv's own file reader.
        if (Td.localFileAvailability(fileId) == LocalFileAvailability.Complete) {
            Td.localFilePath(fileId)?.let { path ->
                _downloaded.value = 1f
                ActiveStreams.opened(fileId)
                openedFromDisk = fileId
                return UriMediaData(path)
            }
        }
        val bytes = TdStreamBytes(session.client, fileId)
        // The first read says where the download starts: a resumed video is not asked for from
        // byte 0 and then sought away from.
        bytes.start()
        ActiveStreams.opened(fileId, streaming = true)
        val name = item.fileName.ifBlank { item.title }
        return TdMediaData(
            bytes = bytes,
            uri = "tdfile/$fileId/" + name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "video" },
            // The mode is taken back only once the bytes are closed, so no late read can ask TDLib
            // for the rest of the film unbounded.
            onClose = {
                stopDownload(fileId)
                // Only this open's own decision: a later open of the same file has its own, which
                // this late close must not take, or that stream fetches the whole video.
                if (lowStorageFileId == fileId) lowStorageHold?.let { LowStorageStreams.revoke(fileId, it) }
            },
        )
    }

    // A video cut into byte pieces ([SplitPieces]), played as one stream of their bytes joined.

    @Volatile
    private var joinedNotice: String? = null

    @Volatile
    private var joinedIncomplete = false

    override val notice: String? get() = joinedNotice
    override val incomplete: Boolean get() = joinedIncomplete

    /** The pieces, joined into one item, once [open] found them: what Download keeps. */
    @Volatile
    private var joinedItem: MediaItem? = null

    /**
     * The pieces of this video, in order: from the grid, else searched for in the chat, else among
     * the Downloads for a player with no connection. Null for any other video.
     */
    private suspend fun joinedPieces(beyondLast: Boolean = false, handed: List<MediaItem> = item.pieces): List<MediaItem>? {
        if (item.chatId == 0L) return null
        // A joined set may be a window's worth (Home lists a chat's newest messages): one whole
        // from its first piece plays as handed, else the chat is searched for the rest.
        val given = handed
        val goOn = beyondLast || SplitPieces.mayGoOn(given)
        if (!goOn && given.size > 1 && SplitPieces.report(given).complete) return given
        // A ZIP that is not split plays through the same stream, as a set of one.
        val container = item.splitPiece == null && com.tmplayer.data.Archives.opensAsContainer(item.fileName)
        // A RAR of a cut name may be one part of a set, which its header tells.
        if (container && !SplitPieces.maybeCutRar(item.fileName)) return listOf(item)
        if (!SplitPieces.worthLookingUp(item.fileName, handed = given)) return null
        val found = runCatchingCancellable {
            val repository = ChatRepository(Td.awaitAuthorizedSession().client)
            SplitPieces.lookUp(item, known = given, beyondLast = goOn, head = repository::headOf) { query, cursors ->
                runCatchingCancellable { repository.mediaPage(item.chatId, cursors, query = query, topicId = item.topicId) }.getOrNull()
            }
        }.getOrNull().orEmpty()
        val kept = runCatchingCancellable { SplitPieces.among(item, DesktopServices.settings.downloadsNow().map { it.toMediaItem() }) }.getOrNull()?.takeIf { it.size > 1 }
        // A "Name.001" with no fellow piece cut alike plays as the one file it is.
        return SplitPieces.forPlayer(SplitPieces.best(given, found, kept)).ifEmpty { listOf(item).takeIf { container } }
    }

    /**
     * The pieces as one stream ([JoinedStreamBytes]): each from Downloads where it is there, else
     * streamed from TDLib under its current id, opened only when mpv reads into it. Room is made
     * for the whole video, every streamed piece is claimed as the cached video and bounded for
     * Low storage mode, and a piece a seek leaves behind stops downloading.
     */
    private suspend fun openJoined(all: List<MediaItem>, extended: Boolean = false): MediaData {
        val loneZip = all.size == 1 && all[0].splitPiece == null
        val notice = if (loneZip) null else SplitPieces.playerNotice(all)
        val playable = if (loneZip) all else SplitPieces.playablePieces(all)
        // Remembered for "Missing parts of a video" (CP76); a video found whole is forgotten.
        if (!loneZip) background.launch { val _ = runCatchingCancellable { com.tmplayer.data.PieceAlerts.notePlayed(DesktopServices.settings, all, chatTitle) } }
        if (playable.isEmpty()) throw IOException(notice ?: L.playerNothingToPlay)
        joinedNotice = notice
        joinedIncomplete = notice != null
        joinedItem = if (loneZip) all.first() else SplitPieces.joined(all)
        ensureRoom()
        val session = Td.awaitAuthorizedSession()
        val client = session.client
        class Source(val piece: MediaItem, val file: File?, val fileId: Int, val size: Long)
        val sources = playable.map { piece ->
            // A downloaded piece the disk cannot size streams instead of failing the whole video.
            val file = indexed(piece.chatId, piece.messageId)?.takeIf { com.tmplayer.player.PieceMap.knownSize(it.length()) != null }
            if (file != null) {
                Source(piece, file, 0, file.length())
            } else {
                val id = runCatchingCancellable { Td.currentFileId(piece.chatId, piece.messageId, piece.fileId) }.getOrDefault(piece.fileId)
                val td = client.getFile(id).valueOrNull
                val size = td?.let { if (it.size > 0) it.size else it.expectedSize }?.takeIf { it > 0 } ?: piece.sizeBytes
                Source(piece, null, id, size)
            }
        }
        if (sources.any { it.size <= 0 }) throw IOException(L.playerOpenFailed)
        val streamed = sources.filter { it.file == null }
        playingId = streamed.firstOrNull()?.fileId ?: playingId
        if (streamed.isNotEmpty()) {
            cache?.let { c -> background.launch { val _ = runCatchingCancellable { c.claimAll(streamed.map { it.piece.copy(title = item.title) to it.fileId }, chatTitle) } } }
            boundPieces(streamed.map { it.fileId })
        }
        _downloaded.value = if (streamed.isEmpty()) 1f else null
        val open = java.util.Collections.synchronizedSet(HashSet<Int>())
        val bytes = JoinedStreamBytes(
            sizes = sources.map { it.size },
            open = { index, from ->
                val source = sources[index]
                if (source.file != null) {
                    LocalFileBytes(source.file)
                } else {
                    TdStreamBytes(client, source.fileId).also {
                        it.start(from)
                        if (open.add(source.fileId)) ActiveStreams.opened(source.fileId, streaming = true)
                    }
                }
            },
            onLeft = { index ->
                val id = sources[index].fileId
                if (id != 0 && open.remove(id)) {
                    val lowStorage = LowStorageStreams.isRolling(id)
                    stopDownload(id)
                    // In Low storage mode the window is per piece: the one left goes.
                    if (lowStorage) background.launch { val _ = runCatchingCancellable { Td.deleteFile(id, "Low storage mode, playback ended") }.logFailure("PlayerMedia", "deleteFile") }
                }
            },
            onNearSeam = { index, from, lead ->
                val id = sources[index].fileId
                // Streamed pieces only: a downloaded one is on the disk already. Below the playing
                // stream's priority; a failed request leaves the read to open the piece cold, as before.
                if (sources[index].file == null && id != 0) {
                    background.launch {
                        val started = System.currentTimeMillis()
                        val failure = runCatchingCancellable { client.downloadFile(id, SEAM_PRIORITY, from, lead, false).errorMessage }
                        Logger.i(TAG, "Joined: piece ${index + 1} asked $lead bytes at $from ahead of the seam in ${System.currentTimeMillis() - started} ms" +
                            (failure.exceptionOrNull()?.let { ", failed: ${it.message}" } ?: failure.getOrNull()?.let { ", failed: $it" } ?: ""))
                    }
                }
            },
            bytesPerSecond = { if (item.durationSec > 0) sources.sumOf { it.size } / item.durationSec else 0L },
        )
        var name = SplitPieces.baseOf(playable.first().fileName.ifBlank { item.fileName })
        var played: StreamBytes = bytes
        // The first bytes win over the name: a video head plays joined whatever the name says (MKV pieces
        // named ".zip.001"), an archive head opens as one whatever the name ("Movie.mkv.001" that is a ZIP).
        // Headers are read with bounded asks that leave no piece downloading ([ArchiveHeadReader]).
        val headers = com.tmplayer.player.ArchiveHeadReader(
            client,
            sources.map { source ->
                if (source.file == null) {
                    com.tmplayer.player.ArchivePiece(source.size, source.fileId)
                } else {
                    com.tmplayer.player.ArchivePiece(source.size, local = localSource(source.file, source.size))
                }
            },
        )
        val head = com.tmplayer.data.ArchiveSniff.headOf(headers) ?: ByteArray(0)
        val archived = com.tmplayer.data.ArchiveSniff.archiveOrRaw(com.tmplayer.data.Archives.opensAsContainer(name), head)
        Logger.i("Archive", "sniff: ${com.tmplayer.data.ArchiveSniff.kind(head) ?: if (com.tmplayer.data.ArchiveSniff.videoHead(head)) "video" else "none"}, archive path: $archived")
        if (archived) {
            // A ZIP's directory is in its last piece: a missing piece means it cannot be read. A RAR
            // set's volumes each carry their own headers, so its video plays up to the first one missing.
            val volumes = com.tmplayer.data.ArchiveWindows.isRarVolume(playable.first().fileName)
            if (notice != null && !volumes) throw IOException(notice)
            val (window, inner) = try {
                archiveWindows(bytes, headers, if (volumes) sources.map { it.size } else null, pieces = if (volumes) 0 else sources.size)
            } catch (end: EndMissing) {
                bytes.close()
                open.toList().forEach(::stopDownload)
                open.clear()
                // The numbers ran on without a gap yet the directory is in a last piece not in hand:
                // look in the chat for pieces above the highest before saying it is not there.
                if (!extended) {
                    val more = joinedPieces(beyondLast = true, handed = all)
                    if (more != null && more.size > all.size) return openJoined(more, extended = true)
                }
                throw IOException(end.message)
            } catch (e: IOException) {
                bytes.close()
                throw e
            }
            played = window
            name = inner
        }
        return TdMediaData(
            bytes = played,
            uri = "tdjoin/${playable.first().fileId}/" + name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "video" },
            onClose = {
                open.toList().forEach(::stopDownload)
                open.clear()
                letGoOfPieceBounds()
            },
        )
    }

    /**
     * Reads the archive's headers through [bytes] and finds the stored video in it
     * ([com.tmplayer.data.ArchiveWindows]): the bytes seen through its windows, one for a ZIP or a
     * RAR, one a volume for a RAR set ([volumeSizes]), and its name. Throws an IOException with the
     * reason when the archive cannot be read, holds no video, or its video is compressed or locked
     * and so cannot stream. A RAR set short of a volume plays up to it, and its notice says so.
     */
    private fun localSource(file: java.io.File, length: Long) = object : com.tmplayer.data.ZipSource {
        override val size: Long = length
        override suspend fun read(offset: Long, length: Int): ByteArray? = LocalFileBytes(file).let { bytes ->
            try {
                bytes.readRange(offset, length)
            } finally {
                bytes.close()
            }
        }
    }

    private class EndMissing(message: String) : IOException(message)

    private suspend fun archiveWindows(bytes: StreamBytes, archive: com.tmplayer.data.ZipSource, volumeSizes: List<Long>?, pieces: Int = 0): Pair<StreamBytes, String> {
        return when (val opened = com.tmplayer.data.ArchiveWindows.open(archive, volumeSizes, pieces)) {
            is com.tmplayer.data.ArchiveWindows.Opened.Refused ->
                throw if (opened.endMissing) EndMissing(opened.reason) else IOException(opened.reason)
            is com.tmplayer.data.ArchiveWindows.Opened.Plays -> {
                if (joinedNotice == null && opened.notice != null) {
                    joinedNotice = opened.notice
                    joinedIncomplete = true
                }
                WindowedBytes(bytes, opened.windows) to opened.name
            }
        }
    }

    /** What [LowStorageStreams] gave each streamed piece, taken back once the bytes are closed. */
    private val pieceHolds = java.util.concurrent.ConcurrentHashMap<Int, Any>()

    private suspend fun boundPieces(ids: List<Int>) {
        letGoOfPieceBounds()
        val settings = DesktopServices.settings
        if (!runCatchingCancellable { settings.lowStorageModeNow() }.getOrDefault(false)) return
        if (runCatchingCancellable { settings.isKeptDownload(item.chatId, item.messageId) }.getOrDefault(true)) return
        val window = LowStorageWindow.windowBytes(DesktopPaths.disk().freeBytes, CacheShelf.HEADROOM_BYTES)
        for (id in ids) {
            LowStorageStreams.revoke(id)
            if (OfflineDownloads.isDownloading(id)) continue
            if (runCatchingCancellable { Td.localFileAvailability(id) }.getOrNull() == LocalFileAvailability.Complete) continue
            pieceHolds[id] = LowStorageStreams.allow(id, window)
        }
    }

    private fun letGoOfPieceBounds() {
        pieceHolds.forEach { (id, hold) -> LowStorageStreams.revoke(id, hold) }
        pieceHolds.clear()
    }

    /** The file [LowStorageStreams] was told about, taken back at [release]. */
    @Volatile
    private var lowStorageFileId = 0

    /** What [LowStorageStreams.allow] gave this open, so its close takes back that and nothing newer. */
    @Volatile
    private var lowStorageHold: Any? = null

    /**
     * Lets this video stream through a rolling window when Low storage mode is on. Only a video
     * being watched: one the viewer downloaded, or is downloading, keeps every byte.
     */
    private suspend fun startLowStorageIfOn(fileId: Int): Boolean {
        // Whatever an earlier open of this file decided does not carry over.
        LowStorageStreams.revoke(fileId)
        if (item.chatId == 0L) return false
        val settings = DesktopServices.settings
        if (!runCatchingCancellable { settings.lowStorageModeNow() }.getOrDefault(false)) return false
        if (runCatchingCancellable { Td.localFileAvailability(fileId) }.getOrNull() == LocalFileAvailability.Complete) return false
        if (runCatchingCancellable { settings.isKeptDownload(item.chatId, item.messageId) }.getOrDefault(true)) return false
        if (OfflineDownloads.isDownloading(fileId)) return false
        val window = LowStorageWindow.windowBytes(DesktopPaths.disk().freeBytes, CacheShelf.HEADROOM_BYTES)
        lowStorageHold = LowStorageStreams.allow(fileId, window)
        lowStorageFileId = fileId
        return true
    }

    private val _preparing = MutableStateFlow<String?>(null)
    override val preparing: StateFlow<String?> = _preparing.asStateFlow()

    /**
     * The whole file, before a frame plays, as Android's `fetchWholeFilm` does: one synchronous
     * TDLib download, its progress on the loading screen. Back on that screen cancels this
     * coroutine, and with it the download, unless the viewer is also keeping the file.
     */
    private suspend fun fetchWhole(fileId: Int) = coroutineScope {
        val progress = launch {
            _downloaded.collect { f ->
                _preparing.value = f?.let { L.playerDownloadingWholePercent(L.messages.formatter.number((it * 100).toInt())) } ?: L.playerDownloadingWholeVideo
            }
        }
        try {
            val session = Td.awaitConnectedSession()
            val result = OfflineDownloads.playerFetching(fileId) {
                session.client.downloadFile(
                    fileId = fileId,
                    priority = WHOLE_FILE_PRIORITY,
                    offset = DownloadRequest.FETCH_FROM,
                    limit = 0,
                    synchronous = true,
                )
            }
            result.errorMessage?.let { throw IOException(Failures.humanise(it)) }
            if (Td.localFileAvailability(fileId) != LocalFileAvailability.Complete) {
                throw IOException(L.playerDownloadIncomplete)
            }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                if (!OfflineDownloads.isFetching(fileId)) { val _ = runCatchingCancellable { Td.cancelDownload(fileId) }.logFailure("PlayerMedia", "cancelDownload") }
            }
            throw cancelled
        } finally {
            progress.cancel()
            _preparing.value = null
        }
    }

    private fun watchDownload(fileId: Int) {
        watcher?.cancel()
        watcher = background.launch {
            val client = Td.awaitAuthorizedSession().client
            client.fileUpdates.filter { it.file.id == fileId }.collect { update ->
                val f = update.file
                val size = if (f.size > 0) f.size else f.expectedSize
                _downloaded.value = when {
                    f.local.isDownloadingCompleted -> 1f
                    // In tenths of a percent: TDLib reports every few hundred kilobytes, and each
                    // new figure recomposed the player screen. The screen shows whole percents,
                    // and the stall watch still sees a tenth of one move.
                    size > 0 -> (kotlin.math.floor(f.local.downloadedSize.toDouble() / size * 1000) / 1000).toFloat().coerceIn(0f, 1f)
                    else -> null
                }
            }
        }
    }

    /**
     * Tells TDLib to stop fetching once nobody is watching, as Android's player does on its way
     * out: streaming asks for everything to the end of the file, and TDLib would otherwise keep
     * filling the disk. A download the viewer asked to keep is not the player's to cancel.
     */
    private fun stopDownload(fileId: Int) {
        ActiveStreams.closed(fileId)
        background.launch {
            // Opened again straight away (a retry, the same episode): leave the new one be.
            // A paused or waiting download is not fetching, so the player's fetch stops with it.
            if (ActiveStreams.isOpen(fileId) || OfflineDownloads.isFetching(fileId)) return@launch
            val _ = runCatchingCancellable { Td.cancelDownload(fileId) }.logFailure("PlayerMedia", "cancelDownload")
        }
    }

    /** [OnlineMetadata.skipTimes][com.tmplayer.online.OnlineMetadata.skipTimes], off the UI thread. */
    override suspend fun skipTimes(): List<com.tmplayer.online.SkipSegment> {
        val online = com.tmplayer.online.OnlineMetadata.current ?: return emptyList()
        return withContext(Dispatchers.IO) { online.skipTimes(item) }
    }

    /**
     * The chat searched for the show's name first, then listed plainly when that finds no
     * neighbour, a page at a time until both are found ([EpisodeNeighbours.lookUp]). A video that
     * names no episode, not even a bare "E5", is a film and asks nothing.
     */
    override suspend fun episodes(): Episodes {
        // Play all or Shuffle: the press decides what follows, not the video's name or the setting.
        run?.takeIf { it.mode != com.tmplayer.data.PlayAll.Mode.Off }?.let { return playAllSteps(it) }
        val tag = EpisodeNeighbours.tagOf(item)
        val show = EpisodeNeighbours.showOf(item) ?: return chatOrder()
        if (item.chatId == 0L) return Episodes(current = tag)
        val session = Td.awaitAuthorizedSession()
        val repository = ChatRepository(session.client)
        // In a group with topics, the neighbours are looked for in this video's own topic.
        val topic = item.topicId.takeIf { it != 0 }
            ?: runCatchingCancellable { repository.topicOf(item.chatId, item.messageId) }.getOrDefault(0)
        val reads = com.tmplayer.data.EpisodeReads()
        val steps = EpisodeNeighbours.lookUp(
            item,
            show,
            window = { anchor, newer ->
                reads.read {
                    runCatchingCancellable { repository.videoWindow(item.chatId, anchor, newer, topic) }
                        .onFailure { Logger.w(TAG, "Episode lookup failed", it) }.getOrThrow()
                }
            },
            report = { Logger.i(TAG, it) },
        ) { query, cursors ->
            reads.read({ it.partial }) {
                runCatchingCancellable { repository.mediaPage(item.chatId, cursors, query = query, topicId = topic) }
                    .onFailure { Logger.w(TAG, "Episode lookup failed", it) }.getOrThrow()
            }
        }.let { it.copy(unread = reads.unread) }
        // A name that reads as a show but has no other episode in the chat is a video that is not
        // an episode: the chat's order takes over, where the setting asks.
        // A failed read says nothing about what the chat holds, so it is left to be asked again.
        return if (steps.previous == null && steps.next == null && !steps.unread) chatOrder().takeIf { it.next != null || it.previous != null } ?: steps else steps
    }

    /**
     * After a video that is not an episode (EG-F30): with the setting on, the chat's next video in
     * the order its grid is sorted in ([com.tmplayer.data.ChatOrder]), which autoplay, the next-up
     * card and "Still watching?" then treat as the next episode. Nothing is asked of Telegram with
     * the setting off or for a video with no chat; a chat that cannot be asked leaves
     * it as a film is: the video ends on its last frame.
     */
    /**
     * What follows this video in a Play all or Shuffle run (WP-32, WP-87): a list's queue is read from memory, a
     * chat's order is [chatOrder] forced on, and a chat's Shuffle steps through one [com.tmplayer.data.PlayAll.ShufflePool].
     */
    private suspend fun playAllSteps(press: com.tmplayer.data.PlayAll.Request): Episodes {
        val mode = press.mode
        if (mode.ofList) {
            val steps = com.tmplayer.data.PlayAll.listSteps(press.queue, item, if (mode.shuffled) press.seed else 0L)
            return Episodes(current = EpisodeNeighbours.tagOf(item), previous = steps.previous, next = steps.next)
        }
        if (item.chatId == 0L) return Episodes()
        if (!mode.shuffled) return chatOrder(force = true)
        val settings = DesktopServices.settings
        val session = Td.awaitAuthorizedSession()
        val repository = ChatRepository(session.client)
        val min = runCatchingCancellable { settings.minSizeBytes.first() }.getOrDefault(com.tmplayer.data.SizeFilter.DEFAULT_MIN)
        val max = runCatchingCancellable { settings.maxSizeBytes.first() }.getOrDefault(com.tmplayer.data.SizeFilter.DEFAULT_MAX)
        val topic = item.topicId.takeIf { it != 0 }
            ?: runCatchingCancellable { repository.topicOf(item.chatId, item.messageId) }.getOrDefault(0)
        val unseen = unwatchedTest()
        val pool = shufflePool ?: com.tmplayer.data.PlayAll.ShufflePool(
            press.seed,
            { com.tmplayer.data.SizeFilter.passes(it, min, max) && unseen(it) },
        ).also { shufflePool = it }
        val steps = pool.steps(item) { anchor, newer ->
            runCatchingCancellable { repository.videoWindow(item.chatId, anchor, newer, topic) }
                .onFailure { Logger.w(TAG, "Shuffle lookup failed", it) }.getOrNull()
        }
        return Episodes(current = EpisodeNeighbours.tagOf(item), previous = steps.previous, next = steps.next)
    }

    /**
     * "Play all skips watched videos" (WP-32): a test that is true for every video when the setting is off, and
     * for a video not yet watched when it is on. The watched ticks are read once here, for one step.
     */
    private suspend fun unwatchedTest(): (MediaItem) -> Boolean {
        val skip = runCatchingCancellable { DesktopServices.settings.playAllSkipWatchedNow() }.getOrDefault(false)
        if (!skip) return { true }
        val seen = runCatchingCancellable { DesktopServices.watched.watched.first().keys }.getOrDefault(emptySet())
        return { item -> com.tmplayer.data.ProgressKeys.of(item.chatId, item.messageId) !in seen }
    }

    private suspend fun chatOrder(force: Boolean = false): Episodes {
        if (item.chatId == 0L) return Episodes()
        val settings = DesktopServices.settings
        if (!force && !runCatchingCancellable { settings.playChatOrderNow() }.getOrDefault(false)) return Episodes()
        // The list it was opened from, in its own order (GitHub 72), before the chat's.
        val skipWatched = if (force) unwatchedTest() else ({ _: MediaItem -> true })
        com.tmplayer.data.SourceOrder.steps(sourceOrder, item, skipWatched)?.let {
            return Episodes(current = EpisodeNeighbours.tagOf(item), previous = it.previous, next = it.next)
        }
        val session = Td.awaitAuthorizedSession()
        val repository = ChatRepository(session.client)
        val sort = runCatchingCancellable { settings.videoSort(item.chatId).first() }.getOrDefault(com.tmplayer.data.VideoSort.DEFAULT)
        val min = runCatchingCancellable { settings.minSizeBytes.first() }.getOrDefault(com.tmplayer.data.SizeFilter.DEFAULT_MIN)
        val max = runCatchingCancellable { settings.maxSizeBytes.first() }.getOrDefault(com.tmplayer.data.SizeFilter.DEFAULT_MAX)
        val topic = item.topicId.takeIf { it != 0 }
            ?: runCatchingCancellable { repository.topicOf(item.chatId, item.messageId) }.getOrDefault(0)
        val reads = com.tmplayer.data.EpisodeReads()
        return com.tmplayer.data.ChatOrder.steps(item, sort, fits = { com.tmplayer.data.SizeFilter.passes(it, min, max) }, fitsNext = skipWatched) { anchor, newer ->
            reads.read {
                runCatchingCancellable { repository.videoWindow(item.chatId, anchor, newer, topic) }
                    .onFailure { Logger.w(TAG, "Chat order lookup failed", it) }.getOrThrow()
            }
        }.let { it.copy(unread = reads.unread) }
    }

    override fun episode(other: MediaItem): PlayerMedia {
        // The next player takes the list on.
        com.tmplayer.data.SourceOrder.arm(other, sourceOrder)
        return TelegramPlayerMedia(
            other, chatTitle, downloads, cache, downloadFirst, indexed,
            run?.let { com.tmplayer.data.PlayAll.Request(other.chatId, other.messageId, it.mode, it.seed, it.queue, shufflePool) },
        )
    }

    override suspend fun messageLink(): String? = runCatching {
        Td.client.getMessageLink(item.chatId, item.messageId, 0, 0, "", false, false).valueOrNull?.link
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * Save to Downloads (B4): a video being watched can be kept from the player, whether it is
     * streaming or already whole in the cache. The queue moves it into Downloads once the player
     * lets go of the file, which for the video on screen is when playback stops.
     */
    override fun download(): String {
        val runner = downloads ?: return L.downloadsUnavailable
        if (!_savable.value) return ContentProtection.NOT_SAVABLE
        if (downloadFile != null) return L.downloadsAlreadyIn
        val row = OfflineDownloads.active.value[playingId]
        if (row != null && row.busy) {
            return if (row.stage == OfflineDownloads.Stage.Moving) L.downloadsSavesWhenStopped else L.downloadsAlreadyDownloading
        }
        // A joined video keeps every piece; any other file under the id this session plays it as.
        // A Telegram copy playing (CP80) downloads the upload, which is what a download keeps.
        if (item.playingQuality != 0) {
            val upload = com.tmplayer.data.TelegramQualities.upload(item)
            OfflineDownloads.start(runner, upload, chatTitle)
            return L.downloadsDownloadingTitle(item.title)
        }
        OfflineDownloads.start(runner, joinedItem ?: item.copy(fileId = playingId), chatTitle)
        return if (_downloaded.value == 1f) L.downloadsSavingWhenStopped else L.downloadsDownloadingTitle(item.title)
    }

    override suspend fun localFile(): File? {
        // One piece's file is not the video: nothing to hand another app.
        if (joinedItem != null) return null
        downloadFile?.let { return it }
        indexed(item.chatId, item.messageId)?.let { return it }
        // A stored id can name another video by now, so before [open] the message has to say which.
        val id = if (opened) playingId else storedFile() ?: return null
        return runCatchingCancellable { Td.localFilePath(id) }.getOrNull()?.let(::File)
    }

    /** The stored row's file, asked of the message on the owner's own session ([Td.sessionFor], HX88). */
    private suspend fun storedFile(): Int? = runCatchingCancellable {
        val client = Td.sessionFor(owner, OWNER_WAIT_MS)?.client ?: return@runCatchingCancellable null
        val fresh = (ChatRepository(client).lookupMedia(item.chatId, item.messageId) as? MessageLookup.Found)?.item ?: return@runCatchingCancellable null
        TelegramQualities.storedFileOf(fresh, item.fileId, item.sizeBytes)
    }.getOrNull()

    /** A stream is hashed from TDLib's partial file once both ends are there, without moving it. */
    override suspend fun onlineHash(): String? = if (joinedItem != null) null else localFile()?.let { withContext(Dispatchers.IO) { com.tmplayer.online.MovieHash.of(it) } }
        ?: runCatchingCancellable {
            withTimeoutOrNull(3_000) {
                com.tmplayer.online.OnlineSubtitles.hashFromTdlib(Td.awaitConnectedSession().client, playingId, item.sizeBytes)
            }
        }.getOrNull()

    /**
     * Makes room on the cache's drive before a stream starts (B8): the least recently played
     * cached videos go if that is what it takes, and a video that cannot fit even then is refused
     * here, with a sentence, rather than by TDLib halfway through. When free space already fits
     * the video plus [CacheShelf.HEADROOM_BYTES], returns immediately with zero TDLib calls.
     */
    private suspend fun ensureRoom() {
        if (cache == null || item.chatId == 0L) return
        val settings = DesktopServices.settings
        val targetSize = (joinedItem ?: item).sizeBytes
        ensureRoomFor(
            sizeBytes = targetSize,
            readDisk = DesktopPaths::disk,
            resolveTargetFileId = { Td.currentFileId(item.chatId, item.messageId, item.fileId) },
            isComplete = { id -> Td.localFileAvailability(id) == LocalFileAvailability.Complete },
            targetDownloadedBytes = { id -> Td.localDownloadedBytes(id) },
            cachedRecords = { settings.cachedVideosNow() },
            resolveCachedFileId = { record ->
                Td.provenFileId(record.chatId, record.messageId, record.fileId, record.sizeBytes)
            },
            cachedDownloadedBytes = { id -> Td.localDownloadedBytes(id) },
            isKeptDownload = { settings.isKeptDownload(item.chatId, item.messageId) },
            isLowStorageMode = { settings.lowStorageModeNow() },
            enableLowStorageMode = { settings.setLowStorageMode(true) },
            askLowStorage = { LowStorageQuestion.ask(item) },
            sparedIds = { fileId -> ActiveStreams.openIds() + OfflineDownloads.active.value.keys + fileId },
            kept = { keptFiles(settings) { chat, message, file, size -> Td.provenFileId(chat, message, file, size) } },
            deleteFile = { id -> Td.deleteFile(id, "Low storage mode, playback ended") },
            forgetCached = { record -> settings.forgetCachedVideo(record.chatId, record.messageId) },
            filesDir = DesktopPaths.filesDir,
            fallbackFileId = item.fileId,
        )
    }

    override suspend fun tdlibVersion(): String? = runCatchingCancellable {
        (Td.awaitAuthorizedSession().client.getOption("version").valueOrNull as? OptionValueString)?.value
    }.getOrNull()

    override fun release() {
        watcher?.cancel()
        openedFromDisk?.let(ActiveStreams::closed)
        openedFromDisk = null
    }

    internal companion object {
        const val TAG = "TelegramPlayerMedia"

        /** How long an offline lookup of a stored row is waited for. */
        private const val OWNER_WAIT_MS = 3_000L

        /** Android's player asks for the whole film at the same priority. */
        const val WHOLE_FILE_PRIORITY = com.tmplayer.data.Priorities.PLAYBACK

        /** The next piece's fetch ahead of a seam: below the playing stream's 32. */
        const val SEAM_PRIORITY = com.tmplayer.data.Priorities.SEAM

        fun hasRoomWithoutEviction(freeBytes: Long, sizeBytes: Long): Boolean =
            sizeBytes > 0L && freeBytes >= CacheShelf.HEADROOM_BYTES && freeBytes - CacheShelf.HEADROOM_BYTES >= sizeBytes

        suspend fun ensureRoomFor(
            sizeBytes: Long,
            readDisk: () -> com.tmplayer.data.DiskInfo,
            resolveTargetFileId: suspend () -> Int,
            isComplete: suspend (Int) -> Boolean,
            targetDownloadedBytes: suspend (Int) -> Long,
            cachedRecords: suspend () -> List<ResumeRecord>,
            resolveCachedFileId: suspend (ResumeRecord) -> Int?,
            cachedDownloadedBytes: suspend (Int) -> Long,
            isKeptDownload: suspend () -> Boolean,
            isLowStorageMode: suspend () -> Boolean,
            enableLowStorageMode: suspend () -> Unit,
            askLowStorage: suspend () -> Boolean,
            sparedIds: (Int) -> Set<Int>,
            /** What is downloaded or queued, never room. Null (unreadable): nothing is given up. */
            kept: suspend () -> KeptFiles?,
            deleteFile: suspend (Int) -> Unit,
            forgetCached: suspend (ResumeRecord) -> Unit,
            filesDir: File,
            fallbackFileId: Int,
        ) {
            val disk = readDisk()
            if (hasRoomWithoutEviction(disk.freeBytes, sizeBytes)) return
            val decisionOutcome = coroutineScope {
                val targetDeferred = async {
                    val fileId = runCatching { resolveTargetFileId() }.getOrDefault(fallbackFileId)
                    val complete = runCatching { isComplete(fileId) }.getOrDefault(false)
                    val partial = if (complete) 0L else runCatching { targetDownloadedBytes(fileId) }.getOrDefault(0L)
                    Triple(fileId, complete, partial)
                }
                val recordsDeferred = async { runCatching { cachedRecords() }.getOrDefault(emptyList()) }
                val keptDeferred = async { runCatching { isKeptDownload() }.getOrDefault(false) }
                val keptFilesDeferred = async { runCatching { kept() }.getOrNull() }
                val lowStorageDeferred = async { runCatching { isLowStorageMode() }.getOrDefault(false) }

                val (fileId, complete, partialBytes) = targetDeferred.await()
                if (complete) return@coroutineScope null

                val records = recordsDeferred.await()
                val resolved = records.map { record ->
                    async {
                        // Unproven: its file is not known, so it is not offered for eviction.
                        val id = runCatching { resolveCachedFileId(record) }.getOrNull() ?: return@async null
                        val bytes = runCatching { cachedDownloadedBytes(id) }.getOrDefault(0L)
                        record to CacheShelf.Held(id, bytes, record.updatedAt)
                    }
                }.awaitAll().filterNotNull()
                val byId = HashMap<Int, ResumeRecord>(resolved.size)
                val held = ArrayList<CacheShelf.Held>(resolved.size)
                for ((record, h) in resolved) {
                    byId[h.fileId] = record
                    held += h
                }
                // By message too: a queued row restored after a restart holds its old file id.
                val keptNow = keptFilesDeferred.await()
                val notRoom = resolved.filter { (record, h) -> keptNow == null || keptNow.holds(record, h.fileId) }
                    .map { it.second.fileId }
                val kept = keptDeferred.await()
                val lowStorage = !kept && lowStorageDeferred.await()
                val decision = RoomOnDisk.decide(
                    sizeBytes = sizeBytes,
                    partialBytes = partialBytes,
                    cached = held,
                    spared = sparedIds(fileId) + notRoom,
                    freeBytes = disk.freeBytes,
                    totalBytes = disk.totalBytes,
                    lowStorage = lowStorage,
                    streaming = !kept,
                )
                decision to byId
            } ?: return

            val (decision, byId) = decisionOutcome
            when (decision) {
                RoomOnDisk.Decision.Proceed -> Unit
                is RoomOnDisk.Decision.Evict -> coroutineScope {
                    decision.fileIds.map { id ->
                        async {
                            val _ = runCatchingCancellable { deleteFile(id) }.logFailure("PlayerMedia", "deleteFile")
                            byId[id]?.let { val _ = runCatching { forgetCached(it) } }
                        }
                    }.awaitAll()
                }
                is RoomOnDisk.Decision.NotEnoughSpace -> {
                    // Asked every time the video would fit in Low storage mode; "Not now" is the refusal.
                    if (decision.fitsInLowStorage && askLowStorage()) {
                        val _ = runCatching { enableLowStorageMode() }
                        return ensureRoomFor(
                            sizeBytes = sizeBytes,
                            readDisk = readDisk,
                            resolveTargetFileId = resolveTargetFileId,
                            isComplete = isComplete,
                            targetDownloadedBytes = targetDownloadedBytes,
                            cachedRecords = cachedRecords,
                            resolveCachedFileId = resolveCachedFileId,
                            cachedDownloadedBytes = cachedDownloadedBytes,
                            isKeptDownload = isKeptDownload,
                            isLowStorageMode = isLowStorageMode,
                            enableLowStorageMode = enableLowStorageMode,
                            askLowStorage = askLowStorage,
                            sparedIds = sparedIds,
                            kept = kept,
                            deleteFile = deleteFile,
                            forgetCached = forgetCached,
                            filesDir = filesDir,
                            fallbackFileId = fallbackFileId,
                        )
                    }
                    throw com.tmplayer.desktop.NotEnoughRoom(RoomOnDisk.refusal(decision.shortBytes, filesDir))
                }
            }
        }
    }
}


/**
 * A file on disk, for the dev harness. With [growingBytesPerSecond] set it is streamed through the
 * same [TdMediaData] path as Telegram, off a copy that fills at that rate.
 */
class LocalPlayerMedia(
    private val file: File,
    private val growingBytesPerSecond: Long? = null,
    private val scratch: File = File(System.getProperty("java.io.tmpdir"), "tmplayer-dev"),
) : PlayerMedia {

    override val item: MediaItem = itemFor(file)
    override val chatTitle: String = file.parentFile?.name.orEmpty()
    override val downloaded: StateFlow<Float?> = MutableStateFlow(null)

    override suspend fun open(): MediaData {
        if (!file.isFile) throw java.io.IOException("No such file: $file")
        val rate = growingBytesPerSecond ?: return UriMediaData(file.absolutePath)
        val bytes = GrowingFileBytes(file, File(scratch, "growing-${file.name}.part"), rate)
        return TdMediaData(bytes, "growing/${file.name}")
    }

    override suspend fun episodes(): Episodes {
        val siblings = file.parentFile?.listFiles { f -> f.isFile && f.extension.lowercase() in VIDEO_EXTENSIONS }
            .orEmpty().map(::itemFor)
        return EpisodeNeighbours.around(item, siblings)
    }

    override fun episode(other: MediaItem): PlayerMedia =
        LocalPlayerMedia(File(file.parentFile, other.fileName), growingBytesPerSecond, scratch)

    override suspend fun tdlibVersion(): String? = null

    override suspend fun onlineHash(): String? = withContext(Dispatchers.IO) { com.tmplayer.online.MovieHash.of(file) }

    override fun release() = Unit

    companion object {
        private val VIDEO_EXTENSIONS = setOf("mkv", "mp4", "webm", "avi", "mov", "m4v", "ts")

        /** A local file as the item the screen expects; chat 0 and a path hash keep its resume point apart. */
        fun itemFor(file: File) = MediaItem(
            chatId = 0L,
            messageId = file.absolutePath.hashCode().toLong(),
            fileId = 0,
            title = file.name,
            sizeBytes = file.length(),
            durationSec = 0,
            mimeType = "",
            thumbnailFileId = 0,
            miniThumbnail = null,
            date = 0,
            fileName = file.name,
            onDevice = true,
        )
    }
}
