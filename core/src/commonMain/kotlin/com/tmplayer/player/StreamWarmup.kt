package com.tmplayer.player

import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.Archives
import com.tmplayer.data.HomeRow
import com.tmplayer.data.HomeThumbs
import com.tmplayer.data.MediaItem
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.OwnedSessions
import com.tmplayer.data.ShelfEntry
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.Td
import com.tmplayer.data.WatchPoint
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.platform.Background
import com.tmplayer.platform.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.RandomAccessFile

/**
 * Brings a video's right-sized first bytes ([HEAD_BYTES], 512 KiB) and container index
 * ([StreamIndex], 512 KiB to 1 MiB or exact EBML `Cues` length) onto the disk and into
 * [HotSliceCache] before the player asks, plus pre-handshakes unseen media datacenters
 * ([warmMediaDcs]) after Home settles so the first Play pays neither TCP/TLS/auth export nor an
 * end-of-file index round trip.
 *
 * Strictly scoped to the active account profile: every job takes [Accounts.stamp] at creation,
 * binds its TDLib session through [Td.sessionFor], checks [OwnedSessions.mayAct] before every
 * TDLib call, and cancels immediately on [Accounts.onSwitch].
 */
object StreamWarmup {

    /**
     * False with "Save mobile data" on a metered line, and false until the platform has read its
     * settings so nothing is warmed before [lowStorage] is known.
     */
    @Volatile
    var allowed: () -> Boolean = { false }

    /**
     * Whether [owner]'s download queue has been read, so a queued video is known as one. A platform
     * that restores a queue sets this; one with no queue has nothing to wait for.
     */
    @Volatile
    var queueRead: (owner: AccountStamp) -> Boolean = { true }

    /** Waits up to [QUEUE_WAIT_MS] for [queueRead]; false is a skip, nothing is asked for. */
    private suspend fun queueKnown(owner: AccountStamp): Boolean = withTimeoutOrNull(QUEUE_WAIT_MS) {
        while (!queueRead(owner)) delay(QUEUE_POLL_MS)
        true
    } == true

    /** Whether Low storage mode is on, which keeps a warm-up to the head and the index only. */
    @Volatile
    var lowStorage: () -> Boolean = { false }

    /** Whether the current network is unmetered and online, for [warmMediaDcs]. */
    @Volatile
    var unmetered: () -> Boolean = { true }

    /**
     * Platform hook invoked when a Detail page opens ([warmDetail]): resolves `copyToPlay(item)`
     * first, skips files already in the platform's Downloads folder, and warms from the copy's
     * resume position. When null (tests or standalone UI), [warmDetail] calls [warm] directly.
     */
    @Volatile
    var detailWarmer: (suspend (MediaItem, WatchPoint?) -> Unit)? = null

    /** Test seam overriding [Td.sessionFor]. */
    @Volatile
    internal var sessionProvider: (suspend (AccountStamp, Long) -> TdFileCalls?)? = null

    /** How long a Low storage warm-up's bytes wait for a player before they are deleted again. */
    private const val LOW_STORAGE_KEEP_MS = 5 * 60_000L

    /** Right-sized head fetch: 512 KiB covers EBML + SeekHead + Tracks + first Cluster or fast-start moov. */
    const val HEAD_BYTES = 512L * 1024

    /** Tail slice warmed for ZIP/RAR archives and split files (EOCD + central directory / trailing Cues). */
    const val ARCHIVE_TAIL_BYTES = 512L * 1024

    /** Settle delay after Home's live rows draw before pinging unseen media DCs. */
    const val DC_WARM_DELAY_MS = 1_500L

    /** Size of the single handshake ping per unseen media DC. */
    const val DC_PING_BYTES = 4L * 1024

    /** Delay before Detail-open warm-up fires on 1 GB low-end televisions. */
    const val DETAIL_LOW_END_TV_DELAY_MS = 350L

    /** 1..32; under playback's 32, over thumbnails. */
    private const val PRIORITY = com.tmplayer.data.Priorities.WARMUP
    private const val DC_PING_PRIORITY = 16

    private const val SESSION_WAIT_MS = 3_000L
    private const val STRETCH_TIMEOUT_MS = 8_000L
    private const val POLL_MS = 500L
    private const val CONTINUE_MS = 20_000L

    /** How much video is fetched ahead of the press: this many seconds at the file's average rate. */
    private const val AHEAD_SECONDS = 10
    private const val AHEAD_MIN_BYTES = 4L * 1024 * 1024
    private const val AHEAD_MAX_BYTES = 16L * 1024 * 1024
    private const val AHEAD_UNKNOWN_BYTES = 8L * 1024 * 1024

    /** How long after its page is left a warm-up stands: a press of Play claims it within this. */
    private const val LEAVE_GRACE_MS = 5_000L

    @Volatile
    internal var leaveGraceMs = LEAVE_GRACE_MS
    private const val START_LOOKUP_MS = 1_500L
    private const val FRESH_MS = 10 * 60_000L
    private const val AT_ONCE = 2
    private const val MAX_DC_SCAN_ITEMS = 40
    private const val MAX_TELEGRAM_DCS = 5

    private enum class Mode {
        Video,
        HeadOnly,
        TailOnly,
        ArchiveHeadAndTail,
    }

