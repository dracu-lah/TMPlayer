package com.tmplayer

import androidx.compose.runtime.Composable

/** Android's debug frame profiler names its pages here; iOS has no profiler. */
@Composable
@Suppress("UNUSED_PARAMETER")
internal fun PerfPage(name: String) = Unit

@Composable
@Suppress("UNUSED_PARAMETER")
internal fun PerfReady(name: String, loaded: Boolean = true) = Unit
