package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.Accounts
import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedFolder
import com.tmplayer.data.AddedMode
import com.tmplayer.data.BookFolder
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FolderBook
import com.tmplayer.data.FolderBooks
import com.tmplayer.data.SettingsStore
import com.tmplayer.data.SyncChats
import com.tmplayer.data.SyncFolder
import com.tmplayer.i18n.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import java.util.concurrent.Executors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The "Whole folder" switch and the empty folder page. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddChatsFolderTest {

    /**
     * One thread for the model and the test's presses, as on a screen: with an unconfined Main the
     * store's answers land on its own thread, halfway between two of the model's lines.
     */
    private val screen = Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    private fun onScreen(test: suspend () -> Unit) = runBlocking(screen) { test() }

    @Before
    fun main() {
        Dispatchers.setMain(screen)
        AddedChats.set(AddedChoice())
    }

    @After
    fun reset() {
        // A model left running dispatches to Main while the next test sets it, which fails that test.
        runBlocking { models.forEach { it.viewModelScope.coroutineContext.job.cancelAndJoin() } }
        AddedChats.set(AddedChoice())
        Dispatchers.resetMain()
        screen.close()
        dir.deleteRecursively()
    }

    private val models = mutableListOf<AddChatsViewModel>()

    private fun track(model: AddChatsViewModel) = model.also { models += it }

    private val folder = ChatFolderSummary(5, "Woodwork", "Custom", -1)
    private val chats = (1L..3L).map { ChatSummary(it, "Chat $it", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel, folderIds = listOf(5)) }

    private val dir = Files.createTempDirectory("add-folder").toFile()
    private val store by lazy { SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME))) }

    private suspend fun picker(me: Long = 7): AddChatsViewModel = track(AddChatsViewModel(store, null, myId = { me })).also { model ->
        model.open()
        model.knowMembers(chats)
        eventually { model.state.value.added.isNotEmpty() }
    }

    /** Waits without holding the thread, so what is waited for can run on it. */
    private suspend fun eventually(what: () -> Boolean) {
        withTimeout(10_000) { while (!what()) delay(10) }
    }

    private fun stored() = runBlocking { store.addedChats.first() }

    private suspend fun done(model: AddChatsViewModel) {
        model.done(chats)
        eventually { model.state.value.saved }
    }

    private fun start(vararg picks: Long, followed: AddedFolder? = null) = runBlocking {
        store.setAddedChoice(AddedChoice(AddedMode.Picked, picks.map { AddedChat(it, "Chat $it") }, listOfNotNull(followed)))
    }

    @Test
    fun `a whole folder is followed with what was unticked left out, and is no pick`() = onScreen {
        start(9)
        val model = picker()
        model.followFolder(folder, setOf(1, 2, 3))
        assertEquals(setOf(9L, 1L, 2L, 3L), model.state.value.chosen)
        model.toggle(2)
        done(model)
        assertEquals(listOf(9L), stored().chats.map { it.id })
        assertEquals(setOf(2L), stored().folders.single().leftOut)
    }

    @Test
    fun `switched on and off again the picks are exactly as before`() = onScreen {
        start(1, 2, 3)
        val model = picker()
        model.followFolder(folder, setOf(1, 2, 3))
        model.unfollowFolder(5)
        assertEquals(setOf(1L, 2L, 3L), model.state.value.ticked)
        assertEquals(false, model.changed)
        done(model)
        assertEquals(listOf(1L, 2L, 3L), stored().chats.map { it.id })
        assertEquals(emptyList<AddedFolder>(), stored().folders)
    }

    @Test
    fun `opened on a followed folder, its chats show ticked and Done changes nothing`() = onScreen {
        start(9, followed = AddedFolder(5, "Woodwork", setOf(2L), account = 7))
        val before = stored()
        val model = picker()
        assertEquals(setOf(9L, 1L, 3L), model.state.value.chosen)
        assertEquals(setOf(9L), model.state.value.ticked)
        assertEquals(false, model.changed)
        done(model)
        assertEquals(before, stored())
        assertEquals(0, model.state.value.justAdded)
    }

    @Test
    fun `a folder's chat unticked is left out, and ticked again it is a pick`() = onScreen {
        start(9, followed = AddedFolder(5, "Woodwork"))
        val model = picker()
        model.toggle(1)
        assertEquals(true, model.changed)
        model.toggle(3)
        model.toggle(3)
        done(model)
        assertEquals(listOf(9L, 3L), stored().chats.map { it.id })
        assertEquals(setOf(1L), stored().folders.single().leftOut)
    }

    @Test
    fun `a rename settled while the picker is open is not undone by Done`() = onScreen {
        start(9, followed = AddedFolder(5, "Woodwork", account = 7))
        val model = picker()
        runBlocking { store.settleFolders { list -> list.map { it.copy(name = "Carving") } } }
        model.toggle(9)
        done(model)
        assertEquals("Carving", stored().folders.single().name)
    }

    @Test
    fun `a rename settled while the picker is open leaves the switch on and the left out chats`() = onScreen {
        start(9, followed = AddedFolder(5, "Woodwork", setOf(2L), account = 7))
        val model = picker()
        FolderBooks.update(Accounts.stamp) {
            FolderBook(listOf(BookFolder(ChatFolderSummary(5, "Carving", "Custom", -1), listOf(1L, 2L, 3L))), 7)
        }
        runBlocking { store.settleFolders { list -> list.map { it.copy(name = "Carving") } } }
        eventually { model.state.value.followed.single().name == "Carving" }
        assertEquals(true, model.follows(5))
        assertEquals(setOf(2L), model.state.value.followed.single().leftOut)
        assertEquals(false, model.changed)
        FolderBooks.clear()
    }

    @Test
    fun `a folder dropped while the picker is open is not brought back by Done`() = onScreen {
        start(9, followed = AddedFolder(5, "Woodwork", account = 7))
        val model = picker()
        runBlocking { store.settleFolders { emptyList() } }
        model.toggle(9)
        done(model)
        assertEquals(emptyList<AddedFolder>(), stored().folders)
    }

    @Test
    fun `with no account id a follow is never stored, and Done says it failed`() = onScreen {
        start(9)
        val model = picker(me = 0)
        model.followFolder(folder, setOf(1, 2, 3))
        assertEquals(true, model.follows(5))
        model.done(chats)
        eventually { model.state.value.error != null }
        assertEquals(emptyList<AddedFolder>(), stored().folders)
        val said = java.util.Collections.synchronizedList(mutableListOf<String>())
        addWholeFolder(store, FolderNoneAdded(5, "Woodwork", listOf(1L)), said::add, myId = { 0L })
        eventually { said.toList() == listOf(L.chatsSomeNotLoaded) }
        assertEquals(emptyList<AddedFolder>(), stored().folders)
        addWholeFolder(store, FolderNoneAdded(5, "Woodwork", listOf(1L)), said::add, myId = { 7L })
        eventually { stored().folders.singleOrNull()?.account == 7L }
    }

    @Test
    fun `an empty folder page offers the folder only when its chats are known, none added and no lock`() = onScreen {
        assertEquals(listOf(1L, 2L), noneAdded(listOf(1, 2), added = setOf(9), kids = null))
        assertNull(noneAdded(null, added = setOf(9), kids = null))
        assertNull(noneAdded(emptyList(), added = setOf(9), kids = null))
        assertNull(noneAdded(listOf(1, 2), added = setOf(2), kids = null))
        assertNull(noneAdded(listOf(1, 2), added = null, kids = null))
        assertNull(noneAdded(listOf(1, 2), added = setOf(9), kids = setOf(9)))
        val tab = BrowseSection.of(BrowseTab.Chats)
        assertEquals(EmptyTabNext.AddFolder, emptyTabNext(tab, "", folderRead = FolderRead.Loaded, noneAdded = true))
        assertEquals(EmptyTabNext.GoToChats, emptyTabNext(tab, "", folderRead = FolderRead.Loaded))
    }

    @Test
    fun `taking another device's choice follows its folders, never a stranger, and keeps chats out`() = onScreen {
        FolderBooks.update(Accounts.stamp) {
            FolderBook(
                listOf(
                    BookFolder(ChatFolderSummary(5, "Woodwork", "Custom", -1), listOf(1L, 2L, 3L)),
                    BookFolder(ChatFolderSummary(6, "Work", "Custom", -1), listOf(8L)),
                ),
                7,
            )
        }
        // 6 is another folder here than the one chosen there, and 9 is none.
        val folders = listOf(SyncFolder(5, "Woodwork", listOf(2L)), SyncFolder(6, "Cooking"), SyncFolder(9, "Gone"))
        val model = track(AddChatsViewModel(
            store, null, myId = { 7 },
            peek = { SyncChats(false, emptyList(), at = 5, folders = folders) },
            syncOn = {},
        ))
        model.open()
        model.lookForOffer()
        eventually { model.state.value.offer != null }
        // Removed here before the press.
        model.toggle(3)
        model.toggle(3)
        model.useOffer(chats)
        assertEquals(setOf(1L), model.state.value.chosen)
        done(model)
        assertEquals(listOf(AddedFolder(5, "Woodwork", setOf(2L, 3L), account = 7)), stored().folders)
        assertEquals(emptyList<Long>(), stored().chats.map { it.id })
        FolderBooks.clear()
    }

    @Test
    fun `a short list keeps the offer, so a retry can add the rest`() = onScreen {
        val model = track(AddChatsViewModel(
            store, null, myId = { 7 },
            peek = { SyncChats(false, listOf(1L, 2L), at = 5) },
            syncOn = {},
        ))
        model.open()
        model.lookForOffer()
        eventually { model.state.value.offer != null }
        model.useOffer(chats.take(1), partial = true)
        assertEquals(setOf(1L), model.state.value.ticked)
        model.useOffer(chats)
        assertEquals(setOf(1L, 2L), model.state.value.ticked)
        assertNull(model.state.value.offer)
    }
}
