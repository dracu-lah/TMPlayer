package com.tmplayer.ui.lock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.tmplayer.data.AppLockSettings
import com.tmplayer.data.ChatGate
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SettingsUnlock
import com.tmplayer.data.SignOutGate
import com.tmplayer.ui.i18n.LocalStrings
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf

/**
 * The one gate for a change of which chats show, asked from outside the picker and Settings. Under the
 * kids lock it always waits for the PIN. Without it, a set PIN is asked unless [unlocked] says it was
 * already given for this visit ([SignOutGate]'s rule), and with no PIN the change runs at once. A change
 * pressed before the lock is read is held until it is.
 */
class KidsPinGate(
    private val unlocked: StateFlow<Boolean> = SettingsUnlock.unlocked,
    /** The PIN given for a visit to the Chats page counts too, for a change made from that page. */
    private val chats: StateFlow<Boolean>? = null,
) {
    private var lock: AppLockSettings? = null

    var pending by mutableStateOf<(() -> Unit)?>(null)
        private set

    /** The pad is due for what is [pending]; false while the lock is still being read. */
    var asking by mutableStateOf(false)
        private set

    fun run(change: () -> Unit) {
        val kids = ChatGate.allowed.value != null || lock?.kids == true
        val way = if (kids) SignOutGate.Pin else SignOutGate.of(lock, unlocked.value || chats?.value == true, false)
        pending = change.takeUnless { way == SignOutGate.Open }
        asking = way == SignOutGate.Pin
        if (way == SignOutGate.Open) change()
    }

    /** The lock as the store has it now, null while unread. */
    fun settle(read: AppLockSettings?) {
        lock = read ?: return
        val held = pending ?: return
        if (!asking) run(held)
    }

    fun pass() {
        val change = pending
        drop()
        change?.invoke()
    }

    fun drop() {
        pending = null
        asking = false
    }
}

/**
 * A [KidsPinGate] that reads the lock from [settings] and forgets what it holds when the app leaves
 * the screen. With no store there is no PIN to read.
 */
@Composable
fun rememberKidsPinGate(
    settings: SettingsStore?,
    unlocked: StateFlow<Boolean> = SettingsUnlock.unlocked,
    chats: StateFlow<Boolean>? = null,
): KidsPinGate {
    val gate = remember(unlocked, chats) { KidsPinGate(unlocked, chats) }
    val lock by remember(settings) { settings?.appLock ?: flowOf(AppLockSettings()) }.collectAsState(initial = null)
    LaunchedEffect(gate, lock) { gate.settle(lock) }
    DisposableEffect(gate) {
        val stop = SettingsUnlock.onAppLeft(gate::drop)
        onDispose { stop() }
    }
    return gate
}

/** The pad for what [gate] holds; the caller puts it in a window of its own while [KidsPinGate.asking]. */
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
