package com.tmplayer.ui.browse

import com.tmplayer.data.EpisodeGuide
import com.tmplayer.data.FeedMerge
import com.tmplayer.data.MediaCursors
import com.tmplayer.data.MediaItem
import com.tmplayer.data.MediaPage
import com.tmplayer.online.MetaEpisode
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesShelf
import com.tmplayer.data.ShelfEntry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The show is read whole, a page at a time, and is called whole only when its chat was searched to the end. */
class WholeSeriesTest {

    private var counter = 0

    private fun file(name: String, chat: Long) = MediaItem(
        chatId = chat, messageId = 1000L + counter, fileId = counter, title = name, sizeBytes = 200L * 1024 * 1024,
        durationSec = 1300, mimeType = "video/x-msvideo", thumbnailFileId = 0, miniThumbnail = null, date = 1000 + counter++,
        fileName = name,
    )

    private fun show(items: List<MediaItem>): Series =
        (SeriesShelf.arrange(items.sortedWith(FeedMerge.newestFirst)).single() as ShelfEntry.Show).series

    private val chat = 7L
    private val all = (1..37).flatMap { s -> (1..22).map { e -> file("%02dx%02d - The Simpsons @Locosxelcine.avi".format(s, e), chat) } } +
        file("The Simpsons S00E01 @Locosxelcine.avi", chat)

    /** A fake search: [size] items a page over [items]; null from call [offlineAt] on. */
    private fun fetcher(items: List<MediaItem>, size: Int = 40, offlineAt: Int? = null): suspend (Long, String, MediaCursors, Int) -> MediaPage? {
        var calls = 0
        return { _, _, cursors, _ ->
            calls++
            if (offlineAt != null && calls >= offlineAt) {
                null
            } else {
                val from = cursors.video.toInt()
                val to = minOf(from + size, items.size)
                val end = to >= items.size
                MediaPage(
                    items = items.subList(from, to),
                    cursors = MediaCursors(video = to.toLong(), videoDone = end, documentDone = end, animationDone = end),
                    endReached = end,
                )
            }
        }
    }

    private val guide = (1..37).flatMap { s -> (1..22).map { e -> MetaEpisode(s, e, "E$e", airDate = "2000-01-01") } }

    private fun missing(series: Series) =
        (1..37).sumOf { s -> EpisodeGuide.episodes(s, series, guide, "2026-12-18").count { it.state == EpisodeGuide.State.Missing } }

    @Test
    fun `a show opened from ten episodes is read whole`() = runBlocking {
        WholeSeries.floor = 0
        val opened = show(all.filter { it.fileName!!.startsWith("05x") }.take(10))
        val whole = WholeSeries.read(opened, fetcher(all.shuffled(java.util.Random(1))))
        assertTrue(whole.complete)
        assertEquals(815, whole.series.episodeCount)
        assertEquals(0, missing(whole.series))
    }

    @Test
    fun `episodes under the smallest size are on the page and none is called missing`() = runBlocking {
        WholeSeries.floor = 50L * 1024 * 1024
        fun sized(name: String, mb: Int) = file(name, 55L).copy(sizeBytes = mb * 1024L * 1024)
        val big = (1..4).map { sized("Harbour.Lights.S01E%02d.mkv".format(it), 200) }
        val small = (5..12).map { sized("Harbour.Lights.S01E%02d.mkv".format(it), 42) }
        // A short file of an episode held at full size, and a clip with no episode number.
        val beside = sized("Harbour.Lights.S01E01.240p.mkv", 20)
        val clip = sized("Harbour Lights behind the scenes.mkv", 20).copy(durationSec = 60)
        val whole = WholeSeries.read(show(big), fetcher(big + small + beside + clip))
        assertTrue(whole.complete)
        assertEquals((1..12).toList(), whole.series.episodes.map { it.episode })
        assertEquals(List(12) { 1 }, whole.series.episodes.map { it.copies.size })
        val guide = (1..12).map { MetaEpisode(1, it, "E$it", airDate = "2000-01-01") }
        assertEquals(0, EpisodeGuide.episodes(1, whole.series, guide, "2026-12-18").count { it.state == EpisodeGuide.State.Missing })
    }

