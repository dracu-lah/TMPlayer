package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which rows the screen after the last video offers (HX107): pure selection over lists already held. */
class EndScreenRowsTest {

    private var nextId = 1L

    private fun video(fileName: String, chat: Long = 7, date: Int = 0) = MediaItem(
        chatId = chat,
        messageId = nextId++,
        fileId = 0,
        title = fileName,
        sizeBytes = 1,
        durationSec = 2400,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = if (date != 0) date else (1_000_000 - nextId.toInt()),
        fileName = fileName,
    )

    private fun select(
        current: MediaItem,
        chat: List<MediaItem>,
        recent: List<MediaItem> = emptyList(),
        watched: Set<String> = emptySet(),
        allowed: (MediaItem) -> Boolean = { true },
    ) = EndScreenRows.select(current, chat, recent, { it.id in watched }, allowed)

    @Test
    fun `a film offers the chat's other unwatched videos, newest first, without itself`() {
        val here = video("Night.Train.2019.1080p.mkv", date = 500)
        val a = video("Quiet.Harbour.2021.1080p.mkv", date = 900)
        val b = video("Red.Lantern.2018.1080p.mkv", date = 700)
        val seen = video("Old.Coast.2015.1080p.mkv", date = 800)
        val rows = select(here, listOf(here, b, seen, a), watched = setOf(seen.id))
        assertEquals(listOf(a.id, b.id), rows.moreFromChat.map { it.id })
        assertFalse(rows.seriesComplete)
        assertNull(rows.nextSeries)
    }

    @Test
    fun `a tiny chat with only this video has nothing to offer`() {
        val here = video("Night.Train.2019.1080p.mkv")
        val rows = select(here, listOf(here))
        assertTrue(rows.isEmpty)
        assertTrue(rows.moreFromChat.isEmpty())
    }

    @Test
    fun `an empty or missing listing is fine`() {
        val here = video("Night.Train.2019.1080p.mkv")
        assertTrue(select(here, emptyList(), emptyList()).isEmpty)
    }

    @Test
    fun `a row holds at most twelve videos`() {
        val here = video("Night.Train.2019.1080p.mkv")
        val many = (1..40).map { video("Film.Number.${2000 + it}.1080p.mkv", date = 100 + it) }
        val rows = select(here, listOf(here) + many)
        assertEquals(EndScreenRows.ROW_MAX, rows.moreFromChat.size)
        assertEquals(many.last().id, rows.moreFromChat.first().id)
    }

    @Test
    fun `recently added leaves out what is above, what is watched and the video itself`() {
        val here = video("Night.Train.2019.1080p.mkv")
        val inChat = video("Quiet.Harbour.2021.1080p.mkv", date = 900)
        val elsewhere = video("Glass.Garden.2022.1080p.mkv", chat = 9, date = 950)
        val seen = video("Old.Coast.2015.1080p.mkv", chat = 9, date = 940)
        val rows = select(here, listOf(here, inChat), recent = listOf(here, elsewhere, inChat, seen), watched = setOf(seen.id))
        assertEquals(listOf(inChat.id), rows.moreFromChat.map { it.id })
        assertEquals(listOf(elsewhere.id), rows.recent.map { it.id })
    }

    @Test
    fun `recently added with nothing new is empty so its row hides`() {
        val here = video("Night.Train.2019.1080p.mkv")
        val rows = select(here, listOf(here), recent = listOf(here))
        assertTrue(rows.recent.isEmpty())
    }

    @Test
    fun `the lock and the size limits drop a video from both rows`() {
        val here = video("Night.Train.2019.1080p.mkv")
        val hidden = video("Quiet.Harbour.2021.1080p.mkv", chat = 9)
        val shown = video("Red.Lantern.2018.1080p.mkv", chat = 7)
        val rows = select(here, listOf(here, shown), recent = listOf(hidden), allowed = { it.chatId == 7L })
        assertEquals(listOf(shown.id), rows.moreFromChat.map { it.id })
        assertTrue(rows.recent.isEmpty())
    }

