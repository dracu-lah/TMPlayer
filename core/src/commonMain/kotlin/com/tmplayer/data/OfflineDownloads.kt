package com.tmplayer.data

import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import com.tmplayer.player.TdByteWindow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The videos the viewer asked to keep: what is arriving, what is waiting its turn, what is held.
 *
 * Unlike a cached copy, a download has to survive the app being put away, so it is fetched by a
 * foreground service rather than by whichever screen started it. Several ticked videos are fetched
 * one at a time: bandwidth divided three ways finishes all three late rather than the first early.
 * That queue is the state here, and the Downloads screen and the notification both draw it.
 *
 * The fetching itself belongs to the platform, behind a [DownloadRunner]: on Android a foreground
 * service, on the desktop a coroutine in the app process. The runner mirrors the unfinished part to
 * the preference store as it changes, so a crash comes back to the same list. [restore] reads it
 * back paused, so a killed process does not start pulling a gigabyte again with nobody near the
 * phone.
 */
object OfflineDownloads {

    init {
        // Another profile opened (HX88): file ids are its own database's, so the last one's rows
        // mean nothing there. Its downloads were paused before the switch; the next profile's
        // queue comes back through [restore], paused.
        Accounts.onSwitch { dropRows() }
    }

    /**
     * The profile the rows in memory belong to (HX88): set by [restore], which reads that
     * profile's stored queue first; null after they were dropped and before it ran. A persist
     * writes the rows for this profile only, so a late one never writes them into the next
     * profile's queue, and none writes before the stored queue was read.
     */
    @Volatile var rowsOwner: AccountStamp? = null
        private set

    /** Counts every drop of the rows ([dropRows]): an id taken before a drop is another file after it. */
    @Volatile var rowsGeneration: Long = 0L
        private set

    /** How often each profile's database became a new one in this process; guarded by this object. */
    private val renewals = HashMap<String?, Int>()

    /**
     * Which of [folder]'s databases this is. Unlike [rowsGeneration] a switch does not change it,
     * so work that outlives a switch can tell that its file id is still the same video.
     */
    fun databaseOf(folder: String?): Int = synchronized(this) { renewals[folder] ?: 0 }

