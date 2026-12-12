package com.tmplayer.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily

/** Manrope from the app's assets (`fonts/Manrope-<weight>.ttf`, API 23 and up), built once per context. */
@Composable
fun displayFamily(): FontFamily {
    val assets = LocalContext.current.applicationContext.assets
    return remember(assets) {
        FontFamily(DisplayFonts.WEIGHTS.map { Font("fonts/${DisplayFonts.file(it)}", assets, weight = it) })
    }
}
