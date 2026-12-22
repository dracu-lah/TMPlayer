package com.tmplayer.ui.browse

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** [rememberFilteredChats]: ranked off the main thread, and never a result of another list's. */
class FilteredChatsTest {

    @get:Rule val rule = createComposeRule()

    private fun chat(id: Long, title: String, kind: ChatKind) = ChatSummary(id, title, null, 0, kind)

    private val both = listOf(chat(1, "Club one", ChatKind.Channel), chat(2, "Club two", ChatKind.Group))

    private var chats by mutableStateOf(both)
    private var filter by mutableStateOf(ChatFilter.All)
    private var query by mutableStateOf("")
    private val drawn = mutableListOf<List<Long>>()

    private fun show() = rule.setContent {
        val list = rememberFilteredChats(
            chats, BrowseSection.of(BrowseTab.Chats), emptySet(), query, filter, ChatSort.Recent, null,
        )
        SideEffect { drawn += list.map { it.id } }
    }

    private fun await(ids: List<Long>) = rule.waitUntil(10_000) { drawn.lastOrNull() == ids }

    @Test
    fun `a typed search ranks the list`() {
        show()
        query = "two"
        await(listOf(2L))
    }

    @Test
    fun `another filter never shows the old filter's chats while it ranks`() {
        filter = ChatFilter.Channels
        query = "club"
        show()
        await(listOf(1L))
        rule.runOnIdle { drawn.clear() }
        filter = ChatFilter.Groups
        await(listOf(2L))
        assertTrue("$drawn", drawn.none { 1L in it })
    }

    @Test
    fun `a chat the kids lock takes away leaves a search at once`() {
        query = "club"
        show()
        await(listOf(1L, 2L))
        rule.runOnIdle { drawn.clear() }
        chats = both.take(1)
        await(listOf(1L))
        assertEquals("$drawn", emptyList<List<Long>>(), drawn.filter { 2L in it })
    }
}