    private val _databaseChanges = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 4)

    /** Each time the open profile's database became a new one: the download runner stops what it has. */
    val databaseChanges: kotlinx.coroutines.flow.SharedFlow<Unit> = _databaseChanges

    /** For tests: the rows of a process that just started (none, no owner), without telling the runner. */
    internal fun resetForTest() {
        dropRows()
        cancelFetch = sendCancel
        playerHas = { false }
        synchronized(this) { interruptedFolders.clear() }
    }

    /** The profiles whose interrupted downloads this process has already picked up (BG-1e). */
    private val interruptedFolders = HashSet<String?>()

    /** Runs in a row that asked for bytes and got none ([DownloadBusy.kills]); guarded by this object. */
    private var kills = 0

    /** Whether this run is in [kills] already; guarded by this object. */
    private var counted = false

    /**
     * The runner is about to ask for bytes: the first time after a restore this run is counted, and
     * true says the count has to be written down now, before a request that could crash. A run that
     * only waited (mobile data, no signal) is never counted.
     */
    fun noteAsked(): Boolean = synchronized(this) {
        if (counted) return false
        counted = true
        kills = (kills + 1).coerceAtMost(DownloadBusy.MAX_KILLS)
        true
    }

    /**
     * Whether the last [restore] found downloads the system cut off, which the Downloads screen
     * explains. Set by [restore]; a test sets it.
     */
    @Volatile
    var cutOff = false

    /** A download got new bytes: true when that clears a count that has to be written down. */
    fun noteBytes(): Boolean = synchronized(this) { (kills > 0).also { kills = 0 } }

    /**
     * The rows the system stopped, not the viewer (a kill, the foreground service's time running
     * out): to be resumed once the app is on screen with their profile open (BG-1e).
     */
    fun takeInterrupted(): List<Int> = synchronized(this) {
        if (rowsOwner != Accounts.stamp) return@synchronized emptyList()
        ordered.filter { it.interrupted && it.stage == Stage.Paused }.map { it.fileId }
    }

    /**
     * The profile and set of rows [restore] has read the stored queue into, or null: it runs once
     * for each (HX88, review LOW). The screen that asks for it composes again with every
     * recreation of the activity, and a second run reads the stored queue as it still is, which
     * has the video the viewer just cancelled until that cancel's write lands: it came back as a
     * paused row.
     */
    private var restoredFor: Pair<AccountStamp, Long>? = null

    /** For tests: runs in [restore] after the stored queue was read and before it is merged, where a switch or a new database can land. */
    internal var afterStoredRead: (suspend () -> Unit)? = null

    /** For tests: runs in [restore] after its merge and before its write, where a switch and the next profile's restore can land. */
    internal var afterMerge: (suspend () -> Unit)? = null

    /** The rows dropped again without telling the runner, which [newDatabase] already did ([Td.renewDatabaseMarker]). */
    internal fun dropRowsQuietly() = dropRows()

    private fun dropRows() {
        synchronized(this) {
            _active.value = emptyMap()
            rowsOwner = null
            rowsGeneration++
            restoredFor = null
            kills = 0
            counted = false
            cutOff = false
        }
    }

    /**
     * The open profile's TDLib database is a new one (a sign out, a session Telegram ended): the
     * rows in memory are the old database's file ids, so they go, and the runner stops their jobs.
     * The stored queue goes on restore (its marker is the old database's).
     */
    fun newDatabase() {
        synchronized(this) { Accounts.stamp.folder.let { renewals[it] = (renewals[it] ?: 0) + 1 } }
        dropRows()
        _databaseChanges.tryEmit(Unit)
    }

    /** The set of rows a runner job was queued in ([rowsGeneration]); its row updates carry it. */
    class Rows(val generation: Long) : kotlin.coroutines.AbstractCoroutineContextElement(Key) {
        companion object Key : kotlin.coroutines.CoroutineContext.Key<Rows>
    }

    /** Runs [update] only while the rows are still the set [generation] (null: no set, always runs). */
    fun <T> ifRows(generation: Long?, update: () -> T): T? = synchronized(this) {
        if (generation != null && generation != rowsGeneration) null else update()
    }

    /**
     * The rows to persist, the profile they are for and the set of rows they are ([rowsGeneration]),
     * read together. A write that straddles a session end hands [generation] to
     * [SettingsStore.saveDownloadQueue], which drops it when the rows went meanwhile (HX88).
     */
    data class PersistSnapshot(
        val owner: AccountStamp?,
        val requests: List<DownloadRequest>,
        val generation: Long,
        val busy: DownloadBusy = DownloadBusy.NONE,
    )

    /**
     * Removes the row of [fileId] only while the rows are still the set [rows] it was queued in
     * ([ifRows]): after a switch or a new database the same id is another video, the next
     * database's own, which a skipped start must not remove.
     */
    fun forgetQueuedIn(fileId: Int, rows: Long) {
        ifRows(rows) { forget(fileId) }
    }

    /** The rows to persist and the profile they are for, read together. */
    fun persistSnapshot(): PersistSnapshot = synchronized(this) {
        val rows = ordered
        val on = rows.filter { it.busy || (it.interrupted && it.stage == Stage.Paused) }.map { it.fileId }.toSet()
        PersistSnapshot(rowsOwner, rows.map { it.request }, rowsGeneration, DownloadBusy(on, kills))
    }

    private val persistLock = Mutex()

    /**
     * Writes the queue, now, and never alongside another write of it: the rows and the profile and
     * set of rows they are, read together ([persistSnapshot]) and written under one lock (HX88).
     * - A write that lands after a switch is dropped for its owner, never written into the next
     *   profile's queue.
     * - No owner: the rows were dropped and nothing is in them yet, and an empty write then would
     *   wipe the next profile's queue before its restore.
     * - A write that straddles a session end (the rows dropped, the marker renewed) is dropped
     *   rather than tagged with the next database's marker ([SettingsStore.saveDownloadQueue]).
     *
     * The service's writer and its completion paths call this, and so does the queue model test:
     * [afterSnapshot] is its hook for what happens between the snapshot and the write. [database] is
     * the marker to tag the queue with (the store's own profile's by default); [restore] hands the
     * one it merged under, so its write is as guarded as every other. [onlyFor] is the profile and
     * set of rows the caller merged and marked: a snapshot taken under the lock that is another's
     * (a switch landed and the next profile's restore merged first) is not written, so its rows
     * are never tagged with this caller's marker.
     */
    suspend fun persistQueue(
        settings: SettingsStore,
        database: String? = DATABASE_OF_STORE,
        onlyFor: Pair<AccountStamp, Long>? = null,
        afterSnapshot: suspend () -> Unit = {},
    ) {
        persistLock.withLock {
            val (owner, queued, generation, busy) = persistSnapshot()
            afterSnapshot()
            if (owner == null) return@withLock
            if (onlyFor != null && (owner != onlyFor.first || generation != onlyFor.second)) return@withLock
            try {
                settings.saveDownloadQueue(queued, owner = owner, database = database, rowsGeneration = generation, busy = busy)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                Logger.w(TAG, "could not write the download queue", failed)
            }
        }
    }

    /** Where a video has got to, which is the only thing a row needs to know to draw itself. */
    enum class Stage {
        /** Waiting for the one ahead of it to finish. */
        Queued,

        /** Being fetched right now. */
        Running,

        /** Stopped by the viewer, or by the process dying. The bytes that landed are kept. */
        Paused,

        /**
         * Held because there is no connection, and waiting for one to come back.
         *
         * Kept apart from [Paused] because the two have opposite futures. A viewer who pressed
         * Pause has said "not now", and nothing should start it again behind their back; a phone
         * that walked into a tunnel has said nothing at all, and should pick itself up when the
         * signal does.
         */
        Offline,

        /**
         * Held because the only connection is metered and the viewer asked for Wi-Fi only. Waits
         * for Wi-Fi in exactly the way [Offline] waits for a signal.
         */
        NoWifi,

        /**
         * Held because a video is playing from the network and the line is the stream's first
         * ([DownloadYield]). Waits for the playback to end, or to stay paused long, in the way
         * [Offline] waits for a signal, and is never written to disk: a crash brings the row back
         * as [Paused] like every other, so nothing here can be left waiting for a player that is gone.
         */
        Yielding,

        /** Stopped by something that went wrong. Resumable in exactly the same way as paused. */
        Failed,

        /**
         * Fetched in full, and now being moved out of TDLib's cache into the Downloads folder.
         *
         * A rename on one drive, over as soon as it starts; a copy across drives, with its own
         * progress in [Progress.movedBytes]. When a player has the file open the move waits for it
         * to close, and [Progress.heldByPlayer] says so, because moving a file out from under a
         * player loses the video on screen and on Windows is refused outright.
         */
        Moving,
    }

    /** How far a file has come, and everything needed to ask for the rest of it again. */
    data class Progress(
        val request: DownloadRequest,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val stage: Stage,
        /** Set only when [stage] is [Stage.Failed], and then it is what the row says. */
        val failure: String? = null,
        /** Smoothed, not the last tick's delta. See [sample] for why that matters. */
        val bytesPerSecond: Long = 0,
        val sampledAtMs: Long = 0,
        /** How long the rate has been measured while running; no time left is shown before [DownloadRate.MIN_SPAN_MS]. */
        val rateSpanMs: Long = 0,
        /** When it was asked for, counting from the start of the queue: the order rows are drawn in. */
        val order: Long = 0,
        /** While [stage] is [Stage.Moving], how much of the file is in the Downloads folder so far. */
        val movedBytes: Long = 0,
        /** While [stage] is [Stage.Moving], whether the move is waiting for a player to let go. */
        val heldByPlayer: Boolean = false,
        /** While [stage] is [Stage.Paused], the system stopped it, not the viewer ([takeInterrupted]). */
        val interrupted: Boolean = false,
    ) {
        val fileId: Int get() = request.fileId
        val title: String get() = request.title

        val fraction: Float?
            get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null

        /** How far the move into Downloads has come, or null outside [Stage.Moving] or with no size. */
        val moveFraction: Float?
            get() = if (stage == Stage.Moving && totalBytes > 0) {
                (movedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
            } else {
                null
            }

        /**
         * [moveFraction] while a copy is part way: a rename (which reports the whole size at once),
         * a held move and a finished copy have no percent.
         */
        val copiedFraction: Float?
            get() = moveFraction?.takeIf { it > 0f && it < 1f }

        /** Seconds still to wait, or `null` while the rate is too slow or too new to mean anything. */
        val remainingSeconds: Long?
            get() {
                if (totalBytes <= 0 || stage != Stage.Running) return null
                return DownloadRate.etaSeconds(totalBytes - downloadedBytes, bytesPerSecond, rateSpanMs)
            }

        /**
         * Whether this will get there on its own, and therefore whether pressing download again
         * would mean anything. True of a video waiting for a signal as well as one being fetched:
         * both are going to happen without the viewer doing another thing.
         */
        val busy: Boolean
            get() = stage == Stage.Running || stage == Stage.Queued ||
                stage == Stage.Offline || stage == Stage.NoWifi || stage == Stage.Yielding ||
                stage == Stage.Moving
    }

    private val _active = MutableStateFlow<Map<Int, Progress>>(emptyMap())

    /** Keyed by TDLib file id, which is what a media row already has to hand. */
    val active: StateFlow<Map<Int, Progress>> = _active.asStateFlow()

    /**
     * What the Downloads badge on the phone, TV and desktop bars shows: the downloads being fetched
     * right now. Waiting, held (no Wi-Fi, no connection), paused and failed ones are on the page but
     * are not "downloading", so they are not counted.
     */
    fun runningCount(rows: Map<Int, Progress>): Int = rows.values.count { it.stage == Stage.Running }

    /** Oldest request first, so a queue reads top to bottom and does not reshuffle as it moves. */
    val ordered: List<Progress> get() = _active.value.values.sortedBy { it.order }

    /**
     * Whether this file is spoken for by a download rather than by a player.
     *
     * True for a paused or failed one as well, which is deliberate in both places that ask. The
     * player uses it to avoid starting a second fetch of bytes something else owns, and the browse
     * grid uses it to avoid queueing a video that is already on the list.
     */
    fun isDownloading(fileId: Int): Boolean = _active.value.containsKey(fileId)

    /** Whether a row is that message's video, under whatever file id it was listed. */
    fun holdsMessage(chatId: Long, messageId: Long): Boolean = messageId != 0L &&
        _active.value.values.any { it.request.chatId == chatId && it.request.messageId == messageId }

    /**
     * Whether a download is pulling this file's bytes right now. Narrower than [isDownloading]: a
     * paused, failed or waiting row asks TDLib for nothing, so a player that closes over one stops
     * its own fetch. Never a reason to delete anything.
     */
    fun isFetching(fileId: Int): Boolean =
        _active.value[fileId]?.stage.let { it == Stage.Running || it == Stage.Moving }

    /**
     * Stops the queue's fetch of [fileId]. TDLib has one fetch per file, so while a player has the
     * file open it is left running (the player stops it on closing). Asked again right before the
     * call, for a player that opened in between.
     */
    fun stopFetch(fileId: Int) {
        if (hasPlayer(fileId)) return
        val _ = figures.launch { if (!hasPlayer(fileId)) cancelFetch(fileId) }
    }

    /**
     * Whether a player outside [TdByteWindow] has the file open: iOS's streams, which report to
     * its ActiveStreams and open no window. Set by that platform; asked beside `isStreaming`.
     */
    @Volatile var playerHas: (Int) -> Boolean = { false }

    /** The files a player is fetching whole before it plays, once per fetch. */
    private val wholeFetches = mutableListOf<Int>()

    /**
     * Runs a player's "Download whole video first" fetch of [fileId]. It opens no window, so this is
     * how [hasPlayer] knows of it: a Pause, Cancel or Resume on that video's row leaves it alone.
     */
    suspend fun <T> playerFetching(fileId: Int, fetch: suspend () -> T): T {
        synchronized(this) { wholeFetches.add(fileId) }
        try {
            return fetch()
        } finally {
            synchronized(this) { wholeFetches.remove(fileId) }
        }
    }

    /** A player has the file open, by any way of knowing. TDLib's one fetch of it is then the player's. */
    fun hasPlayer(fileId: Int): Boolean =
        TdByteWindow.isStreaming(fileId) || playerHas(fileId) || synchronized(this) { fileId in wholeFetches }

    private val sendCancel: suspend (Int) -> Unit = { Td.cancelDownload(it) }

    /** What [stopFetch] sends to TDLib; a test puts its own in. */
    internal var cancelFetch: suspend (Int) -> Unit = sendCancel

    /**
     * Asks for a video to be kept.
     *
     * Safe to call twice: the service checks its own queue, so a second press on a row that is
     * already coming down does nothing rather than starting a second fetch of the same bytes.
     */
    fun start(runner: DownloadRunner, item: MediaItem, chatTitle: String) {
        // The screens hide Download on these, so this is the backstop for a path that forgot.
        if (!item.canBeSaved) {
            Logger.i(TAG, "Not downloading ${item.title}: its chat does not allow saving")
            return
        }
        // A video cut into byte pieces is kept as its pieces, every one, which the player joins
        // again from Downloads as it does from Telegram.
        if (item.isJoined) {
            item.pieces.filter { !isDownloading(it.fileId) }.forEach { piece ->
                start(runner, DownloadRequest.from(piece.copy(canBeSaved = item.canBeSaved), chatTitle))
            }
            return
        }
        start(runner, DownloadRequest.from(item, chatTitle))
    }

    fun start(runner: DownloadRunner, request: DownloadRequest) {
        // Guarded, because from Android 12 a foreground service may not be started while the app
        // is in the background, and this is reachable from one: a screen that was left open while
        // the phone went to sleep still has a Resume button on it. The throw is the system saying
        // no, not the app being broken, and taking the process down over it would lose the queue.
        runCatching {
            runner.download(request)
        }.onFailure {
            Logger.w(TAG, "Could not start the download service", it)
            refused(request, runner.refusal)
        }
    }

    /**
     * Writes down a download Android would not let this app start.
     *
     * A failed row is not a fix for the refusal, but it is the difference between a button that
     * appears to do nothing and a video that says what happened and offers Try again.
     */
    private fun refused(request: DownloadRequest, refusal: String) {
        val existing = _active.value[request.fileId]
        val row = existing ?: Progress(
            request = request,
            downloadedBytes = 0,
            totalBytes = request.sizeBytes,
            stage = Stage.Failed,
            order = nextOrder(),
        )
        note(row.copy(stage = Stage.Failed, failure = refusal, bytesPerSecond = 0))
    }

    /** The place a new row takes at the end of the list, when the service is not there to say. */
    fun nextOrder(): Long = (_active.value.values.maxOfOrNull { it.order } ?: -1L) + 1L

    /** Stops one download, or every one of them, and keeps the bytes that already landed. */
    fun cancel(runner: DownloadRunner, fileId: Int) = send(runner, Action.Cancel, fileId)

    /** Holds a download where it is. The partial file stays, so resuming is not starting again. */
    fun pause(runner: DownloadRunner, fileId: Int) = send(runner, Action.Pause, fileId)

    /** Puts a paused or failed download back on the end of the queue. */
    fun resume(runner: DownloadRunner, fileId: Int) {
        val request = _active.value[fileId]?.request ?: return
        start(runner, request)
    }

    /**
     * Everything that is not moving, back on the queue at once.
     *
     * The notification has room for one button, and with several videos held the honest thing for
     * it to do is the same as its "Cancel all": act on all of them rather than pick one silently.
     */
    fun pauseAll(runner: DownloadRunner) = send(runner, Action.Pause, EVERYTHING)

    fun resumeAll(runner: DownloadRunner) {
        val held = _active.value.values.filter { !it.busy }.sortedBy { it.order }
        if (held.isEmpty()) return
        held.forEach { start(runner, it.request) }
    }

    private enum class Action { Cancel, Pause }

    private fun send(runner: DownloadRunner, action: Action, fileId: Int) {
        runCatching {
            when (action) {
                Action.Cancel -> runner.cancel(fileId)
                Action.Pause -> runner.pause(fileId)
            }
        }.onFailure {
            Logger.w(TAG, "Could not reach the download service for $action", it)
            // Android would not start the service, so nobody is going to carry the press out. Both
            // of these are the viewer taking something away, and a Cancel or a Pause that visibly
            // does nothing is worse than one carried out here: the fetching has stopped either way,
            // because the service that was doing it is not running.
            val touched =
                if (fileId == EVERYTHING) _active.value.keys.toList() else listOf(fileId)
            when (action) {
                Action.Cancel -> touched.forEach(::forget)
                Action.Pause -> touched.forEach { stage(it, Stage.Paused) }
            }
            runner.saveQueue()
        }
    }

    /**
     * Brings back what an earlier run of the app was in the middle of.
     *
     * Called once at launch. Nothing is fetched: every restored video is [Stage.Paused], with
     * whatever bytes TDLib still has on disk, and it is the Downloads screen that offers to carry
     * on. Restoring them as running would mean a process the system killed for using too much
     * silently starting to use it again, with the viewer nowhere near the phone. The ones that were
     * on their way are marked [Progress.interrupted], for the runner to resume with the viewer there
     * ([takeInterrupted], BG-1e).
     *
     * Called again after each switch and sign in (HX88), and safe to call twice: it runs once for
     * each profile and set of rows ([rowsGeneration]), so a second call (the screen composing again)
     * changes nothing. Rows already in memory (a download asked before this ran) stay as they are
     * and the stored ones join them, never written over. Until it has run for the open profile
     * ([rowsOwner] null) nothing writes the queue, so a download asked early never replaces the
     * stored queue it has not read.
     *
     * @param resumes whether this platform resumes what was cut off. Without it nothing is marked,
     * so no row says it continues by itself (desktop).
     */
    suspend fun restore(
        settings: SettingsStore,
        database: String? = DATABASE_OF_STORE,
        beforeMarkers: Boolean? = null,
        resumes: Boolean = false,
    ) {
        val owner = Accounts.stamp
        val generation = rowsGeneration
        // Already read into these rows: the memory is newer than the store (a Cancel may not have
        // been written yet), so a second run would bring back what the viewer removed.
        if (synchronized(this) { restoredFor == owner to generation }) return
        // The database of the profile the rows will be, from its own folder (HX88).
        val marker = if (database == DATABASE_OF_STORE) Td.databaseMarkerFor(owner.folder) else database
        // The database could not be told: the stored queue stays as it is, unrestored and not
        // written over (the rows are nobody's, so nothing persists them), for a later start.
        if (marker == null) return
        val stored = runCatchingCancellable { settings.downloadQueueNow() }.getOrDefault(emptyList())
        // A queue of another TDLib database (Sign in again, a sign out and in, an ended session):
        // its file ids are other files now. Dropped, never offered (HX88).
        val storedFor = runCatchingCancellable { settings.downloadQueueDatabaseNow() }.getOrNull()
        val old = beforeMarkers ?: (database == DATABASE_OF_STORE && Td.databaseFromBeforeMarkers(owner.folder, marker))
        val usable = if (stored.isEmpty() || DatabaseMarker.matches(storedFor, marker, old)) stored else emptyList()
        val live = _active.value
        val busy = runCatchingCancellable { settings.downloadBusyNow() }.getOrDefault(DownloadBusy.NONE)
        var order = -usable.size.toLong()
        val restored = usable.filter { it.fileId !in live }.mapNotNull { request ->
            // A file the last run finished and recorded is not a download to offer resuming: the
            // queue is written before the work, so it outlives its own entries. One that finished
            // without a record is different: it was fetched and never moved into Downloads, and
            // Resume is what moves it.
            val availability = runCatchingCancellable { Td.localFileAvailability(request.fileId) }
                .getOrDefault(LocalFileAvailability.Missing)
            val record = runCatching { settings.downloadRecord(request.chatId, request.messageId) }.getOrNull()
            if (record?.localPath != null) return@mapNotNull null
            // The stored id may name another, whole file in this session: it is this video's only
            // when the message says so. Asked for a whole file alone, so a launch rarely waits.
            val whole = availability == LocalFileAvailability.Complete
            val proven = whole && runCatchingCancellable {
                Td.mayFetchAs(request.chatId, request.messageId, request.fileId, request.sizeBytes)
            }.getOrDefault(false)
            if (proven && record != null) return@mapNotNull null
            val fits = (!whole || proven) &&
                runCatchingCancellable { Td.fileIdFits(request.fileId, request.sizeBytes) }.getOrDefault(false)
            val done = if (fits) runCatchingCancellable { Td.localDownloadedBytes(request.fileId) }.getOrDefault(0L) else 0L
            request.fileId to Progress(
                request = request,
                downloadedBytes = done,
                totalBytes = request.sizeBytes,
                stage = Stage.Paused,
                order = order++,
            )
        }.toMap()
        afterStoredRead?.invoke()
        val merged = synchronized(this) {
            // Another profile or database opened while this read: its rows are not these.
            if (Accounts.stamp != owner || rowsGeneration != generation) return@synchronized false
            // A second restore of the same rows got here first (both passed the check above while
            // they read the store): its merge stands, and this one would bring back what the
            // viewer cancelled since.
            if (restoredFor == owner to generation) return@synchronized false
            // What is in memory now wins over what was stored under the same id.
            // Once per process and profile: a switch back never resumes what it left paused.
            val marked = if (resumes && interruptedFolders.add(owner.folder)) restored.keys.intersect(busy.ids) else emptySet()
            kills = if (marked.isEmpty()) 0 else busy.kills
            counted = false
            cutOff = marked.isNotEmpty()
            val resumable = if (kills < DownloadBusy.MAX_KILLS) marked else emptySet()
            _active.update { restored.mapValues { (id, row) -> row.copy(interrupted = id in resumable) } + it }
            rowsOwner = owner
            restoredFor = owner to generation
            true
        }
        if (!merged) return
        // Through the one write path: under the lock, from the rows as they are now, and dropped when
        // they went meanwhile (a switch or a session end after the merge).
        afterMerge?.invoke()
        persistQueue(settings, database = marker, onlyFor = owner to generation)
        // Apart, so a launch or a press on a notification never waits for Telegram's answers.
        val _ = figures.launch { measureRestored(owner, generation, restored.values.filter { it.downloadedBytes == 0L }) }
    }

    /** A test's place to act between a measured row being read and written. */
    internal var beforeMeasuredWrite: (() -> Unit)? = null

    private val figures = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * What is on disk of restored rows whose stored id TDLib does not know in this run: a part file
     * is there all the same, and the row read "0 MB" until Resume. The message gives the file's id
     * in this run, and with it the figure. The row keeps its stored id, which Resume moves.
     */
    private suspend fun measureRestored(owner: AccountStamp, generation: Long, rows: List<Progress>) {
        if (rows.isEmpty() || Td.sessionFor(owner) == null) return
        for (row in rows) {
            val request = row.request
            val done = runCatchingCancellable {
                val fileId = Td.provenFileId(request.chatId, request.messageId, request.fileId, request.sizeBytes)
                if (fileId == null) 0L else Td.localDownloadedBytes(fileId)
            }.logFailure("OfflineDownloads", "measure a restored row").getOrDefault(0L)
            synchronized(this) {
                if (Accounts.stamp != owner || rowsGeneration != generation) return
                // Checked inside the update: [forget] takes no lock, and a row it removed stays gone.
                _active.update { map ->
                    val now = map[request.fileId]
                    beforeMeasuredWrite?.invoke()
                    if (done > 0 && now != null && now.request == request && now.downloadedBytes == 0L) {
                        map + (request.fileId to now.copy(downloadedBytes = done))
                    } else {
                        map
                    }
                }
            }
        }
    }

    /**
     * Deletes what a removed unfinished row had fetched, so cancelling leaves no part file with
     * nothing naming it. Only the proven file ([Td.provenFileId]): the row's stored id can name
     * another download's part file now, and with no proof the sweep takes the leftovers later. A
     * file that is also the recently played video is left to that, and so is one a finished
     * download still lives in ([inFinishedDownload]).
     *
     * @return whether the bytes went.
     */
    suspend fun deletePart(settings: SettingsStore, request: DownloadRequest): Boolean {
        val owner = Accounts.stamp
        val fileId = Td.provenFileId(request.chatId, request.messageId, request.fileId, request.sizeBytes)
            ?: return false
        // Another video's row is on this file: its bytes are not this row's to take.
        if (_active.value[fileId]?.request?.sameVideo(request) == false) return false
        // After the lookup, which suspends (HX88).
        if (owner != Accounts.stamp || !OwnedSessions.mayAct(owner)) return false
        val message = request.chatId to request.messageId
        // Another video's row holds that file now.
        if (active.value[fileId]?.request?.let { it.chatId to it.messageId != message } == true) return false
        // A player has it open: its fetch and its bytes are not to be touched.
        if (hasPlayer(fileId)) return false
        Td.cancelDownload(fileId)
        val cached = runCatchingCancellable { settings.cachedVideosNow() }.getOrNull() ?: return false
        if (cached.any { it.fileId == fileId || it.chatId to it.messageId == message }) return false
        if (inFinishedDownload(settings, fileId, request)) return false
        if (hasPlayer(fileId)) return false
        Td.deleteFile(fileId, "an unfinished download was removed by the viewer")
        return Td.localDownloadedBytes(fileId) <= 0
    }

    /**
     * Whether a finished download may be [fileId]: this message's own record, or one from before
     * the Downloads folder, still TDLib's file (one video forwarded into two chats is one file).
     * A record that cannot be proven holds a file of its size, and an unreadable history holds all.
     * Not [keptFiles]: it counts the queue, where this row may still be.
     */
    private suspend fun inFinishedDownload(settings: SettingsStore, fileId: Int, request: DownloadRequest): Boolean {
        val history = runCatchingCancellable { settings.downloadHistory.first() }.getOrNull() ?: return true
        val old = history.filter { it.localPath == null }
        if (old.any { it.chatId == request.chatId && it.messageId == request.messageId }) return true
        // All at once: an unanswered question costs its time limit once, not once a row.
        return coroutineScope {
            old.map { record ->
                async {
                    val proven = runCatchingCancellable {
                        Td.provenFileId(record.chatId, record.messageId, record.fileId, record.sizeBytes)
                    }.getOrNull()
                    when {
                        record.fileId == fileId || proven == fileId -> true
                        proven != null -> false
                        else -> record.sizeBytes <= 0 || request.sizeBytes <= 0 || record.sizeBytes == request.sizeBytes
                    }
                }
            }.awaitAll().any { it }
        }
    }

    // ---- called by the runner ---------------------------------------------------------------

    /**
     * All of these go through [MutableStateFlow.update] rather than assigning `.value`.
     *
     * `value = value + x` is a read and then a write, and the writers here genuinely overlap: the
     * per-second progress ticker on the service's scope, the block that finishes a download, the
     * network watcher, and `enqueue`/`cancel`/`pause` arriving from `onStartCommand` on the main
     * thread. A [forget] losing to a ticker's [note] built from an older snapshot leaves a row for
     * a video that is finished or cancelled, and since `stopWhenIdle` asks this map whether
     * anything is still busy, that ghost keeps the foreground service alive for the session.
     *
     * [stage] and [sample] read an entry and write a copy of it, so they take the whole
     * read-modify-write inside one `update` block rather than reading first and calling [note].
     */
    fun note(progress: Progress) {
        synchronized(this) {
            _active.update { it + (progress.fileId to progress) }
        }
    }

    /**
     * Moves one entry to another stage, leaving its figures alone. Absent ids are ignored, and with
     * [onlyFrom] a row that is in another stage by now: the check and the change are one step, so a
     * pause that got there first stands. True when the row moved.
     */
    fun stage(
        fileId: Int,
        stage: Stage,
        failure: String? = null,
        interrupted: Boolean = false,
        onlyFrom: Stage? = null,
    ): Boolean {
        var moved = false
        _active.update { map ->
            val previous = map[fileId]?.takeIf { onlyFrom == null || it.stage == onlyFrom }
            moved = previous != null
            if (previous == null) return@update map
            map + (
                fileId to previous.copy(
                    stage = stage,
                    failure = failure,
                    // A row that is not running is not arriving at any speed, and a stale figure
                    // on a paused row reads as though it were still coming down.
                    bytesPerSecond = if (stage == Stage.Running) previous.bytesPerSecond else 0,
                    sampledAtMs = if (stage == Stage.Running) previous.sampledAtMs else 0,
                    rateSpanMs = if (stage == Stage.Running) previous.rateSpanMs else 0,
                    heldByPlayer = stage == Stage.Moving && previous.heldByPlayer,
                    interrupted = interrupted,
                )
                )
        }
        return moved
    }

    /**
     * Records how far a file has come and works out how fast it is arriving.
     *
     * A rate taken straight from one tick to the next swings between nothing and double the truth,
     * because TDLib writes in bursts and a second is a short window to measure a burst in. The
     * figure kept here is exponentially smoothed towards each new sample instead, which settles
     * within a few seconds and then reads as a speed rather than as a fault. A tick that saw no
     * bytes at all is still fed in, so a stalled download falls to zero rather than freezing at
     * whatever it last managed.
     */
    fun sample(fileId: Int, downloadedBytes: Long, nowMs: Long = System.currentTimeMillis()) {
        _active.update { map ->
        val previous = map[fileId] ?: return@update map
        // A tick that arrives after the viewer pressed pause must not put the row back to running,
        // and must not report a speed for something that has stopped.
        if (previous.stage != Stage.Running) return@update map
        // A download that grows proves the line on every platform: no reconnect under it (BG-1d).
        // Not on a row's first reading, whose earlier figure was not measured by this run.
        if (previous.sampledAtMs > 0 && downloadedBytes > previous.downloadedBytes) StreamPulse.note(nowMs, Accounts.stamp)
        val elapsedMs = nowMs - previous.sampledAtMs
        val ready = previous.sampledAtMs > 0 && elapsedMs >= MIN_SAMPLE_MS
        // A clock that went back gives a negative gap: start over from this reading.
        val clockBack = previous.sampledAtMs > 0 && elapsedMs < 0
        val rate = when {
            clockBack -> 0.0
            !ready -> previous.bytesPerSecond.toDouble()
            else -> {
                val instant = ((downloadedBytes - previous.downloadedBytes) * 1000.0 / elapsedMs)
                    .coerceAtLeast(0.0)
                DownloadRate.smooth(previous.bytesPerSecond.toDouble(), instant, elapsedMs)
            }
        }
        map + (
            fileId to previous.copy(
                downloadedBytes = downloadedBytes,
                bytesPerSecond = DownloadRate.toRate(rate),
                sampledAtMs = if (ready || clockBack || previous.sampledAtMs == 0L) nowMs else previous.sampledAtMs,
                rateSpanMs = when {
                    clockBack -> 0L
                    ready -> previous.rateSpanMs + elapsedMs
                    else -> previous.rateSpanMs
                },
            )
            )
        }
    }

    /**
     * Puts a fully fetched file into [Stage.Moving], or reports how far its move has come.
     *
     * Called by the runner from the moment TDLib says the file is complete until it is in the
     * Downloads folder: once with [heldByPlayer] while a player has it open, then as the bytes
     * land. [downloadedBytes][Progress.downloadedBytes] is set to the whole size, since the
     * fetching part is over whatever the move does. Absent ids are ignored, as in [stage].
     */
    fun moving(fileId: Int, movedBytes: Long = 0, heldByPlayer: Boolean = false, of: DownloadRequest? = null) {
        _active.update { map ->
            // [of]: only that video's row, since another can hold its number by now.
            val previous = map[fileId]?.takeIf { of == null || it.request.sameVideo(of) } ?: return@update map
            val total = previous.totalBytes.takeIf { it > 0 } ?: previous.downloadedBytes
            map + (
                fileId to previous.copy(
                    stage = Stage.Moving,
                    failure = null,
                    downloadedBytes = maxOf(previous.downloadedBytes, total),
                    movedBytes = movedBytes.coerceAtLeast(0),
                    heldByPlayer = heldByPlayer,
                    bytesPerSecond = 0,
                    sampledAtMs = 0,
                    rateSpanMs = 0,
                )
                )
        }
    }

    fun forget(fileId: Int) {
        _active.update { it - fileId }
    }

    /** The row of [request]'s own video under its number, never another video's that holds it now. */
    fun rowOf(request: DownloadRequest): Progress? = _active.value[request.fileId]?.takeIf { it.request.sameVideo(request) }

    /**
     * Moves rows to new numbers in one step ([Renumbers.plan]), so none is overwritten or seen
     * missing. The first one goes to [stage] (null: stays as it is); the others keep theirs.
     * [landed]: what is on the disk under each new number.
     */
    fun renumber(moves: List<Renumber>, landed: Map<Int, Long>, stage: Stage?) {
        synchronized(this) {
            _active.update { map ->
                val moved = moves.mapIndexedNotNull { at, move ->
                    val row = map[move.old.fileId] ?: return@mapIndexedNotNull null
                    move.new.fileId to row.copy(
                        request = move.new,
                        downloadedBytes = landed[move.new.fileId] ?: 0,
                        totalBytes = move.new.sizeBytes,
                        stage = stage?.takeIf { at == 0 } ?: row.stage,
                        failure = if (at == 0 && stage != null) null else row.failure,
                        bytesPerSecond = 0,
                        sampledAtMs = 0,
                        rateSpanMs = 0,
                    )
                }
                val rest = map - moves.map { it.old.fileId }.toSet()
                // A row of the same video already there, and busy, stands.
                rest + moved.filter { rest[it.first]?.busy != true }
            }
        }
    }

    /** The file id that means "all of them", since no real file has it. */
    const val EVERYTHING = 0

    private const val TAG = "OfflineDownloads"

    /** Shorter than this and the clock, not the network, is what is being measured. */
    private const val MIN_SAMPLE_MS = 500L

}

