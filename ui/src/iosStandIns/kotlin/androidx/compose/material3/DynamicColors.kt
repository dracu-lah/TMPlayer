package androidx.compose.material3

import android.content.Context
import com.tmplayer.ui.theme.TmSchemes

// Material You's wallpaper colours exist on Android 12 and later only. On iOS the screens ask
// whether to offer them (wallpaperColoursOffered is false) before calling these, so these answer
// with TMPlayer's brand schemes rather than Compose's generic lavender defaults.

fun dynamicDarkColorScheme(context: Context): ColorScheme = TmSchemes.of(dark = true)

fun dynamicLightColorScheme(context: Context): ColorScheme = TmSchemes.of(dark = false)
