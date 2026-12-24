package com.tmplayer.ui.browse

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics

/** False inside a [KeptPane] that is behind another page: nothing in it may turn, ask or take the remote. */
internal val LocalPaneShown = compositionLocalOf { true }

/** Which showing of a [KeptPane] this is, so what a page reads as it opens can be read again on a return. */
internal val LocalPaneVisit = compositionLocalOf { 0 }

/**
 * The one switch for keeping a television's Home behind the other tabs. Off, Home is let go on
 * leaving and built again on the way back: turn it off if a weak television's memory rises by more
 * than 8 MB (PSS) with it, measured on Home, then on History, then on Home again.
 */
internal const val KEEP_HOME_BEHIND_TABS = true

/** Less free memory than this and a page left behind is given up rather than kept. */
private const val KEEP_FREE_BYTES = 120L * 1024 * 1024

private fun roomToKeep(context: Context): Boolean {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
    val info = ActivityManager.MemoryInfo()
    manager.getMemoryInfo(info)
    return !info.lowMemory && info.availMem >= KEEP_FREE_BYTES
}

private class Held {
    var composed = false
    var shown = false
    var key: Any? = null
    var trims = 0
    var focused = false
    var visits = 0
}

/**
 * A page that stays composed while another one is up, so coming back to it builds nothing: it is
 * not measured, placed or drawn, the remote cannot reach it and a screen reader does not hear it.
 * It is given up, and built afresh next time, when the system asks for memory, when [dropKey]
 * changes behind it (another account, the kids lock) and when [mayKeep] says there is no room.
 */
@Composable
internal fun KeptPane(
    shown: Boolean,
    dropKey: Any?,
    mayKeep: ((Context) -> Boolean)? = null,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val held = remember { Held() }
    var trims by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val callbacks = object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) trims++
            }

            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            @Deprecated("Android's own call, still made on the versions TMPlayer runs on")
            override fun onLowMemory() {
                trims++
            }
        }
        context.applicationContext.registerComponentCallbacks(callbacks)
        onDispose { context.applicationContext.unregisterComponentCallbacks(callbacks) }
    }
    val now = trims
    if (shown) {
        if (!held.shown) held.visits++
        held.composed = true
        held.key = dropKey
        held.trims = now
    } else if (held.composed) {
        val leaving = held.shown
        if (held.key != dropKey || held.trims != now || (leaving && !(KEEP_HOME_BEHIND_TABS && (mayKeep ?: ::roomToKeep)(context)))) held.composed = false
    }
    held.shown = shown
    if (!held.composed) return
    val focusManager = LocalFocusManager.current
    // The remote does not stay behind on a page that is no longer drawn.
    SideEffect { if (!shown && held.focused) focusManager.clearFocus(force = true) }
    Layout(
        content = {
            CompositionLocalProvider(LocalPaneShown provides shown, LocalPaneVisit provides held.visits, content = content)
        },
        modifier = Modifier
            .onFocusChanged { held.focused = it.hasFocus }
            .focusProperties { onEnter = { if (!held.shown) cancelFocusChange() } }
            .focusGroup()
            .then(if (shown) Modifier else Modifier.clearAndSetSemantics {}),
    ) { measurables, constraints ->
        // Not measured while hidden, so a lazy list in it composes nothing new.
        if (!shown) return@Layout layout(0, 0) {}
        val placeables = measurables.map { it.measure(constraints) }
        layout(placeables.maxOfOrNull { it.width } ?: 0, placeables.maxOfOrNull { it.height } ?: 0) {
            placeables.forEach { it.place(0, 0) }
        }
    }
}
