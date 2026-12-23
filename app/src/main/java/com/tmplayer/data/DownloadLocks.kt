package com.tmplayer.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager

/**
 * The processor and Wi-Fi kept awake while a download moves bytes (BG-1a, [DownloadAwake]): a
 * foreground service alone does not stop the phone sleeping with the screen off.
 *
 * The wake lock ends by itself after [TIMEOUT_MS] and is renewed every [RENEW_MS], so a path that
 * forgot to release cannot hold the phone awake for long. The Wi-Fi lock only up to Android 13:
 * from 14 it becomes a low latency one, which does nothing with the screen off.
 */
internal class DownloadLocks(context: Context) {
    private val app = context.applicationContext
    private val wake = (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tmplayer:download")
        .apply { setReferenceCounted(false) }
    private var renewedAtMs = 0L

    @SuppressLint("InlinedApi")
    @Suppress("DEPRECATION")
    private val wifi: WifiManager.WifiLock? = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.TIRAMISU) {
        (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "tmplayer:download")
            ?.apply { setReferenceCounted(false) }
    } else {
        null
    }

    val held: Boolean get() = wake.isHeld

    /** [hold] is read inside the lock, so a late refresh never takes back what [release] gave up. */
    @Synchronized
    fun update(nowMs: Long, hold: () -> Boolean) {
        if (!hold()) {
            release()
            return
        }
        if (!wake.isHeld || nowMs - renewedAtMs >= RENEW_MS) {
            wake.acquire(TIMEOUT_MS)
            renewedAtMs = nowMs
        }
        val lock = wifi ?: return
        if (onWifi()) {
            if (!lock.isHeld) lock.acquire()
        } else if (lock.isHeld) {
            lock.release()
        }
    }

    @Synchronized
    fun release() {
        val _ = runCatching { if (wake.isHeld) wake.release() }
        val _ = runCatching { if (wifi?.isHeld == true) wifi.release() }
    }

    private fun onWifi(): Boolean = runCatching {
        val manager = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        manager.getNetworkCapabilities(manager.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
    }.getOrDefault(false)

    private companion object {
        const val TIMEOUT_MS = 10 * 60_000L
        const val RENEW_MS = 5 * 60_000L
    }
}
