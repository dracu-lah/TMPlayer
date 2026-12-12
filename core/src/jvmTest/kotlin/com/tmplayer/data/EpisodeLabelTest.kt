package com.tmplayer.data

import com.tmplayer.i18n.Languages
import com.tmplayer.i18n.Translator
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class EpisodeLabelTest {
    private val s get() = Translator.messages

    @Before
    fun english() = Translator.use(Languages.ENGLISH)

    private fun label(name: String): String {
        val parsed = MediaName.parse(name, maxYear = 2027)
        return EpisodeLabel.of(s, parsed.season!!, parsed.episode!!, parsed.lastEpisode)
    }

    @Test
    fun `a bracketed range reads as the first episode to the last`() {
        assertEquals("S5 E4 to E6", label("Panchayat S05 [E04-06] COMBiNED 1080p WEB-DL.mkv"))
        assertEquals("S1 E1 to E2", label("Harbour.Notes.S01E01E02.1080p.mkv"))
    }

    @Test
    fun `a single episode, a repeated one and a backwards range read as one episode`() {
        assertEquals("S5 E4", label("Panchayat S05 E04 1080p.mkv"))
        assertEquals("S5 E4", label("Panchayat S05 [E04-04] 1080p.mkv"))
        assertEquals("S5 E6", label("Panchayat S05 [E06-04] 1080p.mkv"))
    }

    @Test
    fun `a huge range is not a range`() {
        assertEquals("S5 E4", EpisodeLabel.of(s, 5, 4, 999))
        assertEquals("S5 E4", EpisodeLabel.of(s, 5, 4, Int.MAX_VALUE))
        assertEquals("S5 E4", label("Panchayat S05 [E04-999] 1080p.mkv"))
    }
}
