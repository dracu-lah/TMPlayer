package com.tmplayer.ui.browse

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import com.tmplayer.data.ChatsTab
import com.tmplayer.data.ChatsWay
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SettingsUnlock
import com.tmplayer.ui.lock.ChatsTabWords
import com.tmplayer.ui.lock.PinPad
import com.tmplayer.ui.lock.PinPurpose

/** What the Chats tab setting leaves of the page, as the bar, the pager and the empty pages read it. */
@Immutable
internal data class ChatsAccess(
    /** The bar has a Chats button. */
    val inBar: Boolean = true,
    /** The page may be drawn now. */
    val open: Boolean = true,
)

internal val LocalChatsAccess = compositionLocalOf { ChatsAccess() }

/**
 * [safeMode] is the start after two crashes in a row, which is on Chats: a hidden tab opens for
 * that one run, since Home would crash again.
 */
internal fun chatsAccess(tab: ChatsTab, unlocked: Boolean, safeMode: Boolean): ChatsAccess = ChatsAccess(
    inBar = tab != ChatsTab.Hidden,
    open = ChatsTab.way(tab, unlocked) == ChatsWay.Open || safeMode && tab == ChatsTab.Hidden,
)

/** The section to draw: Home in place of a Chats page that may not be open. */
internal fun netted(section: BrowseSection?, access: ChatsAccess): BrowseSection? =
    if (section?.onChatsPage == true && !access.open) BrowseSection.of(BrowseTab.Home) else section

/** The pad for the page [door] holds, in a window of its own, so Cancel changes nothing under it. */
@Composable
internal fun ChatsPadWindow(door: ChatsDoor, settings: SettingsStore) {
    DisposableEffect(door) {
        val stop = SettingsUnlock.onAppLeft(door::drop)
        onDispose { stop() }
    }
    if (!door.asking) return
    com.tmplayer.ui.components.FloatingWindow(onDismiss = door::drop) {
        PinPad(
            settings = settings,
            purpose = PinPurpose.Check,
            title = ChatsTabWords.padTitle,
            onDone = { door.pass() },
            onCancel = door::drop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
