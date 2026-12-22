package com.tmplayer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import com.tmplayer.data.PerfTag

/** True under a page on its way out: still composed, and no longer the one on show. */
internal val LocalPageLeaving = compositionLocalOf { false }

/** Marks [content] as leaving once [leaving] says so; [leaving] is not read in a release. */
@Composable
internal fun PerfLeaving(leaving: () -> Boolean, content: @Composable () -> Unit) {
    if (PerfTag.sink == null) {
        content()
    } else {
        CompositionLocalProvider(LocalPageLeaving provides (LocalPageLeaving.current || leaving()), content = content)
    }
}

/**
 * Names the page it is composed in, for the debug frame profiler, for as long as it is up: closing it
 * restores the name underneath. A release has no profiler, so this is one null check. iOS has a no-op
 * of the same name (src/iosMain).
 */
@Composable
internal fun PerfPage(name: String) {
    if (PerfTag.sink == null || LocalPageLeaving.current) return
    val view = LocalView.current
    DisposableEffect(name, view) {
        val token = PerfTag.push(name)
        val unwatch = PerfTag.window?.invoke(view)
        onDispose {
            unwatch?.invoke()
            PerfTag.pop(token)
        }
    }
}

/** Tells the profiler the page [name] has its content up, once [loaded]. */
@Composable
internal fun PerfReady(name: String, loaded: Boolean = true) {
    if (!loaded || PerfTag.sink == null) return
    LaunchedEffect(name) { PerfTag.ready(name) }
}
