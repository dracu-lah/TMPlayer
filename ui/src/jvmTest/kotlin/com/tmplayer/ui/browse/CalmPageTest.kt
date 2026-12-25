package com.tmplayer.ui.browse

import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The late path: nothing but the stamp changed, so [CalmPage.takes] gets the same inputs twice. */
@OptIn(ExperimentalCoroutinesApi::class)
class CalmPageTest {

    private fun video(id: Long) = MediaItem(
        chatId = 1, messageId = id, fileId = id.toInt(), title = "Lantern $id", sizeBytes = 900L * 1024 * 1024,
        durationSec = 0, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(),
    )

    private val one = video(1)
    private val two = video(2)
    private val three = video(3)
    private val shown = listOf<ShelfEntry>(ShelfEntry.File(one), ShelfEntry.File(two), ShelfEntry.File(three))

    /** The third video folded into the second's card. */
    private val joined = listOf<ShelfEntry>(ShelfEntry.File(one), ShelfEntry.File(two.copy(versions = listOf(two, three))))
    private val inputs = listOf<Any?>("same")

    private fun page() = CalmPage().also { assertTrue(it.takes(inputs, null, shown, { entry -> entry.key }, tv = true)) }

    @Test
    fun `a late join keeps the remote's card and those before it`() {
        assertTrue(page().takes(inputs, shown, joined, { it.key }, tv = true, focused = shown[1].key))
        assertFalse(page().takes(inputs, shown, joined, { it.key }, tv = true, focused = shown[2].key))
    }

    @Test
    fun `a late join waits while videos are ticked`() {
        val page = page()
        var ticked = true
        page.selecting = { ticked }
        assertFalse(page.takes(inputs, shown, joined, { it.key }))
        ticked = false
        assertTrue(page.takes(inputs, shown, joined, { it.key }))
    }

    @Test
    fun `answers that settle during playback are looked at once, after it`() = runTest {
        var playing = true
        var looks = 0
        launch { onceSettled({ playing }) { looks++ } }
        advanceTimeBy(10_000)
        assertEquals(0, looks)
        playing = false
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(1, looks)
    }
}
