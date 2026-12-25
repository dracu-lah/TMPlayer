package com.tmplayer.ui.start

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.res.colorResource
import androidx.activity.compose.LocalActivity
import androidx.core.view.WindowCompat
import com.tmplayer.R
import com.tmplayer.ui.components.RESTING
import com.tmplayer.ui.components.StartArt
import com.tmplayer.ui.theme.LocalDarkTheme

/**
 * What the app's loader takes over from the system splash (SL-1): its ground, the logo's own slider
 * place, and light status bar icons while that dark ground is up. The splash leaves by itself, with
 * no exit listener (one blinked on the hand-over and held the splash longer), so a start with a
 * saved Home goes from the splash straight to Home. The mark's motion is the system's alone
 * (drawable-v31/splash_icon_motion).
 */
@Composable
fun startArt(): StartArt {
    val ground = colorResource(R.color.splash_background)
    return remember(ground) {
        StartArt(ground = ground, whileUp = { LightStatusIcons() }, fillOverContent = false, sliderFrom = RESTING)
    }
}

@Composable
private fun LightStatusIcons() {
    val dark = LocalDarkTheme.current
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(dark, window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        onDispose { controller.isAppearanceLightStatusBars = !dark }
    }
}