    private data class ScopedFile(val owner: AccountStamp, val fileId: Int)

    private val lock = Mutex()
    private val claimed = HashSet<Int>()
    private val warmedAt = LinkedHashMap<ScopedFile, Long>()
    private val jobs = LinkedHashMap<Int, Job>()
    private val leaving = HashMap<Int, Job>()
    private val ahead = HashSet<Int>()
    private val claimedAt = LinkedHashMap<ScopedFile, Long>()
    private val protectedFiles = LinkedHashSet<ScopedFile>()
    private val savableFiles = LinkedHashSet<ScopedFile>()
    private val warmedDcs = HashSet<Int>()
    private var warmedDcsOwner: AccountStamp = Accounts.stamp
    private var dcWarmJob: Job? = null

    init {
        Accounts.onSwitch { cancelAllForSwitch() }
        Accounts.onPurge { cancelAllForSwitch() }
    }

    private fun cancelAllForSwitch() {
        val toCancel = ArrayList<Job>()
        synchronized(this) {
            dcWarmJob?.let(toCancel::add)
            dcWarmJob = null
            toCancel.addAll(jobs.values)
            jobs.clear()
            toCancel.addAll(leaving.values)
            leaving.clear()
            ahead.clear()
            claimed.clear()
            warmedAt.clear()
            claimedAt.clear()
            protectedFiles.clear()
            savableFiles.clear()
            warmedDcs.clear()
            warmedDcsOwner = Accounts.stamp
        }
        for (job in toCancel) job.cancel()
    }

    /**
     * Records [item]'s `canBeSaved` flag (including any quality, split piece, or part file ids)
     * under the active profile regardless of whether network warm-up is currently allowed, so
     * [TdByteWindow] and bare-`fileId` warm-ups never persist `.idx` files for protected media.
     */
    fun noteItemProtection(item: MediaItem, parentCanBeSaved: Boolean = true) {
        val owner = Accounts.stamp
        if (!OwnedSessions.mayAct(owner)) return
        val savable = parentCanBeSaved && item.canBeSaved
        noteFileProtection(owner, item.fileId, savable)
        noteFileProtection(owner, item.uploadFileId, savable)
        for (q in item.qualities) noteFileProtection(owner, q.fileId, savable)
        for (piece in item.pieces) noteFileProtection(owner, piece.fileId, savable && piece.canBeSaved)
        for (part in item.parts) noteFileProtection(owner, part.fileId, savable && part.canBeSaved)
    }

    internal fun noteFileProtection(owner: AccountStamp, fileId: Int, canBeSaved: Boolean?) {
        if (fileId <= 0 || canBeSaved == null || !OwnedSessions.mayAct(owner)) return
        val scoped = ScopedFile(owner, fileId)
        synchronized(this) {
            if (!canBeSaved) {
                savableFiles.remove(scoped)
                protectedFiles.remove(scoped)
                protectedFiles.add(scoped)
                while (protectedFiles.size > 256) {
                    val eldest = protectedFiles.firstOrNull() ?: break
                    protectedFiles.remove(eldest)
                }
            } else if (scoped !in protectedFiles) {
                savableFiles.remove(scoped)
                savableFiles.add(scoped)
                while (savableFiles.size > 256) {
                    val eldest = savableFiles.firstOrNull() ?: break
                    savableFiles.remove(eldest)
                }
            }
        }
    }

    /**
     * Fail-closed check for whether a container index of [fileId] under [owner] may be persisted to
     * disk: false whenever marked `!canBeSaved` or when protection status is unknown (`null`).
     */
    internal fun mayPersistIndex(owner: AccountStamp, fileId: Int, explicitCanBeSaved: Boolean? = null): Boolean {
        if (fileId <= 0 || explicitCanBeSaved == false) return false
        val scoped = ScopedFile(owner, fileId)
        return synchronized(this) {
            if (scoped in protectedFiles) false else (explicitCanBeSaved == true || scoped in savableFiles)
        }
    }

    /**
     * Warms [item]'s stream: single videos, multi-part films (`CD1`), split byte pieces (piece 0
     * head + last piece tail), and ZIP/RAR containers (head + tail).
     */
    fun warm(item: MediaItem, startAt: (suspend () -> Long)? = null) {
        noteItemProtection(item)
        if (!isAllowed()) return
        if (item.pieces.isNotEmpty()) {
            val playable = SplitPieces.playablePieces(item.pieces)
            if (playable.isEmpty()) return
            val first = playable.first()
            val last = playable.last().takeIf { it.fileId != first.fileId }
            val archive = Archives.opensAsContainer(item.fileName) || Archives.opensAsContainer(first.fileName)
            warmPieces(first, last, archive = archive, canBeSaved = item.canBeSaved)
            return
        }
        if (item.parts.size > 1) {
            val first = item.parts.first()
            enqueue(
                fileId = first.fileId,
                sizeBytes = first.sizeBytes,
                durationMs = first.durationSec * 1000L,
                startAt = null,
                mode = Mode.Video,
                canBeSaved = item.canBeSaved && first.canBeSaved,
            )
            return
        }
        if (Archives.opensAsContainer(item.fileName)) {
            enqueue(
                fileId = item.fileId,
                sizeBytes = item.sizeBytes,
                durationMs = item.durationSec * 1000L,
                startAt = null,
                mode = Mode.ArchiveHeadAndTail,
                canBeSaved = item.canBeSaved,
            )
            return
        }
        enqueue(
            fileId = item.fileId,
            sizeBytes = item.sizeBytes,
            durationMs = item.durationSec * 1000L,
            startAt = startAt,
            mode = Mode.Video,
            canBeSaved = item.canBeSaved,
        )
    }