    @Test
    fun `a layout switch that opened from more pages reads the same show`() = runBlocking {
        WholeSeries.floor = 0
        val one = WholeSeries.read(show(all.take(40)), fetcher(all))
        val three = WholeSeries.read(show(all.take(120)), fetcher(all))
        assertEquals(one.series.episodeCount, three.series.episodeCount)
        assertTrue(three.complete)
    }

    @Test
    fun `a search that stops or goes offline is not complete`() = runBlocking {
        WholeSeries.floor = 0
        // Chats of their own: a show another test read whole is kept, and answers without searching.
        val first = all.map { it.copy(chatId = chat + 1) }
        val stopped = WholeSeries.read(show(first.take(5)), fetcher(first, offlineAt = 3))
        assertFalse(stopped.complete)
        val second = all.map { it.copy(chatId = chat + 2) }
        val partial = WholeSeries.read(show(second.take(6)), fetcher(second, offlineAt = 4))
        assertFalse(partial.complete)
    }

    @Test
    fun `one thousand Shin Chan chapters have none missing once complete`() = runBlocking {
        WholeSeries.floor = 0
        val files = (1..1000).map { n ->
            val season = (n - 1) / 38 + 1
            file("Shin Chan T%02dE%02d Capitulo %d.avi".format(season, (n - 1) % 38 + 1, n), chat)
        }
        val whole = WholeSeries.read(show(files.take(10)), fetcher(files, size = 100))
        assertTrue(whole.complete)
        assertEquals(1000, whole.series.episodeCount)
    }

    @Test
    fun `seasons in other topics than the cover's are found`() = runBlocking {
        fun inTopic(i: MediaItem, t: Int) = i.copy(topicId = t)
        val topics = all.mapIndexed { i, item -> inTopic(item.copy(chatId = 77L), 1 + i * 3 / all.size) }
        val opened = show(topics.filter { it.topicId == 3 }.take(10))
        val searched = mutableListOf<Int>()
        val base = fetcher(topics)
        val whole = WholeSeries.read(opened, { c, q, cur, t -> searched += t; base(c, q, cur, t) })
        assertEquals(setOf(0), searched.toSet())
        assertEquals(37, whole.series.episodes.map { it.season }.distinct().count { it > 0 })
    }

    @Test
    fun `a show kept from another of its episodes does not hide the one opened now`() = runBlocking {
        WholeSeries.floor = 0
        val (first, second) = (1..2).map { SeriesShelf.seriesOfOne(file("Harbour.Lights.S02E0$it.mkv", 41L)) ?: error("no show") }
        assertTrue(WholeSeries.read(first, fetcher(emptyList())).complete)
        assertEquals(listOf(2), WholeSeries.starting(second).series.episodes.map { it.episode })
        assertEquals(listOf(2), WholeSeries.read(second, fetcher(emptyList())).series.episodes.map { it.episode })
    }

    @Test
    fun `a search that could not run says so, and one still running does not`() = runBlocking {
        WholeSeries.floor = 0
        // A chat of its own: what is read whole is kept for the run, and the other tests share chat 7.
        val opened = show(all.take(7).map { it.copy(chatId = 99) })
        assertTrue(WholeSeries.starting(opened).reading)
        val folds = ArrayList<WholeSeries.Whole>()
        val offline = WholeSeries.read(opened, fetcher(all, offlineAt = 3), onFold = { folds += it })
        assertTrue(offline.failed)
        assertFalse(offline.reading)
        assertFalse(offline.complete)
        // Opened again: searched again, not shown as still failed.
        val again = WholeSeries.starting(offline.series)
        assertTrue(again.reading)
        assertFalse(again.failed)
        assertFalse(WholeSeries.read(offline.series, fetcher(all)).failed)
    }
}
