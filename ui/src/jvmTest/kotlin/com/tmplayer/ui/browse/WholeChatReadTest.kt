package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.ChatGrid
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.data.PageQueries
import com.tmplayer.data.QueryKey
import com.tmplayer.ui.components.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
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

/** "Read all videos in this chat": to the start, through a flood wait, and stopped where asked. */
@OptIn(ExperimentalCoroutinesApi::class)
class WholeChatReadTest {

    /** Closed at the end: an open screen goes on listening for the lock into the next class. */
    private val opened = mutableListOf<MediaListViewModel>()

    private val chatId = 4343L
    private val dispatcher = StandardTestDispatcher()

    private fun video(id: Long) = MediaItem(
        chatId = chatId, messageId = id, fileId = id.toInt(), title = "v$id", sizeBytes = 500L, durationSec = 60,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0, fileName = "v$id.mp4",
    )

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        PageQueries.cache.put(
            QueryKey.ChatMedia(chatId),
            ChatGrid(items = listOf(video(30)), cursors = MediaCursors(video = 30, document = 30, animation = 30), endReached = false),
        )
    }

    @After fun tearDown() {
        PageQueries.cache.remove { it.chatId == chatId }
        opened.forEach { it.viewModelScope.cancel() }
        Dispatchers.resetMain()
    }

    private var flooded = false

    private fun model() = MediaListViewModel(
        chatId, minSizeBytes = 0, maxSizeBytes = Long.MAX_VALUE,
        pages = GridPages { cursors, _, _ ->
            when (cursors.video) {
                30L -> page(20, end = false)
                20L -> if (!flooded) {
                    flooded = true
                    throw IllegalStateException("Too Many Requests: retry after 5")
                } else {
                    page(10, end = true)
                }
                else -> page(10, end = true)
            }
        },
    ).also { opened += it }

    private fun page(id: Long, end: Boolean) =
        MediaPage(listOf(video(id)), MediaCursors(video = id, document = id, animation = id), endReached = end)

    private fun MediaListViewModel.ids() = (state.value as UiState.Content).value.items.map { it.messageId }

    @Test
    fun `it reads to the start and sits out a flood wait`() = runTest(dispatcher) {
        val model = model()
        model.readAll()
        runCurrent()
        assertEquals(5, model.wholeRead.value?.waitSeconds)
        advanceTimeBy(6_000)
        runCurrent()
        advanceUntilIdle()
        assertNull(model.wholeRead.value)
        assertEquals(listOf(30L, 20L, 10L), model.ids())
        assertTrue((model.state.value as UiState.Content).value.endReached)
    }

    @Test
    fun `Stop keeps what was read and reads no further`() = runTest(dispatcher) {
        val model = model()
        model.readAll()
        runCurrent()
        model.stopReading()
        advanceUntilIdle()
        assertNull(model.wholeRead.value)
        assertEquals(listOf(30L, 20L), model.ids())
    }
}