    /**
     * Warms piece 0 (head) and the final piece (tail: ZIP central directory, RAR volume end, or
     * trailing container Cues/moov) for split items and multi-part archives.
     */
    fun warmPieces(
        first: MediaItem?,
        last: MediaItem?,
        archive: Boolean,
        canBeSaved: Boolean = true,
    ) {
        if (first != null) noteItemProtection(first, parentCanBeSaved = canBeSaved)
        if (last != null) noteItemProtection(last, parentCanBeSaved = canBeSaved)
        if (!isAllowed()) return
        if (first != null && first.fileId > 0) {
            val mode = when {
                last != null -> Mode.HeadOnly
                archive || Archives.opensAsContainer(first.fileName) -> Mode.ArchiveHeadAndTail
                else -> Mode.Video
            }
            enqueue(
                fileId = first.fileId,
                sizeBytes = first.sizeBytes,
                durationMs = first.durationSec * 1000L,
                startAt = null,
                mode = mode,
                canBeSaved = canBeSaved && first.canBeSaved,
            )
        }
        if (last != null && last.fileId > 0) {
            enqueue(
                fileId = last.fileId,
                sizeBytes = last.sizeBytes,
                durationMs = 0L,
                startAt = null,
                mode = Mode.TailOnly,
                canBeSaved = canBeSaved && last.canBeSaved,
            )
        }
    }

