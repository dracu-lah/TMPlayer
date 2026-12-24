package com.tmplayer.ui.browse

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** How many pages showing the chat list are on screen: [ChatListViewModel] reads its order at once for them. */
object ChatOrderWatch {
    private val count = MutableStateFlow(0)
    val shown: StateFlow<Int> = count.asStateFlow()
    val shownNow: Boolean get() = count.value > 0

    /** A Chats page came on screen; run the returned block as it goes. */
    fun show(): () -> Unit {
        count.update { it + 1 }
        return { count.update { it - 1 } }
    }
}
