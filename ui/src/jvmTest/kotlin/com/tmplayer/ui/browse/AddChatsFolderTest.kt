package com.tmplayer.ui.browse

import com.tmplayer.data.AddedChoice
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** The "Whole folder" switch and the empty folder page. */
@OptIn(ExperimentalCoroutinesApi::class)
class AddChatsFolderTest {

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private val folder = ChatFolderSummary(5, "Woodwork", "Custom", -1)
    private val chats = (1L..3L).map { ChatSummary(it, "Chat $it", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel, folderIds = listOf(5)) }

    @Test
    fun `a whole folder is written with what was unticked left out`() {
        var written: AddedChoice? = null
        val model = AddChatsViewModel(null, null, write = null, writeChoice = { written = it })
        model.followFolder(folder, setOf(1, 2, 3))
        model.toggle(2)
        model.done(chats)
        assertEquals(listOf(1L, 3L), written?.chats?.map { it.id })
        assertEquals(setOf(2L), written?.folders?.single()?.leftOut)
    }

    @Test
    fun `switched off it unticks the folder, but not what another followed folder holds`() {
        val model = AddChatsViewModel(null, null)
        model.followFolder(folder, setOf(1, 2, 3))
        model.unfollowFolder(5, setOf(1, 2, 3), heldElsewhere = setOf(3))
        assertEquals(setOf(3L), model.state.value.ticked)
        assertEquals(emptyList<Int>(), model.state.value.followed.map { it.id })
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
