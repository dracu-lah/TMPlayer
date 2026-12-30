package com.tmplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.tmplayer.data.ChatsTab
import com.tmplayer.data.ChatsUnlock
import com.tmplayer.data.ChatsWay
import com.tmplayer.data.SettingsUnlock
import com.tmplayer.ui.lock.ChatsTabWords
import com.tmplayer.ui.lock.PinPad
import com.tmplayer.ui.lock.PinPurpose
import com.tmplayer.ui.theme.Tone

/**
 * The shell's side of the Chats tab setting: reads it, ends the visit on a search, takes a Chats
 * page that may no longer be open off the screen and draws the pad a press waits on. Leaving the
 * app, as a sleeping or locked computer does, ends the shell's Settings unlock here too.
 */
@Composable
internal fun ChatsTabWatch(state: ShellState) {
    val lock by state.settings.appLock.collectAsState(initial = null)
    // Read here, not inside the effect, so a changed setting draws this again.
    val read = lock?.chatsTab
    SideEffect { if (read != null) state.chatsTabRead = read }
    val unlocked by ChatsUnlock.unlocked.collectAsState()
    // Searching is a page of its own, as on the other platforms: it ends the visit.
    LaunchedEffect(state.paletteOpen) { if (state.paletteOpen) ChatsUnlock.lock() }
    LaunchedEffect(state.chatsTabRead, unlocked, state.destination, state.underlay) { state.leaveClosedChats() }
    DisposableEffect(state) {
        val stop = SettingsUnlock.onAppLeft {
            state.dropChatsAsk()
            state.settingsUnlocked = false
        }
        onDispose {
            stop()
            state.dropChatsAsk()
        }
    }
    if (state.chatsAsking) {
        // A window of its own, so Cancel changes nothing under it.
        Dialog(onDismissRequest = state::dropChatsAsk) {
            PinPad(
                settings = state.settings,
                purpose = PinPurpose.Check,
                title = ChatsTabWords.padTitle,
                onDone = { state.passChatsAsk() },
                onCancel = state::dropChatsAsk,
                modifier = Modifier.width(380.dp).height(600.dp).background(Tone.background),
            )
        }
    }
}

/** The Chats page, drawn only while the setting lets it be. */
@Composable
internal fun ChatsTabPage(state: ShellState, content: @Composable () -> Unit) {
    val unlocked by ChatsUnlock.unlocked.collectAsState()
    if (state.chatsTabRead == null) return
    when (ChatsTab.way(state.chatsTab, unlocked)) {
        ChatsWay.Open -> content()
        // Only the start after a crash loop rests here; every other door asks before it comes in.
        ChatsWay.Ask -> if (state.chatsCrashRun) {
            PinPad(
                settings = state.settings,
                purpose = PinPurpose.Check,
                title = ChatsTabWords.padTitle,
                onDone = { ChatsUnlock.unlock() },
                onCancel = { state.go(Destination.Home) },
                modifier = Modifier.fillMaxSize(),
            )
        }
        ChatsWay.Away -> Unit
    }
}
