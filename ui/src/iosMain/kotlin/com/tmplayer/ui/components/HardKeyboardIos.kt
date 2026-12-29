package com.tmplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.KeyEvent

/** iPhone and iPad fields are always typing, so no key's source is asked about. */
@Suppress("UNUSED_PARAMETER")
fun platformHardKey(event: KeyEvent): Boolean = false

/** Asked only for a television field. */
@Composable
fun hardKeyboardAttached(): Boolean = false

/** iPhone and iPad: no field is ever closed, so no key is held back. */
@Composable
fun rememberKeyReplay(): (KeyEvent) -> (() -> Unit) = { {} }
