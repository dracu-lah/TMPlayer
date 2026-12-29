package com.tmplayer.ui.components

import android.content.res.Configuration
import android.view.InputDevice
import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.remember

/** A key from a real keyboard (USB, Bluetooth), not a remote's pad or a key the keyboard app made. */
fun platformHardKey(event: KeyEvent): Boolean {
    val device = event.nativeKeyEvent.device ?: return false
    return !device.isVirtual && device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC
}

/** Whether Android counts a real keyboard as attached and usable. */
@Composable
fun hardKeyboardAttached(): Boolean {
    val config = LocalConfiguration.current
    return config.keyboard == Configuration.KEYBOARD_QWERTY &&
        config.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_YES
}

/** Copies a key so that it can be given to this window once more, later. */
@Composable
fun rememberKeyReplay(): (KeyEvent) -> (() -> Unit) {
    val view = LocalView.current
    return remember(view) {
        { event ->
            // Copied now: the system reuses the event once it has been handled.
            val kept = android.view.KeyEvent(event.nativeKeyEvent)
            val send: () -> Unit = { view.dispatchKeyEvent(kept) }
            send
        }
    }
}
