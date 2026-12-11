package com.tmplayer.demo

import android.app.Service
import android.content.Intent
import android.os.IBinder
import com.tmplayer.platform.Logger

/**
 * The demo's downloads in the foreground (CP35, dataSync): one sample video at a time, with its
 * progress in the shade. Not built yet: a start only logs and stops.
 */
class DemoDownloadService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Logger.i("tm-demo", "download service started, not built yet")
        stopSelf(startId)
        return START_NOT_STICKY
    }

    companion object {
        /** The progress notification's id, cancelled by [DemoSession.leave]. */
        const val NOTIFICATION_ID = 90_201
    }
}
