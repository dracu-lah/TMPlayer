package com.tmplayer.data

import com.tmplayer.ui.theme.DOT_SEPARATOR
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.job.JobParameters
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.tmplayer.MainActivity
import com.tmplayer.R
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import com.tmplayer.player.StreamStats
import com.tmplayer.player.TdByteWindow
import android.os.SystemClock
import dev.g000sha256.tdl.TdlResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Fetches videos the viewer asked to keep, with the app closed if need be, one at a time.
 *
 * It is a queue rather than a fan-out. Three videos fetched at once share one connection three ways
 * and all three land at the end; fetched in turn, the first is watchable while the third is still
 * coming, and the figures on the notification mean something because they describe one file. So
 * [MAX_PARALLEL] is one, and the order they were ticked in is the order they arrive in.
 *
 * TDLib does the fetching; this only asks, watches and reports. The synchronous form of
 * `downloadFile` returns when the whole file has landed, so the progress loop beside it exists
 * purely to move the notification along.
 *
 * What keeps the process alive for it differs by version. Up to Android 13 it is this service in
 * the foreground (dataSync). From Android 14 the foreground lasts only until [DownloadJob], a
 * user-initiated data transfer job, has bound to it ([attachJob]): then the job holds it, with no
 * daily limit. One queue either way, so a video is never fetched by two.
 */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + com.tmplayer.platform.JobFailures.handler("DownloadService"))

    /**
     * Everything the service is looking after, and which of it is moving.
     *
     * All three are read and written from both the main thread, where the intents arrive, and an
     * IO thread, where a fetch finishes, so every touch of them is inside [lock]. They are the
     * bookkeeping only: what the viewer sees is [OfflineDownloads], written in step with these.
     *
     * Locks are only ever taken in this order: [lock], then [moveLock], then [OfflineDownloads]'
     * own (`ifRows`, `databaseOf`). Never [lock] inside an `ifRows` or `ownRows` block, and none of
     * them is held while Telegram or the disk is waited for.
     */
    private val lock = Any()
    private val requests = LinkedHashMap<Int, DownloadRequest>()
    private val waiting = ArrayDeque<Int>()
    private val running = LinkedHashMap<Int, Job>()

    /** A press that found the fetch of its failed row still ending, made again once it has. Guarded by [lock]. */
    private val pressedAgain = HashMap<Int, DownloadRequest>()

    /**
     * Finished videos on their way into Downloads: the one being moved, those waiting their turn,
     * and those waiting for a player to let go of them.
     *
     * Kept out of [running] on purpose: neither a long copy nor a viewer watching the one video
     * they also asked to keep may hold up the next download. Guarded by [lock] too.
     */
    private val moves = LinkedHashMap<MoveKey, Move>()

    /** The video this service is moving right now, which only Cancel stops. Guarded by [lock]. */
    private var moving: DownloadRequest? = null

    private class Move(val request: DownloadRequest, val job: Job) {
        /** Its row reads Failed and only the winding up is left: Try again starts a move of its own. Guarded by [lock]. */
        var failed = false
    }

    /**
     * The profile each request was asked under (HX88, review LOW 2), taken when it is queued, not
     * when the queue reaches it: a request asked before a switch never starts in the next profile,
     * whose database knows nothing of its file id. Guarded by [lock].
     */
    private val stamps = DownloadStamps()

    /** The stamp [id] was queued under, recorded now when it has none. Call under [lock]. */
    private fun stampOf(id: Int): com.tmplayer.data.AccountStamp = stamps.of(id)

    /** What a job of [id] runs as: its profile, and the set of rows it was queued in. Call under [lock]. */
    private fun ownerOf(id: Int) = com.tmplayer.data.AccountOwner(stamps.of(id)) + OfflineDownloads.Rows(stamps.rowsOf(id))

    /**
     * A row update of a job: dropped when the rows it was queued in are gone (a switch, a sign
     * out, an ended session), so a late one never lands in the next database's rows (HX88).
     */
    private suspend inline fun ownRows(crossinline update: () -> Unit) {
        val rows = kotlinx.coroutines.currentCoroutineContext()[OfflineDownloads.Rows]?.generation
        OfflineDownloads.ifRows(rows) { update() }
    }

    /** Counts requests in, so a row keeps the place in the list it was given when it was asked for. */
    private var arrivals = 0L

    /**
     * Why the connection cannot carry a download at this moment, or null when it can.
     *
     * Kept here as well as acted on, because a video ticked while the phone is in a tunnel has to
     * arrive on the list already waiting for a signal rather than being started and failing for a
     * reason the app already knew about.
     */
    @Volatile
    private var holdReason: OfflineDownloads.Stage? = null

    /**
     * Whether [holdReason] has been worked out yet. The Wi-Fi only setting is read from disk, and
     * until it is, nothing starts: a resume on mobile data would otherwise fetch before the hold.
     */
    @Volatile
    private var lineKnown = false

    /**
     * Steps downloads aside for a video playing from the network ([DownloadYield]). Started in
     * [onCreate] with the service and ended with its scope, so it exists exactly while there is a
     * queue to hold.
     */
    private var yielding: DownloadYieldController? = null

    /** What each video's own notification last said, so an unchanged one is not posted again. */
    private val lines = java.util.concurrent.ConcurrentHashMap<Int, String>()

    /** Which rows' messages were asked about again, and in which client. See [resourceAndRequeue]. */
    private val reAsks = ReAsks()

    /**
     * The last start this service was given, so stopping it cannot swallow the next one.
     *
     * `stopSelf()` with no argument stops the service even if an intent arrived while the decision
     * to stop was being made, which here is a download the viewer just asked for being dropped on
     * the floor. The numbered form stops it only if no newer start has come in, and Android hands
     * back the number for exactly this.
     */
    private var lastStartId = 0

    /**
     * True from the moment the ongoing notification has been taken down, so nothing puts it back.
     *
     * An ongoing notification with no service behind it is owned by nothing, so nothing takes it
     * away and swiping does not dismiss it. Ordering alone is not enough: [stopSelf] is a request,
     * not a return, and refreshes can arrive from the network watcher or a fetch's last breath
     * after the decision to stop. So the decision is recorded, and every path that would draw the
     * summary checks it first.
     */
    @Volatile
    private var stopping = false

    /** Held while bytes move ([DownloadAwake]), worked out in [keepAwake]. */
    private lateinit var locks: DownloadLocks

    /** When each fetching row last grew, or started, on the clock that counts through sleep. */
    private val lastByte = java.util.concurrent.ConcurrentHashMap<Int, Long>()

    private var loggedAtMs = 0L

    /** The job holding this service, from [attachJob]; null while the foreground does. */
    @Volatile
    private var job: DownloadJob.Host? = null

    /**
     * A stop of the job came in since the last start: the system decides whether the job runs again,
     * so nothing here cancels it (a fetch ending late on its own thread would).
     */
    @Volatile
    private var keepScheduled = false

    /** Pause was pressed in the shade: stopping leaves a quiet notification there ([sayHeld]). */
    @Volatile
    private var pausedInShade = false

    /** The rows the last Pause held: all the quiet notification after it speaks of. */
    private var heldInShade: Set<Int> = emptySet()

    /** The stored queue is being read for a press on a notification that outlived its process ([openThen]). */
    @Volatile
    private var opening = false

    /** Bound only by [DownloadJob]: the service is not exported. */
    override fun onBind(intent: Intent?): IBinder = Engine()

    internal inner class Engine : android.os.Binder() {
        val service: DownloadService get() = this@DownloadService
    }

    override fun onCreate() {
        super.onCreate()
        locks = DownloadLocks(this)
        channel()
        startPersisting()
        // A service restarted into an app process that still holds a queue (the activity was
        // recreated, or restore() ran at launch) adopts it rather than starting from nothing.
        adoptExistingQueue()
        // Started here as well as by the activity: the service can outlive every screen, and a
        // download is exactly the thing that wants to know about the signal after the app is gone.
        NetworkMonitor.start(this)
        watchTheNetwork()
        yieldToPlayback()
        followProfiles()
    }

    /**
     * A profile switch (HX88) ends this profile's downloads here: the picker paused them first
     * (their queue is written for the profile that asked), and what is still in memory belongs to
     * a database that is closed now. Nothing of it is started, finished or written in the next one.
     */
    private fun followProfiles() {
        scope.launch {
            com.tmplayer.data.Accounts.activeFolder.drop(1).collect { stopForSwitch() }
        }
        // A new database of the same profile (a sign out, an ended session): its jobs' file ids
        // are the old database's, so they stop too.
        scope.launch {
            OfflineDownloads.databaseChanges.collect { stopForSwitch() }
        }
        // The shade follows the open profile's lock through ProfileNotifications; each row is
        // drawn again, not only those whose line changed, when the profile hides or shows.
        scope.launch {
            ProfileUnlock.hidden().drop(1).collect {
                lines.clear()
                refresh()
            }
        }
    }

    internal fun stopForSwitch() {
        val jobs = synchronized(lock) {
            val all = running.values.toList() + moves.values.map { it.job }
            running.clear()
            moves.clear()
            waiting.clear()
            requests.clear()
            pressedAgain.clear()
            stamps.clear()
            all
        }
        jobs.forEach { it.cancel() }
        locks.release()
        lines.clear()
        Log.i(TAG, "A profile switch: ${jobs.size} download(s) of the last profile stopped")
        refresh()
        stopWhenIdle()
    }

    /**
     * Streaming comes first: while a video plays from the network the other downloads wait, and
     * they carry on when it stops or has been paused for long. See [DownloadYield] for the rule.
     * Held rows exist only in memory, so a service the system kills leaves them [Stage.Paused]
     * through [onDestroy] and [OfflineDownloads.restore], never waiting for a player that is gone.
     */
    private fun yieldToPlayback() {
        val settings = SettingsStore(applicationContext)
        yielding = DownloadYieldController(
            scope = scope,
            enabled = settings.pauseDownloadsWhilePlaying,
            hold = ::holdForPlayback,
            release = ::releaseFromPlayback,
        ).also { it.start() }
    }

    /** Stops the named downloads where they are, keeping the bytes, and says why on their rows. */
    internal fun holdForPlayback(ids: List<Int>) {
        val jobs = ArrayList<Job>()
        val held = ArrayList<Int>()
        synchronized(lock) {
            for (id in ids) {
                val row = OfflineDownloads.active.value[id] ?: continue
                if (row.stage != OfflineDownloads.Stage.Running && row.stage != OfflineDownloads.Stage.Queued) continue
                waiting.remove(id)
                running.remove(id)?.let { jobs.add(it) }
                held.add(id)
                // In the same step, so the row is never off the lists and still "Running"; and
                // before the cancel, so a fetch that notices finds a row that is not its to write over.
                OfflineDownloads.stage(id, OfflineDownloads.Stage.Yielding)
            }
        }
        if (held.isEmpty()) return
        jobs.forEach { it.cancel() }
        held.forEach { OfflineDownloads.stopFetch(it) }
        Log.i(TAG, "Holding ${held.size} download(s) while a video plays")
        refresh()
    }

    /** The video is over (or paused for long): the held rows go back on the queue in their order. */
    private fun releaseFromPlayback(ids: List<Int>) {
        val back = ids.mapNotNull { OfflineDownloads.active.value[it] }
            .filter { it.stage == OfflineDownloads.Stage.Yielding }
            .sortedBy { it.order }
        if (back.isEmpty()) return
        back.forEach { progress ->
            // No signal, or mobile data with Wi-Fi only on: still waiting, for that instead.
            val stillWaitingFor = holdReason
            if (stillWaitingFor != null) {
                OfflineDownloads.stage(progress.fileId, stillWaitingFor, onlyFrom = OfflineDownloads.Stage.Yielding)
                return@forEach
            }
            synchronized(lock) {
                if (running.containsKey(progress.fileId) || waiting.contains(progress.fileId)) return@forEach
                // Paused or removed since the caller listed it: the viewer's word stands.
                if (OfflineDownloads.active.value[progress.fileId]?.busy != true) return@forEach
                requests[progress.fileId] = progress.request
                stampOf(progress.fileId)
                waiting.addLast(progress.fileId)
                OfflineDownloads.stage(progress.fileId, OfflineDownloads.Stage.Queued)
            }
        }
        Log.i(TAG, "Putting back ${back.size} download(s)")
        pump()
        refresh()
    }

    /**
     * Holds the queue when the connection cannot carry it, and puts it back when it can.
     *
     * Two things stop a download the viewer has not stopped: no signal, and mobile data while
     * "Wi-Fi only" is on. Neither is a failure, so neither is written down as one.
     * TDLib keeps the partial file, so what resumes is the rest of the video and not the whole of
     * it again.
     */
    private fun watchTheNetwork() {
        scope.launch {
            beforeLineRead()
            val television = FormFactor.isTv(applicationContext)
            val wifiOnly = SettingsStore(applicationContext).wifiOnlyDownloads
                .map { MeteredPolicy.wifiOnlyInForce(it, television) }
            combine(
                NetworkMonitor.status,
                NetworkMonitor.metered,
                wifiOnly,
            ) { status, metered, onlyOverWifi ->
                when {
                    status == NetworkStatus.Offline -> OfflineDownloads.Stage.Offline
                    onlyOverWifi && metered -> OfflineDownloads.Stage.NoWifi
                    else -> null
                }
            }
                // Only the edges. A stream of capability changes on a connection that stayed
                // usable must not keep re-queueing a download that is running perfectly well.
                .distinctUntilChanged()
                .collect { reason ->
                    holdReason = reason
                    lineKnown = true
                    if (reason == null) releaseWhenUsable() else hold(reason)
                    // What was asked for before the answer was in starts now.
                    if (reason == null && synchronized(lock) { waiting.isNotEmpty() }) pump()
                }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A start means this service is wanted again, whatever the last one decided. Under the lock,
        // so [stopWhenIdle] either sees this start or is seen to be overtaken by it.
        synchronized(lock) {
            stopping = false
            lastStartId = startId
        }
        keepScheduled = false
        // Whatever was pressed, what the held downloads said is out of date; said again if it still holds.
        com.tmplayer.data.ProfileNotifications.cancel(this, HELD_ID)
        val inShade = intent?.getBooleanExtra(EXTRA_IN_SHADE, false) == true
        pausedInShade = inShade && intent?.action == ACTION_PAUSE
        // Android gives a few seconds from startForegroundService to this call, whatever the
        // intent turns out to be, so the notification goes up before anything else is decided.
        // With the job holding the service there is nothing to be refused: see [passThroughForeground].
        if (job != null) {
            passThroughForeground()
        } else if (!goToForeground(ongoing())) {
            // Pause and Cancel need no foreground: done, and no other row is failed for it.
            if (intent?.action == ACTION_PAUSE || intent?.action == ACTION_CANCEL) {
                if (intent.action == ACTION_PAUSE) pause(intent.fileIds()) else cancel(intent.fileIds())
                stopWhenIdle()
                return START_NOT_STICKY
            }
            // Only a download carries a whole request. A Cancel intent carries a file id and
            // nothing else, and building a row out of that would put a nameless failed video on
            // the screen in answer to somebody pressing Cancel.
            val asked = intent
                ?.takeIf { it.action == ACTION_DOWNLOAD }
                ?.let(DownloadRequest::from)
            refuseEverything(asked)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        if (intent != null && inShade && intent.fileIds().all { idsFor(it) { true }.isEmpty() }) {
            openThen(intent)
            return START_NOT_STICKY
        }
        act(intent)
        // Not sticky: a process the system killed should not silently start fetching a gigabyte
        // again with nobody watching. The partial file is kept, the queue is on disk, and the
        // Downloads screen offers to carry on.
        return START_NOT_STICKY
    }

    /** Reads the stored queue back into this process; a test gives its own store. */
    internal var openQueue: suspend () -> Unit = { val _ = DownloadJob.openQueue(applicationContext) }

    /**
     * A press on a notification that outlived the process that posted it: the stored queue is read
     * first, or Resume and Cancel would find no row to act on.
     */
    private fun openThen(intent: Intent) {
        opening = true
        scope.launch {
            try {
                openQueue()
            } finally {
                opening = false
            }
            withContext(Dispatchers.Main) { act(intent) }
        }
    }

    /** What a start asks for, done. */
    private fun act(intent: Intent?) {
        when (intent?.action) {
            ACTION_DOWNLOAD -> enqueue(DownloadRequest.from(intent))
            ACTION_CANCEL -> cancel(intent.fileIds())
            ACTION_PAUSE -> pause(intent.fileIds())
            ACTION_RESUME -> {
                intent.fileIds().forEach(::resume)
                NoticeActions.cancel(this, intent)
            }
            else -> Unit
        }
        pump()
        refresh()
        // Only what the viewer just asked for: a user-initiated job is never for anything else.
        if (intent?.action == ACTION_DOWNLOAD || intent?.action == ACTION_RESUME) handToJob()
    }

    /**
     * Android 15 and later give a data sync service six hours a day, then call this and expect the
     * service to have stopped within seconds; if it has not, the system throws a
     * RemoteServiceException and the whole app crashes (Sentry, a Redmi on Android 17). So the
     * notification comes down and the service stops at once. [onDestroy] marks everything that
     * was moving as paused and interrupted, and the next time the app is on screen it is resumed
     * (BG-1e), which starts the service again with the viewer in the app, as the platform requires.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Log.w(TAG, "The system's time for this foreground service is up, stopping (type $fgsType)")
        stopping = true
        locks.release()
        val _ = runCatching { stopForegroundRemoving() }
        val _ = runCatching { notifier().cancel(SUMMARY_ID) }
        val _ = runCatching { sayStopped() }
        stopSelf()
    }

    /** Says the downloads are paused (the system's time is up) and leads to them. Opens nothing by itself. */
    private fun sayStopped() {
        val count = OfflineDownloads.ordered.count { it.busy }
        if (count == 0) return
        val notice = builder()
            .setContentTitle(L.notifyPaused(count = count))
            .setContentIntent(AndroidTransferNotifier.openDownloads(this))
            .setAutoCancel(true)
            .build()
        com.tmplayer.data.ProfileNotifications.post(this, HELD_ID, notice, com.tmplayer.data.ProfileNotifications.Kind.Result)
    }

    /**
     * What is left in the shade when nothing moves any more: quiet, to be swiped away, with the way
     * on and Cancel. [goesOn] when the system stopped the downloads and runs them again by itself.
     */
    private fun sayHeld(goesOn: Boolean) {
        // Those the system stopped, or those this press held: never one the viewer paused earlier.
        val rows = OfflineDownloads.ordered.filter {
            it.stage == OfflineDownloads.Stage.Paused && if (goesOn) it.interrupted else it.fileId in heldInShade
        }
        val only = rows.singleOrNull()
        if (rows.isEmpty()) return
        val notice = builder()
            .setContentTitle(only?.let { shadeTitle(it) } ?: L.notifyPaused(count = rows.size))
            .setContentText(if (only != null) rowLine(only, 0) else if (goesOn) L.downloadsContinuesByItself else L.downloadsPaused)
            .apply {
                only?.fraction?.takeIf { only.downloadedBytes > 0 }?.let { setProgress(100, (it * 100).toInt(), false) }
                addAction(if (goesOn) pauseAction(rows) else resumeAction(rows))
                addAction(cancelAction(rows))
            }
            .build()
        com.tmplayer.data.ProfileNotifications.post(this, HELD_ID, notice, com.tmplayer.data.ProfileNotifications.Kind.Result)
    }

    // ---- the job (Android 14 and later) ------------------------------------------------------

    /**
     * Schedules [DownloadJob] for the queue. This service stays in the foreground until the job has
     * bound to it, and stays there if Android will not take the job (asked from the background).
     */
    private fun handToJob() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || stopping || job != null) return
        val busy = OfflineDownloads.ordered.filter { it.busy }
        if (busy.isEmpty()) return
        DownloadJob.schedule(this, busy.sumOf { (it.totalBytes - it.downloadedBytes).coerceAtLeast(0) })
    }

    /**
     * A start by `startForegroundService` owes a `startForeground` even when the job holds the
     * service, so it goes up and straight back down. Refused (a plain start from the shade), there
     * was nothing owed.
     */
    private fun passThroughForeground() {
        if (goToForeground(ongoing())) leaveForeground()
    }

    /** Out of the foreground, the notification left where it is for the job to go on drawing. */
    private fun leaveForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_DETACH)
    }

    /** [host] holds the service from here. Rows a stop left waiting for the line go back on. */
    internal fun attachJob(host: DownloadJob.Host) {
        job = host
        stopping = false
        com.tmplayer.data.ProfileNotifications.cancel(this, HELD_ID)
        keepScheduled = false
        leaveForeground()
        if (holdReason == null) releaseWhenUsable()
        refresh()
    }

    /** The job's turn to carry rows on: [ids] back on the queue, and the job ended if none is left. */
    internal fun resumeFromJob(ids: List<Int>) {
        ids.forEach(::resume)
        pump()
        refresh()
    }

    /**
     * The system (or the viewer, from its list of running apps) stopped the job: nothing moves
     * without it. TDLib keeps the part file, as for a pause.
     *
     * @return the rows to carry on when the job runs again.
     */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    internal fun jobStopped(reason: Int): List<Int> {
        job = null
        keepScheduled = true
        val moving = OfflineDownloads.ordered.filter { it.busy }.map { it.fileId }
        Log.i(TAG, "The download job was stopped (reason $reason), ${moving.size} download(s) on the queue")
        when (reason) {
            // Cancelled by this app, which did so knowing what the queue holds.
            JobParameters.STOP_REASON_CANCELLED_BY_APP -> return emptyList()
            // The viewer's stop is a pause: nothing carries on by itself.
            JobParameters.STOP_REASON_USER -> {
                pause(listOf(EVERYTHING))
                stopWhenIdle()
                return emptyList()
            }
            // The line went: the rows wait for it, as with the foreground service.
            JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY -> hold(OfflineDownloads.Stage.Offline)
            else -> {
                stopping = true
                locks.release()
                val fetching = synchronized(lock) { running.keys.toList() }
                stopMoving()
                fetching.forEach { OfflineDownloads.stopFetch(it) }
                persistQueueBeyondService(this)
                val _ = runCatching { notifier().cancel(SUMMARY_ID) }
                clearVideoNotifications()
                // The job is run again by the system, so this is a gap and not a pause.
                val _ = runCatching { sayHeld(goesOn = true) }
                stopSelf()
            }
        }
        return moving
    }

    /** What the job is told as bytes land, so the system can see it is getting somewhere. */
    private fun reportToJob() {
        val host = job ?: return
        val rows = OfflineDownloads.ordered.filter { it.busy }
        host.progress(total = rows.sumOf { it.totalBytes }, done = rows.sumOf { it.downloadedBytes })
    }

    override fun onDestroy() {
        // Nothing draws the summary from here on, whichever thread is part way through something.
        stopping = true
        locks.release()
        val _ = runCatching { notifier().cancel(SUMMARY_ID) }
        stopMoving()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * Whatever was moving has stopped moving, and the rows have to say so: a service torn down
     * by the system leaving rows reading "downloading" is the one lie this screen can tell.
     */
    private fun stopMoving() {
        val fetches = ArrayList<Job>()
        val stopped = synchronized(lock) {
            val ids = running.keys.toList() + waiting.toList() + moves.values.map { it.request.fileId }
            fetches += running.values
            fetches += moves.values.map { it.job }
            running.clear()
            waiting.clear()
            moves.clear()
            pressedAgain.clear()
            ids
        }
        // Those, and the rows waiting for a signal or for a player, whose watchers go with this
        // service. The system stopped them, not the viewer: the next opening resumes them (BG-1e).
        (stopped + OfflineDownloads.active.value.values.filter { it.busy }.map { it.fileId })
            .forEach { OfflineDownloads.stage(it, OfflineDownloads.Stage.Paused, interrupted = true) }
        // Cancelled once the rows say so: each one's end pumps the queue from its own thread.
        fetches.forEach { it.cancel() }
    }

    // ---- the queue ---------------------------------------------------------------------------

    /** Takes on rows a previous life of this service, or [OfflineDownloads.restore], left behind. */
    private fun adoptExistingQueue() = synchronized(lock) {
        for (progress in OfflineDownloads.ordered) {
            requests[progress.fileId] = progress.request
            stampOf(progress.fileId)
            arrivals = maxOf(arrivals, progress.order + 1)
        }
    }

    private fun enqueue(request: DownloadRequest?) {
        if (request == null || !makeWay(request)) return
        val known = OfflineDownloads.active.value[request.fileId]
        // Already coming down or already waiting: pressing download twice is not two downloads.
        // Paused and failed rows do fall through here, which is what makes Resume and Try again
        // the same intent as the original press.
        if (known != null && known.busy) return
        // A paused or failed row started again by hand is the viewer's decision, and it carries on
        // beside a playing video rather than being held again a second later.
        // One the app resumes by itself (BG-1e) is not: a playing video holds it like any other.
        if (known != null && !known.interrupted) yielding?.exempt(request.fileId)

        // A video asked for while the phone has no signal, or has only the mobile data the viewer
        // said not to use, joins the list already waiting for that to change rather than being
        // started and failing for a reason the app knew before it began.
        val held = holdReason
        synchronized(lock) {
            if (waiting.contains(request.fileId)) return
            if (running.containsKey(request.fileId)) {
                pressedAgain[request.fileId] = request
                return
            }
            requests[request.fileId] = request
            stamps.queued(request.fileId)
            if (held == null) waiting.addLast(request.fileId)
            // The row says Queued before the lock goes: a pump on another thread drops an id whose row reads Failed.
            OfflineDownloads.note(
                OfflineDownloads.Progress(
                    request = request,
                    // What an earlier attempt already put on disk, so a resumed row does not restart
                    // its bar at zero for bytes that are already here.
                    downloadedBytes = known?.downloadedBytes ?: 0,
                    totalBytes = request.sizeBytes,
                    stage = held ?: OfflineDownloads.Stage.Queued,
                    order = known?.order ?: arrivals++,
                ),
            )
        }
        persist()
    }

    /**
     * Clears the way for a press of [request], false when there is nothing to add. A row of
     * another video still holding its number is moved aside ([aside]), unless that row is at work
     * or the number is shown to be its own too (one file posted twice). A row of this video moved
     * aside earlier is on its way already, or goes in favour of this press.
     */
    private fun makeWay(request: DownloadRequest): Boolean {
        synchronized(lock) {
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
            lines.remove(holder.fileId)
            val _ = runCatching { notifier().cancel(holder.fileId.notificationId()) }
        }
        return true
    }

    /**
     * Stops a download and forgets it: the row goes.
     *
     * [EVERYTHING] is a button that names no video (a notification an older build posted): the
     * ones being fetched or waiting, never one that is paused or failed.
     */
    private fun cancel(ids: List<Int>) = ids.forEach(::cancel)

    private fun cancel(fileId: Int) {
        val doomed = idsFor(fileId) { fileId != EVERYTHING || it.busy }
        doomed.forEach { id ->
            val asked = OfflineDownloads.active.value[id]?.request
            val job = synchronized(lock) {
                requests.remove(id)
                waiting.remove(id)
                // The one being copied is stopped and left to clean up; a service made anew
                // during the copy reaches it too.
                if (asked != null) {
                    if (cancelMove(asked)) moves.values.removeAll { it.request.sameVideo(asked) } else dropMove(asked)
                }
                // Under the lock: a row being given a new number meanwhile is not left behind.
                OfflineDownloads.forget(id)
                running.remove(id)
            }
            job?.cancel()
            OfflineDownloads.stopFetch(id)
            notifier().cancel(id.notificationId())
        }
        persistQueueBeyondService(this)
    }

    /**
     * Holds a download where it is, keeping the bytes that landed.
     *
     * TDLib has no pause: what it has is a cancellation that leaves the partial file alone, and a
     * later `downloadFile` for the same id that carries on from it. That is the whole of the
     * mechanism, and it is why resuming a paused video is the same call as starting it.
     */
    private fun pause(ids: List<Int>) {
        val held = ids.flatMap { id -> idsFor(id) { it.busy } }
        val waitingToGoOn = ids.flatMap { id -> idsFor(id) { it.interrupted } }
        heldInShade = (held + waitingToGoOn).toSet()
        // A count only, so a report tells a press from a tap that missed the button.
        Log.i(TAG, "Pause: ${heldInShade.size} download(s)")
        // The rows first, as in [hold]: a fetch's end stops the service from its own thread, and
        // reads there what is left.
        // Under the lock, so a hold or a requeue on another thread cannot write over the pause.
        synchronized(lock) { held.forEach { OfflineDownloads.stage(it, OfflineDownloads.Stage.Paused) } }
        held.forEach { id ->
            val job = synchronized(lock) {
                waiting.remove(id)
                // A move waiting on the player or its turn is let go as well: Resume finds the file
                // whole and goes straight back to waiting, so nothing is lost by stopping.
                OfflineDownloads.active.value[id]?.request?.let(::dropMove)
                running.remove(id)
            }
            job?.cancel()
            OfflineDownloads.stopFetch(id)
        }
        // A row still waiting to be resumed by itself (BG-1e) is the viewer's to hold too.
        waitingToGoOn.forEach { OfflineDownloads.stage(it, OfflineDownloads.Stage.Paused) }
        // Written down before the service can stop, so a kill right after never resumes it.
        persistQueueBeyondService(this)
    }

    /**
     * Stops everything that was moving and says which of the two reasons it is waiting on.
     *
     * The order is kept, so the video that was half way down comes back first rather than the
     * queue being reshuffled by an event that had nothing to do with the viewer. A row the viewer
     * paused is left alone: they said not now, and a connection changing does not unsay it.
     */
    internal fun hold(reason: OfflineDownloads.Stage) {
        val moving = OfflineDownloads.ordered
            .filter {
                it.stage == OfflineDownloads.Stage.Running ||
                    it.stage == OfflineDownloads.Stage.Queued ||
                    // The other waiting state: cellular coming back after a tunnel, with Wi-Fi only
                    // on, moves a row from one kind of waiting to the other rather than starting it.
                    (it.busy && it.stage != reason && it.stage != OfflineDownloads.Stage.Moving)
            }
            .map { it.fileId }
        if (moving.isEmpty()) return
        Log.i(TAG, "Holding ${moving.size} download(s): $reason")
        val held = ArrayList<Int>()
        // Off the lists and staged in one step, as in [holdForPlayback]; a row the viewer paused
        // since the list above was read stays paused.
        val fetches = synchronized(lock) {
            moving.filter { OfflineDownloads.active.value[it]?.busy == true }.mapNotNull { id ->
                held.add(id)
                waiting.remove(id)
                OfflineDownloads.stage(id, reason)
                running.remove(id)
            }
        }
        fetches.forEach { it.cancel() }
        held.forEach { OfflineDownloads.stopFetch(it) }
        refresh()
    }

    /** The connection can carry them again: everything that was only waiting on it goes back on. */
    private fun releaseWhenUsable() {
        val held = OfflineDownloads.ordered
            .filter {
                it.stage == OfflineDownloads.Stage.Offline || it.stage == OfflineDownloads.Stage.NoWifi
            }
            .sortedBy { it.order }
        if (held.isEmpty()) return
        Log.i(TAG, "Connection usable: resuming ${held.size} download(s)")
        requeue(held)
    }

    /** Puts rows that were waiting on the connection back on the queue, in the order given. */
    private fun requeue(rows: List<OfflineDownloads.Progress>) {
        rows.forEach { progress ->
            synchronized(lock) {
                if (running.containsKey(progress.fileId) || waiting.contains(progress.fileId)) return@forEach
                // Paused or removed since the caller listed it: the viewer's word stands.
                if (OfflineDownloads.active.value[progress.fileId]?.busy != true) return@forEach
                requests[progress.fileId] = progress.request
                stampOf(progress.fileId)
                waiting.addLast(progress.fileId)
                OfflineDownloads.stage(progress.fileId, OfflineDownloads.Stage.Queued)
            }
        }
        pump()
        refresh()
    }

    /** Puts held rows back on the end of the queue, oldest first, in the order they were asked for. */
    private fun resume(fileId: Int) {
        val held = idsFor(fileId) { !it.busy }
        Log.i(TAG, "Resume: ${held.size} download(s)")
        held.sortedBy { OfflineDownloads.active.value[it]?.order ?: 0 }
            .forEach { id -> enqueue(OfflineDownloads.active.value[id]?.request) }
    }

    /**
     * Which rows an action means: the one it named, or every row that [wanted] accepts.
     *
     * The notification's buttons carry [EVERYTHING] because they have room for one button and no
     * room to say which video it would act on. A button that silently picked whichever download
     * happened to be first would be worse than no button.
     */
    private inline fun idsFor(fileId: Int, wanted: (OfflineDownloads.Progress) -> Boolean): List<Int> =
        if (fileId == EVERYTHING) {
            OfflineDownloads.ordered.filter(wanted).map { it.fileId }
        } else {
            listOfNotNull(OfflineDownloads.active.value[fileId]?.takeIf(wanted)?.fileId)
        }

    /** Starts as many as [MAX_PARALLEL] allows, and stops the service when there is nothing left. */
    private fun pump() {
        while (true) {
            // An id that reached the front of the queue with no request behind it. It has been
            // taken off `waiting` by now, so without this it would leave a row on the Downloads
            // screen reading "Queued" that nothing would ever start, and the same pass would then
            // decide the queue was empty and stop the service.
            var stale = 0
            // The set of rows the stale id was queued in, read as its stamp goes (HX88, review LOW).
            var staleRows = 0L
            val next = synchronized(lock) {
                if (!lineKnown || running.size >= MAX_PARALLEL) return@synchronized null
                val id = waiting.removeFirstOrNull() ?: return@synchronized null
                val request = requests[id]
                // Asked under another profile than the open one: its file id means nothing to this
                // database, so it never starts here. It is that profile's paused row again there.
                val stamp = stampOf(id)
                // Paused or held since it was queued: the row's word stands, and nothing starts.
                if (OfflineDownloads.active.value[id]?.busy == false) return@synchronized SKIPPED
                if (request == null || !stamps.startable(id)) {
                    stale = id
                    requests.remove(id)
                    staleRows = stamps.discard(id)
                    return@synchronized null
                }
                // As the work of the profile it was asked under (HX88): its writes never land in another.
                // Marked under the claim's lock: a pause or a hold that comes after writes over this,
                // never under it.
                OfflineDownloads.stage(id, OfflineDownloads.Stage.Running)
                val job = scope.launch(ownerOf(id)) { fetch(request) }
                running[id] = job
                // Registered before the job can finish, so a fetch that fails immediately still
                // finds its own entry to clear and still pumps whatever is behind it.
                job.invokeOnCompletion { done(id, job) }
                id
            }
            if (stale != 0) {
                // Only the row of the rows it was queued in: after a switch or a new database the same
                // id is the next database's own video, which this must not remove.
                OfflineDownloads.forgetQueuedIn(stale, staleRows)
                continue
            }
            if (next == null) break
            if (next == SKIPPED) continue
            lastByte[next] = SystemClock.elapsedRealtime()
            refresh()
        }
        stopWhenIdle()
    }

    /** One fetch has ended, whatever the reason. The next one starts and the shade is redrawn. */
    private fun done(fileId: Int, job: Job) {
        // Its own entry only: a row given this number meanwhile has its own job.
        // One step with the replay: no Cancel lands in between, and the queue never looks empty.
        synchronized(lock) {
            if (running[fileId] === job) running.remove(fileId)
            val again = pressedAgain.remove(fileId)
            if (again != null && OfflineDownloads.rowOf(again)?.stage == OfflineDownloads.Stage.Failed) enqueue(again)
        }
        lastByte.remove(fileId)
        // Drawn before the queue is pumped, not after. Pumping is what discovers there is nothing
        // left and takes the notification down, and anything drawn after that would be putting it
        // back with no service behind it.
        refresh()
        pump()
    }

    private suspend fun fetch(request: DownloadRequest) = coroutineScope {
        // Being moved into Downloads by a service before this one: nothing to fetch. A cancelled
        // one is waited for, so its leftovers are gone before anything is read.
        val stamp = kotlinx.coroutines.currentCoroutineContext()[AccountOwner]?.stamp ?: Accounts.stamp
        activeMove?.takeIf { it.isOf(request, stamp) }?.let { move ->
            if (!move.cancelled) {
                withContext(NonCancellable) { finishOrHold(request, provenIn = null) }
                return@coroutineScope
            }
            moveTurn.withLock {}
        }
        // Already here in full. A video can finish between being ticked and reaching the front of
        // the queue: the viewer played it while it waited, or an earlier attempt had all but the
        // last block. Asking TDLib for a file it already has is a round trip to be told nothing,
        // and the row belongs in the finished list either way.
        //
        // In Downloads already, which is the other way a video can be here in full: the file in
        // the folder is the download, and TDLib, which let go of it, would fetch it all again.
        if (LocalDownloads.videoFor(SettingsStore(applicationContext), request.chatId, request.messageId) != null) {
            withContext(NonCancellable) {
                synchronized(lock) { requests.remove(request.fileId) }
                ownRows { OfflineDownloads.forget(request.fileId) }
                persistNow()
            }
            return@coroutineScope
        }
        // Only for a file proven to be this video: a stored id can name a whole thumbnail now.
        val wholeIn = FileIdScope.generation
        if (Td.localFileAvailability(request.fileId) == LocalFileAvailability.Complete &&
            Td.mayFetchAs(request.chatId, request.messageId, request.fileId, request.sizeBytes)
        ) {
            finishOrHold(request, wholeIn)
            return@coroutineScope
        }

        // Left in Downloads by a move killed before its record: recorded by the move, never fetched
        // again. Looked at once more with the turn, past any move between its rename and record.
        val into = AndroidStorage.profileDownloadsDir(applicationContext, stamp.folder)
        suspend fun orphan() = DownloadFinisher.orphan(SettingsStore(applicationContext), into, request)
        if (orphan() != null && moveTurn.withLock { orphan() != null }) {
            finishOrHold(request, provenIn = null)
            return@coroutineScope
        }

        // Room is checked again here, and not only when the video was ticked. A queue outlives the
        // plan it was made with: the video behind two others no longer fits if the viewer watched
        // something large while it waited, or ticked a second batch. Asked before the request goes
        // out, because TDLib's own answer to a full disk is a message written for a developer, and
        // by the time it arrives the download has spent the viewer's data getting most of the way
        // there.
        val landedAlready = Td.localDownloadedBytes(request.fileId)
        // A row moved aside asks for its number first: what it has is not known until then.
        val stillToCome = if (request.fileId < 0) 0 else (request.sizeBytes - landedAlready).coerceAtLeast(0)
        var free = DiskSpace.read(applicationContext).freeBytes
        // A finished video still being moved may need room for its copy, or give its own back:
        // short of space for both, this one waits for the move and looks again.
        while (stillToCome > 0) {
            val toMove = bytesToMove() ?: break
            if (free >= stillToCome + toMove + CacheShelf.HEADROOM_BYTES) break
            delay(DownloadFinisher.POLL_MS)
            free = DiskSpace.read(applicationContext).freeBytes
        }
        if (stillToCome > 0 && free < stillToCome + CacheShelf.HEADROOM_BYTES) {
            withContext(NonCancellable) {
                val short = stillToCome + CacheShelf.HEADROOM_BYTES - free
                Log.w(TAG, "No room for ${request.title}: ${StreamStats.formatBytes(short)} short")
                val row = OfflineDownloads.active.value[request.fileId]
                if (row != null) {
                    ownRows { OfflineDownloads.note(
                        row.copy(
                            downloadedBytes = landedAlready,
                            stage = OfflineDownloads.Stage.Failed,
                            failure = L.downloadsNotEnoughSpace(short = Translator.messages.formatter.bytes(short)),
                            bytesPerSecond = 0,
                        ),
                    ) }
                    settled(request, ok = false, reason = L.downloadsNotEnoughSpace(short = Translator.messages.formatter.bytes(short)))
                }
                persistNow()
            }
            return@coroutineScope
        }

        // Bounded, not an indefinite wait. The row is already marked as running by this line, so a
        // TDLib that never gets a socket would leave the viewer looking at a video that claims to
        // be downloading, sat at zero bytes, with no error and nothing to press. Giving up says so
        // instead, and Try again is one press away.
        // The client of the profile the download was queued under (HX88), never the next one's.
        val owner = kotlinx.coroutines.currentCoroutineContext()[AccountOwner]?.stamp ?: Accounts.stamp
        var session = Td.sessionFor(owner, connectWaitMs)
        if (session == null) {
            withContext(NonCancellable) { waitForLine(request) }
            return@coroutineScope
        }

        // TDLib will not fetch a file it cannot trace back to a message it has seen this session,
        // and a file id only means anything to the run of the client that issued it. A queue
        // written down before the process was killed comes back holding ids in exactly that state.
        // Asking Telegram for the message again hands back a current id and gives TDLib the source
        // it wanted. Once per id and client ([ReAsks]).
        if (resourceAndRequeue(request) == Resource.Moved) return@coroutineScope
        if (!Td.mayFetchAs(request.chatId, request.messageId, request.fileId, request.sizeBytes)) {
            withContext(NonCancellable) { refuseUnproven(request) }
            return@coroutineScope
        }

        // The client the number was last checked in: another one numbers its files afresh.
        var checkedIn = session.generation

        // Watches the same file TDLib is filling, only so the notification and the row have
        // something to move. The download itself is the call below. A child of this coroutine, so
        // pausing or cancelling the fetch takes the ticker with it rather than leaving it running
        // against a download that has stopped.
        val ticker = launch {
            var seen = landedAlready
            val stall = DownloadStall(SystemClock.elapsedRealtime())
            while (isActive) {
                delay(PROGRESS_INTERVAL_MS)
                // A new client's file under the old number may be another video.
                if (FileIdScope.generation != checkedIn) continue
                val done = Td.localDownloadedBytes(request.fileId)
                if (done > seen) {
                    seen = done
                    // A download's bytes prove the line too: no new client and no reconnect under it (BG-1d).
                    StreamPulse.note(System.currentTimeMillis(), owner)
                    lastByte[request.fileId] = SystemClock.elapsedRealtime()
                    stall.byte(SystemClock.elapsedRealtime())
                    if (OfflineDownloads.noteBytes()) persist()
                }
                // Never while a video is open from the network: its own nudge rules (BG-1b).
                val watching = holdReason == null && !TdByteWindow.anyStreaming() &&
                    OfflineDownloads.active.value[request.fileId]?.stage == OfflineDownloads.Stage.Running
                if (stall.due(SystemClock.elapsedRealtime(), watching) && !Td.stopStrangerFetches(::isWanted)) {
                    Td.reopenConnections("a download is quiet")
                }
                ownRows { OfflineDownloads.sample(request.fileId, done) }
                logProgress(done)
                refresh()
            }
        }

        var error: String? = null
        // TDLib allows one synchronous request per file: the player asking for the same video from
        // a seek position replaces this one and answers it with "Canceled by another downloadFile
        // request". That is somebody else's request arriving, not this download failing, so the
        // request is simply made again and the fetch survives being watched.
        val retry = DownloadRetry()
        var takeovers = 0
        // A download TDLib already runs for this file (a play from byte 0, now closed) keeps what
        // it began with, and the offset below is ignored: a pause would still lose parts. So it is
        // cancelled, which leaves the bytes on disk, before this fetch first asks and after a player.
        var anothers = true
        while (true) {
            // While a player streams this file the download is the player's: TDLib keeps one per
            // file, and taking it back from the player starved its reads (a minute and more for an
            // index read on the 1 GB TV, 2026-10-23). Everything the player brings stays on the
            // disk, so this carries on from there once it closes.
            while (OfflineDownloads.hasPlayer(request.fileId)) {
                anothers = true
                delay(TAKEOVER_BACKOFF_MS)
            }
            if (session?.isCurrent() == false) {
                session = Td.sessionFor(owner, connectWaitMs)
                if (session == null) {
                    ticker.cancel()
                    withContext(NonCancellable) { waitForLine(request) }
                    return@coroutineScope
                }
            }
            val live = session ?: break
            if (live.generation != checkedIn) {
                checkedIn = live.generation
                anothers = true
                // Cancellable: a Pause or Cancel while Telegram does not answer ends it here.
                if (resourceAndRequeue(request) == Resource.Moved) {
                    ticker.cancel()
                    return@coroutineScope
                }
                if (!Td.mayFetchAs(request.chatId, request.messageId, request.fileId, request.sizeBytes)) {
                    ticker.cancel()
                    withContext(NonCancellable) { refuseUnproven(request) }
                    return@coroutineScope
                }
            }
            val client = live.client
            if (anothers) {
                anothers = false
                val _ = runCatchingCancellable { client.cancelDownloadFile(request.fileId, onlyIfPending = false) }
                    .logFailure(TAG, "cancelDownloadFile")
            }
            if (OfflineDownloads.noteAsked()) persistNow()
            val result = runCatchingCancellable {
                client.downloadFile(
                    fileId = request.fileId,
                    priority = DOWNLOAD_PRIORITY,
                    offset = DownloadRequest.FETCH_FROM,
                    // Zero means the whole file, which is the entire point of this service.
                    limit = 0,
                    synchronous = true,
                )
            }
            // runCatching catches everything, cancellation included, and a paused download reported
            // as a failure would put back the row the viewer just held. Rethrown here, so pausing
            // and cancelling leave through this function rather than being written down as errors.
            (result.exceptionOrNull() as? CancellationException)?.let { throw it }
            error = result.exceptionOrNull()?.message ?: result.getOrNull()?.errorMessage
            val failed = error ?: break
            if (Td.localFileAvailability(request.fileId) == LocalFileAvailability.Complete) {
                error = null
                break
            }
            if (failed.contains(TAKEN_OVER, ignoreCase = true)) {
                if (++takeovers >= MAX_TAKEOVERS) break
                Log.i(TAG, "Another request took over ${request.title}; asking again ($takeovers)")
                // A pause, so a viewer scrubbing through the video is not raced press for press.
                delay(TAKEOVER_BACKOFF_MS)
                continue
            }
            // The id went stale while this was waiting its turn, or Telegram's file reference
            // expired under it. Both are answered by asking for the message again rather than by a
            // red row: the same number with a fresh reference is asked for once more.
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
            if (holdReason != null) break
            // A failure that passes by itself is asked again with the row still running (BG-1c).
            val code = (result.getOrNull() as? TdlResult.Failure)?.code ?: 0
            val wait = retry.nextWaitMs(code, failed, Td.localDownloadedBytes(request.fileId)) ?: break
            delay(wait)
            // The client may have been replaced under the request: the next one's, or wait for it.
            session = Td.sessionFor(owner, connectWaitMs)
            if (session == null) {
                ticker.cancel()
                withContext(NonCancellable) { waitForLine(request) }
                return@coroutineScope
            }
        }
        ticker.cancel()

        // Uncancellable from here down, and that includes asking TDLib what actually landed: these
        // are the lines that decide what the row says and whether the video is listed as
        // downloaded. A pause arriving in the same instant the last byte did would otherwise leave
        // a complete file on the disk with nothing anywhere claiming it.
        var provenIn = 0L
        val finished = withContext(NonCancellable) {
            // Asked again: a client made anew under the request numbers its files afresh.
            provenIn = FileIdScope.generation
            val complete = Td.localFileAvailability(request.fileId) == LocalFileAvailability.Complete &&
                Td.mayFetchAs(request.chatId, request.messageId, request.fileId, request.sizeBytes)
            val landed = Td.localDownloadedBytes(request.fileId)
            if (error != null || !complete) {
                Log.w(TAG, "Download of ${request.title} did not finish: ${error ?: "incomplete"}")
                // Only if the row is still this fetch's to write. A cancel that arrived a moment
                // ago has already taken it away, and a pause has already given it a state; putting
                // a failure over either would resurrect a row the viewer dismissed or contradict
                // the button they just pressed.
                val row = OfflineDownloads.rowOf(request)
                if (row != null && row.stage == OfflineDownloads.Stage.Running) {
                    // A download that stopped because the connection did is not a failure the
                    // viewer has to do anything about, whichever noticed first: the request coming
                    // back with an error, or the connectivity callback. It waits, like every other
                    // held row, and the watcher above puts it back.
                    val waitingInstead = holdReason
                    ownRows { OfflineDownloads.note(
                        row.copy(
                            downloadedBytes = landed,
                            stage = waitingInstead ?: OfflineDownloads.Stage.Failed,
                            failure = if (waitingInstead != null) {
                                null
                            } else {
                                // Gone from its chat (HX21): that, not TDLib's word for a file it lost.
                                com.tmplayer.data.GoneVideos.failureText(request.chatId, request.messageId)
                                    ?: error?.let(Failures::humanise) ?: FAILED_TEXT
                            },
                            bytesPerSecond = 0,
                        ),
                    ) }
                    if (waitingInstead == null) {
                        reAsks.failed(request.chatId, request.messageId)
                        settled(request, ok = false, reason = error?.let(Failures::humanise))
                    }
                }
            }
            persistNow()
            error == null && complete
        }
        // Only a finished file goes into Downloads. Half a video is not something to offer
        // somebody on a train as though it were there. Uncancellable for the same reason as the
        // block above: a finished file with no move under way is a file nothing claims.
        if (finished) withContext(NonCancellable) { finishOrHold(request, provenIn) }
    }

    /**
     * Sends a finished file on its way into Downloads: when its turn comes, and once no player has
     * it open.
     *
     * The move is its own job, in [moves], so the next video starts downloading while this one is
     * copied or still being watched. The row says so meanwhile, and the service stays up for it.
     */
    private suspend fun finishOrHold(request: DownloadRequest, provenIn: Long?) {
        val id = request.fileId
        ownRows { OfflineDownloads.moving(id, heldByPlayer = WatchCache.isPlaying(id), of = request) }
        // The fetch's own profile and rows, not those of whatever is open when the turn comes.
        val context = kotlinx.coroutines.currentCoroutineContext()
        val rows = context[OfflineDownloads.Rows]
        val owner = context[AccountOwner]
        val work = (owner ?: synchronized(lock) { ownerOf(id) }) + (rows ?: EmptyCoroutineContext)
        // The service is already gone, and a job of its scope would never run: moved here.
        if (!scope.isActive) {
            if (!WatchCache.isPlaying(id)) {
                moveTurn.withLock {
                    val _ = claimMove(owner?.stamp ?: Accounts.stamp, request)?.let { moveNow(request, it, provenIn) }
                }
            }
            return
        }
        synchronized(lock) {
            val key = MoveKey.of((owner?.stamp ?: stampOf(id)).folder, request)
            if (moves[key]?.failed == false) return
            val job = scope.launch(work, start = CoroutineStart.LAZY) {
                val self = coroutineContext[Job]
                try {
                    var taken = false
                    while (!taken) {
                        // Cancellable while it only waits: Pause and Cancel reach it here.
                        while (WatchCache.isPlaying(id)) delay(DownloadFinisher.POLL_MS)
                        moveTurn.withLock {
                            // Opened again while it waited: back to the player, off the turn.
                            if (WatchCache.isPlaying(id)) return@withLock
                            taken = true
                            var move: ActiveMove? = null
                            // A switch or a sign out since: the file id is another database's now.
                            synchronized(lock) {
                                synchronized(moveLock) {
                                    OfflineDownloads.ifRows(rows?.generation) {
                                        if (moves[key]?.job === self) {
                                            moving = request
                                            move = claimMove(owner?.stamp ?: stampOf(id), request)
                                        }
                                    }
                                }
                            }
                            val claimed = move ?: return@withLock
                            try {
                                withContext(NonCancellable) { moveNow(request, claimed, provenIn) }
                            } finally {
                                synchronized(lock) { moving = null }
                            }
                        }
                    }
                } finally {
                    synchronized(lock) { if (moves[key]?.job === self) moves.remove(key) }
                    refresh()
                    pump()
                }
            }
            moves[key] = Move(request, job)
            job.start()
        }
        refresh()
    }

    /**
     * Lets go of [request]'s move while it only waits. The one under way goes on (only Cancel stops it,
     * [cancelMove]), so it stays counted. Call under [lock].
     */
    private fun dropMove(request: DownloadRequest) {
        if (moving?.sameVideo(request) == true) return
        moves.entries.removeAll { (_, move) -> move.request.sameVideo(request).also { if (it) move.job.cancel() } }
    }

    /** The size of what is being moved or about to be, or null when no move is. */
    private fun bytesToMove(): Long? {
        val requests = synchronized(lock) {
            moves.values.map { it.request }.filterNot { WatchCache.isPlaying(it.fileId) } + listOfNotNull(moving)
        }.distinctBy { it.chatId to it.messageId }
        if (requests.isEmpty()) return null
        return requests.sumOf { it.sizeBytes }
    }

    /**
     * The picked folder ("Other folder", HX57) when one is chosen and still reachable, else null so
     * the download falls back to the app's own folder instead of failing until the viewer notices.
     */
    private fun pickedFolder(tree: android.net.Uri?): DownloadFinisher.TreeTarget? {
        val context = applicationContext
        val folder = tree ?: return null
        if (!DownloadTree.usable(context, folder)) return null
        return object : DownloadFinisher.TreeTarget {
            override val label: String get() = DownloadTree.label(context, folder)
            override fun freeBytes(): Long? = DownloadTree.freeBytes(folder)
            override suspend fun put(source: java.io.File, name: String, onProgress: (Long, Long) -> Unit): String =
                DownloadTree.putFile(context, folder, source, name, onProgress).toString()
            override fun discard(uri: String) {
                val _ = (LocalVideo.of(context, uri) as? LocalVideo.InTree)?.delete()
            }
        }
    }

    /**
     * The move this turn of [moveTurn] is for, as a job Cancel can stop ([cancelMove]). Nothing
     * else stops it: a switch or the service going leaves it to finish.
     */
    private suspend fun moveNow(request: DownloadRequest, move: ActiveMove, provenIn: Long?) {
        try {
            // Moved meanwhile, by a service before this one: nothing to move, and not "missing".
            if (LocalDownloads.videoFor(SettingsStore(applicationContext), request.chatId, request.messageId) != null) {
                forgetOwnRow(request)
                persistNow()
                return
            }
            coroutineScope {
                val copy = launch(start = CoroutineStart.LAZY) {
                    beforeMove(request.fileId)
                    finishNow(request, move, provenIn)
                }
                move.copy = copy
                if (move.cancelled) copy.cancel()
                copy.start()
            }
        } finally {
            val cancelled = synchronized(moveLock) {
                if (activeMove === move) activeMove = null
                move.cancelled
            }
            if (cancelled) removeCancelled(request, move)
            if (move.erased) removeErased(move)
            move.ended.complete()
        }
    }

    /** Cancel came after the file was in Downloads: it goes, as the row's Remove takes a download. */
    private suspend fun removeCancelled(request: DownloadRequest, move: ActiveMove) {
        val path = move.recorded ?: return
        val record = ResumeRecord(
            chatId = request.chatId,
            messageId = request.messageId,
            fileId = request.fileId,
            title = request.title,
            chatTitle = request.chatTitle,
            sizeBytes = request.sizeBytes,
            durationSec = request.durationSec,
            positionMs = 0,
            durationMs = 0,
            updatedAt = 0,
            localPath = path,
        )
        withContext(AccountAddress(move.stamp.folder)) {
            val _ = LocalDownloads.delete(SettingsStore(applicationContext), record)
        }
    }

    /**
     * Its owner's downloads are being deleted: neither of this move's two files stays, the one it
     * put in place (recorded or not) nor the video in the cache, where a rename that was undone
     * has just put it back. Run once the move is over, so also after [eraseMove] stopped waiting.
     */
    private suspend fun removeErased(move: ActiveMove) {
        withContext(NonCancellable + Dispatchers.IO) {
            for (made in listOfNotNull(move.landed, move.source)) {
                val gone = when (val video = LocalVideo.of(applicationContext, made)) {
                    is LocalVideo.InTree -> video.delete()
                    is LocalVideo.OnDisk -> !video.file.exists() || video.file.delete()
                    null -> true
                }
                if (!gone) Log.w(TAG, "An erased profile's download could not be deleted")
            }
        }
    }

    /** The move itself, through [DownloadFinisher], and what the row and the shade say after. */
    private suspend fun finishNow(request: DownloadRequest, move: ActiveMove, provenIn: Long?) {
        val id = request.fileId
        val settings = SettingsStore(applicationContext)
        // Where its owner keeps downloads, taken now: another profile can be open by the end.
        val folder = move.stamp.folder
        val tree = AndroidStorage.currentTree()
        val rows = kotlinx.coroutines.currentCoroutineContext()[OfflineDownloads.Rows]?.generation
        val outcome = DownloadFinisher(
            settings = settings,
            downloadsDir = { AndroidStorage.profileDownloadsDir(applicationContext, folder) },
            noteDownload = { item, chat, path ->
                move.landed = path
                beforeRecord(id)
                // Its owner's downloads were deleted meanwhile: nothing is written back.
                if (move.erased) throw java.io.IOException("The downloads this was for were deleted")
                settings.noteDownload(item, chat, path)
                move.recorded = path
            },
            tree = { pickedFolder(tree) },
            completePath = { file ->
                // Kept for [removeErased], and only while the id still names this move's video.
                Td.localFilePath(file)?.also { if (move.isOf(file, Accounts.stamp)) move.source = it }
            },
        ).finish(request, onProgress = { _, _ -> refresh() }, provenIn = provenIn)
        withContext(NonCancellable) {
            // Cancelled: the row is gone and nothing is said. Another profile's rows: theirs under
            // the same file id are not this move's to drop or speak for.
            if (move.cancelled || OfflineDownloads.ifRows(rows) { true } == null) return@withContext
            when (outcome) {
                is DownloadFinisher.Outcome.Moved, is DownloadFinisher.Outcome.MovedToTree -> {
                    forgetOwnRow(request)
                    lines.remove(id)
                    val _ = runCatching { notifier().cancel(id.notificationId()) }
                    // A new notification, not the progress one updated: it pops even for a viewer
                    // who swiped the progress away. One per season or cut video, once it is all here.
                    settled(request, ok = true)
                }
                is DownloadFinisher.Outcome.Failed -> {
                    Log.w(TAG, "Could not move ${request.title} into Downloads: ${outcome.reason}")
                    // Before the row says so: a Try again pressed at once must not be taken for this move.
                    synchronized(lock) { moves.values.forEach { if (it.request === request) it.failed = true } }
                    ownRows {
                        OfflineDownloads.rowOf(request)?.let { row ->
                            OfflineDownloads.note(
                                row.copy(stage = OfflineDownloads.Stage.Failed, failure = outcome.reason, heldByPlayer = false),
                            )
                        }
                    }
                    afterFailed(id)
                    settled(request, ok = false, reason = outcome.reason)
                }
            }
            persistNow()
        }
    }

    /**
     * Asks Telegram for the video's message again, and moves the row onto the id it hands back.
     *
     * [Resource.Moved] when the row moved, which means this fetch is finished with: the old id is
     * gone from every list, the new one is on the queue in the same place, and the pump behind
     * [done] starts it. [Resource.Same] when the message answered with the id the row has.
     * [Resource.No] when nothing was asked or the message could not be reached, in which case the
     * caller carries on with the id it has: Telegram being slow is not a reason to give up on a
     * download that may well work.
     *
     * Asked once per id and client, and again when Telegram refuses the number ([force]), both
     * counted by [ReAsks] so a video whose number keeps moving cannot loop for ever.
     */
    private suspend fun resourceAndRequeue(request: DownloadRequest, force: Boolean = false): Resource {
        if (request.chatId == 0L || request.messageId == 0L) return Resource.No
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
        val moved = rowFrom(request, fresh) ?: return Resource.No
        if (moved.fileId == request.fileId) return Resource.Same
        val plan = Renumbers.plan(
            Renumber(request, moved),
            rowAt = { OfflineDownloads.active.value[it]?.request },
            fresh = { holder ->
                if (atWork(holder)) {
                    null
                } else {
                    // Gone from its chat, or no answer: out of the way, to ask again at its turn.
                    runCatchingCancellable { Td.refreshMedia(holder.chatId, holder.messageId) }.getOrNull()
                        ?.let { rowFrom(holder, it) }
                        ?: holder.aside { it in OfflineDownloads.active.value }
                }
            },
        )
        // A row holding the new number cannot move: both stay as they are, to be asked again.
        if (plan == null) {
            Log.w(TAG, "A download's new file number is held by another row; left as it is")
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
            OfflineDownloads.ifRows(rows) {
                val renamed = plan.associate { it.old.fileId to it.new.fileId }
                val queued = waiting.map { renamed[it] ?: it }.filter { it != moved.fileId }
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
                // At the head, so it keeps its turn.
                if (holdReason == null) waiting.addFirst(moved.fileId)
                OfflineDownloads.renumber(plan, landed, holdReason ?: OfflineDownloads.Stage.Queued)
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
            Log.i(TAG, "Re-sourced ${it.new.title}: file ${it.old.fileId} is now ${it.new.fileId}")
            if (it.new.fileId > 0) reAsks.answered(it.new.fileId, generation) else reAsks.unanswered(it.new.fileId)
            lines.remove(it.old.fileId)
            val _ = runCatching { notifier().cancel(it.old.fileId.notificationId()) }
        }
        withContext(NonCancellable) { persistNow() }
        return Resource.Moved
    }

    /**
     * [row] on the number [fresh], its message just read, holds now, or null when the message does
     * not prove which of its files the row is of (a copy of unknown size): the row stays on its
     * number, to be refused with any part file kept. A lighter copy stays that copy.
     */
    private fun rowFrom(row: DownloadRequest, fresh: MediaItem): DownloadRequest? {
        val id = TelegramQualities.storedFileOf(fresh, row.fileId, row.sizeBytes, ofUpload = row.mimeType.isNotBlank())
            ?: return null
        if (id <= 0) return null
        if (id == row.fileId) return row
        // The old row's size came from the same message, but a re-fetched one is the newer
        // answer and the bar is drawn against it.
        return row.copy(fileId = id, sizeBytes = TelegramQualities.sizeOf(fresh, id).takeIf { it > 0 } ?: row.sizeBytes)
    }

    /** Whether a row is being fetched or moved, and so keeps the number it has. */
    private fun atWork(row: DownloadRequest): Boolean = synchronized(lock) {
        running.containsKey(row.fileId) || moving?.sameVideo(row) == true ||
            moves.values.any { it.request.sameVideo(row) } ||
            OfflineDownloads.rowOf(row)?.stage == OfflineDownloads.Stage.Moving
    }

    private enum class Resource { Moved, Same, No }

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

    /** Whether a fetch of [fileId] is for a player or for a row the queue still means to fetch. */
    private fun isWanted(fileId: Int): Boolean =
        OfflineDownloads.hasPlayer(fileId) || OfflineDownloads.active.value[fileId]?.busy == true

    /**
     * The stored file id could not be shown to be this video's and the message gave no other:
     * nothing is fetched or moved under it. The row fails, its bytes stay, Try again asks again.
     */
    private suspend fun refuseUnproven(request: DownloadRequest) {
        if (holdReason != null) return waitForLine(request)
        val row = OfflineDownloads.rowOf(request) ?: return
        if (row.stage != OfflineDownloads.Stage.Running) return
        val reason = com.tmplayer.data.GoneVideos.failureText(request.chatId, request.messageId) ?: FAILED_TEXT
        Log.w(TAG, "A download's file could not be checked; nothing fetched")
        reAsks.failed(request.chatId, request.messageId)
        ownRows { OfflineDownloads.note(
            row.copy(stage = OfflineDownloads.Stage.Failed, failure = reason, bytesPerSecond = 0),
        ) }
        settled(request, ok = false, reason = reason)
        persistNow()
    }

    /**
     * No line to Telegram is a gap, not a failure (BG-1c): the row waits as one with no signal does
     * and goes back on the queue once TDLib is connected again. Never only Failed, which the next
     * video of the queue would meet too.
     */
    private suspend fun waitForLine(request: DownloadRequest) {
        val id = request.fileId
        var waits = false
        ownRows {
            waits = OfflineDownloads.stage(id, holdReason ?: OfflineDownloads.Stage.Offline, onlyFrom = OfflineDownloads.Stage.Running)
        }
        // A pause or cancel got there first: the row is the viewer's.
        if (!waits) return
        Log.w(TAG, "No connection to Telegram; the download waits for it")
        persistNow()
        // With no signal at all the network watcher puts it back.
        if (holdReason != null) return
        val rows = kotlinx.coroutines.currentCoroutineContext()[OfflineDownloads.Rows]?.generation
        scope.launch {
            Td.connected.first { it }
            delay(RELINE_MS)
            val row = OfflineDownloads.active.value[id] ?: return@launch
            val sameRows = rows == null || rows == OfflineDownloads.rowsGeneration
            if (sameRows && holdReason == null && row.stage == OfflineDownloads.Stage.Offline) requeue(listOf(row))
        }
    }

    /**
     * One video has finished or failed for good: its progress line goes, and once nothing else of
     * its season or cut video is on the queue the one notification for all of it goes out
     * ([DownloadResults], [AppNotices.postDownloadResult]), with Play and Try again. The window's
     * toast hears of a finished group at the same moment, which is how a TV is told.
     */
    private fun settled(request: DownloadRequest, ok: Boolean, reason: String? = null) {
        val _ = runCatching { notifier().cancel(request.fileId.notificationId()) }
        val outstanding = OfflineDownloads.ordered
            .filter { it.fileId != request.fileId && it.stage != OfflineDownloads.Stage.Failed }
            .map { it.request }
        val result = DownloadResults.record(request, ok, outstanding) ?: return
        if (result.done.isNotEmpty()) {
            val first = result.done.first()
            val name = if (result.total == 1) first.title else result.group.name
            AndroidTransferNotifier.announce(if (KidsLock.allows(ChatGate.allowed.value, first.chatId)) name else L.mediaUntitledVideo)
        }
        // The app's scope, not this service's: the service may be stopping as the last one lands.
        val app = applicationContext
        com.tmplayer.App.backgroundScope.launch {
            // Hidden behind its PIN (HX88): no result with its titles in the shade; the Downloads
            // screen has it once the profile is open again.
            if (!ProfileUnlock.hiddenNow()) { val _ = runCatchingCancellable { AppNotices.postDownloadResult(app, result, reason.takeIf { result.total == 1 }) }.logFailure("DownloadService", "postDownloadResult") }
        }
    }

    /**
     * Writes the unfinished queue down, so a crash or a kill comes back to the same list.
     *
     * Failed rows are written too. "Try again" on a row that a flat tunnel killed is the most
     * likely next press there is, and losing the row means losing the only thing that knows which
     * video it was.
     */
    private fun persist() {
        // Asked for, not performed. Two concurrent writes could each snapshot the queue and then
        // reach the write in the other order, leaving the file holding the older of the two. The
        // channel below conflates, so only the newest snapshot is written and two writes never
        // overlap.
        persistRequests.trySend(Unit)
    }

    /**
     * Coalesces persistence requests. Conflated: a request arriving while one is being written
     * replaces any other waiting, because the queue is written whole and only its latest state has
     * ever mattered.
     */
    private val persistRequests = Channel<Unit>(Channel.CONFLATED)

    /** The single writer. Started with the service and dies with its scope. */
    private fun startPersisting() {
        scope.launch { for (unused in persistRequests) persistNow() }
    }

    /**
     * Writes the queue, now, and never alongside another write of it.
     *
     * Still called directly from the completion paths, which run under [NonCancellable] because
     * the record of a finished download has to survive the service stopping a moment later: a
     * conflated request would simply be dropped there. The lock is what makes those safe next to
     * the coalesced writer above, since the snapshot and the write are one operation under it
     * ([OfflineDownloads.persistQueue], which the queue model test drives too).
     */
    private suspend fun persistNow() = OfflineDownloads.persistQueue(SettingsStore(applicationContext))

    /**
     * Stops the service once nothing is moving and nothing is waiting on the world to change.
     *
     * A paused download does not hold it up. Pausing means the viewer said not now, and a permanent
     * notification for something nobody is doing is the app talking over them: paused in the app,
     * the row on the Downloads screen has Resume. Paused in the shade, a quiet notification that
     * can be swiped away keeps Resume where Pause was pressed ([sayHeld]). Failed rows do not hold it
     * either, since they post a notification of their own that outlives the service.
     *
     * Rows waiting for a signal are the exception, and the only one. Nothing else is going to put
     * them back when the signal returns, so the service that will do it has to still be here, and
     * its notification is then telling the truth: this app is waiting on your connection.
     */
    private fun stopWhenIdle() {
        // The check and the start it answers for are one step: a download asked for after it is a
        // newer start, which this stop must not take with it.
        var waitingOnSomething = false
        val startId = synchronized(lock) {
            if (running.isNotEmpty() || waiting.isNotEmpty()) return
            waitingOnSomething = hasWork()
            lastStartId
        }
        // A video waiting for the player to let go is still this service's to move.
        if (waitingOnSomething) {
            refresh()
            return
        }
        // The terminal notifications stay: "downloaded" and "did not finish" are both things the
        // viewer wants to find later. Only the ongoing one holding the service up goes, and it is
        // marked as gone before it is taken down so that nothing arriving late puts it back.
        val stoppedBefore = stopping
        stopping = true
        locks.release()
        val host = job
        job = null
        if (host != null) {
            host.finished()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !keepScheduled &&
            OfflineDownloads.ordered.none { it.interrupted }
        ) {
            // A job still waiting has nothing to run for; one for rows to be resumed stays.
            DownloadJob.cancel(this)
        }
        stopForegroundRemoving()
        // Asked for by hand as well. STOP_FOREGROUND_REMOVE only takes down a notification this
        // service is actually in the foreground with, and an earlier refresh may have replaced it
        // with an ordinary one of the same id, which that flag leaves exactly where it is.
        val _ = runCatching { notifier().cancel(SUMMARY_ID) }
        clearVideoNotifications()
        if (pausedInShade && !stoppedBefore) { val _ = runCatching { sayHeld(goesOn = false) } }
        beforeStopSelf?.invoke()
        stopSelf(startId)
        // A newer start came in meanwhile, and Android keeps the service: its notification goes back.
        if (synchronized(lock) { lastStartId != startId }) {
            stopping = false
            if (job == null) goToForeground(ongoing())
            refresh()
        }
    }

    /** For tests: runs between the decision to stop and the stop, where a new start can land. */
    internal var beforeStopSelf: (() -> Unit)? = null

    /** Something moving, queued, held for the player, or waiting on the world to change. */
    internal fun hasWork(): Boolean = opening ||
        synchronized(lock) { running.isNotEmpty() || waiting.isNotEmpty() || moves.isNotEmpty() || moving != null } ||
            OfflineDownloads.active.value.values.any {
                it.stage == OfflineDownloads.Stage.Offline || it.stage == OfflineDownloads.Stage.NoWifi ||
                    it.stage == OfflineDownloads.Stage.Yielding
            }

    // ---- the notification --------------------------------------------------------------------

    /**
     * Puts the notification up, and says whether Android allowed it.
     *
     * From Android 14 `startForeground` throws when the start came from the background, and from
     * Android 15 when a data sync service has spent its allowance for the day. Uncaught, both take
     * the process down and the queue with it, so the viewer loses every row rather than one
     * download. Caught here, and the caller writes the queue down as failed so there is something
     * left to press.
     */
    private fun goToForeground(notification: Notification): Boolean = runCatching {
        com.tmplayer.data.ProfileNotifications.foreground(this, SUMMARY_ID, notification, com.tmplayer.data.ProfileNotifications.Kind.Ongoing, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }.onFailure { Log.w(TAG, "Android would not let the download service run", it) }.isSuccess

    /**
     * Says so on every row, when this service is not allowed to exist.
     *
     * Including the video that was being asked for as this happened, which has no row yet: without
     * one, the press the viewer just made leaves nothing at all on the screen. Everything that was
     * moving is written down as failed rather than left claiming to download, because nothing is
     * going to move it now.
     */
    private fun refuseEverything(asked: DownloadRequest?) {
        if (asked != null && OfflineDownloads.active.value[asked.fileId] == null) {
            OfflineDownloads.note(
                OfflineDownloads.Progress(
                    request = asked,
                    downloadedBytes = 0,
                    totalBytes = asked.sizeBytes,
                    stage = OfflineDownloads.Stage.Failed,
                    failure = AndroidDownloadRunner.REFUSED,
                    order = OfflineDownloads.nextOrder(),
                ),
            )
        }
        OfflineDownloads.ordered
            .filter { it.busy }
            .forEach {
                OfflineDownloads.stage(
                    it.fileId,
                    OfflineDownloads.Stage.Failed,
                    AndroidDownloadRunner.REFUSED,
                )
            }
        persistQueueBeyondService(this)
    }

    /**
     * Takes or gives back the locks for what the rows are doing now. The one place that does:
     * every path that changes a row, and the progress ticker, end in [refresh].
     */
    private fun keepAwake() {
        val now = SystemClock.elapsedRealtime()
        locks.update(now) {
            !stopping && DownloadAwake.hold(
                OfflineDownloads.ordered.map {
                    DownloadAwake.Row(
                        running = it.stage == OfflineDownloads.Stage.Running,
                        copying = it.stage == OfflineDownloads.Stage.Moving && !it.heldByPlayer,
                        lastByteAtMs = lastByte[it.fileId] ?: (now - DownloadAwake.GRACE_MS),
                    )
                },
                now,
            )
        }
    }

    /** A line a minute for a report: how much, and what the phone was doing. No names. */
    private fun logProgress(bytes: Long) {
        val now = SystemClock.elapsedRealtime()
        if (now - loggedAtMs < LOG_INTERVAL_MS) return
        loggedAtMs = now
        Log.i(TAG, "downloading: ${bytes / 1_000_000} MB, line up ${Td.connected.value}, in view ${Td.inView}, lock held ${locks.held}")
    }

    private fun refresh() {
        val _ = runCatching { keepAwake() }
        val _ = runCatching { reportToJob() }
        // Nothing draws these again once they have been taken down.
        val _ = runCatching {
            if (stopping) return@runCatching
            com.tmplayer.data.ProfileNotifications.post(this, SUMMARY_ID, ongoing(), com.tmplayer.data.ProfileNotifications.Kind.Ongoing)
            perVideoNotifications()
        }
    }

    /** The rows a notification speaks of: a failed one had its own ([settled]). */
    private fun shownRows() = OfflineDownloads.ordered.filter { it.stage != OfflineDownloads.Stage.Failed }

    /**
     * The rows the shade counts and acts on: what moves or waits to, and what the system stopped
     * (it goes on by itself). A video the viewer paused earlier is on the Downloads screen only.
     */
    private fun shadeRows() = OfflineDownloads.ordered.filter { it.busy || it.interrupted }

    private fun clearVideoNotifications() {
        lines.keys.toList().forEach { id -> val _ = runCatching { notifier().cancel(id.notificationId()) } }
        lines.clear()
    }

    /**
     * One notification per video, under the summary, saying which is which. With one video the
     * summary is that video's, and nothing is posted here.
     *
     * The summary alone cannot answer the question the viewer has when they queue three videos:
     * not "how far along is this" but "did it take all three, and which one is it on". A count in
     * a second line ("2 waiting") says how many and never says what.
     *
     * Android groups them under [SUMMARY_ID] on its own, so the shade shows one entry that expands
     * into the queue. Each carries a Cancel for its own video, which is the one thing the summary's
     * button cannot do: from there, with several queued, cancelling has to mean all of them.
     *
     * Re-posted only when a line actually changes. The progress ticker runs once a second, and
     * posting four unchanged notifications a second is how a download turns into a battery
     * complaint.
     */
    private fun perVideoNotifications() {
        val rows = shadeRows()
        if (rows.size < 2) return clearVideoNotifications()
        val queued = rows.filter { it.stage == OfflineDownloads.Stage.Queued }

        for (row in rows) {
            val line = rowLine(row, queued.indexOfFirst { it.fileId == row.fileId })
            if (lines[row.fileId] == line) continue
            lines[row.fileId] = line
            com.tmplayer.data.ProfileNotifications.post(this, row.fileId.notificationId(), videoNotification(row, line), com.tmplayer.data.ProfileNotifications.Kind.Ongoing, synchronized(lock) { stampOf(row.fileId) })
        }

        // A row that left the set (ended, cancelled, or paused) takes its notification with it.
        val live = rows.map { it.fileId }.toSet()
        (lines.keys - live).forEach { id ->
            val _ = runCatching { notifier().cancel(id.notificationId()) }
            lines.remove(id)
        }
    }

    /** One video's state in a line. [place] is where it stands among those waiting their turn. */
    private fun rowLine(row: OfflineDownloads.Progress, place: Int): String {
        val percent = row.fraction?.let { Translator.messages.formatter.percent(it.toDouble()) }
        val size = if (row.totalBytes > 0) {
            L.commonOfTotal(done = bytes(row.downloadedBytes), total = bytes(row.totalBytes))
        } else {
            bytes(row.downloadedBytes)
        }
        return when (row.stage) {
            OfflineDownloads.Stage.Running ->
                listOfNotNull(percent, size, Translator.messages.formatter.eta(row.remainingSeconds).ifEmpty { null }).joinToString(DOT)
            OfflineDownloads.Stage.Queued -> if (place <= 0) L.downloadsNextInQueue else L.downloadsPlaceInQueue(place = place + 1)
            OfflineDownloads.Stage.Paused ->
                listOfNotNull(if (row.interrupted) L.downloadsContinuesByItself else L.downloadsPaused, percent, size).joinToString(DOT)
            OfflineDownloads.Stage.Offline -> L.downloadsWaitingConnection
            OfflineDownloads.Stage.NoWifi -> L.downloadsWaitingWifi
            OfflineDownloads.Stage.Yielding -> L.downloadsWaitingPlayback
            OfflineDownloads.Stage.Moving ->
                if (row.heldByPlayer) L.downloadsFinishesAfterPlayback else movingLine(row)
            OfflineDownloads.Stage.Failed -> row.failure.orEmpty()
        }
    }

    /** The name for the shade: none from a chat the kids lock leaves out, however early it was queued. */
    private fun shadeTitle(row: OfflineDownloads.Progress): String =
        if (KidsLock.allows(ChatGate.allowed.value, row.request.chatId)) row.title else L.mediaUntitledVideo

    private fun movingLine(row: OfflineDownloads.Progress?): String = listOfNotNull(
        L.downloadsMovingIntoDownloads,
        row?.copiedFraction?.let { Translator.messages.formatter.percent(it.toDouble()) },
    ).joinToString(DOT)

    private fun videoNotification(
        row: OfflineDownloads.Progress,
        line: String,
    ): Notification {
        val running = row.stage == OfflineDownloads.Stage.Running
        val fraction = row.copiedFraction ?: row.fraction
        return builder()
            .setContentTitle(shadeTitle(row))
            .setContentText(line)
            .setGroup(GROUP)
            .setOngoing(row.busy)
            .apply {
                if (running) {
                    setProgress(100, ((fraction ?: 0f) * 100).toInt(), fraction == null)
                } else if (fraction != null && row.downloadedBytes > 0) {
                    // A held video keeps its bar, unmoving, because what it has already fetched is
                    // the thing the viewer is deciding whether to wait for.
                    setProgress(100, (fraction * 100).toInt(), false)
                }
                if (running) addAction(pauseAction(listOf(row))) else if (!row.busy) addAction(resumeAction(listOf(row)))
                addAction(cancelAction(listOf(row)))
            }
            .build()
    }

    /**
     * The one notification a download gets.
     *
     * The service needs exactly one notification to hold it up, so that is the one given the title,
     * the bar and the numbers, and nothing else is posted while the fetching goes on.
     *
     * It names the video being fetched, not the batch, because only one is ever being fetched.
     * What is behind it is a count on the second line, which is what a queue looks like from the
     * shade: this one, and how many after it.
     */
    private fun ongoing(): Notification {
        // Only paused rows left and the service on its way out: their text still, with no button.
        val shade = shadeRows()
        val rows = shade.ifEmpty { shownRows() }
        val only = rows.singleOrNull()
        val current = rows.firstOrNull { it.stage == OfflineDownloads.Stage.Running }
        val queued = rows.count { it.stage == OfflineDownloads.Stage.Queued }
        val paused = rows.count { it.stage == OfflineDownloads.Stage.Paused }
        val offline = rows.count { it.stage == OfflineDownloads.Stage.Offline }
        val noWifi = rows.count { it.stage == OfflineDownloads.Stage.NoWifi }
        val yielded = rows.count { it.stage == OfflineDownloads.Stage.Yielding }
        val moving = rows.count { it.stage == OfflineDownloads.Stage.Moving }
        val builder = builder().setOngoing(true)
        if (rows.size > 1) builder.setGroup(GROUP).setGroupSummary(true)

        // One video, and it is not coming down now: its name and what it waits for.
        if (only != null && current == null) {
            val moves = only.stage == OfflineDownloads.Stage.Moving
            val share = if (moves) only.copiedFraction else only.fraction?.takeIf { only.downloadedBytes > 0 }
            return builder
                .setContentTitle(shadeTitle(only))
                .setContentText(rowLine(only, 0))
                .setProgress(if (share == null) 0 else 100, ((share ?: 0f) * 100).toInt(), share == null && moves && !only.heldByPlayer)
                .apply {
                    if (shade.isEmpty()) return@apply
                    if (only.busy && !moves) addAction(pauseAction(shade)) else if (!only.busy) addAction(resumeAction(shade))
                    addAction(cancelAction(shade))
                }
                .build()
        }

        if (current == null && moving > 0 && queued == 0) {
            // Fetched, and waiting for the player or being moved: the last stage of the queue.
            val waitingForPlayer = rows.any { it.stage == OfflineDownloads.Stage.Moving && it.heldByPlayer }
            val copying = rows.firstOrNull { it.copiedFraction != null && !it.heldByPlayer }
            val share = copying?.copiedFraction
            return builder
                .setContentTitle(L.notifySaving(count = moving))
                .setContentText(if (waitingForPlayer && copying == null) L.downloadsFinishesAfterPlayback else movingLine(copying))
                .setProgress(if (share == null) 0 else 100, ((share ?: 0f) * 100).toInt(), share == null && !waitingForPlayer)
                .addAction(cancelAction(rows))
                .build()
        }

        if (current == null) {
            // Nothing moving. Either the signal went, which the service deliberately stays alive
            // for, or it is on its way out and this is the last thing it will draw.
            if (offline > 0 || noWifi > 0) {
                val forWifi = noWifi > offline
                val held = maxOf(offline, noWifi)
                return builder
                    .setContentTitle(
                        if (forWifi) {
                            L.notifyHeldForWifi(count = held)
                        } else {
                            L.notifyHeldForConnection(count = held)
                        },
                    )
                    .setContentText(
                        if (forWifi) {
                            L.notifyStartOnWifi
                        } else {
                            L.notifyCarryOn
                        },
                    )
                    .setProgress(0, 0, false)
                    .addAction(pauseAction())
                    .addAction(cancelAction(rows))
                    .build()
            }
            // Stepped aside for the video on screen: the one wait that ends by itself the moment
            // the viewer stops watching, and the only one that says so.
            if (yielded > 0 && paused == 0 && queued == 0) {
                return builder
                    .setContentTitle(L.downloadsWaitingPlayback)
                    .setContentText(L.gridYieldingDetail)
                    .setProgress(0, 0, false)
                    .addAction(cancelAction(rows))
                    .build()
            }
            val title = when {
                paused > 0 -> L.notifyPaused(count = paused)
                queued > 0 -> L.notifyStarting(count = queued)
                else -> L.notifyDownloadingForLater
            }
            return builder
                .setContentTitle(title)
                // "Finishing up" is the last moment of a queue, not a state anything sits in, so
                // rows still queued or paused say so instead.
                .setContentText(
                    when {
                        paused > 0 -> L.downloadsPaused
                        queued > 0 -> L.notifyWaitingToStart
                        else -> L.notifyFinishingUp
                    },
                )
                .setProgress(0, 0, paused == 0)
                .apply {
                    if (shade.isEmpty()) return@apply
                    if (paused > 0) addAction(resumeAction(shade))
                    addAction(cancelAction(shade))
                }
                .build()
        }

        val fraction = current.fraction
        val line = listOfNotNull(
            fraction?.let { Translator.messages.formatter.percent(it.toDouble()) },
            if (current.totalBytes > 0) {
                L.commonOfTotal(done = bytes(current.downloadedBytes), total = bytes(current.totalBytes))
            } else {
                bytes(current.downloadedBytes)
            },
            Translator.messages.formatter.speed(current.bytesPerSecond).takeIf { current.bytesPerSecond >= 1024 },
            waitingLine(queued + paused + offline + noWifi + yielded),
        ).joinToString(DOT)

        return builder
            .setContentTitle(shadeTitle(current))
            .setContentText(line)
            .setSubText(Translator.messages.formatter.eta(current.remainingSeconds).ifEmpty { null })
            .setProgress(100, ((fraction ?: 0f) * 100).toInt(), fraction == null)
            .addAction(pauseAction(listOfNotNull(only)))
            .addAction(cancelAction(rows))
            .build()
    }

    private fun waitingLine(count: Int): String? = when {
        count <= 0 -> null
        else -> L.notifyWaiting(count = count)
    }

    /**
     * Pause, which stops the fetching and keeps every byte that arrived.
     *
     * It acts on everything, the queue included, for the same reason "Cancel all" does: one button,
     * several videos, and no honest way to choose between them from here. Holding just one is done
     * from its own row in the Downloads screen, which has the space to name it.
     */
    private fun pauseAction(rows: List<OfflineDownloads.Progress> = emptyList()): Notification.Action = action(
        icon = R.drawable.ic_notify_pause,
        label = L.commonPause,
        action = ACTION_PAUSE,
        ids = rows.map { it.fileId },
    )

    private fun resumeAction(rows: List<OfflineDownloads.Progress>): Notification.Action = action(
        icon = R.drawable.ic_notify_resume,
        label = if (rows.size > 1) L.commonResumeAll else L.commonResume,
        action = ACTION_RESUME,
        ids = rows.map { it.fileId },
    )

    private fun cancelAction(rows: List<OfflineDownloads.Progress>): Notification.Action = action(
        icon = R.drawable.ic_notify_cancel,
        label = if (rows.size > 1) L.commonCancelAll else L.commonCancel,
        action = ACTION_CANCEL,
        ids = rows.map { it.fileId },
    )

    private fun action(
        icon: Int,
        label: String,
        action: String,
        /** The videos the button acts on; none for Pause on everything that is moving. */
        ids: List<Int>,
    ): Notification.Action {
        val one = if (ids.size > 1) EVERYTHING else ids.firstOrNull() ?: EVERYTHING
        val intent = Intent(this, DownloadService::class.java).apply {
            this.action = action
            putExtra(EXTRA_FILE_ID, one)
            putExtra(EXTRA_IN_SHADE, true)
            if (ids.size > 1) {
                putExtra(EXTRA_FILE_IDS, ids.toIntArray())
                // Part of what makes one PendingIntent another, which extras are not: two notices
                // over different videos must never share their buttons.
                data = android.net.Uri.parse("tmplayer-downloads:" + ids.joinToString(","))
            }
        }
        val pending = PendingIntent.getService(
            this,
            // One request code per action and per video, or the buttons would share a
            // PendingIntent and the last one built would quietly become all of them.
            action.hashCode() + one,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, icon),
            label,
            pending,
        ).build()
    }

    private fun builder(): Notification.Builder =
        notificationBuilder(this, CHANNEL_ID, OldAndroid.IMPORTANCE_LOW)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentIntent(openApp())
            .setOnlyAlertOnce(true)

    /**
     * Where pressing the notification goes: the Downloads screen, which is what it is about, rather
     * than wherever the viewer last was.
     */
    private fun openApp(): PendingIntent = AndroidTransferNotifier.openDownloads(this)

    private fun notifier(): NotificationManager =
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /** One channel for these and for [AndroidTransferNotifier]'s, so one switch covers both. */
    private fun channel() = AndroidTransferNotifier.ensureChannel(this)

    private fun bytes(value: Long): String = Translator.messages.formatter.bytes(value)

    private fun Int.notificationId(): Int = SUMMARY_ID + 1 + (this and 0xFFFF)

    /** The videos a press names: [EXTRA_FILE_IDS], or the one of [EXTRA_FILE_ID] ([EVERYTHING] without it). */
    private fun Intent.fileIds(): List<Int> =
        getIntArrayExtra(EXTRA_FILE_IDS)?.toList() ?: listOf(getIntExtra(EXTRA_FILE_ID, EVERYTHING))

    /** A video on its way into Downloads: whose it is, and what Cancel needs of it. */
    private class ActiveMove(val stamp: AccountStamp, val asked: DownloadRequest) {
        val fileId = asked.fileId

        /** The database [fileId] is an id of: after a sign out and in it names another video. */
        private val database = OfflineDownloads.databaseOf(stamp.folder)

        /** By account and database, not by switch: after A, B, A it is still the same video. */
        fun isOf(id: Int, open: AccountStamp): Boolean = id == fileId && open.folder == stamp.folder && sameDatabase()

        /**
         * As above, and the same message: a new client numbers its files afresh, so another video
         * can hold this move's number, and stopping it must not take this one's file.
         */
        fun isOf(row: DownloadRequest, open: AccountStamp): Boolean =
            isOf(row.fileId, open) && row.chatId == asked.chatId && row.messageId == asked.messageId

        fun sameDatabase(): Boolean = database == OfflineDownloads.databaseOf(stamp.folder)

        @Volatile var cancelled = false

        @Volatile var copy: Job? = null

        /** Where the record says the file is, once it is there. */
        @Volatile var recorded: String? = null

        /** Where TDLib had the file as the move began. */
        @Volatile var source: String? = null

        /** Where this move put the file, whether or not its record was written. */
        @Volatile var landed: String? = null

        /** Its owner's downloads are being deleted ([eraseMove]). */
        @Volatile var erased = false

        /** Completes once the move and its clearing up are over. */
        val ended = Job()
    }

    companion object {
        const val ACTION_DOWNLOAD = "com.tmplayer.action.DOWNLOAD"
        const val ACTION_CANCEL = "com.tmplayer.action.CANCEL_DOWNLOAD"
        const val ACTION_PAUSE = "com.tmplayer.action.PAUSE_DOWNLOAD"
        const val ACTION_RESUME = "com.tmplayer.action.RESUME_DOWNLOAD"

        const val EXTRA_FILE_ID = "fileId"

        /** Several file ids at once: a button over more than one video, Try again included. */
        const val EXTRA_FILE_IDS = "fileIds"

        /** The press came from this service's own notification. */
        internal const val EXTRA_IN_SHADE = "inShade"
        const val EXTRA_TITLE = "title"
        const val EXTRA_SIZE = "size"
        const val EXTRA_CHAT_ID = "chatId"
        const val EXTRA_MESSAGE_ID = "messageId"
        const val EXTRA_CHAT_TITLE = "chatTitle"
        const val EXTRA_DURATION = "duration"
        const val EXTRA_MIME = "mime"
        const val EXTRA_FILE_NAME = "fileName"

        private const val TAG = "DownloadService"
        private const val CHANNEL_ID = AndroidTransferNotifier.CHANNEL_ID

        /** Ties the per-video notifications to the summary, so the shade shows one entry. */
        private const val GROUP = "com.tmplayer.downloads"
        internal const val SUMMARY_ID = 4200

        /** Of downloads nothing moves now: the system's time ran out, or Pause in the shade. Not [SUMMARY_ID], which goes with the job. */
        internal const val HELD_ID = SUMMARY_ID - 1

        /**
         * How many videos are fetched at once.
         *
         * One. See the note at the top of the class: the alternative is every video finishing at
         * the same late moment, and figures on a notification that describe no file in particular.
         */
        private const val MAX_PARALLEL = 1
        /** [pump]'s turn went to a row that is not to start; no row's number comes near it. */
        private const val SKIPPED = Int.MIN_VALUE

        /** Above the streaming player's priority: this is what the viewer is waiting on. */
        private const val DOWNLOAD_PRIORITY = com.tmplayer.data.Priorities.DOWNLOAD

        private const val PROGRESS_INTERVAL_MS = 1_000L
        private const val LOG_INTERVAL_MS = 60_000L

        /**
         * How long a download waits for TDLib to find a line to Telegram before saying it cannot.
         *
         * Longer than a screen would wait, because nobody is watching a spinner: a phone coming
         * out of a tunnel deserves a couple of minutes. Bounded, so it cannot wait for ever.
         */
        @Volatile internal var connectWaitMs = 120_000L

        /**
         * One move into Downloads at a time in the process, in the order the videos finished: a
         * service made anew during a copy waits for it too.
         */
        private val moveTurn = Mutex()

        /** Guards [activeMove] against a Cancel as its move ends. */
        private val moveLock = Any()

        /** The move that has the turn. */
        @Volatile private var activeMove: ActiveMove? = null

        /** The databases whose downloads were deleted: no move of theirs starts. Under [moveLock]. */
        private val erased = HashSet<Pair<String?, Int>>()

        /** The move that takes the turn, or null when its owner's downloads have been deleted. */
        private fun claimMove(stamp: AccountStamp, request: DownloadRequest): ActiveMove? = synchronized(moveLock) {
            if (stamp.folder to OfflineDownloads.databaseOf(stamp.folder) in erased) return@synchronized null
            ActiveMove(stamp, request).also { activeMove = it }
        }

        /** Stops the move under way if it is [row]'s video of the open profile; false when it is not. */
        private fun cancelMove(row: DownloadRequest): Boolean = synchronized(moveLock) {
            val move = activeMove?.takeIf { it.isOf(row, Accounts.stamp) } ?: return@synchronized false
            move.cancelled = true
            move.copy?.cancel()
            true
        }

        /**
         * Before the downloads of the profile on [folder] are deleted: its move under way stops,
         * records nothing and leaves neither its new file nor the one in the cache, and is waited
         * for, at most [eraseWaitMs]. One that outlasts the wait still does all of that when it
         * ends. A move still waiting its turn never starts.
         */
        suspend fun eraseMove(folder: String?) {
            val move = synchronized(moveLock) {
                erased += folder to OfflineDownloads.databaseOf(folder)
                activeMove?.takeIf { it.stamp.folder == folder }?.also {
                    it.erased = true
                    it.cancelled = true
                    it.copy?.cancel()
                }
            } ?: return
            val _ = withTimeoutOrNull(eraseWaitMs) {
                // A move stopped before it asked: asked here, while the database is still its own.
                if (move.source == null && move.sameDatabase()) {
                    if (Td.stillNames(move.asked, provenIn = null)) {
                        move.source = runCatchingCancellable { Td.localFilePath(move.fileId) }.getOrNull()
                    }
                }
                move.ended.join()
            }
        }

        /** How long [eraseMove] waits for the move; a test shortens it. */
        @Volatile internal var eraseWaitMs = 5_000L

        /** For tests: runs as a move takes its turn, where a slow copy would be. */
        internal var beforeMove: suspend (fileId: Int) -> Unit = {}

        /** For tests: runs once the file is in Downloads, before its record is written. */
        internal var beforeRecord: suspend (fileId: Int) -> Unit = {}

        /** For tests: runs when a failed move's row reads Failed, before the move winds up. */
        internal var afterFailed: suspend (fileId: Int) -> Unit = {}

        /** For tests: holds back the first reading of the line and the Wi-Fi only setting. */
        @Volatile internal var beforeLineRead: suspend () -> Unit = {}

        /** Between TDLib saying it is connected and a waiting row going back, so nothing spins. */
        private const val RELINE_MS = 1_000L

        /** What TDLib says when a newer request for the same file replaced this one. */
        private const val TAKEN_OVER = "Canceled by another downloadFile"

        /** Enough to sit through a viewer seeking around the video they are also keeping. */
        private const val MAX_TAKEOVERS = 60
        private const val TAKEOVER_BACKOFF_MS = 2_000L

        /** The file id the notification's buttons carry, since no real file has it. */
        private const val EVERYTHING = 0

        private const val DOT = DOT_SEPARATOR

        private val FAILED_TEXT: String get() = L.downloadsFailed
    }
}
