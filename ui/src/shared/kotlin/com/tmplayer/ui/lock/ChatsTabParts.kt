package com.tmplayer.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import com.tmplayer.data.ChatsTab
import com.tmplayer.i18n.L
import com.tmplayer.ui.components.ChoiceRow
import com.tmplayer.ui.theme.Space

/** The "Chats tab" words, the same for the phone, the television and the desktop. */
object ChatsTabWords {
    val title: String get() = L.lockChatsTab

    /** The title of the pad that guards the Chats page. */
    val padTitle: String get() = L.lockEnterForChats

    fun name(tab: ChatsTab): String = when (tab) {
        ChatsTab.Shown -> L.lockChatsTabShown
        ChatsTab.Pin -> L.lockChatsTabPin
        ChatsTab.Hidden -> L.lockChatsTabHidden
    }

    fun detail(tab: ChatsTab): String = when (tab) {
        ChatsTab.Shown -> L.lockChatsTabShownDetail
        ChatsTab.Pin -> L.lockChatsTabPinDetail
        ChatsTab.Hidden -> L.lockChatsTabHiddenDetail
    }
}

/**
 * The three choices of the Chats tab, each with what it does. [chosen] is
 * [com.tmplayer.data.AppLockSettings.chatsTab]; [chosenFocus] goes on its row, for a remote to land
 * on. With no PIN, the caller opens the choose a PIN pad before it stores [ChatsTab.Pin].
 */
@Composable
fun ChatsTabRow(chosen: ChatsTab, onPick: (ChatsTab) -> Unit, modifier: Modifier = Modifier, chosenFocus: FocusRequester? = null) {
    // The lines under the names wrap to two or three on a phone, filling a row to its edges: without
    // a gap the next name sat on the text above it.
    Column(modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.X2)) {
        ChatsTab.entries.forEach { tab ->
            val on = tab == chosen
            ChoiceRow(
                title = ChatsTabWords.name(tab),
                detail = ChatsTabWords.detail(tab),
                selected = on,
                modifier = Modifier.fillMaxWidth().testTag("chats-tab-${tab.name}").then(if (on && chosenFocus != null) Modifier.focusRequester(chosenFocus) else Modifier),
                onClick = { onPick(tab) },
            )
        }
    }
}