    /**
     * Warms [item] when its Detail screen opens, delegating to [detailWarmer] so `copyToPlay` is
     * resolved before any bytes are fetched.
     */
    suspend fun warmDetail(item: MediaItem, watched: WatchPoint? = null) {
        noteItemProtection(item)
        if (!isAllowed()) return
        val hook = detailWarmer
        if (hook != null) {
            try {
                hook(item, watched)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
            return
        }
        val resumePos = watched?.positionMs?.takeIf { it > 0L }
        warm(item, resumePos?.let { pos -> { pos } })
    }

    /**
     * [item]'s Detail page was left: its warm-up stops in [leaveGraceMs], unless a player claims it
     * or it is asked for again first. A page left by pressing Play is left the same way.
     */
    fun leave(item: MediaItem) {
        val items = listOf(item) + item.versions
        val ids = items.flatMapTo(HashSet()) { one ->
            listOf(one.fileId, one.uploadFileId) + one.qualities.map { it.fileId } +
                one.pieces.map { it.fileId } + one.parts.map { it.fileId }
        }
        val owner = Accounts.stamp
        synchronized(this) {
            for (id in ids) {
                if (jobs[id]?.isActive != true || id in leaving) continue
                leaving[id] = Background.scope.launch {
                    delay(leaveGraceMs)
                    val self = currentCoroutineContext()[Job]
                    synchronized(this@StreamWarmup) {
                        if (leaving[id] === self) {
                            leaving.remove(id)
                            jobs.remove(id)?.cancel()
                            warmedAt.remove(ScopedFile(owner, id))
                        }
                    }
                }
            }
        }
    }

    /**
     * Whether TDLib was asked, or is about to be, for only a stretch of [fileId]: a stretch ahead,
     * or a warm-up still running. A player that finds its place covered by it still has to ask, or
     * the download ends where the stretch does.
     */
    internal fun aheadOnly(fileId: Int): Boolean =
        synchronized(this) { fileId in ahead || jobs[fileId]?.isActive == true }

    /**
     * Warms file [fileId] of [sizeBytes] bytes and [durationMs] long; see class KDoc.
     */
    fun warm(
        fileId: Int,
        sizeBytes: Long,
        durationMs: Long = 0L,
        startAt: (suspend () -> Long)? = null,
    ) {
        enqueue(fileId, sizeBytes, durationMs, startAt, Mode.Video, canBeSaved = null)
    }

    private fun enqueue(
        fileId: Int,
        sizeBytes: Long,
        durationMs: Long,
        startAt: (suspend () -> Long)?,
        mode: Mode,
        canBeSaved: Boolean?,
    ) {
        if (fileId <= 0) return
        val owner = Accounts.stamp
        if (!OwnedSessions.mayAct(owner)) return
        noteFileProtection(owner, fileId, canBeSaved)
        if (!isAllowed()) return
        val now = System.currentTimeMillis()
        val scoped = ScopedFile(owner, fileId)
        synchronized(this) {
            leaving.remove(fileId)?.cancel()
            if (fileId in claimed || jobs[fileId]?.isActive == true) return
            if ((warmedAt[scoped] ?: 0L) > now - FRESH_MS) return
            warmedAt[scoped] = now
            if (warmedAt.size > 64) warmedAt.keys.firstOrNull()?.let(warmedAt::remove)
            while (jobs.count { it.value.isActive } >= AT_ONCE) {
                val oldest = jobs.entries.first { it.value.isActive }
                oldest.value.cancel()
                jobs.remove(oldest.key)
            }
            jobs[fileId] = Background.scope.launch {
                run(owner, fileId, sizeBytes, durationMs, startAt, mode, canBeSaved)
            }
        }
    }

    /**
     * Pre-handshakes unseen media datacenters [delayMs] (1.5 s by default) after Home settles on
     * unmetered networks by issuing one [DC_PING_BYTES] (4 KiB) download per unseen media DC.
     * Skipped on metered networks, under Save mobile data, in Low storage mode, or while playing,
     * and cancelled immediately on profile switch.
     */
    fun warmMediaDcs(rows: List<HomeRow>, delayMs: Long = DC_WARM_DELAY_MS) {
        val candidates = collectHomeCandidates(rows)
        for (item in candidates) noteItemProtection(item)
        if (!mayWarmDcsNow() || candidates.isEmpty()) return
        warmMediaDcsForItems(candidates, delayMs)
    }

    /** Pre-handshakes unseen media datacenters for [items]; see [warmMediaDcs]. */
    fun warmMediaDcsForItems(items: Collection<MediaItem>, delayMs: Long = DC_WARM_DELAY_MS) {
        for (item in items) noteItemProtection(item)
        if (items.isEmpty() || !mayWarmDcsNow()) return
        val owner = Accounts.stamp
        if (!OwnedSessions.mayAct(owner)) return
        val snapshot = items.asSequence()
            .flatMap { item ->
                when {
                    item.pieces.isNotEmpty() -> item.pieces.asSequence()
                    item.parts.isNotEmpty() -> item.parts.asSequence()
                    else -> sequenceOf(item)
                }
            }
            .filter { it.fileId > 0 && !it.onDevice && it.locality == MediaItem.Locality.Remote }
            .distinctBy { it.fileId }
            .take(MAX_DC_SCAN_ITEMS)
            .toList()
        if (snapshot.isEmpty()) return
        val previous = synchronized(this) {
            if (warmedDcsOwner != owner) {
                warmedDcs.clear()
                warmedDcsOwner = owner
            }
            if (warmedDcs.size >= MAX_TELEGRAM_DCS) return
            val old = dcWarmJob
            dcWarmJob = Background.scope.launch {
                runDcWarmup(owner, snapshot, delayMs)
            }
            old
        }
        previous?.cancel()
    }

    private suspend fun runDcWarmup(owner: AccountStamp, candidates: List<MediaItem>, delayMs: Long) {
        if (delayMs > 0L) delay(delayMs)
        if (!queueKnown(owner)) return
        if (!OwnedSessions.mayAct(owner) || !mayWarmDcsNow() || playingAny()) return
        val calls = openCalls(owner) ?: return
        for (item in candidates) {
            if (!OwnedSessions.mayAct(owner) || !mayWarmDcsNow() || playingAny()) return
            val doneAll = synchronized(this) {
                warmedDcsOwner == owner && warmedDcs.size >= MAX_TELEGRAM_DCS
            }
            if (doneAll) return
            val fileId = item.fileId
            // By message as well: a restored row can hold the file id of an earlier run.
            if (isClaimed(fileId) || OfflineDownloads.isDownloading(fileId) ||
                OfflineDownloads.holdsMessage(item.chatId, item.messageId)
            ) {
                continue
            }
            val file = calls.getFile(fileId).valueOrNull ?: continue
            if (file.local.isDownloadingCompleted) continue
            val actualSize = if (file.size > 0) file.size else file.expectedSize
            if (item.sizeBytes > 0L && actualSize > 0L && actualSize != item.sizeBytes) continue
            val dc = FileDatacenter.of(file.remote.id) ?: continue
            val alreadySeen = synchronized(this) {
                if (warmedDcsOwner != owner) return
                dc in warmedDcs
            }
            if (alreadySeen) continue
            // A file that already has its first 4 KiB locally would be satisfied by TDLib from
            // disk without opening a connection to its media DC; move on to an uncached file.
            if (calls.getFileDownloadedPrefixSize(fileId, 0L) >= DC_PING_BYTES) continue
            val pingLen = if (actualSize > 0L) minOf(DC_PING_BYTES, actualSize) else DC_PING_BYTES
            if (pingLen <= 0L) continue
            var sent = false
            lock.withLock {
                val shouldPing = synchronized(this@StreamWarmup) {
                    OwnedSessions.mayAct(owner) &&
                        warmedDcsOwner == owner &&
                        !playingAny() &&
                        fileId !in claimed &&
                        !OfflineDownloads.isDownloading(fileId) &&
                        warmedDcs.add(dc)
                }
                if (shouldPing) {
                    try {
                        val result = runCatchingCancellable {
                            calls.downloadFile(fileId, DC_PING_PRIORITY, 0L, pingLen, false)
                        }.getOrNull()
                        sent = result != null && result.errorMessage == null
                    } finally {
                        // A ping that failed or was cancelled warmed nothing: the data center stays unseen.
                        if (!sent) {
                            synchronized(this@StreamWarmup) {
                                if (warmedDcsOwner == owner) warmedDcs.remove(dc)
                            }
                        }
                    }
                }
            }
            if (sent) {
                Logger.i(TAG, "Pre-warmed media DC $dc via file $fileId (${pingLen / 1024} KB)")
            }
        }
    }

    private fun collectHomeCandidates(rows: List<HomeRow>): List<MediaItem> {
        val out = ArrayList<MediaItem>(24)
        fun addEntry(entry: ShelfEntry) {
            when (entry) {
                is ShelfEntry.File -> out.add(entry.item)
                is ShelfEntry.Show -> entry.series.episodes.firstOrNull()?.item?.let(out::add)
            }
        }
        for (row in rows) {
            if (out.size >= MAX_DC_SCAN_ITEMS) break
            when (row) {
                is HomeRow.Releases -> row.entries.forEach(::addEntry)
                is HomeRow.Recent -> if (row.loaded) row.entries.forEach(::addEntry)
                is HomeRow.Chat -> if (row.loaded) row.entries.forEach(::addEntry)
                is HomeRow.FolderVideos -> if (row.loaded) row.entries.forEach(::addEntry)
                is HomeRow.Unwatched -> row.entries.forEach(::addEntry)
                is HomeRow.NewEpisodes -> row.episodes.forEach { out.add(it.item) }
                is HomeRow.Continue, is HomeRow.WatchLater, is HomeRow.Listed, is HomeRow.MyChannels, is HomeRow.Folders -> Unit
            }
        }
        return out
    }

    /** Whether a reader claimed [fileId], or a warm-up of it is running or has a stretch asked. */
    internal fun holds(fileId: Int): Boolean = isClaimed(fileId) || aheadOnly(fileId)

    /**
     * The player opens [fileId]: nothing more is asked of TDLib for it here.
     */
    suspend fun claim(fileId: Int) {
        lock.withLock {
            val toCancel = ArrayList<Job>()
            synchronized(this) {
                val starting = claimed.add(fileId)
                ahead.remove(fileId)
                leaving.remove(fileId)?.cancel()
                val scoped = ScopedFile(Accounts.stamp, fileId)
                claimedAt[scoped] = System.currentTimeMillis()
                if (claimedAt.size > 64) claimedAt.keys.firstOrNull()?.let(claimedAt::remove)
                jobs.remove(fileId)?.let(toCancel::add)
                if (starting) {
                    dcWarmJob?.let(toCancel::add)
                    dcWarmJob = null
                    toCancel.addAll(jobs.values)
                    jobs.clear()
                }
            }
            for (job in toCancel) job.cancel()
        }
    }

    /** The player let go of [fileId]. */
    fun release(fileId: Int) {
        synchronized(this) { claimed -= fileId }
    }

    internal fun isProtected(owner: AccountStamp, fileId: Int): Boolean =
        synchronized(this) { ScopedFile(owner, fileId) in protectedFiles }

    private fun isClaimed(fileId: Int) = synchronized(this) { fileId in claimed }

    private fun isAllowed(): Boolean = runCatching { allowed() }.getOrDefault(false)

    private fun isLowStorage(): Boolean = runCatching { lowStorage() }.getOrDefault(true)

    private fun isUnmetered(): Boolean = runCatching { unmetered() }.getOrDefault(false)

    private fun mayWarmDcsNow(): Boolean = isAllowed() && !isLowStorage() && isUnmetered()

    private suspend fun openCalls(owner: AccountStamp): TdFileCalls? {
        if (!OwnedSessions.mayAct(owner)) return null
        val override = sessionProvider
        if (override != null) return override(owner, SESSION_WAIT_MS)
        val session = Td.sessionFor(owner, SESSION_WAIT_MS) ?: return null
        return RealTdFileCalls(session.client)
    }

    private suspend fun run(
        owner: AccountStamp,
        fileId: Int,
        sizeHint: Long,
        durationMs: Long,
        startAt: (suspend () -> Long)?,
        mode: Mode,
        canBeSaved: Boolean?,
    ) {
        if (!queueKnown(owner)) return
        val started = System.currentTimeMillis()
        val calls = openCalls(owner) ?: return
        if (!OwnedSessions.mayAct(owner)) return
        val file = calls.getFile(fileId).valueOrNull ?: return
        if (file.local.isDownloadingCompleted || OfflineDownloads.isDownloading(fileId)) return
        val size = if (file.size > 0) file.size else file.expectedSize.takeIf { it > 0 } ?: sizeHint
        if (size <= 0) return
        val light = isLowStorage()
        if (light && file.local.downloadedSize <= 0L) cleanUpLater(calls, owner, fileId, started)
        val heard = Channel<Unit>(Channel.CONFLATED)
        val listener = Background.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            calls.fileUpdates.filter { it.file.id == fileId }.collect { heard.trySend(Unit) }
        }
        try {
            when (mode) {
                Mode.TailOnly -> warmTail(calls, owner, fileId, size, started, heard)
                Mode.HeadOnly -> warmPieceHead(calls, owner, fileId, size, durationMs, light, started, heard)
                Mode.ArchiveHeadAndTail -> warmArchive(calls, owner, fileId, size, durationMs, light, started, heard)
                Mode.Video -> warmVideo(calls, owner, fileId, file.remote.uniqueId, size, durationMs, startAt, canBeSaved, light, started, heard)
            }
        } finally {
            listener.cancel()
            letGo(calls, owner, fileId)
        }
    }

