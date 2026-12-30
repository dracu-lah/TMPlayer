package com.tmplayer.ui.browse

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tmplayer.data.ChatsTab
import com.tmplayer.data.ChatsUnlock
import com.tmplayer.data.ChatsWay
import kotlinx.coroutines.flow.StateFlow

/**
 * The one way to the Chats page. A press opens it, asks for the PIN over the page that is up, or
 * goes Home; every other section goes straight through.
 */
class ChatsDoor(private val unlocked: StateFlow<Boolean> = ChatsUnlock.unlocked) {
    /** The effective setting, as the shell last read or remembered it. */
    var mode = ChatsTab.Shown

    private var pending by mutableStateOf<(() -> Unit)?>(null)

    /** The pad is due. */
    val asking: Boolean get() = pending != null

    fun go(section: BrowseSection, show: (BrowseSection) -> Unit) {
        if (!section.onChatsPage) {
            drop()
            return show(section)
        }
        open(away = { show(BrowseSection.of(BrowseTab.Home)) }) { show(section) }
    }

    /** [show] puts the Chats page up, at once or after the PIN; [away] stands in for a hidden one. */
    fun open(away: () -> Unit, show: () -> Unit) {
        pending = null
        when (ChatsTab.way(mode, unlocked.value)) {
            ChatsWay.Open -> show()
            ChatsWay.Ask -> pending = show
            ChatsWay.Away -> away()
        }
    }

    fun pass() {
        val show = pending ?: return
        pending = null
        ChatsUnlock.unlock()
        show()
    }

    fun drop() {
        pending = null
    }
}
