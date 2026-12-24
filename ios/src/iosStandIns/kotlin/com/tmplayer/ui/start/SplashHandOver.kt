package com.tmplayer.ui.start

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.core.splashscreen.SplashScreen
import com.tmplayer.ui.components.StartArt

/** iOS's launch screen is still and empty: the loader starts on the theme's own ground. */
@Composable
fun startArt(): StartArt? = null

@Suppress("UNUSED_PARAMETER")
fun handOverSplash(splash: SplashScreen, activity: Activity) {}
