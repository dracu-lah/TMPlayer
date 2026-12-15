package com.tmplayer.ui.components

/** `Modifier.blur` draws a real blur from API 31; below it the modifier does nothing, so the cover leans on the minithumbnail alone. */
fun platformBlurDraws(): Boolean = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
