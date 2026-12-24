package com.tmplayer.ui.browse

import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class ChatChipsTest {

    private fun chat(
        id: Long,
        title: String,
        kind: ChatKind,
        unread: Int = 0,
        archived: Boolean = false,
    ) = ChatSummary(id, title, null, 0, kind, isArchived = archived, unreadCount = unread)

    // In Telegram's order, newest activity first.
    private val chats = listOf(
        chat(1, "Zebra films", ChatKind.Channel, unread = 4),
        chat(2, "Saved Messages", ChatKind.Saved),
        chat(3, "Book club", ChatKind.Group),
        chat(4, "anna", ChatKind.Direct, unread = 1),
        chat(5, "Old news", ChatKind.Channel, archived = true),
    )

    private val chatsSection = BrowseSection.of(BrowseTab.Chats)

    private fun ids(filter: ChatFilter, sort: ChatSort = ChatSort.Recent, query: String = "") =
        filterChats(chats, chatsSection, emptySet(), query, filter, sort).map { it.id }

    @Test
    fun `each chip filters the one Chats list, and only Archived shows the archive`() {
        assertEquals(listOf(1L, 2L, 3L, 4L), ids(ChatFilter.All))
        assertEquals(listOf(1L, 4L), ids(ChatFilter.Unread))
        assertEquals(listOf(1L), ids(ChatFilter.Channels))
        assertEquals(listOf(3L), ids(ChatFilter.Groups))
        // Saved Messages is a private chat, so People keeps it.
        assertEquals(listOf(2L, 4L), ids(ChatFilter.People))
        assertEquals(listOf(5L), ids(ChatFilter.Archived))
    }

    @Test
    fun `a folder is not a page of the Chats list any more, and a saved folder page comes back as Chats (HX29)`() {
        val inFolder = chats.map { if (it.id == 1L || it.id == 5L) it.copy(folderIds = listOf(7)) else it }
        // With no folder chip chosen the Chats list ignores folders: the same chats, folder or not.
        assertEquals(ids(ChatFilter.All), filterChats(inFolder, chatsSection, emptySet(), "").map { it.id })
        assertEquals(chatsSection, BrowseSection.decode("folder:7:Movies"))
        assertEquals(chatsSection, BrowseSection.decode("folder:oops"))
        assertEquals(null, BrowseSection.decode("nonsense"))
    }

    @Test
    fun `the viewer's own Telegram folders are chips on the Chats page, after All chats (user, 2026-12-11)`() {
        val folders = listOf(
            ChatFolderSummary(7, "Movies", "Custom"),
            // Telegram's suggested folders are TMPlayer's own filters already: never a second Channels.
            ChatFolderSummary(8, "Channels", "Channels"),
            ChatFolderSummary(9, "Personal", "Private"),
            ChatFolderSummary(10, "unread", "Cat"),
            ChatFolderSummary(11, "Family", "Love"),
            ChatFolderSummary(11, "Family again", "Love"),
        )
        val chips = chatPageChips(folders)
        assertEquals(
            listOf("All", "folder:7", "folder:11", "Unread", "Channels", "Groups", "People", "Archived"),
            chips.map { it.key },
        )
        assertEquals(listOf("Movies", "Family"), chips.filterIsInstance<ChatPageChip.Folder>().map { it.label })
        // No folders, as before TDLib answers: TMPlayer's filters alone.
        assertEquals(ChatFilter.entries.map { it.name }, chatPageChips(emptyList()).map { it.key })
    }

    @Test
    fun `a folder chip lists the chats Telegram puts in it, archived ones included, and lights alone`() {
        val inFolder = chats.map { if (it.id == 3L || it.id == 5L) it.copy(folderIds = listOf(7)) else it }
        val listed = filterChats(inFolder, chatsSection, emptySet(), "", ChatFilter.All, ChatSort.Recent, folder = 7)
        assertEquals(listOf(3L, 5L), listed.map { it.id })
        assertEquals(emptyList<Long>(), filterChats(inFolder, chatsSection, emptySet(), "", folder = 8).map { it.id })
        // A folder is a Chats page chip: Favourites and Saved Messages ignore it.
        val saved = filterChats(inFolder, BrowseSection.of(BrowseTab.Saved), emptySet(), "", folder = 7)
        assertEquals(listOf(2L), saved.map { it.id })
        val folder = ChatPageChip.Folder(ChatFolderSummary(7, "Movies"))
        val all = ChatPageChip.Filter(ChatFilter.All)
        assertTrue(folder.isSelected(onChats = true, filter = ChatFilter.All, folder = 7))
        assertFalse(all.isSelected(onChats = true, filter = ChatFilter.All, folder = 7))
        assertTrue(all.isSelected(onChats = true, filter = ChatFilter.All, folder = null))
        assertFalse(folder.isSelected(onChats = false, filter = ChatFilter.All, folder = 7))
    }

    @Test
    fun `a filter narrows the chats inside a folder, and the pair is written as one key an older build reads as All`() {
        val inFolder = chats.map { if (it.id == 3L || it.id == 5L) it.copy(folderIds = listOf(7), isArchived = it.id == 5L) else it }
        val archived = filterChats(inFolder, chatsSection, emptySet(), "", ChatFilter.Archived, ChatSort.Recent, folder = 7)
        assertEquals(listOf(5L), archived.map { it.id })
        val choice = ChatPageChoice(ChatFilter.Unread, folder = 7)
        assertEquals("folder:7+Unread", choice.key)
        assertEquals(choice, ChatPageChoice.decode(choice.key))
        assertEquals(ChatFilter.All, ChatFilter.decode(choice.key))
        assertEquals(ChatPageChoice(folder = 7), ChatPageChoice.decode("folder:7+nonsense"))
        assertEquals(ChatPageChoice(), ChatPageChoice.decode("folder:+Unread"))
    }

    @Test
    fun `the chosen chip is written as one key, a folder by its id, and garbage reads back as All`() {
        assertEquals(ChatPageChoice(folder = 7), ChatPageChoice.decode(ChatPageChoice(folder = 7).key))
        assertEquals(ChatPageChoice(ChatFilter.Archived), ChatPageChoice.decode(ChatPageChoice(ChatFilter.Archived).key))
        // An older build reads a folder's key as All (ChatFilter.decode), never a crash.
        assertEquals(ChatFilter.All, ChatFilter.decode(ChatPageChoice(folder = 7).key))
        for (bad in listOf(null, "", "folder:", "folder:abc", "folder:7:Movies", "folder:99999999999", "nonsense")) {
            assertEquals(bad, ChatPageChoice(), ChatPageChoice.decode(bad))
        }
        // A folder deleted in Telegram leaves the page on All chats.
        assertEquals(7, ChatPageChoice(folder = 7).folderIn(listOf(ChatFolderSummary(7, "Movies"))))
        assertEquals(null, ChatPageChoice(folder = 7).folderIn(listOf(ChatFolderSummary(8, "Family"))))
    }

    @Test
    fun `how reading the folders went says loading, not loaded or loaded, folder by folder (HX32)`() {
        assertEquals(FolderRead.Loaded, FolderStatus().read(7))
        assertEquals(FolderRead.Loading, FolderStatus(pending = true).read(7))
        // A failed folder is never "loading" or "empty", whatever is pending for the others.
        assertEquals(FolderRead.NotLoaded, FolderStatus(pending = true, failed = setOf(7)).read(7))
        assertEquals(FolderRead.Loaded, FolderStatus(failed = setOf(8)).read(7))
    }

    @Test
    fun `the sort toggle orders by name without regard to case, and Recent keeps Telegram's order`() {
        assertEquals(listOf(4L, 3L, 2L, 1L), ids(ChatFilter.All, ChatSort.Name))
        assertEquals(listOf(1L, 4L), ids(ChatFilter.Unread, ChatSort.Recent))
        assertEquals(listOf(4L, 1L), ids(ChatFilter.Unread, ChatSort.Name))
        assertEquals(ChatSort.Name, ChatSort.Recent.toggled)
        assertEquals(ChatSort.Recent, ChatSort.Name.toggled)
    }

    @Test
    fun `a search ranks inside the chosen chip`() {
        assertEquals(listOf(3L), ids(ChatFilter.Groups, query = "book"))
        assertEquals(emptyList<Long>(), ids(ChatFilter.Channels, query = "book"))
    }

    @Test
    fun `the chips apply to Chats only, so Saved Messages and folders ignore them`() {
        val saved = filterChats(chats, BrowseSection.of(BrowseTab.Saved), emptySet(), "", ChatFilter.Channels, ChatSort.Name)
        assertEquals(listOf(2L), saved.map { it.id })
        val favourites = filterChats(chats, BrowseSection.of(BrowseTab.Favorites), setOf(5L, 1L), "", ChatFilter.Groups)
        assertEquals(listOf(1L, 5L), favourites.map { it.id })
    }

    @Test
    fun `saved screen state from before the merge lands on the entry that replaced it`() {
        for (old in listOf("Recent", "Unread", "Channels", "Groups", "People", "All", "Archived")) {
            assertEquals(old, chatsSection, BrowseSection.decode("tab:$old"))
        }
        assertEquals(BrowseSection.of(BrowseTab.History), BrowseSection.decode("tab:Continue"))
        assertEquals(BrowseSection.of(BrowseTab.History), BrowseSection.decode("tab:Watched"))
        assertEquals(BrowseSection.of(BrowseTab.Saved), BrowseSection.decode("tab:Saved"))
        for (tab in BrowseTab.entries) {
            assertEquals(BrowseSection.of(tab), BrowseSection.decode(BrowseSection.encode(BrowseSection.of(tab))))
        }
    }

    @Test
    fun `unknown or missing names fall back to the defaults`() {
        assertEquals(ChatFilter.All, ChatFilter.decode(null))
        assertEquals(ChatFilter.All, ChatFilter.decode("Recent"))
        assertEquals(ChatSort.Recent, ChatSort.decode("sideways"))
        assertEquals(HistoryTab.Continue, HistoryTab.decode(null))
    }

    @Test
    fun `the chosen chip, order and History tab are remembered in SettingsStore`() = runBlocking {
        val dir = Files.createTempDirectory("chips")
        try {
            val store = SettingsStore(SettingsStore.openDataStore(dir.toFile().resolve(SettingsStore.FILE_NAME)))
            assertEquals(ChatFilter.All, ChatFilter.decode(store.chatFilter.first()))
            store.setChatFilter(ChatFilter.Channels.name)
            store.setChatSort(ChatSort.Name.name)
            store.setHistoryTab(HistoryTab.Watched.name)
            assertEquals(ChatFilter.Channels, ChatFilter.decode(store.chatFilter.first()))
            assertEquals(ChatSort.Name, ChatSort.decode(store.chatSort.first()))
            assertEquals(HistoryTab.Watched, HistoryTab.decode(store.historyTab.first()))
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
