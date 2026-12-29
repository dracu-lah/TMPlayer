package com.tmplayer.desktop

import com.tmplayer.data.AccountOwner
import com.tmplayer.data.AccountStamp
import com.tmplayer.data.Accounts
import com.tmplayer.data.CacheShelf
import com.tmplayer.data.ChatGate
import com.tmplayer.data.Connectivity
import com.tmplayer.data.ContentProtection
import com.tmplayer.data.DiskInfo
import com.tmplayer.data.DownloadFiles
import com.tmplayer.data.DownloadRequest
import com.tmplayer.data.DownloadResults
import com.tmplayer.data.DownloadRetry
import com.tmplayer.data.DownloadRunner
import com.tmplayer.data.DownloadStamps
import com.tmplayer.data.DownloadYieldController
import com.tmplayer.data.Failures
import com.tmplayer.data.FileIdScope
import com.tmplayer.data.LocalFileAvailability
import com.tmplayer.data.NetworkStatus
import com.tmplayer.data.Notice
import com.tmplayer.data.OfflineDownloads
import com.tmplayer.data.OwnedSessions
import com.tmplayer.data.ReAsks
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.Td
import com.tmplayer.data.TelegramQualities
import com.tmplayer.data.errorMessage
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.desktop.player.ActiveStreams
import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import com.tmplayer.platform.NoTransferNotifier
import com.tmplayer.platform.TransferNotifier
import com.tmplayer.player.StreamStats
import dev.g000sha256.tdl.TdlResult
import java.io.File
import com.tmplayer.data.MoveKey
import com.tmplayer.data.Renumber
import com.tmplayer.data.Renumbers
import com.tmplayer.data.sameVideo
import com.tmplayer.data.aside
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The desktop's [DownloadRunner]: the queue is fetched by a coroutine in the app's own process.
 *
 * Android needs a foreground service so that a download outlives the app being put away; a desktop
 * app that is open is simply running, so the same queue is a scope and a list. One video at a time,
 * as on Android, for the same reason: bandwidth split three ways finishes all three late. The
 * unfinished part of the queue is written to the settings store as it changes, so the next launch
 * restores it paused through [OfflineDownloads.restore].
 *
 * A finished file does not stay in TDLib's cache, where any clean up could take it: it is moved
 * into the Downloads folder ([Stage.Moving][OfflineDownloads.Stage.Moving]), recorded in the
 * index with its new path, and TDLib is told to forget its copy. The move runs beside the queue
 * rather than in its one slot, because it may have to wait for a player to let the file go, and a
 * film being watched is no reason for the next download to sit idle.
 *
 * @param downloadsDir where finished files go for the profile on a folder name (null: the adopted
 *   one), asked each time, since a storage move changes it (HX88: the owner's own folder).
 * @param isOpen whether a player has the file open, and the move must wait.
 * @param disk free space where TDLib writes, and in the Downloads folder.
 */
class DesktopDownloadRunner(
    private val settings: SettingsStore,
    private val downloadsDir: (String?) -> File = { DesktopPaths.downloadsDirFor(it) },
    private val isOpen: (Int) -> Boolean = ActiveStreams::isOpen,
    private val cacheDisk: () -> DiskInfo = { DesktopPaths.disk() },
    private val downloadsDisk: (File) -> DiskInfo = { DiskInfo.of(it) },
    private val connectivity: Connectivity? = null,
) : DownloadRunner {

    /** How long [eraseMoves] waits for the moves; a test shortens it. */
    internal var eraseWaitMs = 5_000L

    /** For tests: runs once the file is in Downloads, before its record is written. */
    internal var beforeRecord: suspend () -> Unit = {}

    /** A move into Downloads, and what deleting its owner's downloads takes with it. */
    private class Moving(val request: DownloadRequest, val folder: String?) {
        /** The database the request's file id is an id of. */
        val database = OfflineDownloads.databaseOf(folder)

        @Volatile var job: Job? = null

        val key = MoveKey.of(folder, request)

        /** The client the request's number was proven in. */
        @Volatile var provenIn: Long? = null

        /** Where TDLib had the file, and where the move put it. */
        @Volatile var source: String? = null

        @Volatile var landed: String? = null

        @Volatile var recorded = false

        @Volatile var erased = false

        /** The viewer pressed Cancel: what the move put in Downloads goes again. */
        @Volatile var cancelled = false
    }

    /** Every move not yet over, a stopped one too: [moves] forgets those at once. Guarded by [lock]. */
    private val inFlight = mutableSetOf<Moving>()

    /** The databases whose downloads were deleted: no move of theirs starts. Guarded by [lock]. */
    private val erased = HashSet<Pair<String?, Int>>()

    /** How long a sign out that keeps downloads waits for the moves; a test shortens it. */
    internal var keepWaitMs = 30_000L

    /**
     * What one sign out of the profile on [folder] does with the moves, asked for each time it is
     * about to clear something: deleting downloads erases them, keeping them lets them finish. It
     * is bound to the database that is open now, so asking again after the renewal is harmless and
     * never marks the database the viewer signs in to next.
     */
    fun signOutMoves(folder: String?): suspend (deleteDownloads: Boolean) -> Unit {
        val database = OfflineDownloads.databaseOf(folder)
        return { delete ->
            if (delete) {
                eraseMoves(folder, database)
            } else {
                // One that is not done by then is stopped with the database ([stopForSwitch]).
                val _ = withTimeoutOrNull(keepWaitMs) { settleMoves() }
            }
        }
    }

    /**
     * Before the downloads of the profile on [folder] are deleted: its moves stop, record nothing
     * and leave neither the new file nor the one in the cache, and are waited for, at most
     * [eraseWaitMs]. One that outlasts the wait still does all of that when it ends.
     */
    private suspend fun eraseMoves(folder: String?, database: Int) {
        val doomed = synchronized(lock) {
            erased += folder to database
            inFlight.filter { it.folder == folder && it.database == database }.onEach { it.erased = true }
        }
        doomed.forEach { it.job?.cancel() }
        val _ = withTimeoutOrNull(eraseWaitMs) {
            for (move in doomed) {
                // Stopped before it asked: asked here, while the database is still its own.
                if (move.source == null && Td.stillNames(move.request, move.provenIn)) {
                    move.source = runCatchingCancellable { Td.localFilePath(move.request.fileId) }.getOrNull()
                }
            }
            doomed.forEach { it.job?.join() }
        }
        doomed.forEach { discard(it) }
        deleteUnrecorded(folder)
    }

    /**
     * A move killed between its rename and its record left a file no record names: it goes with
     * the downloads, proven ours as Android proves it (a queued video's name and exact size,
     * recorded by no profile). The stored queue is the open profile's, so no other is looked at.
     */
    private suspend fun deleteUnrecorded(folder: String?) = withContext(Dispatchers.IO) {
        if (folder != Accounts.stamp.folder) return@withContext
        val _ = runCatchingCancellable {
            val dir = downloadsDir(folder)
            val recorded = settings.downloadPathsOfEveryProfileNow()
            val found = mutableListOf<File>()
            for (request in settings.downloadQueueNow().distinctBy { it.chatId to it.messageId }) {
                if (settings.downloadRecord(request.chatId, request.messageId)?.localPath != null) continue
                val name = DownloadFiles.safeName(request.title, request.fileName)
                // One file each: two videos of one name and size take "name" and "name (2)".
                DownloadFiles.unrecorded(dir, name, request.sizeBytes, recorded + found.map { it.absolutePath })?.let(found::add)
            }
            found.forEach { if (!it.delete()) Logger.w(TAG, "An unrecorded download could not be deleted") }
        }.logFailure("DesktopDownloads", "deleteUnrecorded")
    }

    /**
     * Takes away what a stopped move left: the file it landed, and for an erased one the copy in
     * the cache too (a cancelled one leaves that to the cache rules). The record goes with them,
     * unless a cancelled file would not be deleted and so should stay listed.
     */
    private suspend fun discard(move: Moving) = withContext(NonCancellable + Dispatchers.IO) {
        var gone = true
        for (path in listOfNotNull(move.landed, move.source.takeIf { move.erased })) {
            val file = File(path)
            if (file.exists() && !file.delete()) {
                gone = false
                Logger.w(TAG, "A stopped move's file could not be deleted")
            }
        }
        if (move.recorded && (gone || move.erased)) {
            withContext(com.tmplayer.data.AccountAddress(move.folder)) {
                val _ = runCatchingCancellable { settings.forgetDownload(move.request.chatId, move.request.messageId) }.logFailure("DesktopDownloads", "forgetDownload")
            }
        }
    }

    /** Puts a held row back on the queue in its place. */
    private fun requeue(fileId: Int) {
        synchronized(lock) {
            if (!requests.containsKey(fileId)) {
                OfflineDownloads.active.value[fileId]?.let { requests[fileId] = it.request } ?: return
            }
            if (running.containsKey(fileId) || waiting.contains(fileId)) return
            waiting.addLast(fileId)
        }
        OfflineDownloads.stage(fileId, OfflineDownloads.Stage.Queued)
        pump()
    }

    /** The network is known to be down, so a stop is a wait rather than a failure. */
    private fun offline(): Boolean = connectivity?.status?.value == NetworkStatus.Offline

    /** Where progress and completion are shown outside the window. Set once the window exists. */
    @Volatile
    var notifier: TransferNotifier = NoTransferNotifier

    /** A download that reached the Downloads folder, for the window's own toast. */
    data class Finished(val title: String, val file: File)

    private val _finished = MutableSharedFlow<Finished>(extraBufferCapacity = 8)

    /** Every download as it lands in the Downloads folder. */
    val finished: SharedFlow<Finished> = _finished.asSharedFlow()

    private val _pausedAtLaunch = kotlinx.coroutines.flow.MutableStateFlow(0)

    /**
     * How many downloads a restore brought back paused and nobody has been told about yet (WP-46):
     * the window says "3 downloads were paused" with a Resume, then calls [noticeShown].
     */
    val pausedAtLaunch: kotlinx.coroutines.flow.StateFlow<Int> = _pausedAtLaunch

    fun noticeShown() {
        _pausedAtLaunch.value = 0
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.tmplayer.platform.JobFailures.handler("DesktopDownloads"))
    /**
     * Guards the queue's own maps. Locks are only ever taken in this order: [lock], then
     * [OfflineDownloads]' own (`ifRows`, `databaseOf`). Never [lock] inside an `ifRows` or
     * `ownRows` block, and neither is held while Telegram or the disk is waited for.
     */
    private val lock = Any()

    /**
     * The profile each request was asked under and the rows it was queued in (HX88, review LOW 2),
     * taken when it is queued: a request asked before a switch never starts in the next profile,
     * whose database knows nothing of its file id. Guarded by [lock].
     */
    private val stamps = DownloadStamps()

    /** What a job of [id] runs as: its profile, and the set of rows it was queued in. Call under [lock]. */
    private fun ownerOf(id: Int) = AccountOwner(stamps.of(id)) + OfflineDownloads.Rows(stamps.rowsOf(id))

    /** A row update of a job: dropped once the rows it was queued in are gone (a switch, a sign out, an ended session). */
    private suspend inline fun ownRows(crossinline update: () -> Unit) {
        val rows = kotlinx.coroutines.currentCoroutineContext()[OfflineDownloads.Rows]?.generation
        OfflineDownloads.ifRows(rows) { update() }
    }

    /**
     * A call to the notifier as the work of the running job's profile (HX88, review P5): a transfer
     * begun, or a result never begun, belongs to it, not to the profile open by then.
     */
    private suspend inline fun asOwner(crossinline call: () -> Unit) {
        val owner = kotlinx.coroutines.currentCoroutineContext()[AccountOwner]?.stamp
        notifyAs(owner) { call() }
    }

    /**
     * Runs a call to [notifier] as the work of a profile; the desktop sets it to
     * `ProfileOutside.asOwner` with its notifier (this file is compiled for iOS too, which has no
     * such notifier, so it is not named here).
     */
    @Volatile
    var notifyAs: (AccountStamp?, () -> Unit) -> Unit = { _, call -> call() }

    /** The profile the running job works for; the open one for work with no owner. */
    private suspend fun ownerNow(): AccountStamp = kotlinx.coroutines.currentCoroutineContext()[AccountOwner]?.stamp ?: Accounts.stamp

    private val requests = mutableMapOf<Int, DownloadRequest>()
    private val waiting = ArrayDeque<Int>()
    private val running = mutableMapOf<Int, Job>()

    /** A press that found the fetch of its failed row still ending, made again once it has. Guarded by [lock]. */
    private val pressedAgain = HashMap<Int, DownloadRequest>()

    /** Moves into the Downloads folder in flight, beside the queue. */
    private val moves = mutableMapOf<MoveKey, Job>()

    /** Which rows' messages were asked about again, and in which client. See [resourceAndRequeue]. */
    private val reAsks = ReAsks()

    /** File ids whose message could not say which of its files the row is of: Try again cannot help. */
    private val unproven = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    private var arrivals = 0L

    /**
     * Steps downloads aside for a video playing from the network ([DownloadYield]). Held rows are
     * in memory only, so a crash restores them paused like every other, never waiting for a
     * player that is gone.
     */
    private val yielding = DownloadYieldController(
        scope = scope,
        enabled = settings.pauseDownloadsWhilePlaying,
        hold = ::holdForPlayback,
        release = ::releaseFromPlayback,
    )

    init {
        yielding.start()
        followProfiles()
        // A download that stopped because the network did waits rather than failing, and goes
        // back on the queue by itself when the network returns: nobody asked for it to stop.
        connectivity?.let { net ->
            scope.launch {
                net.status.collect { status ->
                    if (status == NetworkStatus.Online) {
                        OfflineDownloads.ordered.filter { it.stage == OfflineDownloads.Stage.Offline }.forEach { requeue(it.fileId) }
                    }
                }
            }
        }
    }

    /**
     * A switch (HX88): the jobs of the profile left stop where they are (their queue is written for
     * the profile that asked) and what is in memory belongs to a database that is closed now.
     * Nothing of it is started, finished or written in the next one. A new database of the same
     * profile (a sign out, an ended session) does the same.
     */
    private fun followProfiles() {
        scope.launch { Accounts.activeFolder.drop(1).collect { stopForSwitch() } }
        scope.launch { OfflineDownloads.databaseChanges.collect { stopForSwitch() } }
    }

    private fun stopForSwitch() {
        val (jobs, ids) = synchronized(lock) {
            val all = running.values.toList() + moves.values.toList()
            val ids = (running.keys + inFlight.map { it.request.fileId } + waiting).toSet()
            running.clear()
            moves.clear()
            waiting.clear()
            requests.clear()
            pressedAgain.clear()
            stamps.clear()
            all to ids
        }
        // The ids asked about again were the last database's: the next one may need its own asked.
        reAsks.clear()
        unproven.clear()
        jobs.forEach { it.cancel() }
        ids.forEach {
            notifier.cancel(it.toLong())
            notifier.cancel(moveId(it))
        }
        if (jobs.isNotEmpty()) Logger.i(TAG, "A profile switch: ${jobs.size} download(s) of the last profile stopped")
    }

    override fun download(asked: DownloadRequest) {
        if (!makeWay(asked)) return
        val known = OfflineDownloads.active.value[asked.fileId]
        // Pressing Download again on a row that knows it is the upload does not forget it.
        val request = if (known?.request?.let { it.ofUpload && it.chatId == asked.chatId && it.messageId == asked.messageId && it.sizeBytes == asked.sizeBytes } == true) {
            asked.copy(ofUpload = true)
        } else {
            asked
        }
        // Already coming down or already waiting: pressing download twice is not two downloads.
        if (known != null && known.busy) return
        // Started again by hand: the viewer's decision, which carries on beside a playing video.
        if (known != null) yielding.exempt(request.fileId)
        synchronized(lock) {
            adoptExistingQueue()
            if (waiting.contains(request.fileId)) return
            if (running.containsKey(request.fileId)) {
                pressedAgain[request.fileId] = request
                return
            }
            requests[request.fileId] = request
            // The profile and the rows it is asked in, now, not when the queue reaches it.
            stamps.queued(request.fileId)
            waiting.addLast(request.fileId)
            // The row says Queued before the lock goes: a pump on another thread drops an id whose row reads Failed.
            OfflineDownloads.note(
                OfflineDownloads.Progress(
                    request = request,
                    downloadedBytes = known?.downloadedBytes ?: 0,
                    totalBytes = request.sizeBytes,
                    stage = OfflineDownloads.Stage.Queued,
                    order = known?.order ?: arrivals++,
                ),
            )
        }
        persist()
        pump()
    }

    /**
     * Clears the way for a press of [request], false when there is nothing to add. A row of
     * another video still holding its number is moved aside ([aside]), unless that row is at work
     * or the number is shown to be its own too (one file posted twice). A row of this video moved
     * aside earlier is on its way already, or goes in favour of this press.
     */
    private fun makeWay(request: DownloadRequest): Boolean {
        synchronized(lock) {
            adoptExistingQueue()
            val rows = OfflineDownloads.active.value
            val earlier = rows.values.firstOrNull {
                it.fileId < 0 && it.fileId != request.fileId && it.request.sameVideo(request)
            }
            if (earlier != null && (earlier.busy || atWork(earlier.request))) return false
            val holder = rows[request.fileId]?.request?.takeIf { !it.sameVideo(request) }
            // Nothing is forgotten before the way is known to be free: the earlier row would be lost.
            if (holder != null && (atWork(holder) || Td.knownToName(holder))) return false
            if (earlier != null) {
                requests.remove(earlier.fileId)
                stamps.forget(earlier.fileId)
                OfflineDownloads.forget(earlier.fileId)
            }
            if (holder == null) return true
            val moved = holder.aside { it in rows }
            requests.remove(holder.fileId)
            stamps.forget(holder.fileId)
            requests[moved.fileId] = moved
            stamps.queued(moved.fileId)
            val queued = waiting.map { if (it == holder.fileId) moved.fileId else it }
            waiting.clear()
            waiting.addAll(queued)
            reAsks.unanswered(moved.fileId)
            val landed = rows.getValue(holder.fileId).downloadedBytes
            OfflineDownloads.renumber(listOf(Renumber(holder, moved)), mapOf(moved.fileId to landed), stage = null)
            notifier.cancel(holder.fileId.toLong())
        }
        return true
    }

    /** Stops the named downloads where they are, keeping the bytes, and says why on their rows. */
    private fun holdForPlayback(ids: List<Int>) {
        val jobs = ArrayList<Job>()
        val held = ArrayList<Int>()
        synchronized(lock) {
            for (id in ids) {
                val stage = OfflineDownloads.active.value[id]?.stage
                if (stage != OfflineDownloads.Stage.Running && stage != OfflineDownloads.Stage.Queued) continue
                waiting.remove(id)
                running.remove(id)?.let { jobs.add(it) }
                held.add(id)
            }
        }
        if (held.isEmpty()) return
        // The rows first, so a fetch that notices it was cancelled finds a row that is not its to
        // write over.
        held.forEach { OfflineDownloads.stage(it, OfflineDownloads.Stage.Yielding) }
        jobs.forEach { it.cancel() }
        held.forEach {
            OfflineDownloads.stopFetch(it)
            notifier.cancel(it.toLong())
        }
        pump()
    }

    /** The video is over, or paused for long: the held rows go back on the queue in their order. */
    private fun releaseFromPlayback(ids: List<Int>) {
        ids.mapNotNull { OfflineDownloads.active.value[it] }
            .filter { it.stage == OfflineDownloads.Stage.Yielding }
            .sortedBy { it.order }
            .forEach { row ->
                // Still no network: waiting for that instead, and the network's own watcher puts it back.
                if (offline()) OfflineDownloads.stage(row.fileId, OfflineDownloads.Stage.Offline) else requeue(row.fileId)
            }
    }

    override fun cancel(fileId: Int) {
        idsFor(fileId).forEach { id ->
            val row = OfflineDownloads.active.value[id]?.request
            val (job, move) = synchronized(lock) {
                requests.remove(id)
                waiting.remove(id)
                val open = Accounts.stamp.folder
                // The same message too: a new client numbers its files afresh, so another video
                // can hold this row's number, and its move and file are not this Cancel's.
                val its = inFlight.filter {
                    it.folder == open && it.database == OfflineDownloads.databaseOf(open) &&
                        row != null && it.request.sameVideo(row)
                }
                its.forEach { it.cancelled = true }
                val move = its.firstNotNullOfOrNull { moves.remove(it.key) }
                // Under the lock: a row being given a new number meanwhile is not left behind.
                OfflineDownloads.forget(id)
                running.remove(id) to move
            }
            job?.cancel()
            // A move cancelled part way removes its part file and leaves the cache copy alone.
            move?.cancel()
            notifier.cancel(id.toLong())
            notifier.cancel(moveId(id))
            OfflineDownloads.stopFetch(id)
        }
        persist()
        pump()
    }

    /** TDLib has no pause: a cancellation that keeps the bytes, and a later fetch carries on. */
    override fun pause(fileId: Int) {
        // A move is not paused: it is a rename, or a copy that is over in moments, and a half moved
        // file is the one state worth never leaving behind.
        idsFor(fileId).filter {
            val row = OfflineDownloads.active.value[it]
            row?.busy == true && row.stage != OfflineDownloads.Stage.Moving
        }.forEach { id ->
            val job = synchronized(lock) {
                waiting.remove(id)
                running.remove(id)
            }
            job?.cancel()
            OfflineDownloads.stopFetch(id)
            notifier.cancel(id.toLong())
            OfflineDownloads.stage(id, OfflineDownloads.Stage.Paused)
        }
        persist()
        pump()
    }

    /**
     * Brings back what an earlier run left: [OfflineDownloads.restore] for the unfinished part,
     * paused, and then the move for every video the last run finished fetching but had not got
     * into Downloads when it ended. Restore brings those back paused like the rest; a move needs no
     * connection and fetches nothing, so it is carried on at once rather than left for a Resume
     * nobody would think to press on a finished video.
     */
    suspend fun restore() {
        OfflineDownloads.restore(settings)
        var moved = 0
        val held = OfflineDownloads.ordered.count { !it.busy }
        for (row in OfflineDownloads.ordered) {
            if (row.busy) continue
            if (runCatchingCancellable { Td.localFileAvailability(row.fileId) }.getOrNull() == LocalFileAvailability.Complete &&
                runCatchingCancellable {
                    Td.mayFetchAs(row.request.chatId, row.request.messageId, row.fileId, row.request.sizeBytes)
                }.getOrDefault(false)
            ) {
                OfflineDownloads.resume(this, row.fileId)
                moved++
            }
        }
        // What is left paused is what the viewer is told about, once, with a Resume in the notice
        // (the finished ones above are carried on, not paused).
        _pausedAtLaunch.value = (held - moved).coerceAtLeast(0)
    }

    private fun idsFor(fileId: Int): List<Int> =
        if (fileId == OfflineDownloads.EVERYTHING) OfflineDownloads.active.value.keys.toList() else listOf(fileId)

    /** Takes on rows a restored queue left behind, so their order survives a resume. */
    private fun adoptExistingQueue() {
        for (progress in OfflineDownloads.ordered) {
            val _ = requests.getOrPut(progress.fileId) { progress.request }
            arrivals = maxOf(arrivals, progress.order + 1)
        }
    }

    private fun pump() {
        while (true) {
            synchronized(lock) {
                if (running.size >= MAX_PARALLEL) return
                val id = waiting.removeFirstOrNull() ?: return
                // An id with no request behind it would otherwise sit reading "Queued" for ever.
                val request = requests[id] ?: run {
                    OfflineDownloads.forget(id)
                    return@synchronized
                }
                // Asked under another profile or database than the open one: its file id means
                // nothing here, so it never starts. It is that profile's paused row again there.
                if (!stamps.startable(id)) {
                    requests.remove(id)
                    stamps.forget(id)
                    return@synchronized
                }
                // Said before the job exists: a fetch that is refused at once writes its failure only
                // over a Running row, and a Pause pressed from here on must not be written over.
                OfflineDownloads.stage(id, OfflineDownloads.Stage.Running)
                // As the work of the profile it was asked under (HX88): its writes never land in another.
                val job = scope.launch(ownerOf(id)) { fetch(request) }
                running[id] = job
                job.invokeOnCompletion {
                    // Its own entry only: a row given this number meanwhile has its own job.
                    // One step with the replay, so that no Cancel lands in between.
                    synchronized(lock) {
                        if (running[id] === job) running.remove(id)
                        val again = pressedAgain.remove(id)
                        if (again != null && OfflineDownloads.rowOf(again)?.stage == OfflineDownloads.Stage.Failed) download(again)
                    }
                    pump()
                }
            }
        }
    }

    private suspend fun fetch(request: DownloadRequest) = coroutineScope {
        // Only for a file proven to be this video: a stored id can name a whole thumbnail now.
        val wholeIn = FileIdScope.generation
        if (Td.localFileAvailability(request.fileId) == LocalFileAvailability.Complete &&
            Td.mayFetchAs(request.chatId, request.messageId, request.fileId, request.sizeBytes)
        ) {
            withContext(NonCancellable) { startMove(request, kotlinx.coroutines.currentCoroutineContext(), wholeIn) }
            return@coroutineScope
        }

        // Room is checked before the request goes out: TDLib's own answer to a full disk is a
        // message written for a developer, and it arrives after most of the data has been spent.
        // A disk that reads as no size at all could not be measured, and is let through; one that
        // was measured and has nothing free is not.
        val landedAlready = Td.localDownloadedBytes(request.fileId)
        // A row moved aside asks for its number first: what it has is not known until then.
        val stillToCome = if (request.fileId < 0) 0 else (request.sizeBytes - landedAlready).coerceAtLeast(0)
        val disk = cacheDisk()
        if (stillToCome > 0 && disk.totalBytes > 0 && disk.freeBytes < stillToCome + CacheShelf.HEADROOM_BYTES) {
            val short = stillToCome + CacheShelf.HEADROOM_BYTES - disk.freeBytes
            withContext(NonCancellable) {
                fail(request, landedAlready, L.downloadsNoSpace(StreamStats.formatBytes(short)))
            }
            return@coroutineScope
        }

        // The client of the profile the download was queued under (HX88), never the next one's.
        suspend fun line() = if (offline()) null else Td.sessionFor(ownerNow(), CONNECT_WAIT_MS)
        suspend fun noLine() = withContext(NonCancellable) {
            if (offline()) {
                hold(request)
            } else {
                fail(request, Td.localDownloadedBytes(request.fileId), Failures.OFFLINE)
            }
        }
        var session = line() ?: return@coroutineScope noLine()

        // TDLib will not fetch a file it cannot trace back to a message it has seen this session,
        // and a file id only means anything to the client that issued it: a queue restored from an
        // earlier run holds ids in exactly that state. Asking for the message again hands back a
        // current id. Once per id and client ([ReAsks]).
        // Cancellable, as every ask: a Pause or Cancel while Telegram does not answer ends it here.
        if (resourceAndRequeue(request) == Resource.Moved) return@coroutineScope
        // Unproven and the message gave no other id: nothing is fetched or moved under it.
        suspend fun refuseUnproven() = withContext(NonCancellable) {
            Logger.w(TAG, "A download's file could not be checked; nothing fetched")
            if (offline()) {
                hold(request)
            } else {
                val text = if (request.fileId in unproven) L.downloadsCannotResume else FAILED_TEXT
                fail(request, 0, com.tmplayer.data.GoneVideos.failureText(request.chatId, request.messageId) ?: text)
            }
        }
        if (!Td.mayFetchAs(request.chatId, request.messageId, request.fileId, request.sizeBytes)) {
            return@coroutineScope refuseUnproven()
        }
        // The client the number was last checked in: another one numbers its files afresh.
        var checkedIn = session.generation

        asOwner { notifier.begin(request.fileId.toLong(), TransferNotifier.Kind.Download, request.title) }
        val ticker = launch {
            while (isActive) {
                delay(PROGRESS_INTERVAL_MS)
                // A new client's file under the old number may be another video.
                if (FileIdScope.generation != checkedIn) continue
                val done = Td.localDownloadedBytes(request.fileId)
                ownRows { OfflineDownloads.sample(request.fileId, done) }
                val rate = OfflineDownloads.active.value[request.fileId]?.bytesPerSecond?.takeIf { it > 0 }
                notifier.progress(request.fileId.toLong(), done, request.sizeBytes.takeIf { it > 0 }, rate)
            }
        }

        var error: String? = null
        // TDLib allows one synchronous request per file: the player asking for the same video from
        // a seek position replaces this one. That is somebody else's request arriving, not this
        // download failing, so the request is made again.
        var takeovers = 0
        // A download TDLib already runs for this file, from a player now closed, would ignore the
        // offset below ([DownloadRequest.FETCH_FROM]): cancelled first, the bytes stay on disk.
        var anothers = true
        // A failure that passes by itself (a client closed under the request) is asked again.
        val retry = DownloadRetry()
        while (true) {
            // While a player streams this file the download is the player's, and the row says it
            // waits: taking it back would starve the reads, and a pause could then lose parts.
            if (OfflineDownloads.hasPlayer(request.fileId)) {
                anothers = true
                while (OfflineDownloads.hasPlayer(request.fileId)) {
                    ownRows { OfflineDownloads.stage(request.fileId, OfflineDownloads.Stage.Yielding, onlyFrom = OfflineDownloads.Stage.Running) }
                    delay(TAKEOVER_BACKOFF_MS)
                }
                ownRows {
                    OfflineDownloads.stage(request.fileId, OfflineDownloads.Stage.Running, onlyFrom = OfflineDownloads.Stage.Yielding)
                    OfflineDownloads.stage(request.fileId, OfflineDownloads.Stage.Running, onlyFrom = OfflineDownloads.Stage.Offline)
                }
            }
            if (!session.isCurrent()) {
                session = line() ?: run {
                    ticker.cancel()
                    return@coroutineScope noLine()
                }
            }
            if (session.generation != checkedIn) {
                checkedIn = session.generation
                anothers = true
                if (resourceAndRequeue(request) == Resource.Moved) {
                    ticker.cancel()
                    return@coroutineScope
                }
                if (!Td.mayFetchAs(request.chatId, request.messageId, request.fileId, request.sizeBytes)) {
                    ticker.cancel()
                    return@coroutineScope refuseUnproven()
                }
            }
            if (anothers) {
                anothers = false
                val _ = runCatchingCancellable { session.client.cancelDownloadFile(request.fileId, onlyIfPending = false) }
                    .logFailure(TAG, "cancelDownloadFile")
            }
            val result = runCatchingCancellable {
                session.client.downloadFile(
                    fileId = request.fileId,
                    priority = DOWNLOAD_PRIORITY,
                    offset = DownloadRequest.FETCH_FROM,
                    limit = 0,
                    synchronous = true,
                )
            }
            (result.exceptionOrNull() as? CancellationException)?.let { throw it }
            error = result.exceptionOrNull()?.message ?: result.getOrNull()?.errorMessage
            val failed = error ?: break
            if (Td.localFileAvailability(request.fileId) == LocalFileAvailability.Complete) {
                error = null
                break
            }
            if (failed.contains(TAKEN_OVER, ignoreCase = true)) {
                if (++takeovers >= MAX_TAKEOVERS) break
                delay(TAKEOVER_BACKOFF_MS)
                continue
            }
            // The id went stale while this waited its turn, or Telegram's file reference expired
            // under it. Both are answered by asking for the message again rather than by a red
            // row: the same number with a fresh reference is asked for once more.
            if (Failures.needsFreshFileReference(failed)) {
                val outcome = resourceAndRequeue(request, force = true)
                if (outcome == Resource.Moved) {
                    ticker.cancel()
                    return@coroutineScope
                }
                if (outcome == Resource.No) break
                ensureActive()
                continue
            }
            if (offline()) break
            val code = (result.getOrNull() as? TdlResult.Failure)?.code ?: 0
            delay(retry.nextWaitMs(code, failed, Td.localDownloadedBytes(request.fileId)) ?: break)
            session = line() ?: run {
                ticker.cancel()
                return@coroutineScope noLine()
            }
        }
        ticker.cancel()

        withContext(NonCancellable) {
            // Asked again: a client made anew under the request numbers its files afresh.
            val provenIn = FileIdScope.generation
            val complete = Td.localFileAvailability(request.fileId) == LocalFileAvailability.Complete &&
                Td.mayFetchAs(request.chatId, request.messageId, request.fileId, request.sizeBytes)
            if (error == null && complete) {
                notifier.cancel(request.fileId.toLong())
                startMove(request, kotlinx.coroutines.currentCoroutineContext(), provenIn)
            } else if (offline()) {
                hold(request)
            } else {
                Logger.w(TAG, "Download of ${request.title} did not finish: ${error ?: "incomplete"}")
                fail(
                    request,
                    Td.localDownloadedBytes(request.fileId),
                    // Gone from its chat (HX21): that, not TDLib's word for a file it lost.
                    com.tmplayer.data.GoneVideos.failureText(request.chatId, request.messageId)
                        ?: error?.let(Failures::humanise) ?: FAILED_TEXT,
                )
            }
        }
    }

    /**
     * Asks Telegram for the video's message again and moves the row onto the id it hands back,
     * at the head of the queue so it keeps its turn. [Resource.Moved] when the row moved, which
     * means this fetch is over; [Resource.Same] when the message answered with the id the row has;
     * [Resource.No] when nothing was asked or the message could not be reached, and the fetch
     * carries on with the id it has. [force]: Telegram refused the number just now.
     */
    private suspend fun resourceAndRequeue(request: DownloadRequest, force: Boolean = false): Resource {
        if (request.chatId == 0L || request.messageId == 0L) return Resource.No
        if (!OwnedSessions.mayAct(ownerNow())) return Resource.No
        val generation = FileIdScope.generation
        if (!reAsks.claim(request.fileId, request.chatId, request.messageId, generation, force)) return Resource.No
        return try {
            reSource(request, generation)
        } catch (stopped: CancellationException) {
            // Paused or cancelled while asking: nothing was answered, so Resume asks again.
            reAsks.unanswered(request.fileId)
            throw stopped
        }
    }

    private suspend fun reSource(request: DownloadRequest, generation: Long): Resource {
        val fresh = runCatchingCancellable { Td.refreshMedia(request.chatId, request.messageId) }.getOrNull()
        // No answer is no verdict: Try again asks once more.
        if (fresh == null) {
            reAsks.unanswered(request.fileId)
            return Resource.No
        }
        // The file the row was of: a lighter copy stays that copy.
        // Not proven (a copy of unknown size): the row stays on its id, to be refused with any part
        // file kept. After a restart 0 bytes under that id does not say the row had none.
        // The upload is known only from the row's own mark, never from its type: the player's list
        // picker keeps the copy that plays (its id, type video/mp4), and a list's tile downloads
        // what it kept.
        val moved = TelegramQualities.resumed(request, fresh)
        if (moved == null) {
            unproven.add(request.fileId)
            return Resource.No
        }
        val id = moved.fileId
        if (id == request.fileId) {
            // Written down while the number is this session's: after a restart it says nothing.
            if (moved.ofUpload != request.ofUpload) markAsUpload(request)
            return Resource.Same
        }
        val plan = Renumbers.plan(
            Renumber(request, moved),
            rowAt = { OfflineDownloads.active.value[it]?.request },
            fresh = { holder ->
                if (atWork(holder)) {
                    null
                } else {
                    // Gone from its chat, or no answer: out of the way, to ask again at its turn.
                    runCatchingCancellable { Td.refreshMedia(holder.chatId, holder.messageId) }.getOrNull()
                        ?.let { TelegramQualities.resumed(holder, it) }
                        ?: holder.aside { it in OfflineDownloads.active.value }
                }
            },
        )
        // A row holding the new number cannot move: both stay as they are, to be asked again.
        if (plan == null) {
            Logger.w(TAG, "A download's new file number is held by another row; left as it is")
            reAsks.unanswered(request.fileId)
            return Resource.No
        }
        val landed = plan.associate {
            it.new.fileId to if (it.new.fileId < 0) {
                OfflineDownloads.rowOf(it.old)?.downloadedBytes ?: 0
            } else {
                Td.localDownloadedBytes(it.new.fileId)
            }
        }
        val job = kotlinx.coroutines.currentCoroutineContext()[Job]
        val rows = kotlinx.coroutines.currentCoroutineContext()[OfflineDownloads.Rows]?.generation
        val applied = synchronized(lock) {
            // Still this fetch's row, running and wanted: a Pause or Cancel may have come.
            val wanted = job?.isActive != false && running.containsKey(request.fileId) &&
                OfflineDownloads.rowOf(request)?.stage == OfflineDownloads.Stage.Running
            if (!wanted || plan.drop(1).any { atWork(it.old) || OfflineDownloads.rowOf(it.old) == null }) {
                return@synchronized false
            }
            // Only into the rows it was queued in: after a switch or a sign out the id is another's.
            OfflineDownloads.ifRows(rows) {
                val renamed = plan.associate { it.old.fileId to it.new.fileId }
                val queued = waiting.map { renamed[it] ?: it }.filter { it != id }
                plan.forEach {
                    requests.remove(it.old.fileId)
                    stamps.forget(it.old.fileId)
                }
                plan.forEach {
                    requests[it.new.fileId] = it.new
                    stamps.queued(it.new.fileId)
                }
                waiting.clear()
                waiting.addAll(queued)
                waiting.addFirst(id)
                OfflineDownloads.renumber(plan, landed, OfflineDownloads.Stage.Queued)
                true
            } ?: false
        }
        if (!applied) {
            reAsks.unanswered(request.fileId)
            // Not this fetch's any more: over, with nothing moved.
            return if (job?.isActive == false || OfflineDownloads.rowOf(request)?.stage != OfflineDownloads.Stage.Running) {
                Resource.Moved
            } else {
                Resource.No
            }
        }
        plan.forEach {
            Logger.i(TAG, "Re-sourced ${it.new.title}: file ${it.old.fileId} is now ${it.new.fileId}")
            if (it.new.fileId > 0) reAsks.answered(it.new.fileId, generation) else reAsks.unanswered(it.new.fileId)
            notifier.cancel(it.old.fileId.toLong())
        }
        withContext(NonCancellable) { persistNow() }
        return Resource.Moved
    }

    /** Whether a row is being fetched or moved, and so keeps the number it has. */
    private fun atWork(row: DownloadRequest): Boolean = synchronized(lock) {
        running.containsKey(row.fileId) || inFlight.any { it.request.sameVideo(row) } ||
            OfflineDownloads.rowOf(row)?.stage == OfflineDownloads.Stage.Moving
    }

    private enum class Resource { Moved, Same, No }

    /** Records on the row, and in the stored queue, that its file is the upload itself. */
    private suspend fun markAsUpload(request: DownloadRequest) {
        val marked = request.copy(ofUpload = true)
        val rows = kotlinx.coroutines.currentCoroutineContext()[OfflineDownloads.Rows]?.generation
        synchronized(lock) {
            OfflineDownloads.ifRows(rows) {
                val row = OfflineDownloads.active.value[request.fileId] ?: return@ifRows
                requests[request.fileId] = marked
                OfflineDownloads.note(row.copy(request = marked))
            }
        }
        persistNow()
    }

    /**
     * Hands a complete file to its own coroutine for the move into Downloads, so the queue's slot
     * is free for the next video while this one waits for a player or copies across drives. It
     * runs as the profile and rows of the fetch that called it ([fetchJob]), taken from that job,
     * never looked up again: a switch has cleared the stamps by then (HX88, review D1).
     */
    private fun startMove(request: DownloadRequest, fetchJob: kotlin.coroutines.CoroutineContext, provenIn: Long?) {
        val context = moveContextOf(fetchJob) ?: run {
            Logger.i(TAG, "Not moving ${request.title}: its profile or its rows are no longer the open ones")
            return
        }
        val folder = context[AccountOwner]?.stamp?.folder
        synchronized(lock) {
            val move = Moving(request, folder)
            move.provenIn = provenIn
            if (moves.containsKey(move.key)) return
            if (folder to move.database in erased) return
            inFlight += move
            // Noted before the job starts: noted after it, this overwrote "held by the player".
            OfflineDownloads.ifRows(context[OfflineDownloads.Rows]?.generation) { OfflineDownloads.moving(request.fileId, of = request) }
            val job = scope.launch(context) {
                try {
                    finished(move)
                } finally {
                    if (move.erased || move.cancelled) discard(move)
                }
            }
            move.job = job
            moves[move.key] = job
            job.invokeOnCompletion {
                synchronized(lock) {
                    inFlight -= move
                    if (moves[move.key] === job) moves.remove(move.key)
                }
            }
        }
    }

    /** Waits for every move into Downloads now in flight; a storage move must not start under one. */
    suspend fun settleMoves() {
        while (true) {
            val pending = synchronized(lock) { moves.values.toList() }
            if (pending.isEmpty()) return
            pending.forEach { it.join() }
        }
    }

    /**
     * The move step (B3.2): wait while a player has the file open, move it into the Downloads
     * folder, record it there, and tell TDLib its copy is gone.
     */
    private suspend fun finished(move: Moving) {
        val request = move.request
        val fileId = request.fileId
        // Its profile is no longer open (a switch since it was handed over): nothing is read from
        // the next profile's client, moved or written.
        val owner = ownerNow()
        if (!OwnedSessions.mayAct(owner)) return
        // After a new client the number can be another video's: nothing under it is this one's.
        if (!Td.stillNames(request, move.provenIn)) {
            fail(request, 0, L.errorsFileMoved)
            return
        }
        var path = Td.localFilePath(fileId)
        if (path == null) {
            fail(request, Td.localDownloadedBytes(fileId), FAILED_TEXT)
            return
        }
        // Kept for [removeErased], and only while the id still names this video.
        if (OwnedSessions.mayAct(owner)) move.source = path
        // Moving a file a player is reading loses the picture, and on Windows is refused outright.
        if (isOpen(fileId)) {
            ownRows { OfflineDownloads.moving(fileId, heldByPlayer = true, of = request) }
            while (isOpen(fileId)) delay(HOLD_POLL_MS)
            path = if (Td.stillNames(request, move.provenIn)) Td.localFilePath(fileId) else null
            if (path == null) {
                fail(request, 0, L.errorsFileMoved)
                return
            }
        }
        ownRows { OfflineDownloads.moving(fileId, of = request) }
        // Its profile is no longer open (a switch while it waited): nothing is moved or written.
        if (!OwnedSessions.mayAct(owner)) return

        // Asked again at the last moment: the chat may have turned on "restrict saving content"
        // since the download was queued. The file stays in TDLib's cache, counted there like any
        // played video so the cache rules evict it in their turn, and the row goes, since trying
        // again would only meet the same answer.
        if (!Td.mayKeepDownload(request.chatId, request.messageId)) {
            Logger.i(TAG, "Not moving ${request.title} into Downloads: its chat does not allow saving")
            withContext(NonCancellable) {
                val _ = runCatchingCancellable { settings.rememberCachedVideo(request.item(), request.chatTitle) }.logFailure("DesktopDownloads", "rememberCachedVideo")
                forgetOwnRow(request)
                persistNow()
                asOwner { notifier.fail(fileId.toLong(), request.title, ContentProtection.NOT_SAVABLE, retryable = false) }
            }
            return
        }

        val src = File(path)
        // The owner's own downloads folder, from its folder name (invariant 4), never the open one's.
        val dir = downloadsDir(owner.folder)
        if (!DownloadFiles.sameStore(src, dir)) {
            val room = downloadsDisk(dir)
            val needed = src.length() + CacheShelf.HEADROOM_BYTES
            if (room.totalBytes > 0 && room.freeBytes < needed) {
                fail(
                    request,
                    src.length(),
                    L.downloadsNoSpaceFolder(StreamStats.formatBytes(needed - room.freeBytes)),
                )
                return
            }
        }

        val moveId = moveId(fileId)
        val rowsOfJob = kotlinx.coroutines.currentCoroutineContext()[OfflineDownloads.Rows]?.generation
        asOwner { notifier.begin(moveId, TransferNotifier.Kind.MoveToDownloads, request.title) }
        val target = try {
            DownloadFiles.moveIntoDownloads(
                src,
                dir,
                DownloadFiles.safeName(request.title, request.fileName),
                // Recorded before a copied source goes, and even if the move is stopped by then,
                // so a file that is in Downloads is never left unlisted. Written for the owner
                // even after a switch ([com.tmplayer.data.AccountAddress]).
                placed = { landed ->
                    move.landed = landed.absolutePath
                    withContext(com.tmplayer.data.AccountAddress(owner.folder)) {
                        beforeRecord()
                        // Its owner's downloads were deleted meanwhile: nothing is written back.
                        if (!move.erased) {
                            settings.noteDownload(request.item(), request.chatTitle, landed.absolutePath)
                            move.recorded = true
                        }
                    }
                },
            ) { done, total ->
                OfflineDownloads.ifRows(rowsOfJob) { OfflineDownloads.moving(fileId, movedBytes = done, of = request) }
                notifier.progress(moveId, done, total, null)
            }
        } catch (e: CancellationException) {
            notifier.cancel(moveId)
            throw e
        } catch (e: IOException) {
            Logger.w(TAG, "Could not move ${request.title} into Downloads", e)
            notifier.cancel(moveId)
            fail(request, src.length(), MOVE_FAILED_TEXT)
            return
        }

        withContext(NonCancellable) {
            if (move.erased || move.cancelled) return@withContext
            com.tmplayer.data.SupportReminder.downloadFinished()
            com.tmplayer.data.DownloadsLanded.note()
            // It belongs to the viewer now: no cache rule may count it, and TDLib, whose copy has
            // just left its directory, is told so instead of finding out on the next stream. Only
            // while its profile's client is the live one (invariant 3).
            val _ = runCatchingCancellable { settings.forgetCachedVideo(request.chatId, request.messageId) }.logFailure("DesktopDownloads", "forgetCachedVideo")
            if (Td.stillNames(request, move.provenIn) && OwnedSessions.mayAct(owner)) { val _ = runCatchingCancellable { Td.deleteFile(fileId, "it is in Downloads now") }.logFailure("DesktopDownloads", "deleteFile") }
            forgetOwnRow(request)
            persistNow()
            settled(request, ok = true, notifierId = moveId, reason = null, target = target)
            _finished.tryEmit(Finished(request.title, target))
        }
    }

    /** The row and request under [request]'s number go only while they are still that video's. */
    private suspend fun forgetOwnRow(request: DownloadRequest) {
        val rows = kotlinx.coroutines.currentCoroutineContext()[OfflineDownloads.Rows]?.generation
        synchronized(lock) {
            OfflineDownloads.ifRows(rows) {
                val other = requests[request.fileId]?.sameVideo(request) == false ||
                    OfflineDownloads.active.value[request.fileId]?.request?.sameVideo(request) == false
                if (!other) {
                    requests.remove(request.fileId)
                    stamps.forget(request.fileId)
                    OfflineDownloads.forget(request.fileId)
                }
            }
        }
    }

    /** Holds a running row until the network is back, keeping what landed. */
    private suspend fun hold(request: DownloadRequest) {
        val row = OfflineDownloads.rowOf(request) ?: return
        if (row.stage != OfflineDownloads.Stage.Running) return
        val landed = Td.localDownloadedBytes(request.fileId)
        ownRows {
            OfflineDownloads.note(row.copy(downloadedBytes = landed, stage = OfflineDownloads.Stage.Offline, bytesPerSecond = 0))
        }
        notifier.cancel(request.fileId.toLong())
        persistNow()
    }

    /** Writes a failure only while this runner still owns the row: a pause or cancel may have won. */
    private suspend fun fail(request: DownloadRequest, landed: Long, text: String) {
        reAsks.failed(request.chatId, request.messageId)
        val row = OfflineDownloads.rowOf(request)
        if (row != null && (row.stage == OfflineDownloads.Stage.Running || row.stage == OfflineDownloads.Stage.Moving)) {
            val rows = kotlinx.coroutines.currentCoroutineContext()[OfflineDownloads.Rows]?.generation
            // A late failure of a job whose rows are gone (a switch, a sign out) is no one's to show.
            OfflineDownloads.ifRows(rows) {
                OfflineDownloads.note(
                    row.copy(
                        downloadedBytes = landed,
                        stage = OfflineDownloads.Stage.Failed,
                        failure = text,
                        bytesPerSecond = 0,
                        heldByPlayer = false,
                    ),
                )
            } ?: return
            settled(request, ok = false, notifierId = request.fileId.toLong(), reason = text, target = null)
        }
        persistNow()
    }

    /**
     * One video has finished or failed for good. Once nothing else of its season or cut video is
     * on the queue, the one notification for all of it goes out ([DownloadResults], CP76), behind
     * the "Finished downloads" switch; until then, and with the switch off, its own line just goes.
     * A lone video keeps the wording and the Open of before; with the kids lock hiding its chat,
     * or the app lock asked for on opening, it names nothing.
     */
    private suspend fun settled(request: DownloadRequest, ok: Boolean, notifierId: Long, reason: String?, target: File?) {
        val outstanding = OfflineDownloads.ordered
            .filter { it.fileId != request.fileId && it.stage != OfflineDownloads.Stage.Failed }
            .map { it.request }
        val result = DownloadResults.record(request, ok, outstanding)
        if (result == null || !runCatchingCancellable { settings.noticeOnNow(Notice.Downloads) }.getOrDefault(true)) {
            notifier.cancel(notifierId)
            return
        }
        val private = runCatchingCancellable {
            DownloadResults.isPrivate(request.chatId, ChatGate.awaitReady(), settings.appLock.first())
        }.getOrDefault(false)
        val words = DownloadResults.words(result, private, reason.takeIf { result.total == 1 })
        asOwner { when {
            result.failed.isNotEmpty() -> notifier.fail(notifierId, words.title, words.body.orEmpty(), retryable = true)
            result.total == 1 && target != null && !private -> notifier.complete(
                notifierId,
                L.downloadsDownloaded,
                L.downloadsIsInDownloads(request.title),
                TransferNotifier.OpenTarget.File(target.absolutePath),
            )
            else -> notifier.complete(notifierId, words.title, words.body.orEmpty(), TransferNotifier.OpenTarget.DownloadsScreen)
        } }
    }

    private fun persist() {
        scope.launch { persistNow() }
    }

    /**
     * The one write path of the queue (HX88): [OfflineDownloads.persistQueue] reads the rows and
     * the profile they belong to together, writes for that owner only, and re-checks the rows
     * generation inside the edit, so a persist that straddles a switch or a session end can never
     * tag one database's rows with another's marker or write into the next profile's queue.
     */
    private suspend fun persistNow() = OfflineDownloads.persistQueue(settings)

    private companion object {
        const val TAG = "DesktopDownloads"
        const val MAX_PARALLEL = 1
        const val DOWNLOAD_PRIORITY = com.tmplayer.data.Priorities.DOWNLOAD
        const val PROGRESS_INTERVAL_MS = 1_000L
        const val CONNECT_WAIT_MS = 120_000L
        const val MAX_TAKEOVERS = 60
        const val TAKEOVER_BACKOFF_MS = 2_000L
        const val TAKEN_OVER = "Canceled by another downloadFile"
        val FAILED_TEXT: String get() = L.downloadsDidNotFinish
        val MOVE_FAILED_TEXT: String get() = L.downloadsMoveFailedVideo
        const val HOLD_POLL_MS = 1_000L

        /** The notifier id of a move, apart from the download's own so the two never collide. */
        fun moveId(fileId: Int): Long = (1L shl 33) + fileId
    }
}

/**
 * What the move of a finished download runs as (HX88, review D1): the owner and the rows of the
 * fetch job that finished it ([fetchJob]), never looked up again by its file id, since a switch
 * clears the runner's stamps and a lookup would record the profile open at that moment. Null when
 * the job carries no owner or its rows are no longer the open ones ([rowsNow]: a switch, a sign
 * out, an ended session): the move does not start and the file stays where its profile fetched it.
 */
internal fun moveContextOf(
    fetchJob: kotlin.coroutines.CoroutineContext,
    rowsNow: () -> Long = { OfflineDownloads.rowsGeneration },
): kotlin.coroutines.CoroutineContext? {
    val owner = fetchJob[AccountOwner] ?: return null
    val rows = fetchJob[OfflineDownloads.Rows] ?: return null
    if (rows.generation != rowsNow()) return null
    return AccountOwner(owner.stamp) + OfflineDownloads.Rows(rows.generation)
}
