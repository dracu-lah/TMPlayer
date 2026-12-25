package com.tmplayer.ui.browse

import com.tmplayer.data.SearchFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Chats page's Unread and Archived chips as the phone's search carries them (O-10). */
class SearchChipTest {

    private val model = chatsSearchModel(source = { _, _, _ -> error("nothing is asked without words") }, settleMs = 0)

    @Test
    fun `the chip is carried into the search and let go by its cross or Clear filters`() {
        model.setChatsFirst(true, chatFilter = ChatFilter.Unread)
        assertEquals(ChatFilter.Unread, model.state.value.chip)
        model.setOnlyChats(setOf(1L))
        model.clearChip()
        assertNull(model.state.value.chip)
        assertNull(model.state.value.onlyChats)
        model.setChatsFirst(true, chatFilter = ChatFilter.Unread)
        model.setFilters(SearchFilters())
        assertNull(model.state.value.chip)
        model.setChatsFirst(true, chatFilter = ChatFilter.Channels)
        assertNull(model.state.value.chip)
    }

    @Test
    fun `the Archived chip searches archived chats and hands the kept filter back`() {
        model.restoreFilters(SearchFilters(includeArchived = false))
        model.setChatsFirst(true, chatFilter = ChatFilter.Archived)
        assertTrue(model.state.value.filters.includeArchived)
        assertFalse(model.persistedFilters.includeArchived)
        model.setChatsFirst(false)
        assertFalse(model.state.value.filters.includeArchived)
    }
}
