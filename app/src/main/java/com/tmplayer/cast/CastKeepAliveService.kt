package com.tmplayer.cast

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import com.tmplayer.R
import com.tmplayer.data.notificationBuilder
import com.tmplayer.data.stopForegroundRemoving
import com.tmplayer.i18n.L
import com.tmplayer.platform.JobFailures
import com.tmplayer.player.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps a cast alive with the screen off (HX40, Q4). The cast server lives in the player activity
 * and the TV reads the video from it, so without this Android would put the CPU and the Wi-Fi to
 * sleep or freeze the cached process, and the TV would starve once its buffer ran out. Google's
 * Cast framework (22.x) runs no foreground service of its own, so both kinds of cast need this.
 *
 * Started when a video has loaded on the TV and stopped when the cast ends, is lost or is closed
 * for sitting paused, so nothing is held while nothing is cast ([KeepAliveHolders]). It holds, for
 * that time only:
 * - a foreground service of the media playback type with a notification;
 * - a Wi-Fi lock, and a partial wake lock capped at four hours.
 *
 * What it shows follows the holds ([KeepAliveHolders]), each kind's own. While a DLNA cast holds
 * it, it has Play or Pause and Stop casting and a media session of its own, so the lock screen and
 * a headset's buttons reach the TV. A Google Cast has the framework's notification and session for
 * those (and the TV's volume on the phone's keys), so for it this one, quiet on a low importance
 * channel, only says it keeps the cast going and offers Stop casting, with no second session. The
 * Cast framework has no way to run its own notification as a foreground service, so this one is it.
 * The buttons and the session forward to the one [CastSupport].
 *
 * Not exported. A start Android refuses (the app in the background) is logged by [AndroidKeepAlive]
 * and tried again when the app is next in view ([KeepAliveHolders.onForeground]).
 */
