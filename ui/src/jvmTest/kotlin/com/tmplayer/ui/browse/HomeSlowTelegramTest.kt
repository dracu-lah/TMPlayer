package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.ChatKind
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.HomeCache
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.HomeRows
import com.tmplayer.data.MediaItem
import com.tmplayer.data.NetworkFacts
import com.tmplayer.data.SizeFilter
import com.tmplayer.data.TelegramLink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.time.Duration.Companion.seconds

/**
 * Home on a slow Telegram, as the Mi TV stick met it on 2026-12-07: TDLib connecting for 19 s and
 * more, the chosen chats answering "not found" until TDLib had listed them, the first rows at 35 s.
 * Home must keep waiting (never "Nothing to show from your chosen chats yet"), and what it writes to
 * the disk must still draw the rows on the next start.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeSlowTelegramTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var dir: File

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        dir = Files.createTempDirectory("tm-home-slow").toFile()
        HomeCache.file = File(dir, "home-cache.json")
        HomeCache.clear()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        HomeCache.file = null
        dir.deleteRecursively()
    }

    private fun video(chat: Long, id: Long) = MediaItem(
        chatId = chat, messageId = id, fileId = id.toInt(), title = "Video $id", sizeBytes = 600L * 1024 * 1024,
        durationSec = 60, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(),
    )

    private fun chat(id: Long) = ChatSummary(id = id, title = "Chat $id", miniThumbnail = null, photoFileId = 0, kind = ChatKind.Channel)

    /** Telegram as the stick met it: every read fails until [answersAt] (virtual ms), then each chat has two videos. */
    private inner class Slow(var answersAt: Long) : HomeSource {
        var now: () -> Long = { 0L }
        override suspend fun chatMedia(chatId: Long): List<MediaItem> {
            if (now() < answersAt) throw IOException("Chat not found")
            return listOf(video(chatId, chatId * 10 + 1), video(chatId, chatId * 10 + 2))
        }
        override suspend fun recentMedia(): List<MediaItem> {
            if (now() < answersAt) throw IOException("Chat not found")
            return listOf(video(7, 71))
        }
        override suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem? = null
    }

    private val models = mutableListOf<HomeViewModel>()

    private fun TestScope.home(source: HomeSource, cached: Boolean = false) = HomeViewModel(
        source,
        sizeLimits = { 0L to SizeFilter.CEILING },
        cached = cached,
        disk = dispatcher,
        work = dispatcher,
        connected = MutableStateFlow(true),
        clock = { testScheduler.currentTime },
    ).also(models::add)

    /** [runTest] whose models stop with it, as [HomeViewModelRestoreTest] does. */
    private fun homeTest(body: suspend TestScope.() -> Unit): TestResult = runTest(dispatcher, timeout = 60.seconds) {
        try {
            body()
        } finally {
            models.forEach { it.viewModelScope.cancel() }
        }
    }

    /** What rememberHomeRows asks before it settles Home on chosen chats ([HomeRows.answered]). */
    private fun answered(model: HomeViewModel, home: List<Long>) =
        HomeRows.answered(autoPick = false, recentAnswered = model.recent.value != null, home = home, answered = model.loaded.value.keys, chatsKnown = true)

    @Test
    fun `a chosen chat that fails while Telegram is slow is no answer, so Home keeps waiting`() = homeTest {
        val source = Slow(answersAt = 20_000).also { s -> s.now = { testScheduler.currentTime } }
        val model = home(source)
        model.fill(listOf(chat(7), chat(8)), whole = false)
        model.requestRecent()
        // Each step of the stick's wait: after the first try, after its retry at 5 s, and at 19 s.
        for (at in listOf(1_000L, 6_000L, 19_000L)) {
            advanceTimeBy(at - testScheduler.currentTime)
            runCurrent()
            assertFalse("at $at ms a failed read is not an empty chat", 7L in model.loaded.value)
            assertNull("at $at ms a failed search is not an empty Recently added", model.recent.value)
            assertFalse("at $at ms Home must not take itself for answered", answered(model, listOf(7L, 8L)))
        }
        // The retry at 25 s (5 s, then 20 s), after Telegram has started answering: the rows come.
        advanceTimeBy(26_000 - testScheduler.currentTime)
        runCurrent()
        assertEquals(2, model.loaded.value[7L]?.size)
        assertTrue(answered(model, listOf(7L, 8L)))
    }

    @Test
    fun `a chat that fails for good, after every retry, is shown as empty so Home stops waiting`() = homeTest {
        val source = Slow(answersAt = Long.MAX_VALUE).also { s -> s.now = { testScheduler.currentTime } }
        val model = home(source)
        model.fill(listOf(chat(7)), whole = false)
        model.requestRecent()
        // 5 s, 20 s and 60 s between the four tries.
        advanceTimeBy(90_000)
        runCurrent()
        assertEquals(emptyList<MediaItem>(), model.loaded.value[7L])
        assertEquals(emptyList<MediaItem>(), model.recent.value)
        assertTrue(answered(model, listOf(7L)))
    }

    @Test
    fun `a chat list on its way keeps the rows of the chats it has not brought yet, on screen and on the disk`() = homeTest {
        // Last run's Home: three chosen chats, each with its row.
        val own = listOf(chat(7), chat(8), chat(9))
        val rows = own.associate { it.id to listOf(video(it.id, it.id * 10 + 1)) }
        HomeCache.save(HomeCache.Snapshot(rows, null, emptySet(), emptyMap(), savedAt = 1L, chats = own))
        val source = Slow(answersAt = Long.MAX_VALUE).also { s -> s.now = { testScheduler.currentTime } }
        val model = home(source, cached = true)
        assertEquals(own, model.ownChats.value)
        // The cold start's first chats: only chat 7 of the three is among them.
        val partial = listOf(chat(1), chat(2), chat(7))
        val added = setOf(7L, 8L, 9L)
        // As rememberHomeRows picks chosen chats from a list that is there (fromList, whole).
        val picked = HomeLayout.chosenChats(HomeRows.withOwn(partial, model.ownChats.value), added)
        model.fill(picked, whole = true)
        advanceTimeBy(HomeViewModel.PERSIST_AFTER_TV_MS + 1_000)
        runCurrent()
        assertEquals(setOf(7L, 8L, 9L), model.loaded.value.keys)
        assertEquals(setOf(7L, 8L, 9L), model.ownChats.value.map { it.id }.toSet())
        // The next start draws all three: the file on the disk holds them.
        val next = HomeCache.decode(File(dir, "home-cache.json").readBytes())
        assertEquals(setOf(7L, 8L, 9L), next?.loaded?.keys)
        assertEquals(setOf(7L, 8L, 9L), next?.chats?.map { it.id }?.toSet())
    }

    @Test
    fun `Home's own chats join a list that lacks them, after it, and never twice`() {
        val list = listOf(chat(1), chat(7))
        assertEquals(listOf(1L, 7L, 8L), HomeRows.withOwn(list, listOf(chat(7), chat(8))).map { it.id })
        // Nothing to add: the same list, so the picking sees no change.
        assertTrue(HomeRows.withOwn(list, listOf(chat(7))) === list)
        assertTrue(HomeRows.withOwn(list, emptyList()) === list)
    }

    @Test
    fun `an empty Home gives up only with no network, never while Telegram connects`() = runTest(dispatcher) {
        val offline = NetworkFacts(known = true, hasNetwork = false)
        val online = NetworkFacts(known = true)
        assertTrue(HomeWait.noNetwork(offline, TelegramLink.Connecting))
        assertTrue(HomeWait.noNetwork(NetworkFacts(), TelegramLink.WaitingForNetwork))
        for (link in listOf(TelegramLink.Starting, TelegramLink.Connecting, TelegramLink.ConnectingToProxy, TelegramLink.Updating)) {
            assertFalse("$link is Telegram being slow", HomeWait.noNetwork(online, link))
            assertFalse("$link with the network not known yet", HomeWait.noNetwork(NetworkFacts(), link))
        }
        val noNetwork = MutableStateFlow(false)
        val seen = mutableListOf<Pair<Long, Boolean>>()
        val job = HomeWait.givenUp(noNetwork).onEach { seen += testScheduler.currentTime to it }.launchIn(this)
        // Telegram connecting for 35 s: never given up.
        advanceTimeBy(35_000)
        assertEquals(listOf(0L to false), seen)
        // The network gone: given up at once (past the 10 s), back when it returns.
        noNetwork.value = true
        runCurrent()
        noNetwork.value = false
        runCurrent()
        assertEquals(listOf(0L to false, 35_000L to true, 35_000L to false), seen)
        job.cancel()
    }
}
