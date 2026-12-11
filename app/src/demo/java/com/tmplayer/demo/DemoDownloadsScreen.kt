package com.tmplayer.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.tmplayer.platform.Logger

/** The demo's Downloads page (CP35): the sample videos downloaded, with Play, Cancel and Remove. Not built yet. */
@Composable
fun DemoDownloadsScreen(onPlay: (DemoClip) -> Unit, onBack: () -> Unit) {
    LaunchedEffect(Unit) { Logger.i("tm-demo", "demo downloads page not built yet") }
}
