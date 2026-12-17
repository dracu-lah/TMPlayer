package com.tmplayer.data

import com.tmplayer.online.MetaEpisode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Season 0 never opens a show or becomes "up next", and a provider's specials are not called missing (Khris, 2026-12-17). */
class SpecialsLastTest {

    private var counter = 0

    private fun file(name: String) = MediaItem(
        chatId = 1, messageId = 1000L + counter, fileId = counter, title = name, sizeBytes = 200L * 1024 * 1024,
        durationSec = 1300, mimeType = "video/x-msvideo", thumbnailFileId = 0, miniThumbnail = null, date = 1000 + counter++,
        fileName = name,
    )

    fun simpsons(): List<MediaItem> =
        (1..37).flatMap { s -> (1..22).map { e -> file("%02dx%02d - The Simpsons @Locosxelcine.avi".format(s, e)) } } +
            file("The Simpsons S00E01 @Locosxelcine.avi")

    private fun show(items: List<MediaItem>): Series =
        (SeriesShelf.arrange(items.sortedWith(FeedMerge.newestFirst)).single() as ShelfEntry.Show).series

    @Test
    fun `specials come last and the first season opens the show`() {
        val series = show(simpsons())
        assertEquals(1, series.seasons.first().number)
        assertEquals(0, series.seasons.last().number)
        val next = SeriesShelf.progress(series, { false }, { 0f }).next!!
        assertEquals(1, next.season)
        assertEquals(1, next.episode)
    }

    @Test
    fun `a provider's specials are not listed as missing`() {
        val series = show(simpsons())
        val provider = (1..60).map { MetaEpisode(0, it, "Episodio $it", airDate = "2001-01-01") }
        val rows = EpisodeGuide.episodes(0, series, provider, "2026-12-18")
        assertEquals(1, rows.size)
        assertTrue(rows.none { it.state == EpisodeGuide.State.Missing })
    }

    @Test
    fun `Capitulo with four digits is an episode`() {
        assertEquals(1045, MediaName.parse("Shin Chan Capitulo 1045", null, maxYear = 2027).episode)
        assertEquals(80, MediaName.parse("Shin Chan Capitulo 80", null, maxYear = 2027).episode)
    }
}
