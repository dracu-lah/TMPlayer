package com.tmplayer.ui.browse

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AuthState
import com.tmplayer.data.ChatGate
import com.tmplayer.data.EarlyHome
import com.tmplayer.data.HomeCache
import com.tmplayer.data.PendingPress
import com.tmplayer.ui.components.PlayPress
import com.tmplayer.ui.components.StartLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Whether the shell draws Home from the disk now, before Telegram is ready ([EarlyHome], UX2), and
 * the plumbing that goes with it, the same on the phone, the television and the desktop:
 *
 * - the first frame stays the light one (the loader's ground), so the system splash or the window
 *   leaves on it; Home's heavy first frame comes one frame later;
 * - the last run's rows are read off the main thread (they are in memory already, [HomeCache.preload]);
 * - the kids lock and the added chats are read before any cached row is drawn, so a locked chat
 *   never reads as allowed for a few frames;
 * - a press on a card before Telegram is ready waits under the Starting pill and then takes the
 *   path a live press takes ([HomeWarmup]): a card whose message was deleted meanwhile ends on the
 *   page's own "no longer there", never on another video. A press nobody waited for within
 *   [PendingPress.TTL_MS], or one the sign in leaves behind, is dropped with its pill.
 *
 * [blocked] is whatever else keeps the plain start: safe mode, the first run's setup or the chats gate.
 */
@Composable
fun rememberEarlyHome(
    auth: AuthState,
    appLocked: Boolean,
    blocked: Boolean,
): Boolean {
    var firstFrameDrawn by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        firstFrameDrawn = true
    }
    var haveRows by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        haveRows = withContext(Dispatchers.IO) {
            runCatching { HomeCache.load()?.isEmpty == false }.getOrDefault(false)
        }
        // The disk was looked at for a saved Home, found or not: a real step of the start (SL-1).
        StartLoader.savedHomeRead = true
    }
    val kidsRead by ChatGate.loaded.collectAsState()
    val addedRead by AddedChats.loaded.collectAsState()
    val early = !blocked && EarlyHome.draws(
        auth = auth,
        haveRows = haveRows,
        safeMode = false,
        rulesRead = kidsRead && addedRead,
        appLocked = appLocked,
        firstFrameDrawn = firstFrameDrawn,
    )

    val scope = rememberCoroutineScope()
    val pending = remember { PendingPress<() -> Unit>() }
    val token = remember { intArrayOf(0) }
    SideEffect {
        HomeWarmup.waiting = early
        HomeWarmup.hold = { title, press ->
            val mine = PlayPress.begin(title)
            token[0] = mine
            pending.hold(press, nowMs())
            scope.launch {
                delay(PendingPress.TTL_MS + 100)
                if (pending.expire(nowMs())) PlayPress.end(mine)
            }
        }
    }
    LaunchedEffect(auth) {
        val ready = EarlyHome.signedIn(auth)
        // Anything but Connecting and Ready is a sign in step: the session is gone, the press with it.
        val gone = !ready && auth !is AuthState.Connecting
        if (gone) pending.cancel()
        if (!ready && !gone) return@LaunchedEffect
        val held = pending.take(ready, nowMs())
        if (token[0] != 0) PlayPress.end(token[0])
        token[0] = 0
        // The held press goes through the live path: the gate is off before it runs.
        HomeWarmup.waiting = false
        held?.invoke()
    }
    return early
}

private fun nowMs(): Long = System.nanoTime() / 1_000_000
