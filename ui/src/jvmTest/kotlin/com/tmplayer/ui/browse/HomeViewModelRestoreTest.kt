package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.HomeCache
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SizeFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.time.Duration.Companion.seconds

/** Home drawn from the disk (UX2): the viewer's rules hold over the cached rows, and nothing is asked before Telegram is ready. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelRestoreTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var dir: File

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        dir = Files.createTempDirectory("tm-home-restore").toFile()
        HomeCache.file = File(dir, "home-cache.json")
        HomeCache.clear()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        HomeCache.file = null
        dir.deleteRecursively()
    }

    private fun video(id: Long, mb: Long) = MediaItem(
        chatId = 7, messageId = id, fileId = id.toInt(), title = "Video $id", sizeBytes = mb * 1024 * 1024,
        durationSec = 60, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(),
    )

    private var asked = 0

    private val source = object : HomeSource {
        override suspend fun chatMedia(chatId: Long): List<MediaItem> {
            asked++
            return listOf(video(9, 600))
        }
        override suspend fun recentMedia(): List<MediaItem> {
            asked++
            return listOf(video(9, 600))
        }
        override suspend fun mediaItem(chatId: Long, messageId: Long) = video(messageId, 600)
        override suspend fun wholeOnDevice(item: MediaItem) = false
    }

    private val models = mutableListOf<HomeViewModel>()

    private fun home(
        sizeLimits: suspend () -> Pair<Long, Long> = { SizeFilter.DEFAULT_MIN to SizeFilter.DEFAULT_MAX },
        signedIn: () -> Boolean = { true },
    ) = HomeViewModel(source, sizeLimits, cached = true, disk = dispatcher, work = dispatcher, signedIn = signedIn).also(models::add)

    /**
     * [runTest] that ends however its body does. The models' work shares the test scheduler, which
     * runTest drains after the body: a fetch still waiting for sign in (a failed assertion before
     * `signedIn = true`) polls forever there, past runTest's own timeout, so their scopes end first.
     */
    private fun homeTest(body: suspend TestScope.() -> Unit): TestResult = runTest(dispatcher, timeout = 30.seconds) {
        try {
            body()
        } finally {
            models.forEach { it.viewModelScope.cancel() }
        }
    }

    private fun save(savedAt: Long) {
        val rows = listOf(video(1, 5), video(2, 600), video(3, 20_000))
        // Cleared first: save skips a snapshot whose rows are the same, whatever its savedAt.
        HomeCache.clear()
        HomeCache.save(HomeCache.Snapshot(mapOf(7L to rows), rows, emptySet(), emptyMap(), savedAt))
    }

    @Test
    fun `cached rows hold the size limits as they are now, not as they were when written`() = homeTest {
        save(savedAt = System.currentTimeMillis())
        // Hide small clips at 50 MB and a ceiling of 4 GB, set since the rows were written.
        val model = home(sizeLimits = { 50L * 1024 * 1024 to 4L * 1024 * 1024 * 1024 })
        // At once, before Settings has been read, the rows are the cache's.
        assertEquals(listOf(1L, 2L, 3L), model.loaded.value.getValue(7L).map { it.messageId })
        advanceTimeBy(10)
        assertEquals(listOf(2L), model.loaded.value.getValue(7L).map { it.messageId })
        assertEquals(listOf(2L), model.recent.value!!.map { it.messageId })
    }

    @Test
    fun `rows written moments ago are good as they are, older ones are asked for again`() = homeTest {
        save(savedAt = System.currentTimeMillis())
        assertTrue(home().live.value)
        save(savedAt = System.currentTimeMillis() - 10 * 60_000)
        assertFalse("ten minutes old: Home says it is updating", home().live.value)
        // A clock set back: written 'in the future' is not believed.
        save(savedAt = System.currentTimeMillis() + 60 * 60_000)
        assertFalse(home().live.value)
    }

    @Test
    fun `nothing is asked of Telegram before it is ready, and the cached rows stay up`() = homeTest {
        save(savedAt = System.currentTimeMillis() - 10 * 60_000)
        var signedIn = false
        // Any size: every cached row counts, whatever the default limits are.
        val model = home(sizeLimits = { 0L to SizeFilter.CEILING }, signedIn = { signedIn })
        model.request(7)
        model.requestRecent()
        advanceTimeBy(30_000)
        assertEquals(0, asked)
        assertEquals("the cached rows are still what Home shows", 3, model.loaded.value.getValue(7L).size)
        assertFalse("waiting for TDLib is not Telegram being slow", model.stalled.value)
        signedIn = true
        // A bounded wait, never advanceUntilIdle: a fetch that kept polling would spin it forever.
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue(asked >= 2)
        assertTrue("an answer from Telegram ends the updating line", model.live.value)
    }
}