    /** [Mode.TailOnly]: the last [ARCHIVE_TAIL_BYTES]. */
    private suspend fun warmTail(
        calls: TdFileCalls,
        owner: AccountStamp,
        fileId: Int,
        size: Long,
        started: Long,
        heard: Channel<Unit>,
    ) {
        val tailLen = minOf(ARCHIVE_TAIL_BYTES, size)
        val tailStart = size - tailLen
        if (!fetch(calls, owner, fileId, tailStart, tailLen, heard)) return
        readAt(calls, fileId, tailStart, tailLen)?.let { HotSliceCache.put(owner, fileId, tailStart, it) }
        Logger.i(TAG, "Warmed archive tail of file $fileId: ${tailLen / 1024} KB at $tailStart in ${System.currentTimeMillis() - started} ms")
    }

    /** [Mode.HeadOnly]: the head of piece 0, then a stretch ahead. */
    private suspend fun warmPieceHead(
        calls: TdFileCalls,
        owner: AccountStamp,
        fileId: Int,
        size: Long,
        durationMs: Long,
        light: Boolean,
        started: Long,
        heard: Channel<Unit>,
    ) {
        val head = minOf(HEAD_BYTES, size)
        if (!fetch(calls, owner, fileId, 0, head, heard)) return
        val headBytes = readAt(calls, fileId, 0, head) ?: return
        HotSliceCache.put(owner, fileId, 0, headBytes)
        Logger.i(TAG, "Warmed piece 0 head of file $fileId: ${head / 1024} KB in ${System.currentTimeMillis() - started} ms")
        if (light) return
        keepGoing(calls, owner, fileId, head, size, durationMs)
    }