    @Test
    fun `the same film posted twice is offered once`() {
        val here = video("Night.Train.2019.1080p.mkv")
        val copy720 = video("Quiet.Harbour.2021.720p.mkv", date = 800)
        val copy1080 = video("Quiet.Harbour.2021.1080p.mkv", date = 900)
        val rows = select(here, listOf(here, copy1080, copy720), recent = listOf(copy720))
        assertEquals(1, rows.moreFromChat.size)
        assertTrue(rows.recent.isEmpty())
    }

    private fun episodes(show: String, season: Int, count: Int, chat: Long = 7) =
        (1..count).map { video("$show.S%02dE%02d.1080p.mkv".format(season, it), chat = chat, date = 2000 - it) }

    @Test
    fun `the last episode of a finished show says the series is complete`() {
        val eps = episodes("Harbour.Notes", 1, 4)
        val rows = select(eps.last(), eps, watched = eps.dropLast(1).map { it.id }.toSet())
        assertTrue(rows.seriesComplete)
    }

    @Test
    fun `an unwatched earlier episode keeps the series from being complete`() {
        val eps = episodes("Harbour.Notes", 1, 4)
        val rows = select(eps.last(), eps, watched = setOf(eps[0].id, eps[2].id))
        assertFalse(rows.seriesComplete)
    }

    @Test
    fun `the show's own episodes are never in a row`() {
        val eps = episodes("Harbour.Notes", 1, 4)
        val film = video("Night.Train.2019.1080p.mkv", date = 100)
        val rows = select(eps.last(), eps + film, recent = eps.take(2))
        assertEquals(listOf(film.id), rows.moreFromChat.map { it.id })
        assertTrue(rows.recent.isEmpty())
    }

    @Test
    fun `another show with episodes left becomes the next series card at its first unwatched episode`() {
        val mine = episodes("Harbour.Notes", 1, 3)
        val other = episodes("Glass.Garden", 2, 3)
        val rows = select(mine.last(), mine + other, watched = setOf(other[0].id))
        val next = needNext(rows.nextSeries)
        assertEquals(other[1].id, next.play.id)
        assertEquals(2, next.unwatched)
        assertTrue(rows.moreFromChat.none { it.id == other[1].id })
    }

    @Test
    fun `a show watched to the end is not offered as the next series`() {
        val mine = episodes("Harbour.Notes", 1, 3)
        val done = episodes("Glass.Garden", 1, 3)
        val rows = select(mine.last(), mine + done, watched = done.map { it.id }.toSet())
        assertNull(rows.nextSeries)
        assertTrue(rows.isEmpty)
    }

    private fun needNext(value: EndScreenRows.NextSeries?): EndScreenRows.NextSeries {
        org.junit.Assert.assertNotNull("a next series", value)
        return value!!
    }

    @Test
    fun `a very long title and odd names do not break the choice`() {
        val here = video("x".repeat(5_000) + ".2019.mkv")
        val odd = video("‮مرحبا بالعالم.2021.mkv", date = 10)
        val rows = select(here, listOf(here, odd))
        assertEquals(listOf(odd.id), rows.moreFromChat.map { it.id })
    }

    @Test
    fun `the same id twice in a cached list is offered once, in either row`() {
        val here = video("Night.Train.2019.1080p.mkv", date = 500)
        val a = video("Quiet.Harbour.2021.1080p.mkv", date = 900)
        val b = video("Red.Lantern.2018.1080p.mkv", date = 700)
        val fresh = video("Blue.Ferry.2023.1080p.mkv", date = 950)
        val rows = select(here, listOf(here, a, b, a, b, a), recent = listOf(fresh, fresh, a, fresh))
        assertEquals(listOf(a.id, b.id), rows.moreFromChat.map { it.id })
        assertEquals("a LazyRow keyed by id would throw on a repeat", rows.moreFromChat.size, rows.moreFromChat.map { it.id }.toSet().size)
        assertEquals(listOf(fresh.id), rows.recent.map { it.id })
        val all = rows.moreFromChat + rows.recent
        assertEquals("nothing shows in both rows", all.size, all.map { it.id }.toSet().size)
    }
}
