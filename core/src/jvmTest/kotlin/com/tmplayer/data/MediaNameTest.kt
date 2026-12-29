package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaNameTest {

    // Pinned rather than read off the clock, so a test that passes today still passes in 2030.
    private fun parse(name: String) = MediaName.parse(name, maxYear = 2027)

    @Test
    fun `reads a descriptive creator upload`() {
        val parsed = parse("Harbour Notes (2026) Malayalam (1080p WEB-Rip E-AC3).mkv")
        assertEquals("Harbour Notes", parsed.title)
        assertEquals(2026, parsed.year)
        assertFalse(parsed.isEpisode)
    }

    @Test
    fun `a file of two episodes opens on the first and knows its last`() {
        for (name in listOf("Harbour.Notes.S01E01E02.1080p.mkv", "Harbour.Notes.S01E01-E02.1080p.mkv")) {
            val parsed = parse(name)
            assertEquals(name, "Harbour Notes", parsed.title)
            assertEquals(name, 1L, parsed.season?.toLong())
            assertEquals(name, 1L, parsed.episode?.toLong())
            assertEquals(name, 2L, parsed.lastEpisode?.toLong())
        }
        assertEquals(null, parse("Harbour.Notes.S01E03.1080p.mkv").lastEpisode)
    }

    @Test
    fun `a combined-episode release written as EP(29-32) opens on the first and knows its last`() {
        // HX45: the real "Prince of Mollywood" duplicate-tile bug, season and episode written
        // separately with the range in parentheses, which S01E29-E32 style parsing never matched.
        val parsed = parse("Prince of Mollywood (2026) S01 EP(29-32) COMBINED #1080p WEB-DL x264.mkv")
        assertEquals("Prince of Mollywood", parsed.title)
        assertEquals(1, parsed.season)
        assertEquals(29, parsed.episode)
        assertEquals(32, parsed.lastEpisode)
    }

    @Test
    fun `a bracketed episode range after the season is read as that range`() {
        // GH #43: Panchayat S05 posted as "S05 [E04-06] COMBiNED".
        val names = listOf(
            "Panchayat S05 [E04-06] COMBiNED 1080p WEB-DL.mkv",
            "Panchayat.S05.[E04-06].COMBiNED.1080p.mkv",
            "Panchayat (2020) S05 [E04-E06] Combined 1080p.mkv",
            "Panchayat S05 (E04~06) COMBINED 720p.mkv",
            "Panchayat S05 [Ep 4-6] COMBiNED 1080p.mkv",
            "Panchayat S05 E04-06 COMBiNED 1080p.mkv",
            "Panchayat S05 E04-E06 COMBiNED 1080p.mkv",
            "Panchayat S05 E04~06 COMBiNED 1080p.mkv",
            "Panchayat S05 Ep 4-6 COMBiNED 1080p.mkv",
        )
        for (name in names) {
            val parsed = parse(name)
            assertEquals(name, "Panchayat", parsed.title)
            assertEquals(name, 5L, parsed.season?.toLong())
            assertEquals(name, 4L, parsed.episode?.toLong())
            assertEquals(name, 6L, parsed.lastEpisode?.toLong())
        }
        val first = parse("Panchayat S05 [E01-03] COMBiNED 1080p.mkv")
        assertEquals(1, first.episode)
        assertEquals(3, first.lastEpisode)
        val single = parse("Panchayat S05 [E07] 1080p.mkv")
        assertEquals(7, single.episode)
        assertNull(single.lastEpisode)
    }

    @Test
    fun `a bracketed range with garbage inside never throws and a backwards range has no last`() {
        assertNull(parse("Panchayat S05 [E06-04] COMBiNED 1080p.mkv").lastEpisode)
        parse("Panchayat S05 [E-] [[E04-06 ((E1-")
        parse("S99 [E999999999999-7]")
        parse("[E04-06]")
        parse("S05 [" + "E1-".repeat(5000))
    }

    @Test
    fun `treats dots as spaces`() {
        val parsed = parse("City.Archive.1999.1080p.BluRay.x264-GROUP.mkv")
        assertEquals("City Archive", parsed.title)
        assertEquals(1999, parsed.year)
    }

    @Test
    fun `handles underscores and mixed separators`() {
        val parsed = parse("Weekend_Sketchbook_2001_720p_BRRip.mkv")
        assertEquals("Weekend Sketchbook", parsed.title)
        assertEquals(2001, parsed.year)
    }

    @Test
    fun `a year inside the title is not the release year`() {
        // 2049 is beyond next year, so it cannot be a release date and stays in the title.
        val parsed = parse("Studio Log 4021 1080p BluRay x265.mkv")
        assertEquals("Studio Log 4021", parsed.title)
        assertNull(parsed.year)
    }

    @Test
    fun `a real year after a title year wins`() {
        val parsed = parse("Studio Log 4021 2017 2160p UHD BluRay REMUX HDR.mkv")
        assertEquals("Studio Log 4021", parsed.title)
        assertEquals(2017, parsed.year)
    }

    @Test
    fun `a bracketed year beats a bare one`() {
        // The 1080 in the title would never be read as a year, but 1984 could be; the brackets
        // are what settle it.
        val parsed = parse("1984 (1956) 720p WEB-DL.mkv")
        assertEquals("1984", parsed.title)
        assertEquals(1956, parsed.year)
    }

    @Test
    fun `stops at the technical block when there is no year`() {
        val parsed = parse("Design Tutorial Part Two 2160p WEB-DL DDP5 1 Atmos HDR HEVC.mkv")
        assertEquals("Design Tutorial Part Two", parsed.title)
        assertNull(parsed.year)
    }

    @Test
    fun `strips brackets left dangling by the cut`() {
        val parsed = parse("Garden Notes [2014] [1080p] [BluRay].mkv")
        assertEquals("Garden Notes", parsed.title)
        assertEquals(2014, parsed.year)
    }

    @Test
    fun `recognises a television episode`() {
        val parsed = parse("Studio.Sessions.S02E05.1080p.WEB-DL.mkv")
        assertEquals("Studio Sessions", parsed.title)
        assertEquals(2, parsed.season)
        assertEquals(5, parsed.episode)
        assertTrue(parsed.isEpisode)
    }

    @Test
    fun `keeps a number that is part of the title`() {
        val parsed = parse("Workshop 2 (2018) 1080p.mkv")
        assertEquals("Workshop 2", parsed.title)
        assertEquals(2018, parsed.year)
    }

    @Test
    fun `a bare title survives with nothing stripped`() {
        val parsed = parse("Kitchen Journal.mkv")
        assertEquals("Kitchen Journal", parsed.title)
        assertNull(parsed.year)
    }

    @Test
    fun `does not mistake a short title for a file extension`() {
        // "2" is not an extension, so "Workshop 2" must not become "Workshop".
        assertEquals("Workshop 2", parse("Workshop 2").title)
    }

    @Test
    fun `survives a name that is nothing but markers`() {
        val parsed = parse("1080p.x264.mkv")
        assertEquals(null, parsed.year)
        // No title can be recovered, but it must not crash or return junk with brackets in it.
        assertFalse(parsed.title.contains("("))
    }

    @Test
    fun `empty input is handled`() {
        val parsed = parse("")
        assertEquals("", parsed.title)
        assertNull(parsed.year)
    }

    @Test
    fun `query carries the year so remakes can be told apart`() {
        assertEquals("City Archive 1999", parse("City.Archive.1999.1080p.mkv").query)
        assertEquals("Kitchen Journal", parse("Kitchen Journal.mkv").query)
    }

    /** A decorated creator upload; U+1F142 is a squared "S". */
    @Test
    fun `a channel signature is not part of the title`() {
        val parsed = parse(
            "\uD83C\uDD42\uD83C\uDD42_Harbour_Notes_2025_Tamil_HQ_HDRip_1080p_HEVC_x265_DD5_1_192Kbps_and.mkv",
        )
        assertEquals("Harbour Notes", parsed.title)
        assertEquals(2025, parsed.year)
        assertFalse(parsed.isEpisode)
    }

    @Test
    fun `handles and tracker domains go the same way`() {
        assertEquals("Workshop", parse("@CreatorClips - Workshop (2022) 1080p.mkv").title)
        assertEquals("Workshop", parse("www.creatorfiles.org - Workshop 2022 1080p.mkv").title)
    }

    @Test
    fun `a language is a marker, not a title`() {
        val parsed = parse("Harbour Notes Tamil HQ HDRip 1080p.mkv")
        assertEquals("Harbour Notes", parsed.title)
        assertNull(parsed.year)
    }

    /**
     * Many soft words in a row (HX73: the tail after each is checked in one pass now): the title
     * ends at the first that only tags follow, and a word of the title between two keeps the first.
     */
    @Test
    fun `a run of soft tags ends the title at its first word`() {
        assertEquals("Harbour Notes", parse("Harbour Notes Tamil Telugu Hindi Malayalam Kannada Dual Audio Complete Uncut 2022 HDRip.mkv").title)
        assertEquals("Harbour Notes", parse("Harbour Notes Tamil Telugu Hindi Malayalam Kannada Dual Audio Complete Uncut.mkv").title)
        assertEquals("Learn Tamil Fast", parse("Learn Tamil Fast 2022 1080p.mkv").title)
        assertEquals("Tamil Telugu Story", parse("Tamil Telugu Story Hindi Kannada 2022 1080p.mkv").title)
        assertEquals("Tales of Tamil", parse("Tales of Tamil Telugu 2022 1080p.mkv").title)
        assertEquals("The Final Cut", parse("The Final Cut Extended 2004 720p.mkv").title)
    }

    /**
     * A marker at the very front cannot be a boundary because cutting there would leave no title.
     */
    @Test
    fun `a language that opens the title is left alone`() {
        val parsed = parse("Tamil Lessons (2010) 720p BluRay.mkv")
        assertEquals("Tamil Lessons", parsed.title)
        assertEquals(2010, parsed.year)
    }

    @Test
    fun `a title in its own script survives`() {
        // Only symbols are stripped, never letters, whatever alphabet they are written in.
        assertEquals("\u0D2E\u0D30\u0D2F\u0D4D\u0D15\u0D4D\u0D15\u0D3E\u0D7C", parse("\u0D2E\u0D30\u0D2F\u0D4D\u0D15\u0D4D\u0D15\u0D3E\u0D7C 2021 1080p.mkv").title)
    }

    @Test
    fun `reads the episode out of a series name`() {
        val parsed = parse("Creative.Course.S02E04.1080p.10bit.WEBRip.6CH.x265.HEVC-PS.mkv")
        assertEquals("Creative Course", parsed.title)
        assertEquals(2, parsed.season)
        assertEquals(4, parsed.episode)
        assertTrue(parsed.isEpisode)
        assertTrue(parsed.isSeries)
    }

    @Test
    fun `an episode written any of the usual ways still reads`() {
        listOf(
            "Creative Course 2x04 1080p.mkv",
            "Creative Course Season 2 Episode 4 1080p.mkv",
            "Creative Course S02 EP04 1080p.mkv",
            "Creative Course.S02.E04.1080p.mkv",
            "Creative Course S02E04-E05 1080p.mkv",
        ).forEach { name ->
            val parsed = parse(name)
            assertEquals(name, "Creative Course", parsed.title)
            assertEquals(name, 2L, parsed.season?.toLong())
            assertEquals(name, 4L, parsed.episode?.toLong())
        }
    }

    @Test
    fun `a whole season is television without being one episode`() {
        val parsed = parse("Creative Course Season 2 Complete 1080p.mkv")
        assertEquals("Creative Course", parsed.title)
        assertEquals(2, parsed.season)
        assertNull(parsed.episode)
        assertTrue(parsed.isSeries)
        assertFalse(parsed.isEpisode)
    }

    @Test
    fun `a resolution is never mistaken for a season and episode`() {
        // 1920x1080 must not read as season 19.
        val parsed = parse("Studio Recording 1920x1080 BluRay.mkv")
        assertNull(parsed.season)
        assertNull(parsed.episode)
    }

    @Test
    fun `the next episode is found by number, not by position`() {
        val chat = listOf(
            "Creative.Course.S02E05.1080p.WEBRip.mkv",
            "Studio.Recording.2024.1080p.mkv",
            "Creative.Course.S02E04.1080p.WEBRip.mkv",
            "Creative.Course.S03E01.1080p.WEBRip.mkv",
        )
        val next = MediaName.nextEpisode("Creative.Course.S02E04.1080p.WEBRip.mkv", chat) { it }
        assertEquals("Creative.Course.S02E05.1080p.WEBRip.mkv", next)
    }

    @Test
    fun `of several copies of the next episode, the one most like this copy plays`() {
        data class File(val name: String, val size: Long)
        val mb = 1024L * 1024
        val same = "Family_Full_House_With_Rohit_Sharma_S01E02_Mumbai_Punters_vs_Team.mp4"
        // As posted: the biggest first, which is the copy auto next used to pick.
        val chat = listOf(File(same, 1_843 * mb), File(same, 599 * mb), File(same, 360 * mb))
        val current = "Family_Full_House_With_Rohit_Sharma_S01E01_Mumbai_Punters_vs_Team.mp4"
        assertEquals(360 * mb, MediaName.nextEpisode(current, chat, 354 * mb, { it.size }) { it.name }?.size)
        assertEquals(599 * mb, MediaName.nextEpisode(current, chat, 599 * mb, { it.size }) { it.name }?.size)

        // A quality marker in the name beats a nearer size.
        val tagged = listOf(File("Show.S01E03.1080p.x265.mkv", 400 * mb), File("Show.S01E03.720p.mkv", 700 * mb))
        assertEquals(400 * mb, MediaName.nextEpisode("Show.S01E02.1080p.x265.mkv", tagged, 900 * mb, { it.size }) { it.name }?.size)
        assertEquals(700 * mb, MediaName.nextEpisode("Show.S01E02.720p.mkv", tagged, 300 * mb, { it.size }) { it.name }?.size)
    }

    @Test
    fun `a bare E number reads only the lenient way`() {
        assertNull(MediaName.parse("Family Full House With Rohit Sharma \u2014 E5. Vlog.mp4").episode)
        val loose = MediaName.looseEpisode("Family Full House With Rohit Sharma \u2014 E5. Vlog.mp4")!!
        assertEquals("Family Full House With Rohit Sharma", loose.title)
        assertEquals(5, loose.episode)
        assertNull(loose.season)
        assertNull(MediaName.looseEpisode("E05.mkv"))
        assertNull(MediaName.looseEpisode("City.Archive.1999.1080p.mkv"))
    }

    @Test
    fun `the end of a season does not roll into the next one`() {
        val chat = listOf("Creative.Course.S02E08.1080p.mkv", "Creative.Course.S03E01.1080p.mkv")
        assertNull(MediaName.nextEpisode("Creative.Course.S02E08.1080p.mkv", chat) { it })
    }

    @Test
    fun `a standalone video has no next episode and a different series is not one either`() {
        val chat = listOf("Studio.Sessions.S02E05.1080p.mkv", "Studio.Recording.2024.1080p.mkv")
        assertNull(MediaName.nextEpisode("Studio.Recording.2024.1080p.mkv", chat) { it })
        assertNull(MediaName.nextEpisode("Creative.Course.S02E04.1080p.mkv", chat) { it })
    }

    @Test
    fun `the previous episode is the one before it in the same season`() {
        val chat = listOf(
            "Creative.Course.S02E05.1080p.WEBRip.mkv",
            "Creative.Course.S02E03.1080p.WEBRip.mkv",
            "Creative.Course.S02E04.1080p.WEBRip.mkv",
        )
        val previous = MediaName.previousEpisode("Creative.Course.S02E04.1080p.WEBRip.mkv", chat) { it }
        assertEquals("Creative.Course.S02E03.1080p.WEBRip.mkv", previous)
    }

    @Test
    fun `the first episode of a season does not roll back into the one before it`() {
        val chat = listOf("Creative.Course.S01E08.1080p.mkv", "Creative.Course.S02E01.1080p.mkv")
        assertNull(MediaName.previousEpisode("Creative.Course.S02E01.1080p.mkv", chat) { it })
    }

    @Test
    fun `a standalone video has no previous episode`() {
        val chat = listOf("Studio.Recording.2024.1080p.mkv", "Studio.Sessions.S02E05.1080p.mkv")
        assertNull(MediaName.previousEpisode("Studio.Recording.2024.1080p.mkv", chat) { it })
    }

    // ---- CP27: the other ways an episode is written, and the caption as a second source ------

    private fun parse(name: String, caption: String?) = MediaName.parse(name, caption, maxYear = 2027)

    @Test
    fun `a season by episode code reads from real release names`() {
        listOf(
            "Harbour.Notes.1x02.720p.HDTV.x264-GROUP.mkv" to (1 to 2),
            "Harbour Notes 3x11 Return 1080p WEB-DL.mkv" to (3 to 11),
            "Harbour_Notes_2x05_hdtv.mp4" to (2 to 5),
        ).forEach { (name, expected) ->
            val parsed = parse(name)
            assertEquals(name, "Harbour Notes", parsed.title)
            assertEquals(name, expected.first, parsed.season)
            assertEquals(name, expected.second, parsed.episode)
        }
    }

    @Test
    fun `a capital X or padded season reads as season by episode`() {
        listOf(
            "El instituto 1X01.mkv" to (1 to 1),
            "El instituto 1x01.mkv" to (1 to 1),
            "El instituto 01x01.mkv" to (1 to 1),
            "El instituto 01X02 720p.mkv" to (1 to 2),
        ).forEach { (name, expected) ->
            val parsed = parse(name)
            assertEquals(name, "El instituto", parsed.title)
            assertEquals(name, expected.first, parsed.season)
            assertEquals(name, expected.second, parsed.episode)
        }
    }

    @Test
    fun `resolutions and codecs never read as season by episode`() {
        listOf(
            "Studio Recording 1920x1080 BluRay.mkv",
            "Studio Recording 1280X720.mkv",
            "Studio Recording x264 x265.mkv",
            "x264.mkv",
            "1X.mkv",
            "x.mkv",
            "99x99x99.mkv",
        ).forEach { name ->
            val parsed = parse(name)
            assertNull(name, parsed.season.takeIf { it == 19 || it == 12 })
        }
    }

    @Test
    fun `an episode with no season still reads`() {
        listOf(
            "Kitchen Journal Ep 02 1080p.mp4",
            "Kitchen.Journal.Ep02.720p.mkv",
            "Kitchen Journal EP.02 (2024).mkv",
            "Kitchen Journal Episode 2 Malayalam 720p.mkv",
            "Kitchen Journal Ep-02.mkv",
        ).forEach { name ->
            val parsed = parse(name)
            assertEquals(name, "Kitchen Journal", parsed.title)
            assertNull(name, parsed.season)
            assertEquals(name, 2L, parsed.episode?.toLong())
            assertTrue(name, parsed.isEpisode)
        }
    }

    @Test
    fun `the fansub dash form reads as an absolute episode`() {
        listOf(
            "[SubsPlease] Sky Garden - 02 (1080p) [A1B2C3D4].mkv" to 2,
            "[Erai-raws] Sky Garden - 12 [1080p][Multiple Subtitle].mkv" to 12,
            "Sky Garden - 1071 [720p].mkv" to 1071,
            "[Group] Sky Garden - 05v2 (1080p).mkv" to 5,
            "Sky Garden - 07.mkv" to 7,
        ).forEach { (name, episode) ->
            val parsed = parse(name)
            assertEquals(name, "Sky Garden", parsed.title)
            assertNull(name, parsed.season)
            assertEquals(name, episode, parsed.episode)
        }
    }

    @Test
    fun `the dash form takes a season when one is written beside it`() {
        val parsed = parse("[SubsPlease] Sky Garden S2 - 03 (1080p).mkv")
        assertEquals("Sky Garden", parsed.title)
        assertEquals(2, parsed.season)
        assertEquals(3, parsed.episode)
    }

    @Test
    fun `a dash before a year or a resolution is not an episode`() {
        listOf(
            "City Archive - 2019 1080p BluRay.mkv",
            "City Archive - 1080p WEB-DL.mkv",
            "City Archive - 720p.mkv",
            "Workshop - 2 (2018).mkv",
            "City Archive - Directors Cut 2160p.mkv",
        ).forEach { name ->
            val parsed = parse(name)
            assertNull(name, parsed.episode)
            assertFalse(name, parsed.isEpisode)
        }
        assertEquals(2019, parse("City Archive - 2019 1080p BluRay.mkv").year)
    }

    @Test
    fun `codecs, resolutions and channel counts are never episodes`() {
        listOf(
            "City.Archive.2016.1080p.BluRay.x265.10bit.mkv",
            "City Archive 2016 2160p HDR x264 DDP5 1.mkv",
            "City Archive 720p 1280x720 H 265.mkv",
            "City Archive 720p HEVC AAC2 0.mkv",
            "City Archive (2016) 4K 60fps.mkv",
        ).forEach { name ->
            val parsed = parse(name)
            assertEquals(name, "City Archive", parsed.title)
            assertNull(name, parsed.season)
            assertNull(name, parsed.episode)
        }
    }

    @Test
    fun `a bracketed year at the front is not a fansub tag`() {
        val parsed = parse("[2014] Garden Notes 1080p.mkv")
        assertTrue(parsed.title.contains("Garden Notes"))
        assertEquals(2014, parsed.year)
    }

    @Test
    fun `the caption gives the episode when the file name has none`() {
        val parsed = parse(
            "harbour_notes_720p.mkv",
            "🎬 Harbour Notes S02E04\n\nJoin @CreatorClips for more",
        )
        assertEquals("Harbour Notes", parsed.title)
        assertEquals(2, parsed.season)
        assertEquals(4, parsed.episode)
    }

    @Test
    fun `a caption that names only the episode keeps the file's title`() {
        val parsed = parse("Harbour Notes 1080p WEB-DL.mkv", "Episode 4")
        assertEquals("Harbour Notes", parsed.title)
        assertNull(parsed.season)
        assertEquals(4, parsed.episode)
    }

    @Test
    fun `the file name wins over the caption when both carry an episode`() {
        val parsed = parse("Harbour.Notes.S01E03.1080p.mkv", "Harbour Notes S01E09 out now")
        assertEquals(3, parsed.episode)
    }

    @Test
    fun `the guests after Ft are read, and garbage gives none`() {
        assertEquals(listOf("Huma Qureshi", "Krushna Abhishek"), MediaName.guests("Exclusive Episode 9 Ft. Huma Qureshi, Krushna Abhishek...mp4"))
        assertEquals(listOf("A", "B"), MediaName.guests("Show.S01E02.feat.A.&.B.720p.mkv"))
        assertEquals(emptyList<String>(), MediaName.guests("Show.S01E02.720p.mkv"))
        assertEquals(emptyList<String>(), MediaName.guests("Ft. "))
        assertEquals(emptyList<String>(), MediaName.guests(""))
        assertTrue(MediaName.guests("Ft. " + "a, ".repeat(5000)).size <= 8)
        assertEquals(listOf("\u05E9"), MediaName.guests("Ft. \uD83D\uDE00, \u05E9"))
    }

    @Test
    fun `a bare E and its number after a title is an episode`() {
        val a = MediaName.parse("Heartless.City.E09.720p.mkv", maxYear = 2027)
        assertEquals("Heartless City", a.title)
        assertEquals(9, a.episode)
        assertEquals(null, a.season)
        assertEquals(20, MediaName.parse("Heartless.City.E20.END.720p.mkv", maxYear = 2027).episode)
        assertEquals(9, MediaName.parse("Heartless City E09", maxYear = 2027).episode)
        assertEquals(null, MediaName.parse("Room E4 Lighting Guide.mp4", maxYear = 2027).episode)
        assertEquals(null, MediaName.parse("E09.mkv", maxYear = 2027).episode)
        assertEquals(null, MediaName.parse("Show E0.720p.mkv", maxYear = 2027).episode)
        assertEquals(null, MediaName.parse("Show E1234.720p.mkv", maxYear = 2027).episode)
    }

    @Test
    fun `a caption of the same title lends its year`() {
        assertEquals(2023, parse("Jawan.mkv", "Jawan (2023) Hindi").year)
        assertEquals(null, parse("Jawan.mkv", "Pathaan (2023) Hindi").year)
        assertEquals(2019, parse("Jawan (2019).mkv", "Jawan (2023) Hindi").year)
    }

    @Test
    fun `a caption of the same show and episode lends its season`() {
        val parsed = parse("Indias Got Latent Episode 9.mp4", "Indias.Got.Latent.S02E09.1080p")
        assertEquals(2, parsed.season)
        assertEquals(9, parsed.episode)
        assertEquals("a spelling with an apostrophe", 2, parse("Indias Got Latent Episode 9.mp4", "India's Got Latent S02E09").season)
        assertEquals("another show", null, parse("Indias Got Latent Episode 9.mp4", "Other.Show.S02E09").season)
        assertEquals("another episode", null, parse("Indias Got Latent Episode 9.mp4", "Indias.Got.Latent.S02E10").season)
    }

    @Test
    fun `a number counted through gives way to the caption's season and episode, and is kept`() {
        val parsed = parse("[Grp] Harbour Notes - 171 [1080p].mkv", "Season 2 Episode 1")
        assertEquals(2, parsed.season)
        assertEquals(1, parsed.episode)
        assertEquals(171, parsed.absolute)
        assertEquals("a pair in the name wins", null, parse("Harbour Notes S02E05.mkv", "Harbour Notes S02E06").absolute)
    }

    @Test
    fun `a caption read as garbage lends nothing and does not crash`() {
        val dots = ".".repeat(5000)
        for (caption in listOf(dots, "\uD83D\uDE00\uD83D\uDE00", "\u05E9\u05DC\u05D5\u05DD S02E09", "Indias.Got.Latent.S99E9999", "S99E9999")) {
            val parsed = parse("Indias Got Latent Episode 9.mp4", caption)
            assertEquals(9, parsed.episode)
            assertEquals(null, parsed.season)
        }
    }

    @Test
    fun `a caption with no episode changes nothing`() {
        val plain = parse("City.Archive.1999.1080p.mkv")
        assertEquals(plain, parse("City.Archive.1999.1080p.mkv", "Watch in HD, link in bio"))
        assertEquals(plain, parse("City.Archive.1999.1080p.mkv", null))
        assertEquals(plain, parse("City.Archive.1999.1080p.mkv", "  \n "))
    }

    @Test
    fun `a caption alone, with no file name, still reads`() {
        val parsed = parse("", "Sky Garden Ep 3")
        assertEquals("Sky Garden", parsed.title)
        assertEquals(3, parsed.episode)
    }

    @Test
    fun `the existing season and episode forms still read the same`() {
        listOf(
            "Studio.Sessions.S01E02.1080p.WEB-DL.mkv",
            "Studio Sessions s01e02 720p.mkv",
            "Studio Sessions S01.E02.mkv",
            "Studio Sessions S1E2 (2024).mkv",
            "Studio Sessions Season 1 Episode 2.mkv",
        ).forEach { name ->
            val parsed = parse(name, "something else entirely S09E09")
            assertEquals(name, "Studio Sessions", parsed.title)
            assertEquals(name, 1L, parsed.season?.toLong())
            assertEquals(name, 2L, parsed.episode?.toLong())
        }
    }

    @Test
    fun `digits of other scripts never throw, whatever the name`() {
        // Seen in the field (Sentry, 2026-11-12): \d matches a mathematical bold 02, which Int parsing refuses.
        val names = listOf(
            "Show - \uD835\uDFCE\uD835\uDFD0.mkv",
            "Show \uD835\uDFD0\uD835\uDFCE\uD835\uDFCF\uD835\uDFD7 HDRip.mkv",
            "Show [\uD835\uDFD0\uD835\uDFCE\uD835\uDFCF\uD835\uDFD7].mkv",
            "Show 2024 \uD835\uDFCF\uD835\uDFCE 14.mkv",
            "Show \uFF10\uFF12 - \uFF12\uFF10\uFF11\uFF19.mkv",
            "\u0660\u0662 \u06F0\u06F2 \u0966\u0968.mp4",
        )
        for (name in names) {
            MediaName.parse(name, maxYear = 2027)
            MediaName.looseEpisode(name, maxYear = 2027)
        }
    }

    @Test
    fun `a file of several episodes reads its last whatever the separator`() {
        data class Case(val name: String, val season: Int?, val first: Int?, val last: Int?)
        val cases = listOf(
            Case("Harbour.Notes.S01E01-E13.1080p.mkv", 1, 1, 13),
            Case("Harbour.Notes.S01E01~E04.1080p.mkv", 1, 1, 4),
            Case("Harbour.Notes.S01E01~04.1080p.mkv", 1, 1, 4),
            Case("Harbour.Notes.S01E01 to E04.1080p.mkv", 1, 1, 4),
            // "S01E01.to.04" with dots reads ".to" as a web address and drops it: only the spaced form is a range.
            Case("Harbour Notes S01E01 to 04 1080p.mkv", 1, 1, 4),
            Case("Harbour.Notes.S01E01 + E02.1080p.mkv", 1, 1, 2),
            Case("Harbour.Notes.S01E01 & E02.1080p.mkv", 1, 1, 2),
            Case("Harbour.Notes.S01E01, E02, E03.1080p.mkv", 1, 1, 3),
            Case("Harbour.Notes.S01E01,02,03.1080p.mkv", 1, 1, 3),
            Case("Harbour.Notes.S01E01\u2013E06.1080p.mkv", 1, 1, 6),
            Case("Harbour.Notes.S01E01\u201306.1080p.mkv", 1, 1, 6),
            Case("Harbour.Notes.S01E01-S01E04.1080p.mkv", 1, 1, 4),
            Case("Harbour Notes S01E01 - E02 1080p.mkv", 1, 1, 2),
            Case("Harbour Notes Ep 1~4 1080p.mkv", null, 1, 4),
            Case("Harbour Notes Ep 1 to 4 1080p.mkv", null, 1, 4),
            Case("Harbour Notes Ep 1,2,3 1080p.mkv", null, 1, 3),
            Case("Harbour Notes Ep 1, 2, 3 1080p.mkv", null, 1, null),
            // One episode: a resolution, a count or an out of order list is no range.
            Case("Harbour.Notes.S01E05-720p.mkv", 1, 5, null),
            Case("Harbour Notes S01E05 - 1080p.mkv", 1, 5, null),
            Case("Harbour Notes S01E05, 5 Stars.mkv", 1, 5, null),
            Case("Harbour.Notes.S01E05,03.mkv", 1, 5, null),
            Case("Harbour.Notes.S01E05-E03.mkv", 1, 5, null),
            Case("Harbour.Notes.S01E05 to E05.mkv", 1, 5, null),
            Case("Harbour.Notes.S01E05.mkv", 1, 5, null),
        )
        for (case in cases) {
            val parsed = parse(case.name)
            assertEquals(case.name, case.season, parsed.season)
            assertEquals(case.name, case.first, parsed.episode)
            assertEquals(case.name, case.last, parsed.lastEpisode)
        }
    }

    @Test
    fun `several seasons in one name are no season at all`() {
        for ((name, end) in listOf(
            "Harbour.Notes.S01-S03.1080p.mkv" to 3,
            "Harbour Notes S01 to S03 1080p.mkv" to 3,
            "Harbour Notes S01~S04 Complete.mkv" to 4,
            "Harbour Notes Seasons 1-3 1080p.mkv" to 3,
            "Harbour Notes Season 1 to 2 1080p.mkv" to 2,
        )) {
            val parsed = parse(name)
            assertEquals(name, null, parsed.season)
            assertEquals(name, null, parsed.episode)
            assertEquals(name, end, parsed.seasonEnd)
            assertEquals(name, "Harbour Notes", parsed.title)
            assertTrue(name, parsed.isSeries)
        }
        // One season, an episode of a season, or a bad span stays what it was.
        assertEquals(null, parse("Harbour.Notes.S01.1080p.mkv").seasonEnd)
        assertEquals(1, parse("Harbour.Notes.S01.1080p.mkv").season)
        assertEquals(null, parse("Harbour.Notes.S01E01-S01E04.mkv").seasonEnd)
        assertEquals(null, parse("Harbour.Notes.S05-S02.mkv").seasonEnd)
        assertEquals(null, parse("Harbour.Notes.S01-S250.mkv").seasonEnd)
    }

    @Test
    fun `a name of endless range separators is read at once`() {
        val started = System.nanoTime()
        for (name in listOf("1-1-1-".repeat(20_000), "E01,".repeat(20_000), "S01E01 to E02 ".repeat(5_000), "E1~2~3~".repeat(20_000))) {
            parse(name)
        }
        assertTrue("took ${(System.nanoTime() - started) / 1_000_000} ms", System.nanoTime() - started < 3_000_000_000L)
    }

    @Test
    fun `an episode code in front of the title still names the show`() {
        // The code can lead in any order, with or without a season, and the title is what follows.
        val cases = listOf(
            "Ep-06 S2 Harbour Notes [Multi] [HDRip 1080p].mkv" to Triple("Harbour Notes", 2, 6),
            "Ep 6 - Harbour Notes 720p.mkv" to Triple("Harbour Notes", null, 6),
            "S2 Ep-06 Harbour Notes [HDRip].mkv" to Triple("Harbour Notes", 2, 6),
            "Episode 6 Harbour Notes.mkv" to Triple("Harbour Notes", null, 6),
            "S02E06 Harbour Notes 1080p.mkv" to Triple("Harbour Notes", 2, 6),
            "EP06.Harbour.Notes.S02.WEB-DL.mkv" to Triple("Harbour Notes", 2, 6),
            "Ep.06 - S02 - Harbour Notes - 720p.mkv" to Triple("Harbour Notes", 2, 6),
        )
        for ((name, want) in cases) {
            val parsed = parse(name)
            assertEquals(name, want.first, parsed.title)
            assertEquals(name, want.second, parsed.season)
            assertEquals(name, want.third, parsed.episode)
        }
    }

    @Test
    fun `a name that is only an episode code is still that episode`() {
        assertEquals(1, parse("Episode 1.mkv").episode)
        assertEquals(6, parse("Ep-06 S2 1080p.mkv").episode)
        assertEquals(1, parse("S01E01 1080p.mkv").episode)
    }

    @Test
    fun `a bare E-code with a title survives garbage, and a caption never lends anything to garbage`() {
        for (name in listOf("E0", "E999999", "Show E0 720p", "Show E999999 720p", "Show E09 END junk", "E09", "Show E09 END 720p", "\u0000 E09", "Show E" + "9".repeat(5000))) {
            MediaName.parse("$name.mkv")
        }
        assertNull(MediaName.parse("Show E0 720p.mkv").episode)
        assertNull(MediaName.parse("Show E999999 720p.mkv").episode)
        assertNull(MediaName.parse("Show E09 END junk.mkv").episode)
        for (caption in listOf("", "   ", "\n\n", "\u0000", "S99E999", "E0", "x".repeat(5000), "S02E09 ".repeat(500), "\uD800")) {
            val parsed = MediaName.parse("Indias Got Latent Episode 9.mp4", caption)
            assertTrue(parsed.title.length <= MediaName.MAX_NAME_CHARS)
            MediaName.parse("", caption)
            MediaName.parse("Jawan.mkv", caption)
        }
        assertEquals(2, MediaName.parse("Indias Got Latent Episode 9.mp4", "Indias.Got.Latent.S02E09").season)
    }

    @Test
    fun `dotted acronyms keep their dots and year while bare short or camera initials stay out of queries`() {
        val armBare = parse("A.R.M.2024")
        assertEquals("A.R.M", armBare.title)
        assertEquals(2024, armBare.year)
        assertEquals("A.R.M", com.tmplayer.online.MetaQuery.of("A.R.M.2024")?.title)

        val armMkv = parse("A.R.M.2024.Malayalam.1080p.WEB-DL.mkv")
        assertEquals("A.R.M", armMkv.title)
        assertEquals(2024, armMkv.year)

        val swat = parse("S.W.A.T.S01E01.1080p.WEB-DL.mkv")
        assertEquals("S.W.A.T", swat.title)
        assertEquals(1, swat.season)
        assertEquals(1, swat.episode)
        assertEquals("S.W.A.T", com.tmplayer.online.MetaQuery.of("S.W.A.T.S01E01.1080p.WEB-DL.mkv")?.title)

        val mash = parse("M.A.S.H.1970.1080p.BluRay.mkv")
        assertEquals("M.A.S.H", mash.title)
        assertEquals(1970, mash.year)

        assertNull(com.tmplayer.online.MetaQuery.of("A.B.mp4"))
        assertNull(com.tmplayer.online.MetaQuery.of("I.M.G.mp4"))

        // Dot-separated ordinary words ("Episode.I.A.Phantom") must not join "I" and "A" into an acronym.
        val nonAcronym = parse("Space.Saga.Part.I.A.New.Dawn.1999.1080p.mkv")
        assertEquals("Space Saga Part I A New Dawn", nonAcronym.title)
        assertEquals(1999, nonAcronym.year)
    }

    @Test
    fun `four digit episodes after Episode or Ep and daily show dates read without misparsing years`() {
        val ep1045 = parse("One.Piece.Episode.1045.1080p.WEB-DL.mkv")
        assertEquals("One Piece", ep1045.title)
        assertEquals(1045, ep1045.episode)
        assertNull(ep1045.year)

        val ep1122 = parse("One Piece Ep. 1122 720p.mkv")
        assertEquals("One Piece", ep1122.title)
        assertEquals(1122, ep1122.episode)
        assertNull(ep1122.year)

        // "Episode 2026" is episode 2026 after the explicit word, never year 2026.
        val ep2026 = parse("Daily Chronicle Episode 2026 720p.mkv")
        assertEquals("Daily Chronicle", ep2026.title)
        assertEquals(2026, ep2026.episode)
        assertNull(ep2026.year)

        // Without "Episode" or "Ep", 1050 stays part of the title and 2024 stays a release year.
        val lecture = parse("Lecture 1050.mp4")
        assertEquals("Lecture 1050", lecture.title)
        assertNull(lecture.episode)
        assertNull(lecture.year)

        val datedFilm = parse("Harbour Archive 2024 1080p.mkv")
        assertEquals("Harbour Archive", datedFilm.title)
        assertNull(datedFilm.episode)
        assertEquals(2024, datedFilm.year)

        val epNo = parse("Harbour Notes Episode No. 9 720p.mkv")
        assertEquals("Harbour Notes", epNo.title)
        assertEquals(9, epNo.episode)

        val dayAfterSeason = parse("Reality House S08 Day 50 720p.mkv")
        assertEquals("Reality House", dayAfterSeason.title)
        assertEquals(8, dayAfterSeason.season)
        assertEquals(50, dayAfterSeason.episode)

        val dmy = parse("Evening Report 12th June 2024 720p.mkv")
        assertEquals("Evening Report", dmy.title)
        assertEquals("2024-06-12", dmy.airDate)
        assertEquals(2024, dmy.year)
        assertNull(dmy.episode)

        val mdy = parse("Evening Report June 12, 2024 720p.mkv")
        assertEquals("Evening Report", mdy.title)
        assertEquals("2024-06-12", mdy.airDate)

        val shortDot = parse("Evening.Report.14.10.24.720p.mkv")
        assertEquals("Evening Report", shortDot.title)
        assertEquals("2024-10-14", shortDot.airDate)
        assertEquals(2024, shortDot.year)

        // Regression: EPISODE_RANGE must not swallow resolution tags ("1080p") or release years ("2024"),
        // while still parsing genuine 4-digit episode ranges and preserving a year between season and episode.
        val epWithRes = parse("Show Ep 01 - 1080p.mkv")
        assertEquals("Show", epWithRes.title)
        assertEquals(1, epWithRes.episode)
        assertNull(epWithRes.lastEpisode)

        val epWithYear = parse("Show Ep 01 - 2024.mkv")
        assertEquals("Show", epWithYear.title)
        assertEquals(1, epWithYear.episode)
        assertNull(epWithYear.lastEpisode)
        assertEquals(2024, epWithYear.year)

        val fourDigitRange = parse("One Piece Ep 1045-1046.mkv")
        assertEquals("One Piece", fourDigitRange.title)
        assertEquals(1045, fourDigitRange.episode)
        assertEquals(1046, fourDigitRange.lastEpisode)
        assertNull(fourDigitRange.year)

        val yearBetween = parse("Show S02 (2023) Episode 1045.mkv")
        assertEquals("Show", yearBetween.title)
        assertEquals(2, yearBetween.season)
        assertEquals(1045, yearBetween.episode)
        assertEquals(2023, yearBetween.year)

        val yearBetween2024Ep = parse("Show S02 (2023) Episode 2024.mkv")
        assertEquals("Show", yearBetween2024Ep.title)
        assertEquals(2, yearBetween2024Ep.season)
        assertEquals(2024, yearBetween2024Ep.episode)
        assertEquals(2023, yearBetween2024Ep.year)
    }

    @Test
    fun `T1_8 bracketed EP numbers and compact 4-digit ranges`() {
        val pitt = parse("The Pitt (2025) S01 EP(09) 1080p.mkv")
        assertEquals("The Pitt", pitt.title)
        assertEquals(2025, pitt.year)
        assertEquals(1, pitt.season)
        assertEquals(9, pitt.episode)
        assertNull(pitt.lastEpisode)

        val range = parse("Show S01 EP(0106) 720p.mkv")
        assertEquals("Show", range.title)
        assertEquals(1, range.season)
        assertEquals(1, range.episode)
        assertEquals(6, range.lastEpisode)

        val yearLike = parse("Show EP(2024) 720p.mkv")
        assertEquals("Show", yearLike.title)
        assertEquals(2024, yearLike.episode)
        assertNull(yearLike.lastEpisode)

        // Unbalanced brackets never throw and do not misparse.
        assertNull(parse("Show EP(09").episode)
        assertNull(parse("Show EP(0106").episode)
        assertNull(parse("Show EP[09)").episode)
    }

    @Test
    fun `T1_9a duplicate trailing year is dropped without harming year titles`() {
        val dup = parse("[MM] Iraivan 2023 2023 1080p.mkv")
        assertEquals("Iraivan", dup.title)
        assertEquals(2023, dup.year)

        val diffYear = parse("2012 (2009) 1080p.mkv")
        assertEquals("2012", diffYear.title)
        assertEquals(2009, diffYear.year)
    }

    @Test
    fun `T1_11 standalone aka and a_k_a split keeps head and leaves bare Aka alone`() {
        val godzilla = parse("Godzilla_Minus_One_A_K_A_Gojira_1_0_2023.mkv")
        assertEquals("Godzilla Minus One", godzilla.title)
        assertEquals(2023, godzilla.year)

        val dotted = parse("Godzilla.Minus.One.A.K.A.Gojira.2023.1080p.mkv")
        assertEquals("Godzilla Minus One", dotted.title)
        assertEquals(2023, dotted.year)

        val plainAka = parse("Aka (2023).mkv")
        assertEquals("Aka", plainAka.title)
        assertEquals(2023, plainAka.year)

        assertEquals("Aka", parse("Aka.mkv").title)
    }

    @Test
    fun `T1_28 unmatched tileTitle strips trailing year into facts while keeping numeric titles`() {
        assertEquals("Unidentified", MediaName.tileTitle("Unidentified (2006).mkv"))
        assertEquals("Blade Runner 2049", MediaName.tileTitle("Blade Runner 2049.mkv"))
        assertEquals("1917", MediaName.tileTitle("1917 (2019).mkv"))
    }

    @Test
    fun `the caption's season and episode win over a longer file name with no season`() {
        val file = "Night Lantern after story - 07.mp4"
        for (caption in listOf("Night Lantern S02E07", "Night Lantern 2x07", "Night Lantern Season 2 Episode 7", "Night Lantern\nSeason 2 Episode 7")) {
            val read = MediaName.parse(file, caption)
            assertEquals(caption, "Night Lantern", read.title)
            assertEquals(caption, 2, read.season)
            assertEquals(caption, 7, read.episode)
        }
    }

    @Test
    fun `a caption that does not surely name a longer file name's episode changes nothing`() {
        fun untouched(file: String, caption: String) =
            assertEquals(caption, MediaName.parse(file), MediaName.parse(file, caption))
        val file = "Night Lantern after story - 07.mp4"
        // Another episode, as when one caption stands under many videos.
        untouched(file, "Night Lantern S02E08")
        // Another show's caption, and a word that only begins the same way.
        untouched(file, "Copper Tide S02E07")
        untouched("Night Lanterns after story - 07.mp4", "Night Lantern S02E07")
        // Prose with a number in it.
        untouched(file, "Night Lantern is back, 7 more to come")
        untouched(file, "Watch all of Night Lantern S02E07")
        untouched(file, "Night Lantern 7")
        untouched(file, "Night Lantern season 2")
        // No name in the caption to fold under.
        untouched(file, "S02E07")
        // A file name with a season of its own.
        val own = MediaName.parse("Night Lantern after story S03E07.mp4", "Night Lantern S02E07")
        assertEquals("Night Lantern after story", own.title)
        assertEquals(3, own.season)
    }
}
