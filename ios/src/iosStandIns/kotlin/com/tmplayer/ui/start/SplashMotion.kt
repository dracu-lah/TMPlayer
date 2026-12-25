package com.tmplayer.ui.start

import androidx.activity.ComponentActivity

/** iOS's launch screen never moves: there is no splash theme to choose for the next start. */
object SplashMotion {
    fun remember(@Suppress("UNUSED_PARAMETER") activity: ComponentActivity) = Unit
}
