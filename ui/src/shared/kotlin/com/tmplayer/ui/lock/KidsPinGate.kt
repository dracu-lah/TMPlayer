package com.tmplayer.ui.lock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.tmplayer.data.ChatGate
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SettingsUnlock
import com.tmplayer.ui.i18n.LocalStrings

/** A change of which chats show, from a chat's own menu: under the kids lock it waits for the PIN. */
class KidsPinGate {
    var pending by mutableStateOf<(() -> Unit)?>(null)
        private set

    fun run(change: () -> Unit) {
        if (ChatGate.allowed.value == null) change() else pending = change
    }

    fun pass() {
        val change = pending
        pending = null
        change?.invoke()
    }

    fun drop() {
        pending = null
    }
}

/** A [KidsPinGate] that forgets what it holds when the app leaves the screen. */
@Composable
fun rememberKidsPinGate(): KidsPinGate {
    val gate = remember { KidsPinGate() }
    DisposableEffect(gate) {
        val stop = SettingsUnlock.onAppLeft(gate::drop)
        onDispose { stop() }
    }
    return gate
}

/** The pad for what [gate] holds; the caller puts it in a window of its own. */
@Composable
fun KidsPinPad(gate: KidsPinGate, settings: SettingsStore, modifier: Modifier = Modifier) {
    PinPad(
        settings = settings,
        purpose = PinPurpose.Check,
        title = LocalStrings.current.lockEnterPin,
        onDone = { gate.pass() },
        onCancel = gate::drop,
        modifier = modifier,
    )
}
