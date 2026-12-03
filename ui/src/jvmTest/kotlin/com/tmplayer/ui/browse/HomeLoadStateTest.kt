package com.tmplayer.ui.browse

import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * HX113: a cold start showed the first run's "Get your first video in" card for a frame or two
 * between the skeleton and a full Home. The rows are built and [HomeViewModel.rowsSettled] flips in
 * one frame, but the shell hands the rows to the page a frame later, so "settled" met the old empty
 * list. [HomeViewModel.loadState] is Loading, Empty or Rows over the rows the page really holds.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeLoadStateTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private val source = object : HomeSource {
        override suspend fun chatMedia(chatId: Long): List<MediaItem> = emptyList()
        override suspend fun recentMedia(): List<MediaItem> = emptyList()
        override suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem? = null
    }

    private fun model() = HomeViewModel(source, disk = dispatcher)

    private val row = HomeRow.Recent(emptyList(), loaded = false, starredOnly = false, asRow = true)

    @Test
    fun `before the first build the page is loading`() {
        val model = model()
        assertEquals(HomeLoad.Loading, model.loadState(emptyList()))
    }

    @Test
    fun `built and settled but not handed to the page yet stays loading, then shows rows`() {
        val model = model()
        // The frame the rows are built in: lastRows and the flag are set, the page still holds none.
        model.lastRows = listOf(row)
        model.rowsSettled = true
        val sequence = listOf(model.loadState(emptyList()), model.loadState(listOf(row)))
        assertEquals(listOf(HomeLoad.Loading, HomeLoad.Rows), sequence)
        assertFalse(sequence.first().ready)
    }

    @Test
    fun `an answer with nothing to show is empty, and only then`() {
        val model = model()
        assertFalse(model.loadState(emptyList()).ready)
        model.lastRows = emptyList()
        model.rowsSettled = true
        assertEquals(HomeLoad.Empty, model.loadState(emptyList()))
        assertTrue(model.loadState(emptyList()).ready)
    }

    @Test
    fun `rows that were there and are all gone become empty once the page has them`() {
        val model = model()
        model.rowsSettled = true
        model.lastRows = listOf(row)
        assertEquals(HomeLoad.Rows, model.loadState(listOf(row)))
        model.lastRows = emptyList()
        assertEquals(HomeLoad.Rows, model.loadState(listOf(row)))
        assertEquals(HomeLoad.Empty, model.loadState(emptyList()))
    }

    @Test
    fun `a first video added to an empty Home goes Empty to Rows with no skeleton between`() {
        val model = model()
        val sequence = mutableListOf(model.loadState(emptyList()))
        model.rowsSettled = true
        model.lastRows = emptyList()
        sequence += model.loadState(emptyList())
        // The refresh built rows; the page does not hold them yet.
        model.lastRows = listOf(row)
        sequence += model.loadState(emptyList())
        sequence += model.loadState(listOf(row))
        assertEquals(listOf(HomeLoad.Loading, HomeLoad.Empty, HomeLoad.Empty, HomeLoad.Rows), sequence)
    }
}