class CastKeepAliveService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + JobFailures.handler(TAG))
    private var session: MediaSession? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var watching = false

    private val holders get() = AndroidKeepAlive.holders
    private val shown get() = KeepAliveHolders.shown(holders.holds.value)
    private val ownSession get() = shown?.first == CastKind.Dlna
    private val title get() = shown?.second?.title.orEmpty()
    private val device get() = shown?.second?.device.orEmpty()

    /** The profile whose video is on the TV (HX88); a switch ends the cast and its notification. */
    private val owner = com.tmplayer.data.Accounts.stamp

    init {
        com.tmplayer.data.ProfileJobs.stopOnSwitch(scope, owner) {
            Cast.existing()?.endSession()
            holders.releaseAll()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val support = Cast.existing()
        when (intent?.action) {
            ACTION_TOGGLE -> {
                if (support != null) {
                    if (playing(support)) support.pause() else support.play()
                }
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                support?.endSession()
                holders.releaseAll()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        PlaybackService.ensureChannel(this)
        runCatching {
            val first = notification(true)
            // Through the one choke point (HX88): neutral while the open profile is hidden.
            com.tmplayer.data.ProfileNotifications.foreground(this, NOTIFICATION_ID, first, com.tmplayer.data.ProfileNotifications.Kind.Ongoing, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK, owner)
        }.onFailure { Log.w(TAG, "Not allowed into the foreground", it) }
        holdLocks()
        if (!watching) {
            watching = true
            // Each kind's hold as it comes and goes: the DLNA session lives only while DLNA holds,
            // and the service ends once nothing does.
            scope.launch {
                holders.holds.collect { holds ->
                    if (holds.isEmpty()) {
                        stopSelf()
                    } else {
                        if (ownSession) ensureSession() else releaseSession()
                        publish(Cast.existing())
                    }
                }
            }
            if (support != null) {
                scope.launch {
                    support.remote.map { it.media?.state to it.durationMs }.distinctUntilChanged().collect { publish(support) }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun playing(support: CastSupport): Boolean = when (support.remote.value.media?.state) {
        ReceiverState.Playing, ReceiverState.Buffering, ReceiverState.Loading -> true
        else -> false
    }

    private fun publish(support: CastSupport?) {
        val isPlaying = support != null && playing(support)
        val media = support?.remote?.value ?: RemoteStatus()
        session?.let { s ->
            val state = if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
            s.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO)
                    .setState(state, media.media?.positionMs ?: PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (isPlaying) 1f else 0f)
                    .build(),
            )
            com.tmplayer.data.ProfileMedia.setMetadata(
                this,
                s,
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, L.castCastingTo(device))
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, media.durationMs)
                    .build(),
            )
        }
        val _ = runCatching { com.tmplayer.data.ProfileNotifications.post(this, NOTIFICATION_ID, notification(isPlaying), com.tmplayer.data.ProfileNotifications.Kind.Ongoing, owner) }
    }

    private fun ensureSession() {
        if (session != null) return
        session = runCatching {
            // profile-notifications: its metadata goes through ProfileMedia
            MediaSession(this, "TMPlayerDlna").apply {
                setCallback(object : MediaSession.Callback() {
                    override fun onPlay() { Cast.existing()?.play() }
                    override fun onPause() { Cast.existing()?.pause() }
                    override fun onSeekTo(pos: Long) { Cast.existing()?.seek(pos) }
                    override fun onStop() { Cast.existing()?.endSession() }
                })
                isActive = true
            }
        }.onFailure { Log.w(TAG, "No media session", it) }.getOrNull()
    }

    private fun releaseSession() {
        val _ = runCatching { session?.release() }
        session = null
    }

    private fun notification(isPlaying: Boolean): Notification {
        val stop = action(R.drawable.ic_notify_cancel, L.castStop, ACTION_STOP)
        val tap = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val builder = notificationBuilder(this, PlaybackService.CHANNEL_ID, android.app.NotificationManager.IMPORTANCE_LOW)
            .setSmallIcon(R.drawable.ic_cast)
            .setContentTitle(title.ifBlank { device })
            .setContentText(if (ownSession) L.castCastingTo(device) else L.castKeepsGoing(device))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(tap)
        if (!ownSession) return builder.addAction(stop).build()
        val toggle = action(if (isPlaying) R.drawable.ic_notify_pause else R.drawable.ic_notify_resume, if (isPlaying) L.commonPause else L.commonPlay, ACTION_TOGGLE)
        val style = Notification.MediaStyle().setShowActionsInCompactView(0, 1)
        session?.let { style.setMediaSession(it.sessionToken) }
        return builder.addAction(toggle).addAction(stop).setStyle(style).build()
    }

    private fun action(icon: Int, label: String, action: String): Notification.Action {
        val pi = PendingIntent.getService(
            this,
            action.hashCode(),
            Intent(this, CastKeepAliveService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Action.Builder(Icon.createWithResource(this, icon), label, pi).build()
    }

    private fun holdLocks() {
        runCatching {
            if (wifiLock?.isHeld != true) {
                val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                // Android 10+ ignores WIFI_MODE_FULL_LOW_LATENCY when the screen turns off, dropping
                // background cast streams. WIFI_MODE_FULL_HIGH_PERF stays active with the screen off.
                @Suppress("DEPRECATION")
                val mode = WifiManager.WIFI_MODE_FULL_HIGH_PERF
                wifiLock = wifi.createWifiLock(mode, "tmplayer-cast").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }.onFailure { Log.w(TAG, "No Wi-Fi lock", it) }
        runCatching {
            if (wakeLock?.isHeld != true) {
                val power = getSystemService(POWER_SERVICE) as PowerManager
                wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tmplayer:cast").apply {
                    setReferenceCounted(false)
                    // A film is not longer than this; a forgotten cast does not hold the CPU for ever.
                    acquire(MAX_HOLD_MS)
                }
            }
        }.onFailure { Log.w(TAG, "No wake lock", it) }
    }

    override fun onDestroy() {
        scope.cancel()
        val _ = runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        val _ = runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
        releaseSession()
        stopForegroundRemoving()
        holders.serviceStopped()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "TMPlayerCast"
        private const val NOTIFICATION_ID = 0x7A3
        private const val MAX_HOLD_MS = 4 * 60 * 60_000L
        private const val ACTION_TOGGLE = "com.tmplayer.cast.TOGGLE"
        private const val ACTION_STOP = "com.tmplayer.cast.STOP"

        fun intent(context: Context): Intent = Intent(context, CastKeepAliveService::class.java)
    }
}
