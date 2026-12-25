package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.ChatGate
import com.tmplayer.data.ChatGrid
import com.tmplayer.data.ChatHistoryPage
import com.tmplayer.data.ChatSearchSource
import com.tmplayer.data.ChatTimeline
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.data.PageQueries
import com.tmplayer.data.QueryKey
import com.tmplayer.data.VideoChange
import com.tmplayer.ui.components.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** An upgraded group's chat screen: the old group's videos under it. */
@OptIn(ExperimentalCoroutinesApi::class)
class OlderGroupModelTest {

    /** Closed at the end: an open screen goes on listening for the lock into the next class. */
    private val opened = mutableListOf<MediaListViewModel>()

    private val chat = -1_000_000_000_055L
    private val older = -77L
    private val dispatcher = StandardTestDispatcher()

    private fun video(chatId: Long, id: Long) = MediaItem(
        chatId = chatId, messageId = id, fileId = id.toInt(), title = "Harbour $id", sizeBytes = 500L, durationSec = 60,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), fileName = "Harbour $id.mp4",
    )

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        ChatGate.set(null)
        keep(ChatGrid(listOf(video(chat, 5), video(older, 5), video(older, 4)), MediaCursors(video = 4, older = older), false))
    }

    @After fun tearDown() {
        ChatGate.set(null)
        PageQueries.cache.remove { it.chatId == chat }
        opened.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    private fun keep(grid: ChatGrid) = PageQueries.cache.put(QueryKey.ChatMedia(chat), grid)

    private fun MediaListViewModel.ids() = (state.value as UiState.Content).value.items.map { it.chatId to it.messageId }

    private fun model(
        pages: GridPages? = null,
        source: ChatSearchSource? = null,
        changes: MutableSharedFlow<VideoChange> = MutableSharedFlow(),
        edited: (suspend (Long, Long) -> MediaItem?)? = null,
    ) = MediaListViewModel(
        chat, minSizeBytes = 0, maxSizeBytes = Long.MAX_VALUE, pages = pages,
        searchSource = source?.let { { _: Long, _: Int -> it } }, knownVideos = { emptyList() }, videoChanges = changes, editedItem = edited,
    ).also { opened += it }

    @Test
    fun `the old group's deletions reach the screen and its posts do not`() = runTest(dispatcher) {
        val changes = MutableSharedFlow<VideoChange>(extraBufferCapacity = 8)
        val model = model(changes = changes)
        runCurrent()
        changes.tryEmit(VideoChange.Added(older, video(older, 9)))
        changes.tryEmit(VideoChange.Removed(older, setOf(5L)))
        runCurrent()
        advanceTimeBy(3_000)
        runCurrent()
        assertEquals(listOf(chat to 5L, older to 4L), model.ids())
    }

    @Test
    fun `an old group hidden while on screen leaves it`() = runTest(dispatcher) {
        val model = model()
        runCurrent()
        assertEquals(3, model.ids().size)
        ChatGate.set(setOf(chat))
        runCurrent()
        assertEquals(listOf(chat to 5L), model.ids())
    }

    @Test
    fun `an edit in a hidden old group is neither read nor listed`() = runTest(dispatcher) {
        val changes = MutableSharedFlow<VideoChange>(extraBufferCapacity = 8)
        var reads = 0
        val model = model(changes = changes, edited = { chatId, id -> reads++; video(chatId, id) })
        runCurrent()
        ChatGate.set(setOf(chat))
        runCurrent()
        changes.tryEmit(VideoChange.Edited(older, 4L))
        advanceTimeBy(3_000)
        runCurrent()
        assertEquals(0, reads)
        assertEquals(listOf(chat to 5L), model.ids())
    }

    @Test
    fun `an old group hidden while its edit is read stays hidden`() = runTest(dispatcher) {
        val changes = MutableSharedFlow<VideoChange>(extraBufferCapacity = 8)
        var reads = 0
        val model = model(changes = changes, edited = { chatId, id ->
            reads++
            ChatGate.set(setOf(chat))
            kotlinx.coroutines.delay(500)
            video(chatId, id)
        })
        runCurrent()
        changes.tryEmit(VideoChange.Edited(older, 4L))
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals("the edit was being read when the lock closed", 1, reads)
        assertEquals(listOf(chat to 5L), model.ids())
    }

    @Test
    fun `an edit changes a listed old video and brings in no other`() = runTest(dispatcher) {
        val changes = MutableSharedFlow<VideoChange>(extraBufferCapacity = 8)
        val model = model(changes = changes, edited = { chatId, id -> video(chatId, id).copy(title = "Edited $id") })
        runCurrent()
        changes.tryEmit(VideoChange.Edited(older, 4L))
        changes.tryEmit(VideoChange.Edited(older, 2L))
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(listOf(chat to 5L, older to 5L, older to 4L), model.ids())
        assertEquals("Edited 4", (model.state.value as UiState.Content).value.items.last().title)
    }

    @Test
    fun `a search never lists a hidden old group`() = runTest(dispatcher) {
        ChatGate.set(setOf(chat))
        val source = object : ChatSearchSource {
            override suspend fun search(query: String, cursors: MediaCursors, limit: Int) = MediaPage(
                listOf(video(chat, 5), video(older, 5)),
                MediaCursors(videoDone = true, documentDone = true, animationDone = true), true,
            )
            override suspend fun history(fromMessageId: Long, limit: Int, onlyLocal: Boolean) = ChatHistoryPage(emptyList(), 0, 0L)
            override suspend fun online() = true
        }
        val model = model(source = source)
        runCurrent()
        model.search("harbour")
        advanceUntilIdle()
        assertEquals(listOf(chat to 5L), model.ids())
    }

    @Test
    fun `Read all waits out a flood on the old group's lookup`() = runTest(dispatcher) {
        keep(ChatGrid(listOf(video(chat, 5)), MediaCursors(video = 5, document = 5, animation = 5), false))
        var lookups = 0
        val calls = object : ChatTimeline.OlderGroupCalls {
            override suspend fun supergroupOf(chatId: Long) = 55L
            override suspend fun upgradedFrom(supergroupId: Long): Long {
                lookups++
                if (lookups < 3) throw IllegalStateException("Too Many Requests: retry after 30")
                return 0
            }
            override suspend fun open(basicGroupId: Long) = Unit
            override suspend fun allowed(chatId: Long) = true
        }
        val ended = MediaCursors(videoDone = true, documentDone = true, animationDone = true)
        val model = model(pages = GridPages { cursors, _, topic ->
            ChatTimeline.page(chat, cursors, topic, calls) { _, _ -> MediaPage(emptyList(), ended, true) }
        })
        runCurrent()
        model.readAll()
        runCurrent()
        assertEquals(1, lookups)
        assertEquals(30, model.wholeRead.value?.waitSeconds)
        advanceTimeBy(29_000)
        runCurrent()
        assertEquals(1, lookups)
        advanceUntilIdle()
        assertEquals(3, lookups)
        assertNull(model.wholeRead.value)
        assertTrue((model.state.value as UiState.Content).value.endReached)
    }
}
