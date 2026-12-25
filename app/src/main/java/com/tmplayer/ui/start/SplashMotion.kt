package com.tmplayer.ui.start

import android.animation.ValueAnimator
import android.content.res.Resources
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.tmplayer.R
import com.tmplayer.data.Effects
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.logFailure
import com.tmplayer.data.runCatchingCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The system splash cannot read "Reduce animations", so it is told: with motion reduced, or the
 * system's animations off, the next start gets the still theme; else the manifest's moving one
 * again. Called as the activity stops, never on the way in.
 */
object SplashMotion {
    fun theme(effects: Effects, animators: Boolean): Int =
        if (effects.reduced || !animators) R.style.Theme_TMPlayer_Starting_Still else Resources.ID_NULL

    fun remember(activity: ComponentActivity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        activity.lifecycleScope.launch {
            val _ = runCatchingCancellable {
                val effects = SettingsStore(activity).effects.first()
                activity.splashScreen.setSplashScreenTheme(theme(effects, ValueAnimator.areAnimatorsEnabled()))
            }.logFailure("SplashMotion", "setSplashScreenTheme")
        }
    }
}
