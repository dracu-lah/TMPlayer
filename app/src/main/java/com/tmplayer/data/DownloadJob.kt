package com.tmplayer.data

import android.app.Notification
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.annotation.RequiresApi
import com.tmplayer.R
import com.tmplayer.i18n.L
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The downloads the viewer asked for, as a user-initiated data transfer job (Android 14 and later).
 *
 * It fetches nothing itself. It binds [DownloadService], which has the one queue, and is what keeps
 * the process alive while that queue has work: with no daily limit, unlike a dataSync foreground
 * service, and run again by the system after it stopped it, after low memory and after a restart of
 * the device (persisted). Its notification is the download summary.
 *
 * The rules, from developer.android.com/develop/background-work/background-tasks/uidt and the
 * JobService reference: scheduled only while the app may open a screen; a notification within ten
 * seconds of [onStartJob]; the viewer's Stop in the system's list ends the process and the job is
 * not run again.
 */
class DownloadJob : JobService() {

    /** What [DownloadService] tells the job that holds it. */
    interface Host {
        /** Nothing is left to move or wait for. */
        fun finished()

        fun progress(total: Long, done: Long)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + com.tmplayer.platform.JobFailures.handler("DownloadJob"))
    private var work: kotlinx.coroutines.Job? = null
    private var engine: DownloadService? = null
    private var connection: ServiceConnection? = null

    /** For tests: what reads the queue before the service is bound (TDLib is not in a test). */
    internal var prepare: suspend (Context) -> Boolean? = ::openQueue