    /** [Mode.ArchiveHeadAndTail]: head and tail of a container, then a stretch ahead. */
    private suspend fun warmArchive(
        calls: TdFileCalls,
        owner: AccountStamp,
        fileId: Int,
        size: Long,
        durationMs: Long,
        light: Boolean,
        started: Long,
        heard: Channel<Unit>,
    ) {
        val head = minOf(HEAD_BYTES, size)
        if (!fetch(calls, owner, fileId, 0, head, heard)) return
        val headBytes = readAt(calls, fileId, 0, head) ?: return
        HotSliceCache.put(owner, fileId, 0, headBytes)
        val tailStart = maxOf(head, size - ARCHIVE_TAIL_BYTES)
        if (tailStart < size) {
            val tailLen = size - tailStart
            if (fetch(calls, owner, fileId, tailStart, tailLen, heard)) {
                readAt(calls, fileId, tailStart, tailLen)?.let {
                    HotSliceCache.put(owner, fileId, tailStart, it)
                }
            }
        }
        Logger.i(TAG, "Warmed archive file $fileId: head ${head / 1024} KB + tail in ${System.currentTimeMillis() - started} ms")
        if (light) return
        keepGoing(calls, owner, fileId, head, size, durationMs)
    }

    /** [Mode.Video]: the head, the container index, then a stretch ahead or at the resume place. */
    private suspend fun warmVideo(
        calls: TdFileCalls,
        owner: AccountStamp,
        fileId: Int,
        remoteUniqueId: String,
        size: Long,
        durationMs: Long,
        startAt: (suspend () -> Long)?,
        canBeSaved: Boolean?,
        light: Boolean,
        started: Long,
        heard: Channel<Unit>,
    ) {
        val rawUniqueId = remoteUniqueId.takeIf(HomeThumbs::validKey)
        val allowPersist = mayPersistIndex(owner, fileId, canBeSaved)
        if (!allowPersist && isProtected(owner, fileId) && rawUniqueId != null) {
            StreamIndex.forgetCached(rawUniqueId, owner)
        }
        val uniqueId = rawUniqueId.takeIf { allowPersist }
        var persisted = StreamIndex.loadCached(uniqueId, size, owner)
        persisted?.indexRange?.let { LowStorageStreams.knowIndex(fileId, it.start, size) }

        val head = minOf(HEAD_BYTES, size)
        if (!fetch(calls, owner, fileId, 0, head, heard)) return
        val headBytes = readAt(calls, fileId, 0, head) ?: return
        HotSliceCache.put(owner, fileId, 0, headBytes)

        val located = persisted?.indexRange ?: StreamIndex.locate(headBytes, size)
        located?.let { LowStorageStreams.knowIndex(fileId, it.start, size) }
        val index = warmIndex(calls, owner, fileId, size, located, heard)
        val indexBytes = index.bytes
        val finalIndex = index.range

        if (persisted == null && uniqueId != null) {
            StreamIndex.extractEntry(headBytes, indexBytes, finalIndex, size)?.let { built ->
                persisted = built
                StreamIndex.saveCached(uniqueId, built, owner)
            }
        }

        Logger.i(
            TAG,
            "Warmed file $fileId: head ${head / 1024} KB" +
                (finalIndex?.let { ", index ${it.length / 1024} KB at ${it.start}" } ?: "") +
                " in ${System.currentTimeMillis() - started} ms",
        )
        if (light) return
        val resume = startAt?.let {
            resumeFrom(
                calls = calls,
                owner = owner,
                fileId = fileId,
                head = headBytes,
                index = finalIndex?.takeIf { indexBytes != null },
                indexBytes = indexBytes,
                persisted = persisted,
                uniqueId = uniqueId,
                size = size,
                durationMs = durationMs,
                startAt = it,
                heard = heard,
            )
        }
        keepGoing(calls, owner, fileId, resume ?: head, size, durationMs)
    }

