package com.tmplayer

import androidx.compose.runtime.Composable

/** As on Android, for the shared screens; iOS has no profiler to read it. */
@Composable
internal fun PerfLeaving(@Suppress("UNUSED_PARAMETER") leaving: () -> Boolean, content: @Composable () -> Unit) = content()

/** Android's debug frame profiler names its pages here; iOS has no profiler. */
@Composable
@Suppress("UNUSED_PARAMETER")
internal fun PerfPage(name: String) = Unit

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun PerfReady(name: String, loaded: Boolean = true) = Unit
