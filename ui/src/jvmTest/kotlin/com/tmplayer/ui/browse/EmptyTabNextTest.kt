package com.tmplayer.ui.browse

import org.junit.Assert.assertEquals
import org.junit.Test

/** U18: every empty tab offers a next step, decided once for the phone, the television and the desktop. */
class EmptyTabNextTest {

    private fun tab(t: BrowseTab) = BrowseSection.of(t)

    @Test
    fun `a search that found nothing offers Search all chats on every tab`() {
        for (t in BrowseTab.entries) {
            assertEquals(t.name, EmptyTabNext.SearchAllChats, emptyTabNext(tab(t), "zebra"))
        }
    }

    @Test
    fun `Favourites, Saved and the filtered Chats pages offer Go to Chats`() {
        assertEquals(EmptyTabNext.GoToChats, emptyTabNext(tab(BrowseTab.Favorites), ""))
        assertEquals(EmptyTabNext.GoToChats, emptyTabNext(tab(BrowseTab.Saved), ""))
        assertEquals(EmptyTabNext.GoToChats, emptyTabNext(tab(BrowseTab.Chats), "", ChatFilter.Unread))
        assertEquals(EmptyTabNext.GoToChats, emptyTabNext(tab(BrowseTab.Chats), "", ChatFilter.Archived))
    }

    @Test
    fun `every History tab offers Go to Chats`() {
        for (h in HistoryTab.entries) {
            assertEquals(h.name, EmptyTabNext.GoToChats, emptyTabNext(tab(BrowseTab.History), "", history = h))
        }
    }

    @Test
    fun `an empty folder chip offers Try again when unread, nothing while reading, else Go to Chats`() {
        val chats = tab(BrowseTab.Chats)
        assertEquals(EmptyTabNext.ReadFoldersAgain, emptyTabNext(chats, "", folderRead = FolderRead.NotLoaded))
        assertEquals(EmptyTabNext.None, emptyTabNext(chats, "", folderRead = FolderRead.Loading))
        assertEquals(EmptyTabNext.GoToChats, emptyTabNext(chats, "", folderRead = FolderRead.Loaded))
        // A search inside a folder still offers every chat.
        assertEquals(EmptyTabNext.SearchAllChats, emptyTabNext(chats, "zebra", folderRead = FolderRead.NotLoaded))
    }

    @Test
    fun `the page that already is every chat offers nothing`() {
        assertEquals(EmptyTabNext.None, emptyTabNext(tab(BrowseTab.Chats), "", ChatFilter.All))
    }

    @Test
    fun `a blank query is not a search`() {
        assertEquals(EmptyTabNext.GoToChats, emptyTabNext(tab(BrowseTab.Favorites), "   "))
    }

    @Test
    fun `a chat tab read short or still reading does not call itself empty`() {
        fun unsure(t: BrowseTab, paging: ChatPaging, filter: ChatFilter = ChatFilter.All) =
            emptyTabUnsure(tab(t), "", filter, null, null, paging)
        val short = ChatPaging(partial = true, failure = "some did not load")
        assertEquals(EmptyTabUnsure.Short, unsure(BrowseTab.Chats, short, ChatFilter.Unread))
        assertEquals(EmptyTabUnsure.Short, unsure(BrowseTab.Chats, short, ChatFilter.Archived))
        assertEquals(EmptyTabUnsure.Short, unsure(BrowseTab.Favorites, short))
        assertEquals(EmptyTabUnsure.Loading, unsure(BrowseTab.Saved, ChatPaging(loading = true)))
        // A whole list: the tab's own words are the answer.
        assertEquals(null, unsure(BrowseTab.Favorites, ChatPaging()))
        assertEquals(null, unsure(BrowseTab.Chats, short))
        assertEquals(null, emptyTabUnsure(tab(BrowseTab.Favorites), "zebra", ChatFilter.All, null, null, short))
        assertEquals(null, emptyTabUnsure(tab(BrowseTab.History), "", ChatFilter.All, HistoryTab.Watched, null, short))
    }

    @Test
    fun `unread and archived say nothing final while older chats were never read`() {
        val older = ChatPaging(more = true)
        fun unsure(filter: ChatFilter) = emptyTabUnsure(tab(BrowseTab.Chats), "", filter, null, null, older)
        assertEquals(EmptyTabUnsure.Older, unsure(ChatFilter.Unread))
        assertEquals(EmptyTabUnsure.Older, unsure(ChatFilter.Archived))
        assertEquals(null, unsure(ChatFilter.Channels))
        assertEquals(null, emptyTabUnsure(tab(BrowseTab.Favorites), "", ChatFilter.All, null, null, older))
    }
}
