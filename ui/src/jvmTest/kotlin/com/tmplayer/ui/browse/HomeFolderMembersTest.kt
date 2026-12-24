package com.tmplayer.ui.browse

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewModelScope
import com.tmplayer.data.Accounts
import com.tmplayer.data.BookFolder
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.FolderBook
import com.tmplayer.data.FolderBooks
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SizeFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Home's folder rows learn the members the chat list has not brought, all of them, a few at a time. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeFolderMembersTest {

    @get:Rule
    val compose = createComposeRule()

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        FolderBooks.clear()
    }

    @After
    fun tearDown() {
        // While Main still stands: the change wakes whoever collects the book.
        FolderBooks.clear()
        Dispatchers.resetMain()
    }

    private fun chat(id: Long) = ChatSummary(id = id, title = "Chat $id", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)

    @Test
    fun `old chats of a folder reach its row, in small steps`() {
        val old = (101L..220L).toList()
        FolderBooks.update(Accounts.stamp) { FolderBook(listOf(BookFolder(ChatFolderSummary(5, "Woodwork", "Custom", -1), listOf(1L) + old)), 7) }
        val asked = ArrayList<Int>()
        val source = object : HomeSource {
            override suspend fun chatMedia(chatId: Long): List<MediaItem> = emptyList()
            override suspend fun recentMedia(): List<MediaItem> = emptyList()
            override suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem? = null
            override suspend fun chatSummaries(ids: Collection<Long>): List<ChatSummary> {
                asked += ids.size
                return ids.map(::chat)
            }
        }
        val model = HomeViewModel(
            source, sizeLimits = { 0L to SizeFilter.CEILING }, cached = false, disk = dispatcher, work = dispatcher,
            connected = MutableStateFlow(true), clock = { dispatcher.scheduler.currentTime },
        )
        val list = listOf(chat(1))
        compose.setContent { rememberHomeRows(model, list, emptySet(), emptyList(), layout = HomeLayout(folders = listOf(5))) }
        compose.waitForIdle()
        assertTrue("asked at start: $asked", asked.isEmpty())
        repeat(120) {
            dispatcher.scheduler.advanceTimeBy(1_000)
            dispatcher.scheduler.runCurrent()
            compose.waitForIdle()
        }
        assertEquals(121, model.folderChats[5]?.size)
        assertTrue("steps of $asked", asked.all { it <= 16 })
        model.viewModelScope.cancel()
    }
}
