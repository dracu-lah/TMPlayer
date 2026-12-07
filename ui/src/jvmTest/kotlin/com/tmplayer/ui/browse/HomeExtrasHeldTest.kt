package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SizeFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestResult
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/**
 * SP1 (2026-12-08): following a chat's new posts waits until Home's first rows have answered, or
 * [HomeViewModel.EXTRAS_WAIT_MS] after the first read, so it does not compete with the rows still
 * on their way. Telegram here answers each chat after 300 ms, as a fake.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeExtrasHeldTest {

    private val dispatcher = StandardTestDispatcher()
    private val models = mutableListOf<HomeViewModel>()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun video(chat: Long, id: Long) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = "Video $id", sizeBytes = 600L * 1024 * 1024,
        durationSec = 60, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(),
    )

    private fun chat(id: Long) = ChatSummary(id = id, title = "Chat $id", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)

    /** Each chat answers after [latencyMs]; [never] never answers. Records when each chat was read and followed. */
    private inner class Fake(val now: () -> Long, val latencyMs: Long = 300, val never: Set<Long> = emptySet()) : HomeSource {
        val answeredAt = HashMap<Long, Long>()
        val followedAt = HashMap<Long, Long>()
        override suspend fun chatMedia(chatId: Long): List<MediaItem> {
            if (chatId in never) awaitCancellation()
            delay(latencyMs)
            answeredAt[chatId] = now()
            return listOf(video(chatId, chatId * 10 + 1))
        }
        override suspend fun recentMedia(): List<MediaItem> = emptyList()
        override suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem? = null
        override suspend fun follow(chatId: Long): AutoCloseable {
            followedAt[chatId] = now()
            return AutoCloseable { }
        }
    }

    private fun TestScope.home(source: HomeSource) = HomeViewModel(
        source,
        sizeLimits = { 0L to SizeFilter.CEILING },
        disk = dispatcher,
        work = dispatcher,
        connected = MutableStateFlow(true),
        clock = { testScheduler.currentTime },
    ).also(models::add)

    private fun homeTest(body: suspend TestScope.() -> Unit): TestResult = runTest(dispatcher, timeout = 60.seconds) {
        try {
            body()
        } finally {
            models.forEach { it.viewModelScope.cancel() }
        }
    }

    @Test
    fun `no chat is followed until every one of Home's first rows has answered`() = homeTest {
        val source = Fake(now = { testScheduler.currentTime })
        val model = home(source)
        val ids = (1L..HomeViewModel.EAGER_CHATS).toList()
        model.fill(ids.map(::chat), whole = false)
        // Three reads at a time, 300 ms each: some rows are in, the rest still out.
        advanceTimeBy(650)
        runCurrent()
        assertTrue("some rows answered", source.answeredAt.isNotEmpty())
        assertTrue("some rows still out", source.answeredAt.size < ids.size)
        assertTrue("nothing followed while rows are out: ${source.followedAt}", source.followedAt.isEmpty())
        advanceTimeBy(5_000)
        runCurrent()
        assertEquals(ids.toSet(), source.answeredAt.keys)
        val lastRow = source.answeredAt.values.max()
        assertTrue("followed once the rows were in", source.followedAt.isNotEmpty())
        assertTrue("no follow before the last row: ${source.followedAt} vs $lastRow", source.followedAt.values.all { it >= lastRow })
    }

    @Test
    fun `a row that never answers holds the follows back for at most the wait`() = homeTest {
        val source = Fake(now = { testScheduler.currentTime }, never = setOf(2L))
        val model = home(source)
        model.fill((1L..4L).map(::chat), whole = false)
        advanceTimeBy(HomeViewModel.EXTRAS_WAIT_MS - 100)
        runCurrent()
        assertTrue(source.followedAt.isEmpty())
        advanceTimeBy(200)
        runCurrent()
        assertTrue("followed after the wait: ${source.followedAt}", source.followedAt.isNotEmpty())
        assertTrue(source.followedAt.values.all { it >= HomeViewModel.EXTRAS_WAIT_MS })
    }

    @Test
    fun `a row read after the first rows are in is followed at once`() = homeTest {
        val source = Fake(now = { testScheduler.currentTime })
        val model = home(source)
        model.fill(listOf(chat(1), chat(2)), whole = false)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(setOf(1L, 2L), source.followedAt.keys)
        model.request(20)
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(20L in source.followedAt)
    }
}
