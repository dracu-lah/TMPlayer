package com.tmplayer.ui.browse

import com.tmplayer.data.HomeCache
import com.tmplayer.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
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
import java.io.File
import java.nio.file.Files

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

    private fun save(savedAt: Long) {
        val rows = listOf(video(1, 5), video(2, 600), video(3, 20_000))
        HomeCache.save(HomeCache.Snapshot(mapOf(7L to rows), rows, emptySet(), emptyMap(), savedAt))
    }

    @Test
    fun `cached rows hold the size limits as they are now, not as they were when written`() = runTest(dispatcher) {
        save(savedAt = System.currentTimeMillis())
        // Hide small clips at 50 MB and a ceiling of 4 GB, set since the rows were written.
        val model = HomeViewModel(source, sizeLimits = { 50L * 1024 * 1024 to 4L * 1024 * 1024 * 1024 }, cached = true, disk = dispatcher, work = dispatcher)
        // At once, before Settings has been read, the rows are the cache's.
        assertEquals(listOf(1L, 2L, 3L), model.loaded.value.getValue(7L).map { it.messageId })
        advanceTimeBy(10)
        assertEquals(listOf(2L), model.loaded.value.getValue(7L).map { it.messageId })
        assertEquals(listOf(2L), model.recent.value!!.map { it.messageId })
    }

    @Test
    fun `rows written moments ago are good as they are, older ones are asked for again`() = runTest(dispatcher) {
        save(savedAt = System.currentTimeMillis())
        assertTrue(HomeViewModel(source, cached = true, disk = dispatcher, work = dispatcher).live.value)
        save(savedAt = System.currentTimeMillis() - 10 * 60_000)
        assertFalse("ten minutes old: Home says it is updating", HomeViewModel(source, cached = true, disk = dispatcher, work = dispatcher).live.value)
        // A clock set back: written 'in the future' is not believed.
        save(savedAt = System.currentTimeMillis() + 60 * 60_000)
        assertFalse(HomeViewModel(source, cached = true, disk = dispatcher, work = dispatcher).live.value)
    }

    @Test
    fun `nothing is asked of Telegram before it is ready, and the cached rows stay up`() = runTest(dispatcher) {
        save(savedAt = System.currentTimeMillis() - 10 * 60_000)
        var signedIn = false
        val model = HomeViewModel(source, cached = true, disk = dispatcher, work = dispatcher, signedIn = { signedIn })
        model.request(7)
        model.requestRecent()
        advanceTimeBy(30_000)
        assertEquals(0, asked)
        assertEquals("the cached rows are still what Home shows", 3, model.loaded.value.getValue(7L).size)
        assertFalse("waiting for TDLib is not Telegram being slow", model.stalled.value)
        signedIn = true
        advanceUntilIdle()
        assertTrue(asked >= 2)
        assertTrue("an answer from Telegram ends the updating line", model.live.value)
    }
}
