package com.tmplayer.player

import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.Failures
import com.tmplayer.data.HomeThumbs
import com.tmplayer.data.LocalFileAvailability
import com.tmplayer.data.LocalFilePolicy
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.OwnedSessions
import com.tmplayer.data.Priorities
import com.tmplayer.data.StreamPulse
import com.tmplayer.data.Td
import com.tmplayer.data.errorMessage
import com.tmplayer.data.isCurrent
import com.tmplayer.data.valueOrNull
import com.tmplayer.platform.JobFailures
import com.tmplayer.platform.Logger
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.File as TdFile
import dev.g000sha256.tdl.dto.UpdateFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Paths
import java.nio.file.StandardOpenOption

internal sealed interface TdCallResult<out T> {
    val valueOrNull: T? get() = (this as? Ok<T>)?.value
    val errorMessage: String? get() = (this as? Failure)?.message

    data class Ok<T>(val value: T) : TdCallResult<T>
    data class Failure(val code: Int, val message: String) : TdCallResult<Nothing>
}

/**
 * Thin seam over the TDLib file methods [TdByteWindow] and [StreamWarmup] call, because
 * [TdlClient] is a final/abstract class rather than an interface.
 */
internal interface TdFileCalls {
    val fileUpdates: Flow<UpdateFile>
    suspend fun getFile(fileId: Int): TdCallResult<TdFile>
    suspend fun getFileDownloadedPrefixSize(fileId: Int, offset: Long): Long
    suspend fun downloadFile(fileId: Int, priority: Int, offset: Long, limit: Long, synchronous: Boolean): TdCallResult<TdFile>
    suspend fun cancelDownloadFile(fileId: Int, onlyIfPending: Boolean)
    suspend fun deleteFile(fileId: Int)

    /** Drops and reopens Telegram's connections for a missing part ([Td.reopenForMissingPart]). True when it did. */
    suspend fun reopenLine(): Boolean = false

    /** Counts each time the line to Telegram came back or was forced to reconnect. */
    val linkUps: StateFlow<Long> get() = LineWatch.ups

    /** Whether Telegram's link reads up right now. */
    val lineUp: Boolean get() = LineWatch.up

    /** Whether Telegram is capping this account's download speed now ([Td.speedLimitedNow]). */
    val speedLimited: Boolean get() = Td.speedLimitedNow()
}

/**
 * What the byte window needs to know about the line to Telegram. `Td` feeds it: [lineBack] on each
 * transition to up and on each forced `setNetworkType`, [set] on every link change.
 */
object LineWatch {
    private val _ups = MutableStateFlow(0L)
    val ups: StateFlow<Long> = _ups

    @Volatile
    var up: Boolean = true
        private set

    fun set(isUp: Boolean) {
        up = isUp
    }

    fun lineBack() {
        _ups.update { it + 1 }
    }
}

/** A read gave up while the line to Telegram was down: the viewer is told so, not given a decoder error. */
class LineDownException : IOException(Failures.OFFLINE)

internal class RealTdFileCalls(val td: TdlClient) : TdFileCalls {
    override val fileUpdates: Flow<UpdateFile> get() = td.fileUpdates

    override suspend fun getFile(fileId: Int): TdCallResult<TdFile> = wrap(td.getFile(fileId))

    override suspend fun getFileDownloadedPrefixSize(fileId: Int, offset: Long): Long =
        td.getFileDownloadedPrefixSize(fileId, offset).valueOrNull?.size ?: 0L

    override suspend fun downloadFile(
        fileId: Int,
        priority: Int,
        offset: Long,
        limit: Long,
        synchronous: Boolean,
    ): TdCallResult<TdFile> = wrap(td.downloadFile(fileId, priority, offset, limit, synchronous))

    override suspend fun cancelDownloadFile(fileId: Int, onlyIfPending: Boolean) {
        val _ = td.cancelDownloadFile(fileId, onlyIfPending)
    }

    override suspend fun deleteFile(fileId: Int) {
        val _ = td.deleteFile(fileId)
    }

    override suspend fun reopenLine(): Boolean = Td.reopenForMissingPart()

    private fun <T> wrap(res: TdlResult<T>): TdCallResult<T> = when (res) {
        is TdlResult.Success -> TdCallResult.Ok(res.result)
        is TdlResult.Failure -> TdCallResult.Failure(res.code, res.message)
    }
}

/**
 * The part of streaming a Telegram file that does not depend on the player reading it.
 *
 * TDLib is asked to fill the file starting at whatever byte the player wants; reads then come off
 * [HotSliceCache] (0 ms in memory when warmed) or the partial file on disk as soon as the bytes
 * land. Seeking works because the player re-opens at a new offset and this simply points TDLib at
 * that offset instead: no full download, no waiting for the end of a 12 GB remux to watch minute 90.
 *
 * During `prepare()`, Media3 closes and reopens its `DataSource` two to four times on the same
 * file (head, then Cues/moov, then Cluster 0). [FileSession] keeps the `FileChannel` and the single
 * `updateFile` subscription warm across same-`([Accounts.stamp], fileId)` hops for
 * [WARM_CLOSE_GRACE_MS], purging immediately on profile switch or when a different file opens.
 */