    /** For tests: the answer given to [jobFinished]. */
    internal var onFinished: (again: Boolean) -> Unit = {}

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onStartJob(params: JobParameters): Boolean {
        active = true
        // First, before anything that can wait: ten seconds, or the system calls it an ANR.
        val _ = runCatching { ProfileNotifications.cancel(this, DownloadService.HELD_ID) }
        val _ = runCatching {
            setNotification(params, DownloadService.SUMMARY_ID, starting(), JOB_END_NOTIFICATION_POLICY_REMOVE)
        }.onFailure { Log.w(TAG, "the job's notification was refused", it) }
        work = scope.launch { carryOn(params) }
        return true
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private suspend fun carryOn(params: JobParameters) {
        prepare(applicationContext)?.let { return finish(params, again = it) }
        val service = bind() ?: return finish(params, again = true)
        engine = service
        service.attachJob(object : Host {
            // The service says so from whichever thread found the queue empty. Asked again on the
            // main thread, where presses arrive: one that came in between keeps the job.
            override fun finished() {
                val host = this
                val _ = scope.launch {
                    if (engine !== service) return@launch
                    if (service.hasWork()) service.attachJob(host) else finish(params, again = false)
                }
            }

            override fun progress(total: Long, done: Long) {
                val _ = runCatching { updateTransferredNetworkBytes(params, done.coerceAtLeast(0), 0) }
            }
        })
        service.resumeFromJob(rowsToResume())
    }

    private suspend fun bind(): DownloadService? {
        val bound = CompletableDeferred<DownloadService?>()
        val link = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                bound.complete((binder as? DownloadService.Engine)?.service)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                bound.complete(null)
            }
        }
        connection = link
        val asked = bindService(Intent(this, DownloadService::class.java), link, Context.BIND_AUTO_CREATE)
        return if (asked) bound.await() else null
    }

    private fun release() {
        engine = null
        connection?.let { link -> val _ = runCatching { unbindService(link) } }
        connection = null
    }

    private fun finish(params: JobParameters, again: Boolean) {
        active = false
        release()
        onFinished(again)
        jobFinished(params, again)
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        val reason = params.stopReason
        val moving = engine?.jobStopped(reason).orEmpty()
        if (moving.isNotEmpty()) stopped = Accounts.stamp to moving.toSet()
        active = false
        release()
        return reason != JobParameters.STOP_REASON_USER && reason != JobParameters.STOP_REASON_CANCELLED_BY_APP
    }

    override fun onDestroy() {
        active = false
        scope.cancel()
        super.onDestroy()
    }

    /** The summary until the service draws it again, with no titles (a profile's PIN). */
    private fun starting(): Notification {
        AndroidTransferNotifier.ensureChannel(this)
        return notificationBuilder(this, AndroidTransferNotifier.CHANNEL_ID, OldAndroid.IMPORTANCE_LOW)
            .setSmallIcon(R.drawable.ic_stat_download)
            // profile-notifications: a fixed sentence, it names no video and no chat
            .setContentTitle(L.notifyDownloadingForLater)
            .setContentIntent(AndroidTransferNotifier.openDownloads(this))
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        private const val TAG = "DownloadJob"

        /** Apart from [BackgroundChecks]'s. */
        const val JOB_ID = 4310

        private const val CONNECT_WAIT_MS = 90_000L

        /** A job of this process is running, so another [schedule] would stop it and is skipped. */
        @Volatile internal var active = false

        /** What a stop of the job left to carry on, and for which profile; this process only. */
        @Volatile internal var stopped: Pair<AccountStamp, Set<Int>>? = null

        /** Null when the queue is read and can run, else whether the job is to be tried again. */
        internal suspend fun openQueue(context: Context): Boolean? {
            // A run that crashes soon after opening starts nothing by itself (SafeMode).
            if (SafeMode.active) return false
            // The job may be all that started the process: the queue is read before anything runs.
            Td.start(context)
            if (Td.sessionFor(Accounts.stamp, CONNECT_WAIT_MS) == null) {
                // Signed out has nothing to wait for; anything else is tried again later.
                val auth = Td.auth.value
                return auth == AuthState.Ready || auth == AuthState.Connecting
            }
            OfflineDownloads.restore(context)
            return if (OfflineDownloads.rowsOwner == Accounts.stamp) null else true
        }

        /**
         * The rows a run of the job carries on: what an earlier stop of it left, and, when the open
         * profile is not behind its PIN, what a kill or a restart cut off (the rule of BG-1e).
         */
        internal suspend fun rowsToResume(hidden: Flow<Boolean> = ProfileUnlock.hidden()): List<Int> {
            val mine = stopped?.takeIf { it.first == Accounts.stamp }?.second.orEmpty()
            stopped = null
            val left = OfflineDownloads.ordered
                .filter { it.fileId in mine && it.interrupted && it.stage == OfflineDownloads.Stage.Paused }
                .map { it.fileId }
            if (hidden.first()) return left
            return (left + OfflineDownloads.takeInterrupted()).distinct()
        }

        /**
         * Asks for the job. False when Android will not take it (asked from the background), and
         * the foreground service goes on as before.
         */
        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        fun schedule(context: Context, bytes: Long): Boolean {
            if (active) return true
            return runCatching {
                val info = JobInfo.Builder(JOB_ID, ComponentName(context, DownloadJob::class.java))
                    .setUserInitiated(true)
                    // Any line: "Wi-Fi only" is the queue's own rule, and it can change meanwhile.
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setEstimatedNetworkBytes(if (bytes > 0) bytes else JobInfo.NETWORK_BYTES_UNKNOWN.toLong(), 0)
                    .setPersisted(true)
                    // The shortest wait Android allows after it stopped the job, instead of 30 s and doubling.
                    .setBackoffCriteria(JobInfo.DEFAULT_INITIAL_BACKOFF_MILLIS / 3, JobInfo.BACKOFF_POLICY_LINEAR)
                    .build()
                context.getSystemService(JobScheduler::class.java).schedule(info) == JobScheduler.RESULT_SUCCESS
            }.onFailure { Log.w(TAG, "the download job was not scheduled", it) }.getOrDefault(false)
        }

        fun cancel(context: Context) {
            val _ = runCatching { context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID) }
        }
    }
}