/**
 * Whatever actually fetches the videos [OfflineDownloads] keeps track of.
 *
 * Each call may throw when the platform refuses to carry it out (Android will not start a
 * foreground service from the background, for one); [OfflineDownloads] catches that and shows the
 * row as failed or does the cancel or pause itself, so a press is never silently lost.
 */
interface DownloadRunner {
    /**
     * What a row says when this runner could not be started at all.
     *
     * The platform's to word, since only it knows why that happens and what helps: on Android it
     * is the system refusing a foreground service, and the answer is opening the app again.
     */
    val refusal: String get() = REFUSED_ANYWHERE

    /** Queues [request]. Asking for a file that is already queued or running does nothing. */
    fun download(request: DownloadRequest)

    /** Stops [fileId], or everything when it is [OfflineDownloads.EVERYTHING], keeping the bytes. */
    fun cancel(fileId: Int)

    /** Holds [fileId], or everything when it is [OfflineDownloads.EVERYTHING], where it is. */
    fun pause(fileId: Int)

    /** Writes the queue down after a cancel or pause that [OfflineDownloads] had to carry out itself. */
    fun saveQueue() = Unit

    companion object {
        /** The fallback for a runner that has nothing more particular to say. */
        val REFUSED_ANYWHERE: String get() = L.downloadsRefusedAnywhere
    }
}

/**
 * Whether [failure], a failed row's sentence, says the drive was full: the downloads' own refusals
 * and TDLib's "no space left", in the language they were written in. A row that failed for room
 * offers Free up space before Try again, which would only find the same full drive.
 */
fun isNoSpaceFailure(failure: String?): Boolean {
    if (failure.isNullOrBlank()) return false
    val mark = "\u0000"
    val stems = listOf(
        com.tmplayer.i18n.L.downloadsNoSpace(mark),
        com.tmplayer.i18n.L.downloadsNoSpaceFolder(mark),
        com.tmplayer.i18n.L.downloadsNotEnoughSpace(mark),
    ).map { it.substringBefore(mark) }.filter { it.isNotBlank() }
    return failure == com.tmplayer.i18n.L.errorsNoSpace || stems.any { failure.startsWith(it) }
}
