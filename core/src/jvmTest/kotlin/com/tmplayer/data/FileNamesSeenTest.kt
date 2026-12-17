package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** File names users showed in the Telegram group (2026-12-17), word for word, and garbage near them. */
class FileNamesSeenTest {

    private fun parse(name: String) = MediaName.parse(name, null, maxYear = 2027)

    @Test
    fun `the Simpsons NNxNN names with a channel tag read as season and episode`() {
        for (n in 1..10) {
            val ep = n.toString().padStart(2, '0')
            val got = parse("05x$ep - The Simpsons @Locosxelcine.avi")
            assertEquals("05x$ep", 5, got.season)
            assertEquals("05x$ep", n, got.episode)
            assertTrue("title '${got.title}'", got.title.startsWith("The Simpsons", ignoreCase = true))
        }
        assertEquals(5, parse("05x01 - The Simpsons @La_Comu.avi").season)
        assertEquals(1, parse("05x01 - The Simpsons @La_Comu.avi").episode)
    }

    @Test
    fun `quoted naming styles all read`() {
        listOf("Los Simpson 1X01.mkv", "Los Simpson 01x01.mkv", "Los Simpson 1x1.mkv", "Los Simpson S01E01.mkv").forEach {
            val got = parse(it)
            assertEquals(it, 1, got.season)
            assertEquals(it, 1, got.episode)
        }
    }

    @Test
    fun `release names seen in the group read as a video, not an episode`() {
        listOf(
            "Ramayana.2026.1080p.JHS.WEB-DL.Hindi.DDP5.1.H.264.part001.mkv",
            "Ramayana.2026.1080p.JHS.WEB-DL.Hindi.DDP5.1.H.264.part002.mkv",
            "X-Men.2000.720p.BluRay.x265.10Bit-Pahe.in.mkv",
            "The_Hunger_Games_The_Ballad_of_Songbirds_and_Snakes_2023_TG_@Cinepremium.mkv",
            "Bethlehem Kudumba Unit 2026 Ma... 720p - x26.mkv",
            "[OlaMovies] Fantastic Four - Rise of the Silver Surfer (2007) 1080p BluRay x264 AVC Multi Audio [Org DVD Hindi DD 5.1 ~ 384Kbps + Tamil-Telugu DD 2.0 ~ 192Kbps + English DTS-HDMA 5.1] ESub ~ playHD.zip.001",
            "Quarteto_Fantástico_e_o_Su...K_leg_zip.001",
        ).forEach {
            val got = parse(it)
            assertEquals(it, null, got.season)
            assertEquals(it, null, got.episode)
            assertTrue(it, got.title.isNotBlank())
        }
        assertEquals(1, parse("Ramayana.2026.1080p.JHS.WEB-DL.Hindi.DDP5.1.H.264.part001.mkv").part)
        assertEquals(2, parse("Ramayana.2026.1080p.JHS.WEB-DL.Hindi.DDP5.1.H.264.part002.mkv").part)
        assertEquals(2026, parse("Ramayana.2026.1080p.JHS.WEB-DL.Hindi.DDP5.1.H.264.part001.mkv").year)
        assertEquals(2000, parse("X-Men.2000.720p.BluRay.x265.10Bit-Pahe.in.mkv").year)
        assertTrue(parse("X-Men.2000.720p.BluRay.x265.10Bit-Pahe.in.mkv").title.startsWith("X-Men"))
        assertEquals(2023, parse("The_Hunger_Games_The_Ballad_of_Songbirds_and_Snakes_2023_TG_@Cinepremium.mkv").year)
        assertEquals(2007, parse("[OlaMovies] Fantastic Four - Rise of the Silver Surfer (2007) 1080p BluRay x264.mkv").year)
    }

    @Test
    fun `a name too short to say anything is generic so the caption names the video`() {
        assertTrue(MediaText.isGenericName("Th.mp4"))
        assertEquals("Episode 5, The Storm", MediaText.displayTitle("Th.mp4", "Episode 5, The Storm", "x"))
        assertEquals("Th.mp4", MediaText.displayTitle("Th.mp4", null, "x"))
        assertFalse(MediaText.isGenericName("X-Men.2000.720p.mkv"))
        assertFalse(MediaText.isGenericName("Dune.mp4"))
        assertFalse(MediaText.isGenericName("1917.2019.1080p.mkv"))
        assertFalse(MediaText.isGenericName("05x01 - The Simpsons @Locosxelcine.avi"))
    }

    @Test
    fun `garbage next to the seen names never throws`() {
        listOf("", "123456", "x".repeat(10_240) + ".mkv", "S99999E99999", "T E", "99999x99999.mkv", "05x.avi", "x01.avi", "05x01 - @.avi",
            "05x01 - 日本語 Привет العربية.mkv", "@@@@.avi", "..mp4").forEach {
            MediaName.parse(it)
            MediaName.parse(it, it)
            MediaText.isGenericName(it)
            MediaText.displayTitle(it, it, "f")
        }
        assertFalse(parse("123456").isSeries)
    }

    @Test
    fun `an episode number and a hash is generic so the caption names the video`() {
        listOf("52 356d77.mp4", "49 19d1d2.mp4", "48 f16e1c.mp4", "52_356d77.mp4", "356d77.mp4").forEach { assertTrue(it, MediaText.isGenericName(it)) }
        assertEquals("The Great Ruler", MediaText.displayTitle("52 356d77.mp4", "The Great Ruler", "x"))
        assertEquals(52, MediaText.hashEpisode("52 356d77.mp4"))
        val parsed = MediaName.parse("52_356d77.mp4", "The Great Ruler")
        assertEquals(52, parsed.episode)
        assertEquals("The Great Ruler", parsed.title)
        val tile = MediaName.tileTitle("52_356d77.mp4", "The Great Ruler")!!
        assertTrue(tile, tile.startsWith("The Great Ruler") && !tile.contains("356d77"))
        listOf("deface.mp4", "Decade 2010.mkv", "Show S01E01E02.mkv", "Movie.x264.mkv", "Cafe 1080p.mp4", "Show e01e02.mkv", "Show 5e01.mkv", "h265.mkv").forEach {
            assertFalse(it, MediaText.isGenericName(it))
        }
        assertNull(MediaText.hashEpisode("Cafe 1080p.mp4"))
    }

    @Test
    fun `hash names garbage never throws`() {
        listOf("", " ", ".", "9999999999 abcdef", "0".repeat(10_000), "1 ", "a".repeat(15) + "1", "-1 356d77").forEach {
            MediaText.isGenericName(it)
            MediaText.hashEpisode(it)
            MediaText.isHashToken(it)
            MediaName.parse(it, it)
            MediaName.tileTitle(it, "x")
        }
    }
}
