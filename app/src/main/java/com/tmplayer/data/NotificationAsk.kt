package com.tmplayer.data

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.tmplayer.i18n.L

/**
 * Android 13's question about notifications, and the way back after a no (WP-38).
 *
 * The question is asked through the Activity Result API ([launcher], put here by the shell's
 * composition), so the answer is read: the "asked" mark is written when the answer comes, not before
 * it, and a refusal that Android will not ask again about is told apart from a question not yet put
 * ([canAsk]). After two refusals nothing shows when the permission is requested, so the only way
 * back is the system's own settings page for the app ([openSettings]).
 */
object NotificationAsk {
    private const val ONCE_PREFS = "once"
    private const val ASKED = "asked_notifications"

    /** Puts the system's question; null until the shell has composed. */
    @Volatile
    var launcher: (() -> Unit)? = null

    /** True between putting the question and its answer. */
    @Volatile
    var pending = false
        private set

    fun asked(context: Context): Boolean =
        context.getSharedPreferences(ONCE_PREFS, Context.MODE_PRIVATE).getBoolean(ASKED, false)

    /** The line to say after a no, kept from [requestOnce] until the answer comes. */
    @Volatile
    private var deniedLine: String? = null

    /** The answer came (either way): it is not asked about again by itself. [granted] is what was chosen, when known. */
    fun answered(context: Context, granted: Boolean? = null) {
        pending = false
        FirstUseAsks.notificationsUp(false)
        // A no to the in context question shows the way back once: Settings, Notifications.
        val line = deniedLine
        deniedLine = null
        if (granted == false && line != null) runCatching { Toast.makeText(context.applicationContext, line, Toast.LENGTH_LONG).show() }
        context.getSharedPreferences(ONCE_PREFS, Context.MODE_PRIVATE).edit().putBoolean(ASKED, true).apply()
    }

    /**
     * Whether the system would still show its question: Android 13 or later, not granted, and
     * either never refused or refused once (Android says so through the rationale flag).
     */
    fun canAsk(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return false
        val activity = context.findActivity() ?: return false
        return !asked(context) || activity.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** Asks now if the system will show its question; otherwise nothing (the Settings card is the way back). */
    fun request(context: Context) {
        if (!canAsk(context)) return
        val launch = launcher ?: return
        pending = true
        FirstUseAsks.notificationsUp(true)
        if (runCatching { launch() }.isFailure) {
            pending = false
            FirstUseAsks.notificationsUp(false)
        }
    }

    /**
     * The in context question ([FirstUseAsks]): at the first download that starts or the first video
     * watched to the end, once. Says in one line why ([why], shown as a toast), then puts the
     * system's question a moment later so the line can be read. [denied] is said after a no.
     * Does nothing when it was asked before (by any version, any screen), when the system will not
     * show it, or when one is on its way. True when it was put.
     */
    fun requestOnce(context: Context, why: String, denied: String): Boolean {
        if (pending || asked(context) || !canAsk(context)) return false
        pending = true
        FirstUseAsks.notificationsUp(true)
        deniedLine = denied
        runCatching { Toast.makeText(context.applicationContext, why, Toast.LENGTH_LONG).show() }
        Handler(Looper.getMainLooper()).postDelayed({
            pending = false
            request(context)
            if (!pending) FirstUseAsks.notificationsUp(false)
        }, EXPLAIN_MS)
        return true
    }

    /** How long the line about why is on its own before the system's question covers the screen. */
    private const val EXPLAIN_MS = 1_200L

    /**
     * The system's notification settings for this app: the page with the switch (Android 8 and
     * later), the app's details page when that one is not there.
     */
    fun openSettings(context: Context) {
        val app = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        if (context !is Activity) {
            app.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            details.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // Some TV builds have neither page: say why nothing opened rather than do nothing.
        runCatching { context.startActivity(app) }
            .recoverCatching { context.startActivity(details) }
            .onFailure {
                runCatching {
                    Toast.makeText(context.applicationContext, L.notifyBlocked, Toast.LENGTH_LONG).show()
                }
            }
    }

    private fun Context.findActivity(): Activity? {
        var current: Context? = this
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return null
    }
}
