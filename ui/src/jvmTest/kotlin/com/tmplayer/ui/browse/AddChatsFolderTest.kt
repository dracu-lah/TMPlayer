package com.tmplayer.ui.browse

import com.tmplayer.data.AddedChat
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.AddedFolder
import com.tmplayer.data.AddedMode
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The "Whole folder" switch and the empty folder page. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddChatsFolderTest {

    @Before
    fun main() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        AddedChats.set(AddedChoice())
    }

    @After
    fun reset() {
        AddedChats.set(AddedChoice())
        Dispatchers.resetMain()
        dir.deleteRecursively()
    }

    private val folder = ChatFolderSummary(5, "Woodwork", "Custom", -1)
    private val chats = (1L..3L).map { ChatSummary(it, "Chat $it", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel, folderIds = listOf(5)) }

    private val dir = Files.createTempDirectory("add-folder").toFile()
    private val store by lazy { SettingsStore(SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME))) }

    private fun picker(): AddChatsViewModel = AddChatsViewModel(store, null).also { model ->
        model.open()
        model.knowMembers(chats)
        eventually { model.state.value.added.isNotEmpty() }
    }

    private fun eventually(what: () -> Boolean) = runBlocking {
        withTimeout(10_000) { while (!what()) delay(10) }
    }

    private fun stored() = runBlocking { store.addedChats.first() }

    private fun done(model: AddChatsViewModel) {
        model.done(chats)
        eventually { model.state.value.saved }
    }

    private fun start(vararg picks: Long, followed: AddedFolder? = null) = runBlocking {
        store.setAddedChoice(AddedChoice(AddedMode.Picked, picks.map { AddedChat(it, "Chat $it") }, listOfNotNull(followed)))
    }

    @Test
    fun `a whole folder is followed with what was unticked left out, and is no pick`() {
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
    fun `switched on and off again the picks are exactly as before`() {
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
    fun `opened on a followed folder, its chats show ticked and Done changes nothing`() {
        start(9, followed = AddedFolder(5, "Woodwork", setOf(2L)))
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
    fun `a folder's chat unticked is left out, and ticked again it is a pick`() {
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
    fun `an empty folder page offers the folder only when its chats are known, none added and no lock`() {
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
}
