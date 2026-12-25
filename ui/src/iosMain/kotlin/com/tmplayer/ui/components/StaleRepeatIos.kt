package com.tmplayer.ui.components

import androidx.compose.ui.input.key.KeyEvent

/** iPhone and iPad have no D-pad remote: no repeat is ever stale. */
@Suppress("UNUSED_PARAMETER")
fun platformStaleRepeat(event: KeyEvent): Boolean = false

/** iPhone and iPad slide no list, so no repeat is counted. */
@Suppress("UNUSED_PARAMETER")
fun platformKeyRepeats(event: KeyEvent): Int = 0