    private class WarmedIndex(val bytes: ByteArray?, val range: StreamIndex.Range?)

    /** Fetches the index at [located], to the length it states for itself, into [HotSliceCache]. */
    private suspend fun warmIndex(
        calls: TdFileCalls,
        owner: AccountStamp,
        fileId: Int,
        size: Long,
        located: StreamIndex.Range?,
        heard: Channel<Unit>,
    ): WarmedIndex {
        var indexBytes: ByteArray? = null
        var finalIndex: StreamIndex.Range? = located
        if (located != null && fetch(calls, owner, fileId, located.start, located.length, heard)) {
            val initialIndex = readAt(calls, fileId, located.start, located.length)
            indexBytes = initialIndex
            val exactLen = initialIndex?.let(StreamIndex::exactIndexLength)
            if (initialIndex != null && exactLen != null && exactLen > initialIndex.size && exactLen <= StreamIndex.MAX_CUES_BYTES) {
                val fullEnd = minOf(size, located.start + exactLen)
                val extraStart = located.start + initialIndex.size
                val extraLen = fullEnd - extraStart
                if (extraLen > 0 && fetch(calls, owner, fileId, extraStart, extraLen, heard)) {
                    indexBytes = readAt(calls, fileId, located.start, fullEnd - located.start) ?: initialIndex
                    finalIndex = StreamIndex.Range(located.start, fullEnd)
                }
            } else if (initialIndex != null && exactLen != null && exactLen > 0) {
                val exactEnd = minOf(size, located.start + exactLen)
                if (exactEnd < located.end) {
                    finalIndex = StreamIndex.Range(located.start, exactEnd)
                    if (initialIndex.size > (exactEnd - located.start)) {
                        indexBytes = initialIndex.copyOf((exactEnd - located.start).toInt())
                    }
                }
            }
            indexBytes?.let { HotSliceCache.put(owner, fileId, located.start, it) }
        }
        return WarmedIndex(indexBytes, finalIndex)
    }

    /** Ends what a warm-up asked for, even a cancelled one, unless a player or a download has the file. */
    private suspend fun letGo(
        calls: TdFileCalls,
        owner: AccountStamp,
        fileId: Int,
    ) {
        withContext(NonCancellable) {
            lock.withLock {
                synchronized(this@StreamWarmup) { ahead.remove(fileId) }
                if (OwnedSessions.mayAct(owner) && !isClaimed(fileId) && !OfflineDownloads.isDownloading(fileId)) {
                    val _ = runCatching { calls.cancelDownloadFile(fileId, onlyIfPending = false) }.logFailure("StreamWarmup", "cancelDownloadFile")
                }
            }
        }
    }

    private suspend fun resumeFrom(
        calls: TdFileCalls,
        owner: AccountStamp,
        fileId: Int,
        head: ByteArray,
        index: StreamIndex.Range?,
        indexBytes: ByteArray?,
        persisted: StreamIndex.Entry?,
        uniqueId: String?,
        size: Long,
        durationMs: Long,
        startAt: suspend () -> Long,
        heard: Channel<Unit>,
    ): Long? {
        if (playingAny() || isClaimed(fileId) || !OwnedSessions.mayAct(owner)) return null
        val startMs = withTimeoutOrNull(START_LOOKUP_MS) { runCatching { startAt() }.getOrDefault(0L) } ?: 0L
        if (startMs <= 0) return null

        // 0-RTT fast-path when the container's cue table is already persisted under remoteUniqueId.
        val cachedMapped = persisted?.offsetAt(startMs)
        if (cachedMapped != null) {
            val from = ResumeWindow.indexed(cachedMapped, size)
            Logger.i(TAG, "Resume of file $fileId at $startMs ms: from byte ${from ?: "-"} (persisted index)")
            return from?.takeIf { it > head.size }
        }

        var found = index
        var resolvedBytes = indexBytes
        if (found == null) {
            val moov = StreamIndex.mp4Moov(head)
            if (moov != null && moov.length <= StreamIndex.MAX_FASTSTART_MOOV_BYTES && moov.end <= size &&
                fetch(calls, owner, fileId, head.size.toLong(), moov.end - head.size, heard)
            ) {
                found = moov
                resolvedBytes = readAt(calls, fileId, moov.start, moov.length)
                resolvedBytes?.let { bytes ->
                    HotSliceCache.put(owner, fileId, moov.start, bytes)
                    if (uniqueId != null && persisted == null) {
                        StreamIndex.extractEntry(head, bytes, null, size)?.let { built ->
                            StreamIndex.saveCached(uniqueId, built, owner)
                        }
                    }
                }
            }
        } else if (resolvedBytes == null) {
            resolvedBytes = readAt(calls, fileId, found.start, found.length)
        }
        val mapped = StreamIndex.offsetAt(head, resolvedBytes, found?.start ?: -1L, startMs)
        val from = mapped?.let { ResumeWindow.indexed(it, size) } ?: ResumeWindow.estimate(startMs, durationMs, size)
        Logger.i(TAG, "Resume of file $fileId at $startMs ms: from byte ${from ?: "-"} (${if (mapped != null) "index" else "running time"})")
        return from?.takeIf { it > head.size }
    }

