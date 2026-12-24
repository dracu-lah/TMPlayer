package com.tmplayer.ui.start

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.activity.compose.LocalActivity
import androidx.core.view.WindowCompat
import com.tmplayer.R
import com.tmplayer.ui.components.StartArt
import com.tmplayer.ui.theme.LocalDarkTheme

/**
 * What the app's loader takes over from the system splash (SL-1): its ground, the word at its foot
 * (Android 12 and later, drawn only after a hand-over that had an icon) and light status bar icons
 * while that dark ground is up.
 */
@Composable
fun startArt(): StartArt {
    val ground = colorResource(R.color.splash_background)
    return remember(ground) {
        StartArt(
            ground = ground,
            word = if (Build.VERSION.SDK_INT >= 31) ({ painterResource(R.drawable.splash_brand) }) else null,
            whileUp = { LightStatusIcons() },
        )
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
