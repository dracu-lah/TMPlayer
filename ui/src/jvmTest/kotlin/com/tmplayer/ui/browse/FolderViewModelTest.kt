package com.tmplayer.ui.browse

import com.tmplayer.data.BookFolder
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.FolderBook
import com.tmplayer.data.FolderFeed
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FolderViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun start() = Dispatchers.setMain(dispatcher)

    @After
    fun end() = Dispatchers.resetMain()

    private fun video(chatId: Long, id: Long, date: Int) = MediaItem(
        chatId = chatId, messageId = id, fileId = id.toInt(), title = "clip $chatId-$id",
        sizeBytes = 600L * 1024 * 1024, durationSec = 60, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = date, fileName = "clip $chatId-$id",
    )

    private class Fake(chats: Map<Long, List<MediaItem>>, members: List<Long>?) : FolderSource {
        val videos = chats.toMutableMap()
        override val book = MutableStateFlow(FolderBook(listOf(BookFolder(ChatFolderSummary(5, "Sample", ""), members))))
        override val gate = MutableStateFlow<Set<Long>?>(null)
        override val sizes: Flow<Pair<Long, Long>> = MutableStateFlow(0L to Long.MAX_VALUE)
        val asked = ArrayList<Long>()
        val failing = HashSet<Long>()
        var searched = FolderFeed.Window(emptyList(), Int.MAX_VALUE)

        /** Set, a page waits for it: what is on screen while a read is under way. */
        var hold: kotlinx.coroutines.CompletableDeferred<Unit>? = null

        override suspend fun window() = searched

        override suspend fun page(chatId: Long, cursors: MediaCursors): MediaPage {
            asked += chatId
            hold?.await()
            if (chatId in failing) throw java.io.IOException("no line")
            val all = videos[chatId].orEmpty()
            val from = cursors.video.toInt()
            val page = all.drop(from).take(PAGE)
            val end = from + page.size >= all.size
            return MediaPage(page, MediaCursors(video = (from + page.size).toLong(), videoDone = end, documentDone = true, animationDone = true), end)
        }

        override suspend fun names(ids: List<Long>) = ids.associateWith { "Chat $it" }
    }

    private fun chat(chatId: Long, count: Int) = chatId to (0 until count).map { video(chatId, chatId * 10_000 + count - it, 1_000_000 - it * 10 - chatId.toInt()) }

    private fun model(source: Fake) = FolderViewModel(5, source, work = dispatcher)

    private fun page(body: suspend TestScope.() -> Unit) = runTest(dispatcher) { body() }

    @Test
    fun `the versions of a video are one card and Play newest counts them once`() = page {
        fun version(chatId: Long, id: Long, date: Int, quality: String) = video(chatId, id, date)
            .copy(title = "Harbour Lights 2024 $quality", fileName = "Harbour.Lights.2024.$quality.mkv", sizeBytes = (400L + id) * 1024 * 1024)
        val source = Fake(
            mapOf(1L to listOf(version(1, 3, 300, "1080p"), version(1, 2, 200, "720p")), 2L to listOf(version(2, 1, 100, "480p"))),
            listOf(1L, 2L),
        )
        val model = model(source)
        advanceUntilIdle()
        val card = model.state.value.videos.single()
        assertEquals(3, card.versions.size)
        assertEquals(card, model.state.value.playNewest { false })
        model.wantChat(1L)
        advanceUntilIdle()
        assertEquals(1, model.state.value.chatVideos.getValue(1L).size)
    }

    @Test
    fun `an empty folder says so and reads nothing`() = page {
        val source = Fake(emptyMap(), emptyList())
        val model = model(source)
        advanceUntilIdle()
        val state = model.state.value
        assertFalse(state.loading)
        assertFalse(state.more)
        assertEquals(emptyList<MediaItem>(), state.videos)
        assertEquals(emptyList<Long>(), source.asked)
    }

    @Test
    fun `members not read yet keep the page loading`() = page {
        val source = Fake(emptyMap(), null)
        val model = model(source)
        advanceUntilIdle()
        assertTrue(model.state.value.loading)
        assertFalse(model.state.value.gone)
    }

    @Test
    fun `one video`() = page {
        val model = model(Fake(mapOf(chat(1, 1)), listOf(1L)))
        advanceUntilIdle()
        assertEquals(1, model.state.value.videos.size)
        assertFalse(model.state.value.more)
        assertEquals("Chat 1", model.state.value.names[1L])
    }

    @Test
    fun `two thousand videos come a few pages at a time and stop at the cap`() = page {
        val source = Fake(mapOf(chat(1, 1500), chat(2, 1500)), listOf(1L, 2L))
        val model = model(source)
        advanceUntilIdle()
        assertEquals(FolderViewModel.FIRST_READS, source.asked.size)
        assertTrue(model.state.value.more)
        var asks = 0
        while (model.state.value.more && asks++ < 200) {
            model.loadMore()
            advanceUntilIdle()
        }
        val state = model.state.value
        assertEquals(FolderViewModel.MAX_VIDEOS, state.videos.size)
        assertTrue(state.full)
        assertEquals(state.videos.sortedByDescending { it.date }, state.videos)
    }

    @Test
    fun `the first screen of many chats reads eight of them`() = page {
        val source = Fake((1L..20L).associate { chat(it, 3) }, (1L..20L).toList())
        val model = model(source)
        advanceUntilIdle()
        assertEquals(FolderViewModel.FIRST_READS, source.asked.size)
        assertEquals(24, model.state.value.videos.size)
        assertTrue(model.state.value.more)
    }

    @Test
    fun `cards on screen stay while further chats are read`() = page {
        val source = Fake((1L..20L).associate { chat(it, 3) }, (1L..20L).toList())
        val model = model(source)
        advanceUntilIdle()
        val before = model.state.value.videos.map { it.id }
        assertEquals(24, before.size)
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
        source.hold = hold
        model.loadMore()
        // Not advanceUntilIdle: that runs past the page's time limit while it is held.
        testScheduler.runCurrent()
        assertTrue("gone while reading: ${before - model.state.value.videos.map { it.id }.toSet()}", model.state.value.videos.map { it.id }.containsAll(before))
        hold.complete(Unit)
        advanceUntilIdle()
        assertEquals(before, model.state.value.videos.map { it.id }.filter { it in before })
        assertEquals(48, model.state.value.videos.size)
    }

    @Test
    fun `cards on screen stay when a rule folder gains a chat`() = page {
        val source = Fake((1L..21L).associate { chat(it, 3) }, (1L..20L).toList())
        val model = model(source)
        advanceUntilIdle()
        val before = model.state.value.videos.map { it.id }
        val hold = kotlinx.coroutines.CompletableDeferred<Unit>()
        source.hold = hold
        // A chat not read before, so the restart has something to wait for.
        source.book.value = FolderBook(listOf(BookFolder(ChatFolderSummary(5, "Sample", ""), listOf(21L) + (1L..20L))))
        advanceUntilIdle()
        assertTrue("gone while reading: ${before - model.state.value.videos.map { it.id }.toSet()}", model.state.value.videos.map { it.id }.containsAll(before))
        hold.complete(Unit)
        advanceUntilIdle()
        assertTrue(model.state.value.videos.map { it.id }.containsAll(before))
    }

    @Test
    fun `a chat the gate closes is never read and its videos leave at once`() = page {
        val source = Fake(mapOf(chat(1, 3), chat(2, 3)), listOf(1L, 2L))
        source.gate.value = setOf(1L)
        val model = model(source)
        advanceUntilIdle()
        assertEquals(setOf(1L), model.state.value.videos.mapTo(HashSet()) { it.chatId })
        assertFalse(2L in source.asked)
        source.gate.value = setOf(2L)
        advanceUntilIdle()
        assertEquals(setOf(2L), model.state.value.videos.mapTo(HashSet()) { it.chatId })
        source.gate.value = emptySet()
        advanceUntilIdle()
        assertEquals(emptyList<MediaItem>(), model.state.value.videos)
        assertEquals(emptyList<Long>(), model.state.value.chats)
    }

    @Test
    fun `the account search shows nothing of a closed chat or one outside the folder`() = page {
        val source = Fake(mapOf(chat(1, 1), chat(2, 1)), listOf(1L, 2L))
        source.searched = FolderFeed.Window(listOf(chat(1, 1), chat(2, 1), chat(3, 1)).flatMap { it.second }, 1)
        source.gate.value = setOf(1L, 3L)
        val model = model(source)
        advanceUntilIdle()
        assertEquals(listOf(1L), model.state.value.videos.map { it.chatId })
        assertFalse(2L in source.asked)
        assertFalse(3L in source.asked)
    }

    @Test
    fun `a folder deleted while open is gone`() = page {
        val source = Fake(mapOf(chat(1, 3)), listOf(1L))
        val model = model(source)
        advanceUntilIdle()
        source.book.value = FolderBook()
        advanceUntilIdle()
        assertTrue(model.state.value.gone)
        assertEquals(emptyList<MediaItem>(), model.state.value.videos)
    }

    @Test
    fun `no line shows the failure, try again reads on, a chat failing twice is passed over`() = page {
        val source = Fake(mapOf(chat(1, 3), chat(2, 3)), listOf(1L, 2L))
        source.failing += 2L
        val model = model(source)
        advanceUntilIdle()
        assertTrue(model.state.value.failure != null)
        assertEquals(3, model.state.value.videos.size)
        model.loadMore()
        advanceUntilIdle()
        assertEquals(null, model.state.value.failure)
        assertFalse(model.state.value.more)
        // The page says so: chat 2's videos are not all here.
        assertTrue(model.state.value.missed)
        source.failing.clear()
        model.refresh()
        advanceUntilIdle()
        assertFalse(model.state.value.missed)
    }

    @Test
    fun `play newest is the newest not watched`() = page {
        val model = model(Fake(mapOf(chat(1, 3)), listOf(1L)))
        advanceUntilIdle()
        val state = model.state.value
        assertEquals(state.videos[1], state.playNewest { it == state.videos[0] })
        assertEquals(state.videos[0], state.playNewest { true })
        model.setUnwatched(true)
        assertEquals(2, model.state.value.shown { it == state.videos[0] }.size)
    }

    @Test
    fun `a chat's row reads that chat once`() = page {
        val source = Fake((1L..10L).associate { chat(it, 3) }, (1L..10L).toList())
        val model = model(source)
        advanceUntilIdle()
        model.setOrder(FolderOrder.ByChat)
        model.wantChat(9)
        model.wantChat(9)
        model.wantChat(99)
        advanceUntilIdle()
        assertEquals(1, source.asked.count { it == 9L })
        assertEquals(3, model.state.value.chatVideos[9L]?.size)
        assertFalse(99L in source.asked)
    }

    private companion object {
        const val PAGE = 50
    }
}