    private fun playingAny() = synchronized(this) { claimed.isNotEmpty() }

    private fun cleanUpLater(calls: TdFileCalls, owner: AccountStamp, fileId: Int, warmedFrom: Long) {
        Background.scope.launch {
            delay(LOW_STORAGE_KEEP_MS)
            if (!isLowStorage() || !OwnedSessions.mayAct(owner)) return@launch
            lock.withLock {
                if (!OwnedSessions.mayAct(owner)) return@withLock
                val scoped = ScopedFile(owner, fileId)
                val played = synchronized(this@StreamWarmup) {
                    fileId in claimed || (claimedAt[scoped] ?: 0L) >= warmedFrom || jobs[fileId]?.isActive == true
                }
                if (played || OfflineDownloads.isDownloading(fileId)) return@withLock
                val file = calls.getFile(fileId).valueOrNull ?: return@withLock
                if (file.local.isDownloadingCompleted || file.local.downloadedSize <= 0L) return@withLock
                Logger.i(TAG, "Low storage: file $fileId was warmed and not played, deleting it again")
                HotSliceCache.invalidate(owner, fileId)
                FreshDelete.run(
                    cancel = { calls.cancelDownloadFile(fileId, onlyIfPending = false) },
                    delete = { val _ = runCatchingCancellable { calls.deleteFile(fileId) }.logFailure("StreamWarmup", "deleteFile") },
                )
            }
        }
    }

    /**
     * The stretch after the head, or at the resume place: bounded, since it counts towards
     * Telegram's speed limit whether or not Play is pressed, and none while that limit is on.
     */
    private suspend fun keepGoing(
        calls: TdFileCalls,
        owner: AccountStamp,
        fileId: Int,
        from: Long,
        size: Long,
        durationMs: Long,
    ) {
        if (from >= size || calls.speedLimited || !OwnedSessions.mayAct(owner)) return
        val length = minOf(aheadBytes(size, durationMs), size - from)
        lock.withLock {
            val playing = synchronized(this) { claimed.isNotEmpty() }
            if (!OwnedSessions.mayAct(owner) || playing || isClaimed(fileId) || OfflineDownloads.isDownloading(fileId)) return
            synchronized(this) { ahead.add(fileId) }
            val _ = calls.downloadFile(fileId, PRIORITY, from, length, false)
        }
        delay(CONTINUE_MS)
    }

    private fun aheadBytes(size: Long, durationMs: Long): Long {
        if (!isUnmetered()) return AHEAD_MIN_BYTES
        if (durationMs <= 0) return AHEAD_UNKNOWN_BYTES
        return (size / durationMs * 1_000 * AHEAD_SECONDS).coerceIn(AHEAD_MIN_BYTES, AHEAD_MAX_BYTES)
    }

    private suspend fun fetch(
        calls: TdFileCalls,
        owner: AccountStamp,
        fileId: Int,
        offset: Long,
        length: Long,
        heard: Channel<Unit>,
    ): Boolean {
        if (!OwnedSessions.mayAct(owner)) return false
        if (calls.getFileDownloadedPrefixSize(fileId, offset) >= length) return true
        lock.withLock {
            if (!OwnedSessions.mayAct(owner) || isClaimed(fileId) || OfflineDownloads.isDownloading(fileId)) return false
            val _ = calls.downloadFile(fileId, PRIORITY, offset, length, false)
        }
        val done = withTimeoutOrNull(STRETCH_TIMEOUT_MS) {
            while (calls.getFileDownloadedPrefixSize(fileId, offset) < length) {
                if (!OwnedSessions.mayAct(owner) || isClaimed(fileId)) return@withTimeoutOrNull false
                withTimeoutOrNull(POLL_MS) { heard.receive() }
            }
            true
        }
        return done == true
    }

    private suspend fun readAt(calls: TdFileCalls, fileId: Int, offset: Long, length: Long): ByteArray? {
        val path = calls.getFile(fileId).valueOrNull?.local?.path?.takeIf { it.isNotBlank() } ?: return null
        return runCatching {
            RandomAccessFile(path, "r").use { f ->
                val n = minOf(length, f.length() - offset).toInt()
                if (n <= 0) return@use null
                f.seek(offset)
                ByteArray(n).also { f.readFully(it) }
            }
        }.getOrNull()
    }

    internal suspend fun awaitIdleForTest() {
        while (true) {
            val active = synchronized(this) {
                buildList {
                    dcWarmJob?.takeIf { it.isActive }?.let(::add)
                    jobs.values.filterTo(this) { it.isActive }
                }
            }
            if (active.isEmpty()) return
            for (job in active) job.join()
        }
    }

    internal fun resetForTest() {
        cancelAllForSwitch()
        allowed = { false }
        lowStorage = { false }
        unmetered = { true }
        queueRead = { true }
        detailWarmer = null
        sessionProvider = null
        leaveGraceMs = LEAVE_GRACE_MS
    }

    private const val TAG = "StreamWarmup"
    private const val QUEUE_WAIT_MS = 3_000L
    private const val QUEUE_POLL_MS = 100L
}
