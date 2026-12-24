@file:OptIn(ExperimentalCoroutinesApi::class)

package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.HomeCache
import com.tmplayer.data.HomeLayout
import com.tmplayer.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.time.Duration.Companion.seconds

/** The carousel's pages and Home's layout, restored, kept and forgotten by [HomeViewModel]. */
class HomeViewModelDrawnTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var dir: File
    private val models = mutableListOf<HomeViewModel>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        dir = Files.createTempDirectory("tm-home-drawn").toFile()
        HomeCache.file = File(dir, "home-cache.json")
        HomeCache.clear()
        val video = MediaItem(
            chatId = 7, messageId = 1, fileId = 1, title = "Video", sizeBytes = 900_000_000, durationSec = 60,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1,
        )
        HomeCache.save(
            HomeCache.Snapshot(
                mapOf(7L to listOf(video)), listOf(video), emptySet(), emptyMap(), System.currentTimeMillis(),
                heroKeys = emptyList(), layout = HomeLayout(carousel = false), cardsLandscape = true,
            ),
        )
        HomeCache.clearMemoryForTest()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        HomeCache.file = null
        dir.deleteRecursively()
    }

    private val source = object : HomeSource {
        override suspend fun chatMedia(chatId: Long): List<MediaItem> = emptyList()
        override suspend fun recentMedia(): List<MediaItem> = emptyList()
        override suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem? = null
        override suspend fun wholeOnDevice(item: MediaItem) = false
    }

    private fun homeTest(body: suspend TestScope.(HomeViewModel) -> Unit) = runTest(dispatcher, timeout = 30.seconds) {
        val model = HomeViewModel(source, cached = true, disk = dispatcher, work = dispatcher).also(models::add)
        try {
            body(model)
        } finally {
            models.forEach { it.viewModelScope.cancel() }
        }
    }

    @Test
    fun `both are there before anything runs, and what is noted is written`() = homeTest { model ->
        assertEquals(emptyList<String>(), model.savedHero.value)
        assertEquals(HomeLayout(carousel = false), model.savedLayout.value)
        assertEquals(true, model.savedLandscape.value)
        model.noteLandscape(false)
        model.noteHero(listOf("a"))
        // Only what places things is kept.
        model.noteLayout(HomeLayout(order = listOf("recent"), hideWatched = true))
        advanceTimeBy(60_000)
        HomeCache.clearMemoryForTest()
        val written = HomeCache.load()!!
        assertEquals(listOf("a"), written.heroKeys)
        assertEquals(HomeLayout(order = listOf("recent")), written.layout)
        assertEquals(false, written.cardsLandscape)
    }

    @Test
    fun `an asked refresh forgets the pages, one of the app's own does not`() = homeTest { model ->
        model.refreshInPlace(background = true)
        model.refreshInPlace(asked = false)
        assertEquals(emptyList<String>(), model.savedHero.value)
        model.refreshInPlace()
        assertNull(model.savedHero.value)
    }

    @Test
    fun `the line coming back does not forget the pages`() = homeTest { model ->
        model.refreshOnReconnect()
        assertEquals(emptyList<String>(), model.savedHero.value)
    }

    @Test
    fun `signing out forgets both`() = homeTest { model ->
        model.refresh()
        assertNull(model.savedHero.value)
        assertNull(model.savedLayout.value)
        assertNull(model.savedLandscape.value)
    }
}
