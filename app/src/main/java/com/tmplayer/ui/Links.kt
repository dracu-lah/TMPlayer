package com.tmplayer.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.ui.platform.UriHandler
import com.tmplayer.data.LinkTarget

/*
 * The one way a web address is opened. A Custom Tab needs no library: it is an ACTION_VIEW intent
 * with a session extra, which a browser without tabs ignores and opens as usual.
 */
private const val EXTRA_SESSION = "android.support.customtabs.extra.SESSION"
private const val EXTRA_TOOLBAR_COLOR = "android.support.customtabs.extra.TOOLBAR_COLOR"
private const val EXTRA_COLOR_SCHEME = "androidx.browser.customtabs.extra.COLOR_SCHEME"
private const val SCHEME_LIGHT = 1
private const val SCHEME_DARK = 2

/** A second press inside this opens nothing more. */
private const val SECOND_PRESS_MS = 1_000L

/** The app's ground as the theme last drew it, which a tab's bar is coloured with. */
internal object LinkGround {
    var argb: Int = 0xFF000000.toInt()
    var dark: Boolean = true
}

private var lastTab = ""
private var lastTabAt = 0L

/**
 * Opens [url], and says whether something took it.
 *
 * [LinkTarget] decides between a tab over the app and the browser or app that owns the address.
 * [outside] is for an address that never goes in a tab: one out of a message, a chat description or
 * an ad, or one opened where no screen stays behind it.
 */
internal fun openWeb(context: Context, url: String, outside: Boolean = false): Boolean {
    val tab = !outside && LinkTarget.inTab(url)
    val now = SystemClock.elapsedRealtime()
    if (tab && url == lastTab && now - lastTabAt in 0 until SECOND_PRESS_MS) return true
    // From the screen's own task, so Back comes back to the same screen.
    val activity = generateSequence(context) { (it as? ContextWrapper)?.baseContext }.firstOrNull { it is Activity }
    return runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        if (!tab || activity == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (tab) {
            intent.putExtras(Bundle().apply { putBinder(EXTRA_SESSION, null) })
            intent.putExtra(EXTRA_TOOLBAR_COLOR, LinkGround.argb)
            intent.putExtra(EXTRA_COLOR_SCHEME, if (LinkGround.dark) SCHEME_DARK else SCHEME_LIGHT)
        }
        (activity ?: context).startActivity(intent)
        if (tab) {
            lastTab = url
            lastTabAt = now
        }
    }.isSuccess
}

/** [openWeb] for the shared screens, which open through Compose's LocalUriHandler. */
internal class AppUriHandler(private val context: Context) : UriHandler {
    override fun openUri(uri: String) {
        require(openWeb(context, uri)) { "Nothing opens $uri" }
    }
}
