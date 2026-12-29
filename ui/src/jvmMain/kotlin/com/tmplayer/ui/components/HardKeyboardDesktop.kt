package com.tmplayer.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.KeyEvent

/** The desktop field is always typing, so no key's source is asked about. */
@Suppress("UNUSED_PARAMETER")
fun platformHardKey(event: KeyEvent): Boolean = false

/** The desktop has no on screen keyboard that could hide because of a real one. */
@Composable
fun hardKeyboardAttached(): Boolean = false

/** The desktop: no field is ever closed, so no key is held back. */
@Composable
fun rememberKeyReplay(): (KeyEvent) -> (() -> Unit) = { {} }
