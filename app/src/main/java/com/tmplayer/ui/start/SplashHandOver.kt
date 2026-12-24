package com.tmplayer.ui.start

import android.app.Activity
import android.os.Build
import android.view.Choreographer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.activity.compose.LocalActivity
import androidx.core.splashscreen.SplashScreen
import androidx.core.view.WindowCompat
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.components.StartArt
import com.tmplayer.ui.components.StartFill
import com.tmplayer.ui.components.StartLoader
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

/**
 * Android 12 and later on a phone or tablet: the system's splash stays over the app's first frame
 * until the app's loader stands where it stood, its slider at the same value, then goes. Below 12
 * the library would build a second splash on our main thread, and a television shows no icon, so
 * neither gets a listener. Nothing here waits for Telegram or the disk.
 */
fun handOverSplash(splash: SplashScreen, activity: Activity) {
    if (Build.VERSION.SDK_INT < 31 || FormFactor.isTv(activity)) return
    splash.setOnExitAnimationListener { view ->
        leaveSplash(
            began = { view.iconAnimationStartMillis },
            now = System.currentTimeMillis(),
            nextFrame = { then -> Choreographer.getInstance().postFrameCallback { then() } },
            remove = view::remove,
        )
    }
}

/** The hand-over itself. [remove] is called once on every path, after two frames have been drawn. */
internal fun leaveSplash(began: () -> Long, now: Long, nextFrame: (() -> Unit) -> Unit, remove: () -> Unit) {
    try {
        val start = began()
        val elapsed = now - start
        val from = when {
            // No icon was shown (a start from a notification): the slider starts at 0.
            start == 0L -> 0f
            elapsed !in 1..OLDEST_MS -> StartFill.SPLASH_TO
            else -> StartFill.splashValue(elapsed)
        }
        StartLoader.handOver(from, icon = start != 0L)
    } finally {
        nextFrame { nextFrame(remove) }
    }
}

private const val OLDEST_MS = 60_000L