class TdByteWindow internal constructor(
    private val calls: TdFileCalls,
    private val clientIdentity: Any,
    private val freeBytes: (String) -> Long = { File(it).usableSpace },
) {
    constructor(td: TdlClient) : this(RealTdFileCalls(td), td)

    var fileId = -1
        private set

    /** The file's full size, as of the last [lookUp]. */
    val size: Long
        get() = session?.size ?: lastKnownSize

    @Volatile
    private var lastKnownSize = 0L

    /** Whether the whole file is on disk, as of the last update seen. */
    val completed: Boolean
        get() = session?.completed == true

    @Volatile
    private var owner: AccountStamp = Accounts.stamp

    @Volatile
    private var session: FileSession? = null

    @Volatile
    private var reclaimedWarmSession = false

    /**
     * Where the viewer's stream of this file is, shared with every other window open at it: see
     * [Playhead]. Taken at [watch], let go at [close].
     */
    @Volatile
    private var playhead: Playhead? = null

    /**
     * Whether this file streams in Low storage mode, as [LowStorageStreams] said at [watch]. Only
     * a shortcut for the fast path; every decision asks [LowStorageStreams] again.
     */
    @Volatile
    private var lowStorage = false

    /**
     * Whether this file streams with "Save mobile data", as [SaveDataStreams] said at [watch].
     * Only a shortcut for the fast path, like [lowStorage]; every decision asks again.
     */
    @Volatile
    private var saveData = false

    /**
     * Up from [close] until the next [watch]: a read still waiting on another thread when the
     * player let go gives up instead of asking TDLib again.
     */
    @Volatile
    private var shut = false

    /** One roll at a time, however many readers find it due together. */
    private val rollLock = Mutex()

    /** Whether [learnIndex] already looked at this stream's head. */
    @Volatile
    private var indexLooked = false

    /** Bytes `[start, end)` of the file, as TDLib last reported them. */
    private data class Window(val start: Long, val end: Long) {
        val isEmpty: Boolean get() = end <= start

        companion object {
            val EMPTY = Window(0, 0)
        }
    }

    /**
     * Holds the `updateFile` collector, the open read-only [FileChannel], and the confirmed byte
     * windows for one `(owner, clientIdentity, fileId)` tuple so consecutive close/reopen hops
     * during demuxer setup pay no teardown, `getFile` round trip, or channel reopen.
     */
    private class FileSession(
        val owner: AccountStamp,
        val clientIdentity: Any,
        val calls: TdFileCalls,
        val fileId: Int,
    ) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + JobFailures.handler("TdByteWindow"))
        val revision = MutableStateFlow(0L)

        @Volatile
        var size = 0L

        @Volatile
        var uniqueId: String? = null

        @Volatile
        var window = Window.EMPTY

        @Volatile
        var side = Window.EMPTY

        /** Main stream prefix confirmed on disk before a tail probe moved TDLib's cursor away. */
        @Volatile
        var keptMain = Window.EMPTY

        @Volatile
        var completed = false

        @Volatile
        var downloading = false

        @Volatile
        var downloadedTotal = 0L
        private var lastPrefix = 0L

        /** Where TDLib was last asked to download from, or -1 before this session asked. */
        @Volatile
        var askedAt = -1L

        /** [clockNs] of the last ask or the last byte, whichever is later. */
        @Volatile
        var quietSinceNs = clockNs()

        @Volatile
        var deleting = false

        var handle: FileChannel? = null

        @kotlin.concurrent.Volatile
        var localPath: String? = null

        @kotlin.concurrent.Volatile
        var explicitCanBeSaved: Boolean? = null

        var expiryJob: Job? = null

        val updates: Job = scope.launch {
            calls.fileUpdates.filter { it.file.id == fileId }.collect { update ->
                absorb(update.file)
                revision.value += 1
            }
        }

        fun absorb(file: TdFile) {
            if (deleting) return
            val uid = file.remote.uniqueId.takeIf(HomeThumbs::validKey)
            if (uid != null) uniqueId = uid
            val knownSize = if (file.size > 0) file.size else file.expectedSize
            if (knownSize > 0 && size <= 0L) size = knownSize
            val path = file.local.path
            val diskFile = path.takeIf { it.isNotBlank() }?.let(::File)
            val usablePath = path.takeIf { diskFile?.isFile == true }
            val availability = LocalFilePolicy.evaluate(
                downloadCompleted = file.local.isDownloadingCompleted,
                pathPresent = diskFile != null,
                regularFile = diskFile?.isFile == true,
                length = diskFile?.length() ?: 0,
                size = file.size,
                expectedSize = file.expectedSize,
            )
            downloading = file.local.isDownloadingActive
            val grew = file.local.downloadedSize > downloadedTotal || file.local.downloadedPrefixSize > lastPrefix
            lastPrefix = file.local.downloadedPrefixSize
            if (grew) {
                StreamPulse.notePlayed(System.currentTimeMillis(), owner)
                quietSinceNs = clockNs()
            }
            downloadedTotal = file.local.downloadedSize
            synchronized(this) {
                if (usablePath != localPath) {
                    val _ = runCatching { handle?.close() }
                    handle = null
                    localPath = usablePath
                    side = Window.EMPTY
                    keptMain = Window.EMPTY
                }
                if (availability == LocalFileAvailability.Complete && size > 0L) {
                    completed = true
                    window = Window(0, size)
                } else {
                    completed = false
                    val prev = window
                    val start = file.local.downloadOffset
                    val next = Window(start, start + file.local.downloadedPrefixSize)
                    if (!prev.isEmpty && !LowStorageStreams.isRolling(fileId) &&
                        (next.isEmpty || next.start > prev.end || next.end < prev.start)
                    ) {
                        if (prev.end - prev.start >= keptMain.end - keptMain.start) keptMain = prev
                    }
                    window = next
                }
            }
        }

        fun openHandle(): FileChannel = handle ?: run {
            val path = localPath ?: throw IOException("No local file for $fileId yet")
            FileChannel.open(Paths.get(path), StandardOpenOption.READ).also { handle = it }
        }

        fun closeHandle() = synchronized(this) {
            val _ = runCatching { handle?.close() }
            handle = null
            localPath = null
        }

        val isChannelOpen: Boolean
            get() = synchronized(this) { handle?.isOpen() == true }

        val isUpdatesActive: Boolean
            get() = updates.isActive

        fun destroy() {
            val onDisk = completed
            expiryJob?.cancel()
            expiryJob = null
            scope.cancel()
            closeHandle()
            window = Window.EMPTY
            side = Window.EMPTY
            keptMain = Window.EMPTY
            completed = false
            if (fileId > 0) StreamWarmup.release(fileId)
            giveBackPriority()
            if (!onDisk) letGoOfDownload()
        }

        /**
         * The last reader gone, TDLib is told to stop: a probe or a put back after the close may
         * have asked for the whole file again, which then took the line from everything else.
         */
        private fun letGoOfDownload() {
            fun wanted() = isFetching(fileId) || OfflineDownloads.hasPlayer(fileId) || StreamWarmup.holds(fileId)
            if (fileId <= 0 || wanted() || !OwnedSessions.mayAct(owner)) return
            val _ = priorityScope.launch {
                if (!wanted() && OwnedSessions.mayAct(owner)) calls.cancelDownloadFile(fileId, onlyIfPending = false)
            }
        }

        /**
         * A file watched while it downloads keeps the player's priority in TDLib: the download's
         * own ask stands where the player asked the same range. Once no player has the file, it is
         * asked again as the download asks it.
         */
        private fun giveBackPriority() {
            if (!isFetching(fileId) || isStreaming(fileId) || !OwnedSessions.mayAct(owner)) return
            val _ = priorityScope.launch {
                if (!isFetching(fileId) || OfflineDownloads.hasPlayer(fileId)) return@launch
                val result = calls.downloadFile(fileId, Priorities.DOWNLOAD, 0, 0, false)
                result.errorMessage?.let { Logger.i(TAG, "File $fileId: the download's priority was not put back: $it") }
            }
        }
    }

    /**
     * The one download of a file that only a real seek moves: the stream playback reads from.
     */
    private class Playhead {
        /** Where the stream last read, or -1 before its first read. */
        @Volatile
        var mainAt = -1L

        /** The stretch a probe reads, which reads inside it leave [mainAt] alone for. */
        @Volatile
        var probe = Window.EMPTY

        /** Exact end offset of a probed container index (`Cues` or `moov`), or -1 when unknown. */
        @Volatile
        var probeIndexEnd = -1L

        /** True while TDLib's cursor was moved to [probe] and has not yet been restored to [mainAt]. */
        @Volatile
        var probeCursorPinned = false

        @Volatile
        var probeJob: Job? = null

        private val putBackGuard = Any()

        fun armProbe(window: Window, indexEnd: Long = -1L) {
            synchronized(putBackGuard) {
                probeJob?.cancel()
                probeJob = null
                probe = window
                probeIndexEnd = indexEnd
                probeCursorPinned = true
            }
        }

        fun claimProbePutBack(cancelProbeJob: Boolean = true): Boolean = synchronized(putBackGuard) {
            if (!probeCursorPinned) return@synchronized false
            probeCursorPinned = false
            val running = probeJob
            probeJob = null
            if (cancelProbeJob) running?.cancel()
            true
        }

        /** Whether the file's download may still be one TDLib began at byte 0, see [leaveTheStart]. */
        @Volatile
        var fromStart = false

        /** Where the last read ended, or -1, and how many bytes came in one straight run to there. */
        @Volatile
        var readEnd = -1L

        @Volatile
        var run = 0L

        /** Where the reads were before their last far move. */
        @Volatile
        var leftAt = -1L

        /** Far moves in a row that went back to [leftAt]. */
        @Volatile
        var returns = 0

        /**
         * True once the reads went back twice running: a file whose sound and picture lie far
         * apart, read in two places. Far reads are probes until one straight run of
         * [STRAIGHT_RUN_BYTES].
         */
        @Volatile
        var twoPlaces = false

        /** For the log: when the stream last moved, 0 once its first bytes were read. */
        @Volatile
        var movedNs = 0L

        /** For the log: requests and cancels sent to TDLib since [movedNs]. */
        @Volatile
        var asks = 0

        @Volatile
        var cancels = 0

        var open = 0
        var closedAt = 0L
    }

    /**
     * Points this at [fileId] and takes or creates the [FileSession] keeping the window current.
     * [canBeSaved] propagates Telegram's content protection flag when known by the caller.
     */
    fun watch(fileId: Int, canBeSaved: Boolean? = null) {
        shut = false
        val stamp = Accounts.stamp
        owner = stamp
        this.fileId = fileId
        StreamWarmup.noteFileProtection(stamp, fileId, canBeSaved)
        playhead?.let(::letGo)
        playhead = takePlayhead(stamp, fileId)
        lowStorage = LowStorageStreams.isRolling(fileId)
        saveData = !lowStorage && SaveDataStreams.isActive(fileId)
        indexLooked = false
        session?.let { prev ->
            session = null
            parkOrDestroy(prev)
        }
        val (active, reclaimed) = acquireSession(stamp, clientIdentity, calls, fileId)
        if (canBeSaved != null) active.explicitCanBeSaved = canBeSaved
        session = active
        reclaimedWarmSession = reclaimed && active.size > 0L
        if (active.size > 0L) lastKnownSize = active.size
    }

    /**
     * Known file size when [watch] just reclaimed a warm [FileSession] of the same file, or null
     * when [lookUp] needs to ask TDLib. Lets `TdDataSource.open` skip `runBlocking` on hops.
     */
    fun knownSizeOrNull(): Long? {
        val s = session ?: return null
        if (!reclaimedWarmSession || s.size <= 0L) return null
        reclaimedWarmSession = false
        lastKnownSize = s.size
        return s.size
    }

    /**
     * True when opening at [offset] needs no TDLib call at all: the active download already reaches
     * [offset], or [offset] is a far probe already held in [HotSliceCache] (or deferred to [probeAt]).
     */
    fun satisfiedForOpen(offset: Long): Boolean {
        if (lowStorage || saveData) return false
        val s = session ?: return false
        if (s.completed) return true
        val known = s.window
        if (!DownloadWindow.needsRestart(
                position = offset,
                downloadOffset = known.start,
                downloadedPrefixSize = known.end - known.start,
                active = s.downloading,
                completed = s.completed,
            )
        ) {
            return !StreamWarmup.aheadOnly(fileId)
        }
        if (isFar(offset)) {
            val hot = HotSliceCache.availableAt(owner, fileId, offset)
            if (hot > 0L) {
                playhead?.let { ph ->
                    if (!inProbe(ph, offset)) ph.probe = Window(offset, minOf(s.size, offset + hot))
                }
            }
            return true
        }
        return false
    }

    /** Asks TDLib about the file, records what it says, and returns its size. */
    suspend fun lookUp(): Long {
        knownSizeOrNull()?.let { return it }
        val s = currentSession()
        val result = calls.getFile(fileId)
        val file = result.valueOrNull ?: run {
            val failure = result as? TdCallResult.Failure
            if (failure != null && com.tmplayer.data.SessionCheck.isAuthError(failure.code, failure.message)) {
                throw com.tmplayer.data.SessionLostException()
            }
            Logger.w(TAG, "getFile($fileId) failed: ${failure?.code} ${failure?.message}")
            throw IOException("Telegram lost track of file $fileId")
        }
        val resolvedSize = if (file.size > 0) file.size else file.expectedSize
        if (resolvedSize <= 0) throw IOException("Unknown size for file $fileId")
        s.size = resolvedSize
        lastKnownSize = resolvedSize
        s.absorb(file)
        return resolvedSize
    }

    /**
     * How many bytes at [target] are already known-good in [HotSliceCache] or on disk, or `null`
     * if TDLib has to be asked.
     */
    fun cachedAvailable(target: Long): Long? {
        val s = session ?: return null
        val fileSize = s.size
        if (fileSize <= 0L || target < 0L || target >= fileSize) return null
        if (lowStorage && LowStorageStreams.rollDue(fileId, target, fileSize)) return null
        if (saveData && SaveDataStreams.extendDue(fileId, target, fileSize)) return null
        if (promotionDue(target)) return null

        val hot = HotSliceCache.availableAt(owner, fileId, target)
        if (hot > 0L) return minOf(hot, fileSize - target)

        if (s.localPath == null) return null
        val known = s.window
        val main = DownloadWindow.availableAt(
            position = target,
            size = fileSize,
            downloadOffset = known.start,
            downloadedPrefixSize = known.end - known.start,
            completed = s.completed,
        )
        if (main > 0) return main
        val aside = s.side
        if (target >= aside.start && target < aside.end) return aside.end - target
        val kept = s.keptMain
        return (if (!lowStorage && target >= kept.start && target < kept.end) kept.end - target else 0L).takeIf { it > 0 }
    }

    /**
     * Reads up to [length] bytes at [position] from [HotSliceCache] (0 ms RAM hit) or off the
     * partial file on disk.
     */
    fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
        val s = session ?: throw EOFException("File $fileId is closed")
        val hotRead = HotSliceCache.read(owner, fileId, position, buffer, offset, length)
        if (hotRead > 0) {
            afterBytesRead(s, position, hotRead)
            return hotRead
        }
        val read = synchronized(s) {
            val known = s.window
            val aside = s.side
            val kept = s.keptMain
            val fits = when {
                s.completed -> (s.size - position).coerceAtLeast(0)
                position >= known.start && position < known.end -> known.end - position
                position >= aside.start && position < aside.end -> aside.end - position
                !lowStorage && position >= kept.start && position < kept.end -> kept.end - position
                else -> 0L
            }
            if (fits <= 0) throw EOFException("Window moved away from $position of file $fileId")
            s.openHandle().read(ByteBuffer.wrap(buffer, offset, minOf(length.toLong(), fits).toInt()), position)
        }
        if (read <= 0) {
            s.closeHandle()
            s.window = Window.EMPTY
            s.side = Window.EMPTY
            s.keptMain = Window.EMPTY
            s.completed = false
            throw EOFException("Short read at $position of file $fileId")
        }
        afterBytesRead(s, position, read)
        return read
    }

    /**
     * Updates [Playhead.mainAt] on non-probe reads and releases any active tail probe back to
     * [Playhead.mainAt] immediately once either the reader returns to the main stream or finishes
     * reading the probed container index.
     */
    private fun afterBytesRead(s: FileSession, position: Long, read: Int) {
        val ph = playhead ?: return
        if (read <= 0) return
        logFirstBytes(s, ph, position)
        countReturns(s, ph, position, read)
        val p = ph.probe
        val outsideProbe = p.isEmpty || position < p.start || position >= p.end
        if (outsideProbe) {
            ph.mainAt = position + read
            if (ph.claimProbePutBack()) schedulePutBack(s, ph)
        } else {
            val indexEnd = ph.probeIndexEnd
            if (indexEnd > 0L && position + read >= indexEnd && ph.claimProbePutBack()) {
                schedulePutBack(s, ph)
            }
        }
    }

    /**
     * Which places the reads go between, by what was read and never by the time it took. The end of
     * the file is left out: the hops to its index while a player opens are not two places.
     */
    private fun countReturns(s: FileSession, ph: Playhead, position: Long, read: Int) {
        if (LowStorageStreams.nearTheEnd(s.fileId, position, s.size)) return
        val end = ph.readEnd
        if (end >= 0 && !near(position, end)) {
            ph.returns = if (returnsTo(ph, position)) ph.returns + 1 else 0
            ph.leftAt = end
            ph.run = 0L
            if (ph.returns >= 2) readInTwoPlaces(s, ph)
        }
        ph.readEnd = position + read
        ph.run += read
        if (ph.run >= STRAIGHT_RUN_BYTES) {
            ph.returns = 0
            ph.twoPlaces = false
        }
    }

    private fun near(a: Long, b: Long): Boolean = kotlin.math.abs(a - b) <= DownloadWindow.FORWARD_SLACK_BYTES

    private fun returnsTo(ph: Playhead, position: Long): Boolean = ph.leftAt >= 0 && near(position, ph.leftAt)

    private fun readInTwoPlaces(s: FileSession, ph: Playhead) {
        if (ph.twoPlaces) return
        Logger.i(TAG, "File ${s.fileId}: read in two places; far reads are probes")
        ph.twoPlaces = true
    }

    /** One line per move, numbers only, so a seek can be timed from a log. */
    private fun logFirstBytes(s: FileSession, ph: Playhead, position: Long) {
        val moved = ph.movedNs
        if (moved == 0L) return
        ph.movedNs = 0L
        Logger.i(
            TAG,
            "File ${s.fileId}: bytes at $position ${(System.nanoTime() - moved) / 1_000_000} ms after the move, " +
                "${ph.asks} asks, ${ph.cancels} cancels, limited ${s.calls.speedLimited}",
        )
    }

    private fun schedulePutBack(s: FileSession, ph: Playhead) {
        s.scope.launch {
            try {
                putBackOnSession(s, ph)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.i(TAG, "File ${s.fileId}: restoring stream to ${ph.mainAt} after probe stopped: ${e.message}")
            }
        }
    }

    /**
     * Releases this open view of the file, returning TDLib's cursor to [Playhead.mainAt] if this
     * hop was a tail probe and keeping [FileSession] warm briefly for the next hop of `prepare()`.
     */
    fun close() {
        shut = true
        val ph = playhead
        playhead = null
        val s = session
        session = null
        reclaimedWarmSession = false
        if (ph != null) {
            if (s != null && ph.claimProbePutBack()) {
                schedulePutBack(s, ph)
            }
            letGo(ph)
        }
        if (s != null) parkOrDestroy(s)
    }

    /**
     * Suspends until at least one byte at [target] is available, restarting the download whenever
     * TDLib's window has drifted away from where the player is reading.
     */
    suspend fun awaitBytesAt(target: Long): Long {
        val s = currentSession()
        if (lowStorage) rollIfDue(target)
        if (saveData) extendIfDue(target)
        promoteIfDue(target)
        cachedAvailable(target)?.let { return it }

        val file = calls.getFile(fileId).valueOrNull ?: throw IOException("File $fileId disappeared")
        var available = available(s, file, target)
        if (available > 0) return available
        learnIndex(s, target)
        onDiskAt(s, target).takeIf { it > 0 }?.let { run ->
            followSide(target, run)
            return run
        }
        if (isFar(target) && probes(s, target)) probeAt(s, target)?.let { return it }

        val deadline = clockNs() + stallTimeoutMs * 1_000_000
        var nudgeAt = clockNs() + NUDGE_AFTER_MS * 1_000_000
        var totalAtAsk = s.downloadedTotal
        var nudges = 0
        var lastTotal = s.downloadedTotal
        var lastMoveAt = clockNs()
        var idleAsks = 0
        var linkSeen = calls.linkUps.value
        // Byte 0 stuck with bytes arriving elsewhere: it was asked from byte 1, the same first
        // part without the CDN, and its bytes are read off the disk from 0.
        var fromOne = false
        var nudgedAt: Long? = null
        // When this wait began, or its last nudge: what the bytes elsewhere are counted from.
        var countedSinceNs = clockNs()
        var endSeen = s.window.end
        var climbedAt: Long? = null
        while (available == 0L) {
            if (shut) throw IOException("File $fileId was closed while a read waited")
            val known = s.window
            if (known.end > endSeen) climbedAt = clockNs()
            endSeen = known.end
            val total = s.downloadedTotal
            if (total != lastTotal) {
                lastTotal = total
                lastMoveAt = clockNs()
            }
            val linkNow = calls.linkUps.value
            val idleMs = (clockNs() - lastMoveAt) / 1_000_000
            val bumped = linkNow != linkSeen
            linkSeen = linkNow
            // A bump while bytes still move is a plain re-ask, no cancel: no restart storm on a flapping link.
            val moving = idleMs < LINK_QUIET_MS
            if (bumped && moving) {
                Logger.i(TAG, "Line back while file $fileId still moves; asking again from $target")
                requestDownloadFrom(if (fromOne) 1L else target)
            }
            val linkChanged = bumped && !moving
            if (DownloadWindow.shouldReask(idleMs, idleAsks, linkChanged)) {
                if (!linkChanged) idleAsks++
                Logger.i(TAG, "No bytes at $target of file $fileId; line back or idle, asking again (${if (linkChanged) "link" else idleAsks})")
                if (!OfflineDownloads.isDownloading(fileId)) {
                    calls.cancelDownloadFile(fileId, onlyIfPending = false)
                }
                requestDownloadFrom(if (fromOne) 1L else target)
                lastMoveAt = clockNs()
                if (linkChanged) idleAsks = 0
            }
            if (
                s.downloading &&
                clockNs() >= nudgeAt &&
                s.downloadedTotal - totalAtAsk >= NUDGE_ELSEWHERE_BYTES &&
                !closingIn(known, target, climbedAt)
            ) {
                // Always from the missing place itself: TDLib counts one run from the place asked,
                // so from any earlier one a hole there hid a part that had already arrived.
                var from = target
                if (from == 0L && leaveTheStart && !lowStorage) {
                    from = 1L
                    fromOne = true
                }
                nudges++
                Logger.i(TAG, "No bytes at $target of file $fileId; asking again from $from ($nudges)")
                val elsewhereKb = (s.downloadedTotal - totalAtAsk) / 1024
                val elsewhereMs = (clockNs() - countedSinceNs) / 1_000_000
                var reopened = false
                if (!isDownloading(fileId)) {
                    calls.cancelDownloadFile(fileId, onlyIfPending = false)
                    if (nudges == 1) reopened = reopenForMissingPart()
                }
                Logger.i(
                    TAG,
                    "File $fileId: missing $target, $elsewhereKb KB elsewhere in $elsewhereMs ms, " +
                        "reopened ${if (reopened) "yes" else "no"}",
                )
                requestDownloadFrom(from)
                if (from == 1L) playhead?.fromStart = false
                nudgedAt = clockNs()
                nudgeAt = nudgedAt + NUDGE_AFTER_MS * 1_000_000
                countedSinceNs = nudgedAt
                totalAtAsk = s.downloadedTotal
            }
            // The nudge's cancel makes the download look stopped until TDLib tells of the new ask:
            // restarting on that asked twice for one nudge.
            val settling = nudgedAt != null && clockNs() - nudgedAt < NUDGE_SETTLE_MS * 1_000_000
            if (!fromOne && !settling && DownloadWindow.needsRestart(
                    position = target,
                    downloadOffset = known.start,
                    downloadedPrefixSize = known.end - known.start,
                    active = s.downloading,
                    completed = s.completed,
                )
            ) {
                markSeek(target)
                jumpTo(target)
            }

            val seen = s.revision.value
            val heard = withTimeoutOrNull(pollIntervalMs) {
                s.revision.first { it != seen }
            } != null

            available = if (heard) {
                cachedAvailable(target) ?: 0L
            } else {
                val fresh = calls.getFile(fileId).valueOrNull
                    ?: throw IOException("File $fileId disappeared")
                available(s, fresh, target)
            }
            if (available == 0L && fromOne) available = onDiskAt(s, target)
            if (available == 0L && clockNs() >= deadline) {
                if (!calls.lineUp) throw LineDownException()
                throw IOException("Telegram stopped sending file $fileId at byte $target")
            }
        }
        nudgedAt?.let { asked ->
            val now = clockNs()
            val reopen = reopenedNs?.let { "${(now - it) / 1_000_000} ms ago" } ?: "never"
            Logger.i(
                TAG,
                "File $fileId: $target landed after $nudges nudges, ${(now - asked) / 1_000_000} ms since the last ask, " +
                    "reopened $reopen",
            )
        }
        return available
    }

    /**
     * The test build's repair for a part that hangs while others arrive ([reopenOnStall]): TDLib
     * keeps each part on the connection it went to, so a stuck one holds it. Reopens at most once
     * in [REOPEN_GAP_MS] for the whole app, since it drops every connection. True when it did.
     */
    private suspend fun reopenForMissingPart(): Boolean {
        if (!reopenOnStall) return false
        val now = clockNs()
        val last = reopenedNs
        if (last != null && now - last < REOPEN_GAP_MS * 1_000_000) return false
        reopenedNs = now
        if (calls.reopenLine()) return true
        reopenedNs = last
        return false
    }

    /**
     * Whether the download is about to reach [target]: it ends within a nudge's 2 MB before it and
     * grew since the last [NUDGE_AFTER_MS]. A nudge would cancel the very bytes waited for.
     */
    private fun closingIn(window: Window, target: Long, climbedAt: Long?): Boolean =
        climbedAt != null && clockNs() - climbedAt < NUDGE_AFTER_MS * 1_000_000 &&
            window.start <= target && target - window.end in 0..NUDGE_ELSEWHERE_BYTES

    private suspend fun onDiskAt(s: FileSession, target: Long): Long {
        if (s.localPath == null) return 0
        val here = calls.getFileDownloadedPrefixSize(fileId, target)
        if (here <= 0) return 0
        if (lowStorage && LowStorageStreams.onDisk(fileId, target, here, s.size) == LowStorageWindow.OnDisk.Use.Fetch) return 0
        synchronized(s) { s.side = Window(target, minOf(s.size, target + here)) }
        return here
    }

    private fun available(s: FileSession, file: TdFile, target: Long): Long {
        s.absorb(file)
        if (s.localPath == null) return 0
        return DownloadWindow.availableAt(
            position = target,
            size = s.size,
            downloadOffset = file.local.downloadOffset,
            downloadedPrefixSize = file.local.downloadedPrefixSize,
            completed = s.completed,
        )
    }

    /**
     * After a read at [target] gave up: TDLib's download of the file dropped and asked for afresh.
     */
    suspend fun askAgainFrom(target: Long) {
        if (completed) return
        Logger.i(TAG, "Asking again for file $fileId from $target after a stall")
        if (!OfflineDownloads.isDownloading(fileId)) {
            calls.cancelDownloadFile(fileId, onlyIfPending = false)
        }
        requestDownloadFrom(target)
    }

    /**
     * Asks TDLib to fill the file from [offset] at playback priority.
     */
    suspend fun requestDownloadFrom(offset: Long, roll: Boolean = false) {
        if (shut) throw IOException("File $fileId is closed")
        val s = currentSession()
        requestDownloadOnSession(s, offset, roll)
    }

    /** [requestDownloadFrom] for a move to another place in the file. */
    private suspend fun jumpTo(offset: Long) {
        if (shut) throw IOException("File $fileId is closed")
        requestDownloadOnSession(currentSession(), offset, jump = true)
    }

    /**
     * Whether a move to [offset] has to drop the running download first. TDLib allows Telegram's
     * CDN only for a download asked from byte 0, and once redirected there it ignores every later
     * offset (PartsManager's need_check_): the bytes kept coming near the start while the player
     * waited elsewhere, 3 s lost each time. What is on the disk stays.
     */
    private fun stuckAtStart(s: FileSession, offset: Long): Boolean {
        if (!leaveTheStart || offset <= 0 || !s.downloading || OfflineDownloads.isDownloading(s.fileId)) return false
        val known = s.window
        if (playhead?.fromStart != true && known.start != 0L) return false
        return offset < known.start || offset > known.end + DownloadWindow.FORWARD_SLACK_BYTES
    }

    /**
     * Whether the running download should be dropped before a move to [offset]. TDLib keeps a
     * request Telegram told to wait until that time is over, even once a later ask moved past it,
     * and it fills the 2 MB budget till then, so the new place gets nothing. Only a cancel hands the
     * budget back. The waiting itself is Telegram's limit and stays: these parts are for a place
     * the viewer left, and each part is asked for again only when it is wanted.
     */
    private fun holdsForNothing(s: FileSession, offset: Long): Boolean {
        if (!s.downloading || OfflineDownloads.isDownloading(s.fileId)) return false
        // Two places read in turn would cancel each other for ever.
        if (playhead?.twoPlaces == true) return false
        // The same place asked again, as a wait loop does before TDLib's window catches up.
        if (s.askedAt >= 0 && kotlin.math.abs(offset - s.askedAt) <= DownloadWindow.FORWARD_SLACK_BYTES) return false
        return s.calls.speedLimited || clockNs() - s.quietSinceNs >= QUIET_BEFORE_CANCEL_MS * 1_000_000
    }

    private fun noteAsked(s: FileSession, offset: Long) {
        s.askedAt = offset
        s.quietSinceNs = clockNs()
    }

    private suspend fun requestDownloadOnSession(s: FileSession, offset: Long, roll: Boolean = false, jump: Boolean = false) {
        if (!OwnedSessions.mayAct(s.owner)) return
        val disk = if (LowStorageStreams.isRolling(s.fileId)) diskNow(s, offset) else LowStorageWindow.Disk()
        val bounded = LowStorageStreams.plan(s.fileId, offset, s.size, roll, disk)
        if (bounded?.deleteFirst == true) deleteForLowStorage(s, offset)
        val saving = if (bounded == null) SaveDataStreams.plan(s.fileId, offset, s.size) else null
        StreamWarmup.claim(s.fileId)
        val left = jump && bounded?.deleteFirst != true && (stuckAtStart(s, offset) || holdsForNothing(s, offset))
        if (left) {
            playhead?.let { it.cancels++ }
            s.calls.cancelDownloadFile(s.fileId, onlyIfPending = false)
        }
        playhead?.let { it.asks++ }
        val result = s.calls.downloadFile(
            fileId = s.fileId,
            priority = PLAYBACK_PRIORITY,
            offset = offset,
            limit = bounded?.limit ?: saving ?: 0L,
            synchronous = false,
        )
        val error = result.errorMessage
        if (error != null) throw IOException(Failures.humanise(error))
        noteAsked(s, offset)
        Logger.i(TAG, "File ${s.fileId}: ask $offset limit ${bounded?.limit ?: saving ?: 0L}")
        if (offset == 0L) playhead?.fromStart = true else if (left) playhead?.fromStart = false
        // Read back at once after a cancel, or the old window would have it dropped again.
        if (bounded?.deleteFirst == true || left) s.calls.getFile(s.fileId).valueOrNull?.let(s::absorb)
    }

    /** What this file really holds on the disk and what its volume has free, for Low storage mode. */
    private suspend fun diskNow(s: FileSession, offset: Long): LowStorageWindow.Disk = LowStorageWindow.Disk(
        held = s.calls.getFile(s.fileId).valueOrNull?.local?.downloadedSize ?: s.downloadedTotal,
        free = s.localPath?.let { path -> runCatching { freeBytes(path) }.getOrNull() },
        ready = if (s.localPath == null) 0 else s.calls.getFileDownloadedPrefixSize(s.fileId, offset),
    )

    /**
     * For a source that opens without naming a place: a warm-up's download is taken over at once,
     * before leaving its page stops it or it ends at its stretch.
     */
    suspend fun takeOverWarmUp() {
        if (!completed && StreamWarmup.aheadOnly(fileId)) requestUnlessOnDisk(0)
    }

    /**
     * The request a source makes when it opens at [offset].
     */
    suspend fun requestUnlessOnDisk(offset: Long) {
        val s = currentSession()
        if (lowStorage) {
            lowStorageOpen(s, offset)
            return
        }
        val known = s.window
        if (!DownloadWindow.needsRestart(
                position = offset,
                downloadOffset = known.start,
                downloadedPrefixSize = known.end - known.start,
                active = s.downloading,
                completed = s.completed,
            )
        ) {
            // A warm-up's download ends after its stretch: asked again, for the rest of the file.
            if (StreamWarmup.aheadOnly(fileId)) requestDownloadOnSession(s, offset)
            return
        }
        val hotRun = HotSliceCache.availableAt(owner, fileId, offset)
        if (hotRun > 0L && isFar(offset)) {
            playhead?.let { ph ->
                if (!inProbe(ph, offset)) ph.probe = Window(offset, minOf(s.size, offset + hotRun))
            }
            return
        }
        val diskRun = onDiskAt(s, offset)
        val run = maxOf(hotRun, diskRun)
        if (run >= ON_DISK_ENOUGH || (run > 0L && offset + run >= s.size)) {
            Logger.i(TAG, "File $fileId opened at $offset, on the disk already")
            followSide(offset, run)
            return
        }
        learnIndex(s, offset)
        // A probe waits for the read ([awaitBytesAt]); a seek is asked for at once.
        if (isFar(offset) && probes(s, offset)) return
        markSeek(offset)
        jumpTo(offset)
    }

    private suspend fun lowStorageOpen(s: FileSession, offset: Long) {
        val known = s.window
        if (LowStorageStreams.holds(fileId, offset) && !DownloadWindow.needsRestart(
                position = offset,
                downloadOffset = known.start,
                downloadedPrefixSize = known.end - known.start,
                active = s.downloading,
                completed = s.completed,
            )
        ) {
            return
        }
        learnIndex(s, offset)
        val hotRun = HotSliceCache.availableAt(owner, fileId, offset)
        if (hotRun > 0L && isFar(offset)) {
            playhead?.let { ph ->
                if (!inProbe(ph, offset)) ph.probe = Window(offset, minOf(s.size, offset + hotRun))
            }
            return
        }
        val run = onDiskAt(s, offset)
        if (run >= ON_DISK_ENOUGH || (run > 0 && offset + run >= s.size)) {
            Logger.i(TAG, "Low storage: file $fileId opened at $offset, on the disk already")
            followSide(offset, run)
            return
        }
        if (isFar(offset)) return
        markSeek(offset)
        jumpTo(offset)
    }

    private suspend fun followSide(target: Long, run: Long) {
        val s = session ?: return
        val ph = playhead ?: return
        if (inProbe(ph, target)) return
        val end = minOf(s.size, target + run)
        if (isFar(target) && target > ph.mainAt && probes(s, target)) {
            ph.probe = Window(target, end)
            return
        }
        markSeek(target)
        if (end >= s.size) return
        if (!lowStorage && continuesInto(s, end) && !StreamWarmup.aheadOnly(fileId)) return
        if (lowStorage && LowStorageStreams.wouldDelete(fileId, end, s.size, diskNow(s, end))) return
        jumpTo(end)
    }

    private fun isFar(target: Long): Boolean {
        val s = session ?: return false
        if (saveData || s.completed) return false
        if (lowStorage && !LowStorageStreams.nearTheEnd(fileId, target, s.size)) return false
        val ph = playhead ?: return false
        val at = ph.mainAt
        if (at < 0) return false
        if (s.size > 0 && s.window.end >= s.size) return false
        if (inProbe(ph, target)) return false
        return kotlin.math.abs(target - at) > DownloadWindow.FORWARD_SLACK_BYTES
    }

    /**
     * Whether a far read at [target] is fetched as a probe, the download coming back after it: the
     * container's index, or one of two places read in turn. Anything else is a seek, asked once for
     * the rest of the file, where a probe cost a round trip at a quarter of the request budget.
     * Low storage mode probes whatever [isFar] let through, which is the index alone.
     */
    private fun probes(s: FileSession, target: Long): Boolean {
        if (lowStorage) return true
        val ph = playhead ?: return false
        // The second return running is known before its bytes are asked for.
        if (ph.returns >= 1 && returnsTo(ph, target)) readInTwoPlaces(s, ph)
        return ph.twoPlaces || LowStorageStreams.nearTheEnd(s.fileId, target, s.size)
    }

    private suspend fun learnIndex(s: FileSession, target: Long) {
        if (indexLooked || s.size <= 0 || target < StreamWarmup.HEAD_BYTES) return
        if (s.size - target > LowStorageWindow.MAX_INDEX_BYTES || LowStorageStreams.knowsIndex(fileId)) return
        indexLooked = true
        val head = readHeadBytes(s, StreamWarmup.HEAD_BYTES.toInt()) ?: return
        val index = StreamIndex.locate(head, s.size) ?: return
        if (index.start > target) return
        LowStorageStreams.knowIndex(fileId, index.start, s.size)
        Logger.i(TAG, "File $fileId has its index at ${index.start}, ${(s.size - index.start) / 1024} KB to the end")
    }

    private suspend fun readHeadBytes(s: FileSession, maxLen: Int): ByteArray? {
        val hotAvail = HotSliceCache.availableAt(s.owner, s.fileId, 0L)
        if (hotAvail >= HEAD_MIN_BYTES) {
            val n = minOf(maxLen.toLong(), hotAvail).toInt()
            val out = ByteArray(n)
            val got = HotSliceCache.read(s.owner, s.fileId, 0L, out, 0, n)
            if (got >= HEAD_MIN_BYTES) return if (got == n) out else out.copyOf(got)
        }
        val path = s.localPath ?: return null
        val prefix = s.calls.getFileDownloadedPrefixSize(s.fileId, 0)
        val length = minOf(prefix, maxLen.toLong())
        if (length < HEAD_MIN_BYTES) return null
        return runCatching {
            RandomAccessFile(path, "r").use { file ->
                val n = minOf(length, file.length()).toInt()
                if (n < HEAD_MIN_BYTES) null else ByteArray(n).also { file.readFully(it) }
            }
        }.getOrNull()
    }

    private fun readDiskSlice(s: FileSession, offset: Long, length: Int): ByteArray? {
        if (length <= 0) return null
        val path = s.localPath ?: return null
        return runCatching {
            RandomAccessFile(path, "r").use { file ->
                val n = minOf(length.toLong(), file.length() - offset).toInt()
                if (n <= 0) return@use null
                file.seek(offset)
                ByteArray(n).also { file.readFully(it) }
            }
        }.getOrNull()
    }

    private fun inProbe(ph: Playhead, target: Long): Boolean {
        val p = ph.probe
        return !p.isEmpty && target >= p.start && target < p.end
    }

    /** The stream is at [target] now: a seek, or the first read. */
    private fun markSeek(target: Long) {
        val ph = playhead ?: return
        val _ = ph.claimProbePutBack()
        // A wait loop marks the same place again until TDLib's window catches up: one move.
        if (ph.mainAt != target) {
            // The move this one replaces never got a byte, and no other line says it failed.
            if (ph.movedNs != 0L && ph.mainAt >= 0) {
                Logger.i(
                    TAG,
                    "File $fileId: no bytes at ${ph.mainAt} after ${(System.nanoTime() - ph.movedNs) / 1_000_000} ms, " +
                        "given up for another place; ${ph.asks} asks, ${ph.cancels} cancels",
                )
            }
            ph.movedNs = System.nanoTime()
            ph.asks = 0
            ph.cancels = 0
        }
        ph.mainAt = target
        ph.probe = Window.EMPTY
        ph.probeIndexEnd = -1L
    }

    private fun continuesInto(s: FileSession, end: Long): Boolean {
        if (s.completed) return true
        val known = s.window
        return s.downloading && known.start <= end && known.end >= end
    }

    private fun promotionDue(target: Long): Boolean {
        val s = session ?: return false
        val ph = playhead ?: return false
        val p = ph.probe
        if (p.isEmpty || p.end >= s.size) return false
        // A recognized container index (`Cues` or `moov`) is a metadata probe, not a seek.
        if (ph.probeIndexEnd > 0L) return false
        return target >= p.end - PROMOTE_MARGIN_BYTES && target <= p.end + PROBE_ALIGN_BYTES
    }

    private suspend fun promoteIfDue(target: Long) {
        if (!promotionDue(target)) return
        val s = session ?: return
        val p = playhead?.probe ?: return
        Logger.i(TAG, "File $fileId read on past the probe at ${p.start}: a seek, the download follows from $target")
        markSeek(target)
        if (!continuesInto(s, minOf(target, p.end))) jumpTo(target)
    }

    /**
     * Fetches a bounded probe around [target] (`64 KiB`-aligned, `512 KiB` default span) without
     * losing [Playhead.mainAt], and returns TDLib's download to [Playhead.mainAt] immediately as
     * soon as the probed container index (`Cues` / `moov`) is on disk or the reader leaves the probe.
     */
    private suspend fun probeAt(s: FileSession, target: Long): Long? {
        val ph = playhead ?: return null
        val start = target - target % PROBE_ALIGN_BYTES
        var end = start + PROBE_BYTES
        if (end - target < PROBE_BYTES / 2) end += PROBE_BYTES
        end = minOf(end, s.size)
        if (end <= target) return null
        if (lowStorage && !LowStorageStreams.probe(fileId, start, end, s.size, diskNow(s, start))) return null
        var probe = Window(start, end)
        ph.armProbe(probe)
        Logger.i(TAG, "File $fileId probed at $target: $start to $end on its own, the stream stays at ${ph.mainAt}")
        if (shut) {
            val _ = ph.claimProbePutBack()
            throw IOException("File $fileId is closed")
        }
        StreamWarmup.claim(fileId)
        val left = holdsForNothing(s, start)
        if (left) {
            ph.cancels++
            calls.cancelDownloadFile(fileId, onlyIfPending = false)
        }
        suspend fun ask(limitBytes: Long) {
            val result = calls.downloadFile(
                fileId = fileId,
                priority = PLAYBACK_PRIORITY,
                offset = start,
                limit = limitBytes,
                synchronous = false,
            )
            result.errorMessage?.let { throw IOException(Failures.humanise(it)) }
            noteAsked(s, start)
        }
        ask(end - start)
        // Read back at once after a cancel, as after any: the old window is gone.
        if (left) calls.getFile(fileId).valueOrNull?.let(s::absorb)
        val askedNs = System.nanoTime()
        val wait = ProbeWait(System.nanoTime())
        val ready = DownloadWindow.probeReady(start, end, target, PROBE_READY_BYTES)
        val have = awaitProbe(s, target, start, ready, wait) { ask(end - start) }
        if (have < 0) {
            Logger.i(TAG, "File $fileId: the probe at $target brought too little of ${end - start} bytes; reading it as a seek")
            val _ = ph.claimProbePutBack()
            ph.probe = Window.EMPTY
            return null
        }
        Logger.i(TAG, "File $fileId: probe bytes after ${(System.nanoTime() - askedNs) / 1_000_000} ms, limited ${calls.speedLimited}")
        var run = onDiskAt(s, target)
        // Inspect the element header at [target] to see if it is an EBML Cues or MP4 moov with a
        // known exact byte length so we never keep TDLib pinned at EOF past the end of the index.
        val headerSample = if (run >= 16L) readDiskSlice(s, target, 16) else null
        val exactIndexLen = headerSample?.let(StreamIndex::exactIndexLength)
        if (exactIndexLen != null && exactIndexLen > 0L) {
            val exactEnd = minOf(s.size, target + minOf(exactIndexLen, StreamIndex.MAX_CUES_BYTES))
            ph.probeIndexEnd = exactEnd
            if (exactEnd < end) {
                end = exactEnd
                probe = Window(start, end)
                ph.probe = probe
            }
        }

        if (have >= end - start || (exactIndexLen != null && run >= minOf(exactIndexLen, s.size - target)) || run <= 0L) {
            val needAll = end - start
            val finished = have >= needAll ||
                (exactIndexLen != null && run >= minOf(exactIndexLen, s.size - target)) ||
                awaitProbe(s, target, start, needAll, wait) { ask(needAll) } >= 0
            if (!finished) {
                Logger.i(TAG, "File $fileId: the probe at $target did not finish; reading it as a seek")
                val _ = ph.claimProbePutBack()
                ph.probe = Window.EMPTY
                return null
            }
            if (run <= 0L || have < needAll) run = onDiskAt(s, target)
            cacheProbedIndex(s, target, run, exactIndexLen)
            if (ph.claimProbePutBack()) putBackOnSession(s, ph)
            return run.takeIf { it > 0L }
        }

        val finalEnd = end
        val finalProbe = probe
        ph.probeJob = s.scope.launch {
            try {
                val whole = awaitProbe(s, target, start, finalEnd - start, wait, ignoreShut = true) {
                    ask(finalEnd - start)
                }
                if (ph.probe != finalProbe) return@launch
                if (whole < 0) {
                    Logger.i(TAG, "File $fileId: the probe at $target did not finish; its reads wait the ordinary way")
                    val _ = ph.claimProbePutBack(cancelProbeJob = false)
                    return@launch
                }
                val landed = onDiskAt(s, target)
                cacheProbedIndex(s, target, landed, exactIndexLen)
                if (ph.claimProbePutBack(cancelProbeJob = false)) putBackOnSession(s, ph)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Logger.i(TAG, "File $fileId: the rest of the probe at $target stopped: ${e.message}")
            }
        }
        return run
    }

    /** Retains a probed `Cues`/`moov` slice in [HotSliceCache] and persists its compact cue table when savable. */
    private suspend fun cacheProbedIndex(s: FileSession, target: Long, availableRun: Long, exactIndexLen: Long?) {
        if (exactIndexLen == null || availableRun <= 0L) return
        val toCache = minOf(availableRun, exactIndexLen, StreamIndex.MAX_CUES_BYTES).toInt()
        if (toCache <= 0) return
        val indexBytes = readDiskSlice(s, target, toCache) ?: return
        HotSliceCache.put(s.owner, s.fileId, target, indexBytes)
        val uid = s.uniqueId ?: return
        val mayPersist = StreamWarmup.mayPersistIndex(s.owner, s.fileId, s.explicitCanBeSaved)
        if (!mayPersist) {
            if (s.explicitCanBeSaved == false || StreamWarmup.isProtected(s.owner, s.fileId)) {
                StreamIndex.forgetCached(uid, s.owner)
            }
            return
        }
        if (StreamIndex.loadCached(uid, s.size, s.owner) == null) {
            val headBytes = readHeadBytes(s, StreamWarmup.HEAD_BYTES.toInt()) ?: return
            val range = StreamIndex.Range(target, target + indexBytes.size)
            StreamIndex.extractEntry(headBytes, indexBytes, range, s.size)?.let { entry ->
                StreamIndex.saveCached(uid, entry, s.owner)
            }
        }
    }

    private class ProbeWait(val started: Long) {
        var lastHave = -1L
        var lastGrowth = started
        var asked = 1
    }

    private suspend fun awaitProbe(
        s: FileSession,
        target: Long,
        start: Long,
        need: Long,
        wait: ProbeWait,
        ignoreShut: Boolean = false,
        ask: suspend () -> Unit,
    ): Long {
        while (true) {
            if (!ignoreShut && shut) throw IOException("File $fileId was closed while a read waited")
            if (!OwnedSessions.mayAct(s.owner)) return -1
            val have = s.calls.getFileDownloadedPrefixSize(s.fileId, start)
            if (have >= need) return have
            val now = System.nanoTime()
            if (have > wait.lastHave) {
                wait.lastHave = have
                wait.lastGrowth = now
            }
            if (now - wait.started >= PROBE_GIVE_UP_MS * 1_000_000) {
                Logger.i(TAG, "File ${s.fileId}: the probe at $target has $have of the $need bytes it waits for")
                return -1
            }
            if (now - wait.lastGrowth >= PROBE_NUDGE_MS * 1_000_000 && wait.asked < 2) {
                Logger.i(TAG, "File ${s.fileId}: no bytes for the probe at $target; asking again")
                if (!OfflineDownloads.isDownloading(s.fileId)) s.calls.cancelDownloadFile(s.fileId, onlyIfPending = false)
                ask()
                wait.asked++
                wait.lastGrowth = now
            }
            val seen = s.revision.value
            if (withTimeoutOrNull(POLL_INTERVAL_MS) { s.revision.first { it != seen } } == null) {
                s.calls.getFile(s.fileId).valueOrNull?.let(s::absorb)
            }
        }
    }

    /** After a probe: TDLib's download pointed straight back at [Playhead.mainAt]. */
    private suspend fun putBackOnSession(s: FileSession, ph: Playhead) {
        val back = ph.mainAt
        val isLow = LowStorageStreams.isRolling(s.fileId)
        val allowed = !(isLow && LowStorageStreams.wouldDelete(s.fileId, back, s.size, diskNow(s, back)))
        if (back in 0 until s.size && !s.completed && allowed) {
            requestDownloadOnSession(s, back)
        }
    }

    private suspend fun rollIfDue(target: Long) = rollLock.withLock {
        val s = session ?: return@withLock
        if (!LowStorageStreams.rollDue(fileId, target, s.size)) return@withLock
        val from = LowStorageWindow.rollStart(target)
        Logger.i(TAG, "Low storage: rolling file $fileId on at $target, from $from")
        requestDownloadFrom(from, roll = true)
    }

    private suspend fun extendIfDue(target: Long) = rollLock.withLock {
        val s = session ?: return@withLock
        if (!SaveDataStreams.extendDue(fileId, target, s.size)) return@withLock
        val from = SaveDataWindow.extendStart(target)
        Logger.i(TAG, "Save mobile data: asking again for file $fileId from $from")
        requestDownloadFrom(from)
    }

    private suspend fun deleteForLowStorage(s: FileSession, offset: Long) {
        HotSliceCache.invalidate(s.owner, s.fileId)
        synchronized(s) {
            s.deleting = true
            s.closeHandle()
            s.window = Window.EMPTY
            s.side = Window.EMPTY
            s.keptMain = Window.EMPTY
        }
        try {
            Logger.i(TAG, "Low storage: deleting file ${s.fileId} to restart at $offset")
            FreshDelete.run(
                cancel = { if (!OfflineDownloads.isDownloading(s.fileId)) s.calls.cancelDownloadFile(s.fileId, onlyIfPending = false) },
                delete = { s.calls.deleteFile(s.fileId) },
            )
        } finally {
            s.deleting = false
        }
    }

    private fun currentSession(): FileSession =
        session ?: throw IOException("File $fileId is not being watched")

    companion object {
        private const val ON_DISK_ENOUGH = 256L * 1024
        private const val HEAD_MIN_BYTES = 4L * 1024

        /** Right-sized probe span and alignment (64 KiB boundary, 512 KiB span). */
        private const val PROBE_BYTES = 512L * 1024
        private const val PROBE_ALIGN_BYTES = 64L * 1024

        /** A download that brought nothing this long is dropped, not only re-aimed, at a seek. */
        private const val QUIET_BEFORE_CANCEL_MS = 500L

        /** This much read in one place ends reading in two places. */
        private const val STRAIGHT_RUN_BYTES = 16L * 1024 * 1024

        private const val PROMOTE_MARGIN_BYTES = 128L * 1024
        private const val PROBE_READY_BYTES = 64L * 1024
        private const val PROBE_NUDGE_MS = 2_000L
        private const val PROBE_GIVE_UP_MS = 8_000L
        private const val NEW_PLAY_AFTER_MS = 5_000L

        /** How long a closed [FileSession] stays warm for a same-file reopen hop during `prepare()`. */
        const val WARM_CLOSE_GRACE_MS = 3_000L

        @Volatile
        internal var warmGraceMs: Long = WARM_CLOSE_GRACE_MS

        private data class PlayheadKey(val owner: AccountStamp, val fileId: Int)

        private val playheads = LinkedHashMap<PlayheadKey, Playhead>()
        private val warmLock = Any()
        private var warmSession: FileSession? = null

        init {
            Accounts.onSwitch { purgeWarmState() }
            Accounts.onPurge { purgeWarmState() }
        }

        private fun acquireSession(
            owner: AccountStamp,
            clientIdentity: Any,
            calls: TdFileCalls,
            fileId: Int,
        ): Pair<FileSession, Boolean> {
            var staleToDestroy: FileSession? = null
            val reused: FileSession? = synchronized(warmLock) {
                val held = warmSession
                warmSession = null
                if (held != null &&
                    held.owner == owner &&
                    held.clientIdentity === clientIdentity &&
                    held.fileId == fileId &&
                    owner.isCurrent
                ) {
                    held.expiryJob?.cancel()
                    held.expiryJob = null
                    held
                } else {
                    staleToDestroy = held
                    null
                }
            }
            staleToDestroy?.destroy()
            if (reused != null) return reused to true
            return FileSession(owner, clientIdentity, calls, fileId) to false
        }

        private fun parkOrDestroy(s: FileSession) {
            val grace = warmGraceMs
            if (grace <= 0L || !s.owner.isCurrent || s.deleting || s.fileId <= 0 || s.size <= 0L) {
                s.destroy()
                return
            }
            val displaced: FileSession? = synchronized(warmLock) {
                if (!s.owner.isCurrent) return@synchronized s
                val prev = warmSession
                warmSession = s
                s.expiryJob = s.scope.launch {
                    delay(grace)
                    expireWarmSession(s)
                }
                prev
            }
            if (displaced === s) {
                s.destroy()
            } else {
                displaced?.destroy()
            }
        }

        private fun expireWarmSession(target: FileSession) {
            val expired = synchronized(warmLock) {
                if (warmSession === target) {
                    warmSession = null
                    true
                } else {
                    false
                }
            }
            if (expired) target.destroy()
        }

        /** Immediately closes any warm [FileSession] and forgets playhead state. */
        fun purgeWarmState() {
            val held: FileSession? = synchronized(warmLock) {
                val current = warmSession
                warmSession = null
                current
            }
            held?.destroy()
            synchronized(playheads) { playheads.clear() }
        }

        internal fun hasWarmSessionForTest(fileId: Int): Boolean = synchronized(warmLock) {
            val s = warmSession ?: return@synchronized false
            s.fileId == fileId && s.isUpdatesActive
        }

        internal fun isWarmChannelOpenForTest(fileId: Int): Boolean = synchronized(warmLock) {
            val s = warmSession ?: return@synchronized false
            s.fileId == fileId && s.isChannelOpen
        }

        private fun takePlayhead(owner: AccountStamp, fileId: Int): Playhead = synchronized(playheads) {
            val key = PlayheadKey(owner, fileId)
            val ph = playheads.getOrPut(key) { Playhead() }
            if (ph.open == 0 && System.currentTimeMillis() - ph.closedAt > NEW_PLAY_AFTER_MS) {
                ph.mainAt = -1L
                ph.probe = Window.EMPTY
                ph.probeIndexEnd = -1L
                val _ = ph.claimProbePutBack()
                ph.readEnd = -1L
                ph.leftAt = -1L
                ph.returns = 0
                ph.twoPlaces = false
            }
            ph.open++
            if (playheads.size > 16) {
                playheads.entries.firstOrNull { it.value.open == 0 && it.key != key }?.let { playheads.remove(it.key) }
            }
            ph
        }

        /**
         * Whether a player has [fileId] open now under the active profile.
         */
        fun isStreaming(fileId: Int): Boolean = synchronized(playheads) {
            (playheads[PlayheadKey(Accounts.stamp, fileId)]?.open ?: 0) > 0
        }

        /** Whether a player has any video open from TDLib now, of any profile. */
        fun anyStreaming(): Boolean = synchronized(playheads) { playheads.values.any { it.open > 0 } }

        private fun letGo(ph: Playhead) = synchronized(playheads) {
            ph.open = (ph.open - 1).coerceAtLeast(0)
            if (ph.open == 0) ph.closedAt = System.currentTimeMillis()
        }

        /** How long a read may wait for its byte before the stream is declared stalled. */
        const val STALL_TIMEOUT_MS = 60_000L
        private const val LINK_QUIET_MS = 2_000L

        /** Outlives the session that is closing. */
        private val priorityScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + JobFailures.handler("TdByteWindow"))

        /** Test hook for [OfflineDownloads.isFetching]. */
        @Volatile internal var isFetching: (Int) -> Boolean = OfflineDownloads::isFetching

        /** Test hook for [OfflineDownloads.isDownloading]. */
        @Volatile internal var isDownloading: (Int) -> Boolean = OfflineDownloads::isDownloading

        /**
         * Whether a part missing while others arrive reopens Telegram's connections. Off; only the
         * test build has a way to turn it on (app/src/dev, `ReopenOnStallReceiver`).
         */
        @Volatile var reopenOnStall = false

        /** [clockNs] of the last such reopening, or null before the first. */
        @Volatile internal var reopenedNs: Long? = null

        /** Off: a jump never drops the running download, and byte 0 is only ever asked from 0. */
        @Volatile var leaveTheStart = true

        /** Test hooks: a faster clock and poll so a 60 s wait runs in milliseconds. */
        @Volatile internal var clockNs: () -> Long = System::nanoTime
        @Volatile internal var pollIntervalMs: Long = POLL_INTERVAL_MS
        @Volatile internal var stallTimeoutMs: Long = STALL_TIMEOUT_MS

        private const val PLAYBACK_PRIORITY = Priorities.PLAYBACK
        private const val POLL_INTERVAL_MS = 1_000L
        private const val TAG = "TdDataSource"
        private const val NUDGE_AFTER_MS = 3_000L
        private const val NUDGE_SETTLE_MS = 1_000L
        private const val REOPEN_GAP_MS = 30_000L
        private const val NUDGE_ELSEWHERE_BYTES = 2L * 1024 * 1024
    }
}
