package com.tmplayer.ui.components

/** Whether this device's fonts have [emoji]: an old television may have none, and would draw a box. */
fun canDrawEmoji(emoji: String): Boolean = android.graphics.Paint().hasGlyph(emoji)
