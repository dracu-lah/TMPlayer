package com.tmplayer.dev

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicInteger

/**
 * Debug and preview builds only: holds the dev dumps ([NameDumpReceiver], [ChatDumpReceiver]) in
 * the foreground, so Android does not freeze the process while they read with the app out of sight
 * or the screen off. Stops itself when the last dump it holds is over. Not exported: only the
 * receivers start it, with their broadcast's action and extras.
 */
class DumpService : Service() {

    /** Dumps started through this service that are still running. */
    private val jobs = AtomicInteger()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val chats = intent?.action == ChatDumpReceiver.ACTION
        // profile-notifications: the dev build's dumps, a fixed title, no profile's titles in it
        val inFront = runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification(chats), type()) }
        inFront.exceptionOrNull()?.let {
            Log.w(NameDumpReceiver.TAG, "could not go to the foreground (${it.javaClass.simpleName}); keep the app open")
        }
        // A second start of a dump that is running is ignored there; the service stays until every
        // dump it holds has ended.
        jobs.incrementAndGet()
        val finished = { if (jobs.decrementAndGet() == 0) stop() }
        val started = if (chats) {
            ChatDumpReceiver.start(applicationContext, intent, finished)
        } else {
            NameDumpReceiver.start(applicationContext, intent, finished)
        }
        if (!started) finished()
        return START_NOT_STICKY
    }

    private fun stop() {
        val _ = runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    @Suppress("DEPRECATION")
    private fun notification(chats: Boolean): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                ?.createNotificationChannel(NotificationChannel(CHANNEL, "Dev dumps", NotificationManager.IMPORTANCE_LOW))
            // profile-notifications: the dev build's dumps, no profile's titles in it
            Notification.Builder(this, CHANNEL)
        } else {
            // profile-notifications: as above
            Notification.Builder(this)
        }
        val title = if (chats) "Dumping chats" else "Dumping video names"
        // profile-notifications: a fixed title, nothing of a profile
        return builder.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(title).setOngoing(true).build()
    }

    private fun type(): Int = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0

    companion object {
        private const val CHANNEL = "tmdump"
        private const val NOTIFICATION_ID = 0x7d0d

        /**
         * Runs the dump [broadcast] asks for under this service. A foreground service keeps the
         * process from being frozen while it reads, screen off or app out of sight; a receiver's
         * goAsync gets a few seconds. Where Android refuses the service, [inProcess] runs the dump
         * in the process anyway, and the app must be kept open.
         */
        fun launch(app: Context, broadcast: Intent, inProcess: (Context) -> Unit) {
            val started = runCatching {
                ContextCompat.startForegroundService(app, Intent(app, DumpService::class.java).setAction(broadcast.action).putExtras(broadcast))
            }
            started.exceptionOrNull()?.let { refused ->
                Log.w(NameDumpReceiver.TAG, "foreground service refused (${refused.javaClass.simpleName}); running in the app, keep it open")
                inProcess(app)
            }
        }
    }
}
