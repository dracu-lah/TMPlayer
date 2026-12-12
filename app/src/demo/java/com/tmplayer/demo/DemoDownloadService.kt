package com.tmplayer.demo

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import androidx.core.app.ServiceCompat
import com.tmplayer.R
import com.tmplayer.data.AndroidTransferNotifier
import com.tmplayer.data.FormFactor
import com.tmplayer.data.OldAndroid
import com.tmplayer.data.notificationBuilder
import com.tmplayer.i18n.L
import com.tmplayer.platform.Logger
import com.tmplayer.player.StreamStats

/**
 * The demo's downloads in the foreground (CP35, dataSync): one sample video at a time, with its
 * progress and a Cancel in the shade. A worker thread drains [DemoDownloads]; when the queue is
 * empty, the demo was left, or the system's time is up, the service stops and takes its
 * notification with it. Not exported; nothing here is for a signed in profile.
 */
class DemoDownloadService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private var worker: Thread? = null

    @Volatile private var lastShown = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            DemoDownloads.runningSlug()?.let { DemoDownloads.cancel(this, it) }
            // Started only to cancel (the service was gone): nothing runs, so it must not linger.
            if (worker == null) stopNow()
            return START_NOT_STICKY
        }
        AndroidTransferNotifier.ensureChannel(this)
        // The foreground call comes first on every start: the system gives only seconds for it.
        val first = progressNotification(null, 0, 0)
        val foreground = runCatching {
            // profile-notifications: the demo has no profile; its one notification is cancelled by DemoDownloads.clear
            ServiceCompat.startForeground(this, NOTIFICATION_ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        }
        foreground.exceptionOrNull()?.let {
            // Not allowed to be foreground (started from the background): no silent background fetch.
            Logger.w(TAG, "the download service could not go to the foreground", it)
            DemoDownloads.abort()
            stopNow()
            return START_NOT_STICKY
        }
        if (!DemoSession.active.value) {
            // A start after the demo was left (a late tap, a restart): nothing to fetch, nothing to show.
            stopNow()
            return START_NOT_STICKY
        }
        if (worker == null) startWorker()
        return START_NOT_STICKY
    }

    private fun startWorker() {
        val app = applicationContext
        worker = Thread({
            DemoDownloads.drain(
                app,
                onClip = { clip -> show(clip, 0, clip.sizeBytes, force = true) },
                onProgress = { clip, done, total -> show(clip, done, total, force = false) },
                onSaved = { clip -> saved(clip) },
            )
            main.post { workerEnded() }
        }, "tm-demo-download").also { it.start() }
    }

    private fun workerEnded() {
        worker = null
        // A clip asked for while the worker was ending would otherwise wait for nobody.
        if (DemoSession.active.value && DemoDownloads.hasWork()) startWorker() else stopNow()
    }

    private fun show(clip: DemoClip, done: Long, total: Long, force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastShown < SHOW_EVERY_MS) return
        lastShown = now
        // profile-notifications: the demo has no profile; this is the service's own foreground notification
        runCatching { manager().notify(NOTIFICATION_ID, progressNotification(clip, done, total)) }
    }

    private fun saved(clip: DemoClip) {
        if (!DemoSession.active.value) return
        if (FormFactor.isTv(this)) {
            // No shade on a television: a toast says it, as the real downloads do.
            main.post { Toast.makeText(applicationContext, "${clip.title}: ${L.demoDownloadDone}", Toast.LENGTH_SHORT).show() }
            return
        }
        // profile-notifications: the demo has no profile; cancelled by DemoDownloads.clear on leaving
        val done = notificationBuilder(this, AndroidTransferNotifier.CHANNEL_ID, OldAndroid.IMPORTANCE_LOW)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(clip.title) // profile-notifications: the demo has no profile
            .setContentText(L.demoDownloadDone)
            .setContentIntent(openPage())
            .setAutoCancel(true)
            .build()
        // profile-notifications: the demo has no profile; cancelled by DemoDownloads.clear on leaving
        runCatching { manager().notify(DONE_ID, done) }
    }

    /**
     * Android 15 gives data sync services a shared 6 hour allowance and calls this when it is
     * spent; the service has to stop within seconds. Whatever is running is cancelled.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Logger.w(TAG, "the system's time for this foreground service is up (type $fgsType)")
        DemoDownloads.abort()
        stopNow()
    }

    override fun onDestroy() {
        // Left, timed out or taken down: no fetch goes on without a service to show it.
        DemoDownloads.abort()
        // The done notification is not cancelled here: this service ends right after the last clip
        // saved, and the notice is for the person to see. DemoDownloads.clear cancels it on leaving.
        runCatching { manager().cancel(NOTIFICATION_ID) }
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun stopNow() {
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    // profile-notifications: the demo has no profile; its one notification is cancelled by DemoDownloads.clear
    private fun progressNotification(clip: DemoClip?, done: Long, total: Long): Notification {
        val cancel = PendingIntent.getService(
            this,
            0,
            Intent(this, DemoDownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val permille = if (total > 0) ((done.toFloat() / total) * 1000).toInt().coerceIn(0, 1000) else 0
        return notificationBuilder(this, AndroidTransferNotifier.CHANNEL_ID, OldAndroid.IMPORTANCE_LOW)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(clip?.title ?: L.demoAccount) // profile-notifications: the demo has no profile
            .setContentText(if (total > 0) "${StreamStats.formatBytes(done)} / ${StreamStats.formatBytes(total)}" else null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(1000, permille, clip == null)
            .setContentIntent(openPage())
            .addAction(Notification.Action.Builder(null, L.commonCancel, cancel).build())
            .build()
    }

    /** The demo's Downloads page. */
    private fun openPage(): PendingIntent = PendingIntent.getActivity(
        this,
        1,
        DemoActivity.intent(this)
            .putExtra(DemoDownloads.EXTRA_OPEN, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun manager(): NotificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager

    companion object {
        /** The progress notification's id, cancelled by [DemoSession.leave]. */
        const val NOTIFICATION_ID = 90_201

        /** The "saved" notification's id, cancelled by [DemoDownloads.clear]. */
        const val DONE_ID = 90_202

        private const val ACTION_CANCEL = "com.tmplayer.demo.CANCEL_DOWNLOAD"
        private const val TAG = "tm-demo"
        private const val SHOW_EVERY_MS = 500L
    }
}
