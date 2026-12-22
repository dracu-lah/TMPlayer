package com.tmplayer.data

import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The count and length line a chat's header shows, on every platform. */
class ChatTotalsTest {

    @Before fun english() = Translator.use(Languages.ENGLISH)

    @After fun back() = Translator.use(Languages.ENGLISH)

    private var next = 1L

    private fun video(seconds: Int) = MediaItem(
        chatId = 9, messageId = next++, fileId = 0, title = "Clip", sizeBytes = 1, durationSec = seconds,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = "clip.mp4", caption = "",
    )

    private fun totals(items: List<MediaItem>, hidden: Int = 0, loading: Boolean = false) =
        ChatTotalsTally().totals(items, hidden, loading)

    @Test
    fun `an empty chat has no line`() {
        assertNull(totals(emptyList()).label())
        assertNull(totals(emptyList(), loading = true).label())
    }

    @Test
    fun `one video says video, with its length`() {
        assertEquals("1 video, 42m", totals(listOf(video(42 * 60))).label())
    }

    @Test
    fun `the count and the summed length`() {
        val items = listOf(video(3600), video(1800), video(5))
        assertEquals("3 videos, 1h 30m", totals(items).label())
    }

    @Test
    fun `unknown lengths add nothing and the length is at least`() {
        assertEquals("3 videos, at least 1h 00m", totals(listOf(video(3600), video(0), video(0))).label())
    }

    @Test
    fun `no length at all gives the count alone, never a made up zero`() {
        assertEquals("2 videos", totals(listOf(video(0), video(0))).label())
        assertEquals("1 video", totals(listOf(video(-5))).label())
    }

    @Test
    fun `while more pages are read the count is a floor with so far`() {
        val items = (1..1204).map { video(60) }
        assertEquals("1,204+ videos so far, at least 20h 04m", totals(items, loading = true).label())
        assertEquals("1+ video so far, at least 1m", totals(listOf(video(60)), loading = true).label())
    }

    @Test
    fun `the size limits show as N of M`() {
        assertEquals("3 of 5 videos, 3m", totals(listOf(video(60), video(60), video(60)), hidden = 2).label())
        assertEquals("1 of 2 videos, 1m", totals(listOf(video(60)), hidden = 1).label())
        // Everything hidden: the count is still said.
        assertEquals("0 of 4 videos", totals(emptyList(), hidden = 4).label())
    }

    @Test
    fun `German groups numbers its own way and keeps the plural`() {
        Translator.use("de")
        val items = (1..1204).map { video(60) }
        val label = totals(items, loading = true).label()!!
        assertTrue(label, label.startsWith("bisher 1.204+ Videos, "))
    }

    @Test
    fun `a huge count and length stay whole`() {
        val tally = ChatTotalsTally()
        val items = List(50_000) { video(7200) }
        val label = tally.totals(items).label()
        assertEquals("50,000 videos, 100,000h 00m", label)
    }

    @Test
    fun `fifty thousand videos count in bounded time, and a growing list only adds the new ones`() {
        val items = List(50_000) { video(1 + it % 500) }
        val tally = ChatTotalsTally()
        val started = System.nanoTime()
        var last = tally.totals(items.subList(0, 40))
        for (end in 80..50_000 step 40) last = tally.totals(items.subList(0, end), loading = end < 50_000)
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("1250 pages took $ms ms", ms < 5_000)
        assertEquals(50_000, last.videos)
        assertEquals(items.sumOf { it.durationSec.toLong() }, last.seconds)
        // Starting over on a different list recounts from nothing.
        val other = tally.totals(items.subList(100, 200))
        assertEquals(100, other.videos)
        assertEquals(items.subList(100, 200).sumOf { it.durationSec.toLong() }, other.seconds)
    }

    @Test
    fun `an unknown count of hidden videos below zero is ignored`() {
        assertEquals("1 video, 1m", totals(listOf(video(60)), hidden = -3).label())
    }
}
