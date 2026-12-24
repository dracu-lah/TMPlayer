package com.tmplayer.data

import com.tmplayer.online.MatchBasis
import com.tmplayer.online.MatchedMeta
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaKind
import com.tmplayer.online.MetaProvider
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerTitleTest {

    private fun video(fileName: String, caption: String = "") = MediaItem(
        chatId = 7,
        messageId = 1,
        fileId = 0,
        title = fileName,
        sizeBytes = 1,
        durationSec = 6000,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = 0,
        fileName = fileName,
        caption = caption,
    )

    private fun match(title: String, year: Int?, basis: MatchBasis = MatchBasis.TitleAndYear) =
        MatchedMeta(MetaInfo(MetaProvider.Tmdb, "1", MetaKind.Film, title, year), basis)

    private fun line(fileName: String, found: MatchedMeta? = null, renamed: String? = null) = PlayerTitle.of(
        video(fileName),
        null,
        found,
        renamed?.let { mapOf("7:1" to VideoCorrection(title = it)) } ?: emptyMap(),
    ).text

    @Test
    fun `a film shows its title and year`() {
        assertEquals("Dune (1984)", line("Dune.1984.1080p.BluRay.x265.mkv"))
        assertEquals("Dune (1984)", line("Dune.mkv", match("Dune", 1984, MatchBasis.Runtime)))
    }

    @Test
    fun `a number as a title keeps its year`() {
        assertEquals("2012 (2009)", line("2012.2009.1080p.mkv"))
        assertEquals("1917 (2019)", line("1917 (2019).mkv"))
    }

    @Test
    fun `no year is guessed`() {
        assertEquals("Night Train", line("Night.Train.1080p.mkv"))
    }

    @Test
    fun `a year already in the title is not said twice`() {
        assertEquals("Dune 1984", line("x.mkv", match("Dune 1984", 1984)))
    }

    @Test
    fun `a certain match's year stands over the name's`() {
        assertEquals("Dune (1984)", line("Dune.1985.mkv", match("Dune", 1984)))
    }

    @Test
    fun `a doubtful match gives neither title nor year`() {
        assertEquals("Dune (2001)", line("Dune.2001.mkv", match("Dune Drifters", 1984, MatchBasis.Runtime)))
    }

    @Test
    fun `the viewer's own title comes first`() {
        assertEquals("Desert Cut", line("Dune.mkv", match("Dune", 1984), renamed = "Desert Cut"))
        val picked = VideoCorrection(title = "Desert Cut", pick = PosterPick(1))
        assertEquals("Desert Cut (1984)", PlayerTitle.of(video("Dune.mkv"), null, match("Dune", 1984), mapOf("7:1" to picked)).text)
        assertEquals("Desert Cut (1990)", line("Dune.1984.mkv", match("Dune", 1984), renamed = "Desert Cut (1990)"))
    }

    @Test
    fun `right to left titles keep the year after them`() {
        assertEquals("العنوان (2019)", line("x.mkv", match("العنوان", 2019)))
    }

    @Test
    fun `a very long title keeps its year apart from the name to cut`() {
        val long = "A Very Long Night Train ".repeat(20).trim()
        val got = PlayerTitle.of(video("x.mkv"), null, match(long, 1999), emptyMap())
        assertEquals(long, got.name)
        assertEquals(1999, got.year)
    }

    @Test
    fun `a name with nothing to read stays the file's name`() {
        val item = video("x.mkv")
        assertEquals("x.mkv", PlayerTitle.line(ParsedName("", 1984), null, item.title).text)
    }

    @Test
    fun `a series keeps the show's name and gets no year`() {
        assertEquals("Harbour Notes", line("Harbour.Notes.2019.S01E02.mkv", match("Harbour Notes", 2014)))
        val tag = EpisodeTag("S01E02", show = "Harbour Notes")
        assertEquals("Harbour Notes", PlayerTitle.of(video("Harbour.Notes.2019.02.mkv"), tag, null, emptyMap()).text)
    }

    @Test
    fun `with lookups off only the name speaks and nothing is asked`() = kotlinx.coroutines.runBlocking {
        val item = video("Dune.1984.mkv")
        assertEquals(null, PlayerTitle.peekMatch(item, null))
        assertEquals(null, PlayerTitle.match(item, null))
        assertEquals("Dune (1984)", PlayerTitle.of(item, null, null, emptyMap()).text)
    }
}
