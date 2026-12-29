package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The episode name shapes channels post, Spanish and short forms among them (invented titles).
 * One table for the positives, one for the names that must NOT read as an episode, then garbage.
 * [MediaName] is shared by the phone, TV, desktop and (compiled to JS) the web player, so one table
 * covers all four.
 */
class EpisodeFormatsTest {

    private data class Case(val name: String, val season: Int?, val episode: Int?)

    private fun parse(name: String) = MediaName.parse(name, null, maxYear = 2027)

    private val episodes = listOf(
        // NxM, with and without padding.
        Case("Harbour Notes 1x01.mkv", 1, 1),
        Case("Harbour Notes 01x02.mkv", 1, 2),
        Case("Harbour Notes 12x10 720p.mkv", 12, 10),
        Case("Harbour Notes 1X01.mkv", 1, 1),
        Case("Harbour Notes 3x1.mkv", 3, 1),
        Case("Harbour Notes - 3x07 - La Isla.mkv", 3, 7),
        Case("Harbour.Notes.2x05.1080p.WEB-DL.mkv", 2, 5),
        Case("Harbour_Notes_04x12.mkv", 4, 12),
        Case("Harbour Notes Episodio 1x01.mkv", 1, 1),
        // The word alone, Spanish and Portuguese.
        Case("Harbour Notes Episodio 1.mkv", null, 1),
        Case("Harbour Notes - Episodio 12 - La Torre.mkv", null, 12),
        Case("Harbour Notes Episodio 05 1080p.mkv", null, 5),
        Case("Harbour Notes Episódio 5.mkv", null, 5),
        Case("Harbour Notes Capitulo 12.mkv", null, 12),
        Case("Harbour Notes Capítulo 12.mkv", null, 12),
        Case("Harbour Notes Capitulo 100.mkv", null, 100),
        Case("Harbour Notes Cap. 3.mkv", null, 3),
        Case("Harbour Notes Cap 3.mkv", null, 3),
        Case("Harbour Notes CAP.03.mkv", null, 3),
        Case("Harbour_Notes_Cap.03.mkv", null, 3),
        Case("Harbour Notes EP 7.mkv", null, 7),
        Case("Harbour Notes EP07.mkv", null, 7),
        Case("Harbour Notes Ep. 07.mkv", null, 7),
        Case("Harbour Notes Episode 7.mkv", null, 7),
        // T for temporada.
        Case("Harbour Notes T1 E1.mkv", 1, 1),
        Case("Harbour Notes T01E02.mkv", 1, 2),
        Case("Harbour Notes T2.E10.mkv", 2, 10),
        Case("Harbour Notes t3e04 720p.mkv", 3, 4),
        Case("Harbour Notes T3 - Cap 4.mkv", 3, 4),
        // A comma between the season and the episode.
        Case("Harbour Notes T02, E07.mkv", 2, 7),
        Case("Harbour Notes T02,E07.mkv", 2, 7),
        Case("Harbour Notes T2 , E7 720p.mkv", 2, 7),
        Case("Harbour.Notes.T02,.E07.1080p.mkv", 2, 7),
        Case("Harbour Notes S02, E07.mkv", 2, 7),
        Case("Harbour Notes S02,E07.mkv", 2, 7),
        Case("Harbour Notes S2 , E7 720p.mkv", 2, 7),
        Case("Harbour Notes S02, EP07.mkv", 2, 7),
        // Temporada written out.
        Case("Harbour Notes Temporada 2 Episodio 5.mkv", 2, 5),
        Case("Harbour Notes Temporada 2 Capitulo 5.mkv", 2, 5),
        Case("Harbour Notes TEMPORADA 2 CAPITULO 05 [720p].mkv", 2, 5),
        Case("Harbour Notes Temporada 10 Episodio 12.mkv", 10, 12),
        Case("Harbour Notes Temp 3 Cap 7.mkv", 3, 7),
        Case("Harbour Notes Temporada 1 Ep. 4.mkv", 1, 4),
        Case("Harbour Notes Cap 12 Temporada 2.mkv", 2, 12),
        // The long forms that already worked stay.
        Case("Harbour Notes S01E02.mkv", 1, 2),
        Case("Harbour Notes s1e2.mkv", 1, 2),
        Case("Harbour Notes S1.E3.mkv", 1, 3),
        Case("Harbour Notes S01.E03.1080p.mkv", 1, 3),
        Case("Harbour Notes S01 EP04.mkv", 1, 4),
        Case("Harbour Notes Season 1 Episode 4.mkv", 1, 4),
        // One digit, a hyphen and two zero padded digits.
        Case("Harbour Notes 1-03.mkv", 1, 3),
        Case("Harbour Notes 2-09 720p.mkv", 2, 9),
        // Three digits, only beside a season of the same first digit.
        Case("Harbour Notes S1 105.mkv", 1, 5),
        Case("Harbour Notes Temporada 2 205.mkv", 2, 5),
        Case("Harbour Notes Season 3 312 720p.mkv", 3, 12),
        // A fansub's number and a season pack keep their reading.
        Case("[Group] Harbour Notes - 05 [1080p].mkv", null, 5),
        Case("Harbour Notes Temporada 1.mkv", 1, null),
        Case("Harbour Notes Season 2 Complete.mkv", 2, null),
    )

    private val notEpisodes = listOf(
        "Harbour Notes 1999.mkv",
        "Harbour Notes (1999).mkv",
        "Harbour Notes - 1999.mkv",
        "Harbour Notes 1080p.mkv",
        "Harbour Notes 720p WEB-DL.mkv",
        "Harbour Notes x264.mkv",
        "Harbour Notes 2160p HDR x265.mkv",
        "Harbour Notes DDP5.1x265.mkv",
        "Harbour Notes 5.1 DDP.mkv",
        "Harbour Notes 4K.mkv",
        "2x4 wood (2019).mkv",
        "2x4 Wood.mkv",
        "Harbour Notes Part 2.mkv",
        "Harbour Notes Vol 3.mkv",
        "Harbour Notes Volume 3.mkv",
        "Harbour Notes CD2.mkv",
        "Harbour Notes 101.mkv",
        "Harbour Notes 2.mkv",
        "Harbour Notes 100.mkv",
        "Lessons 1-10.mkv",
        "Lessons 2-12.mkv",
        "Harbour Notes 3-16.mkv",
        "T2 Trainspotting (1996).mkv",
        "T-1000 Chase (1991).mkv",
        "T2, Extended.mkv",
        "T2, Extended Edition (1991).mkv",
        "Harbour Notes, 7.mkv",
        "Harbour Notes T2, 7.mkv",
        "Harbour Notes T2, E Street.mkv",
        "Captain Harbour 2.mkv",
        "Capital Notes 5.mkv",
        "Sleep 7.mkv",
        "Area E51 Files.mkv",
        "Room E5 (2004).mkv",
        // A bare E number is an episode when the name ends or a release tag follows ("Harbour Notes E05",
        // "Harbour Notes E05 720p"); with words after it, only where the chat names the show (looseEpisode, below).
        "Harbour Notes E5 Lighthouse.mkv",
        "Harbour Notes E05 Lighthouse 720p.mkv",
        "Harbour Notes Cap 2024.mkv",
        "Harbour Notes 12 Monkeys.mkv",
        "Harbour Notes Chapter 3 (2021).mkv",
    )

    @Test
    fun `every episode shape reads as its season and episode`() {
        val wrong = episodes.mapNotNull { case ->
            val got = parse(case.name)
            val title = got.title
            if (got.season == case.season && got.episode == case.episode && title.startsWith("Harbour Notes", ignoreCase = true)) null
            else "${case.name}: expected S${case.season} E${case.episode}, got S${got.season} E${got.episode} title '$title'"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
        assertTrue("table has at least 60 rows", episodes.size + notEpisodes.size >= 60)
    }

    @Test
    fun `numbers that are not episodes are not read as one`() {
        val wrong = notEpisodes.mapNotNull { name ->
            val got = parse(name)
            if (got.episode == null && got.season == null && !got.isSeries) null else "$name: got S${got.season} E${got.episode}"
        }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test
    fun `a bare E number reads loosely with the show name whole, and the other shapes keep the name too`() {
        val loose = MediaName.looseEpisode("Harbour Notes E05 Lighthouse.mkv", 2027)
        assertEquals(5, loose?.episode)
        assertEquals("Harbour Notes", loose?.title)
        assertEquals(9, MediaName.looseEpisode("Harbour.Notes.E09.720p.mkv", 2027)?.episode)
        assertEquals("Harbour Notes", parse("Harbour Notes Cap 3.mkv").title)
        assertEquals("Harbour Notes", parse("Harbour Notes 1-03.mkv").title)
    }

    @Test
    fun `the Spanish shapes are one show with next and previous in order`() {
        var id = 1L
        fun video(name: String) = MediaItem(
            chatId = 7, messageId = id++, fileId = 0, title = name, sizeBytes = 1, durationSec = 60,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(),
            fileName = name, caption = "",
        )
        val chat = listOf(
            video("Harbour Notes Cap 3.mkv"),
            video("Harbour Notes Capitulo 1.mkv"),
            video("Harbour Notes Episodio 2.mkv"),
            video("Harbour Notes Cap. 4.mkv"),
        )
        val steps = EpisodeNeighbours.around(chat[2], chat)
        assertEquals(chat[1].id, steps.previous?.id)
        assertEquals(chat[0].id, steps.next?.id)
        assertEquals(4, steps.series?.episodes?.size)

        val seasoned = listOf(
            video("Harbour Notes 1x02.mkv"),
            video("Harbour Notes T1 E1.mkv"),
            video("Harbour Notes Temporada 1 Episodio 3.mkv"),
        )
        val seasonSteps = EpisodeNeighbours.around(seasoned[0], seasoned)
        assertEquals(seasoned[1].id, seasonSteps.previous?.id)
        assertEquals(seasoned[2].id, seasonSteps.next?.id)
    }

    @Test
    fun `episodes written two ways sort by number, not by spelling`() {
        val names = listOf("Harbour Notes Cap 10.mkv", "Harbour Notes Cap 2.mkv", "Harbour Notes Episodio 1.mkv")
        assertEquals(listOf(1, 2, 10), names.map { parse(it).episode }.sortedBy { it })
    }

    @Test
    fun `garbage in the episode shapes costs bounded time and never throws`() {
        val big = 100_000
        val inputs = listOf(
            "",
            " ",
            "\u0000",
            "x".repeat(big),
            "1x1 ".repeat(big / 4),
            "cap ".repeat(big / 4),
            "Cap 1 ".repeat(big / 6),
            "S1E1".repeat(big / 4),
            "T1 E1 ".repeat(big / 6),
            "temporada 1 ".repeat(big / 12),
            "E05 ".repeat(big / 4),
            "1-03 ".repeat(big / 5),
            "S1 105 ".repeat(big / 7),
            "1".repeat(big),
            "0".repeat(big / 2) + "x" + "0".repeat(big / 2),
            "🎬🎬 Harbour Notes 1x01 🎬.mkv",
            "مسلسل الحلقة 5 الموسم 2.mkv",
            "‮Harbour Notes 1x01‬.mkv",
            "𝟎𝟐 Cap 𝟎𝟐",
        )
        val slow = inputs.mapNotNull { input ->
            val started = System.nanoTime()
            val failure = try {
                MediaName.parse(input)
                MediaName.parse(input, input)
                MediaName.episodeName(input)
                MediaName.looseEpisode(input)
                null
            } catch (e: Throwable) {
                e.javaClass.simpleName
            }
            val ms = (System.nanoTime() - started) / 1_000_000
            if (failure != null || ms >= 10_000) "'${input.take(20)}' (${input.length} chars): ${failure ?: "took $ms ms"}" else null
        }
        assertTrue(slow.joinToString("\n"), slow.isEmpty())
        // Emoji and right to left names still read their code.
        assertEquals(1, parse("🎬 Harbour Notes 1x01 🎬.mkv").episode)
        assertFalse(parse("").isSeries)
    }

    @Test
    fun `a times sign or a Cyrillic x between the numbers is the code`() {
        for (name in listOf("Harbour Notes 4\u00D710.mkv", "Harbour.Notes.4\u044510.mkv", "Harbour_Notes_4\u042510.mkv", "Harbour Notes 4X10.mkv")) {
            val read = parse(name)
            assertEquals(name, 4 to 10, read.season to read.episode)
            assertEquals(name, "Harbour Notes", read.title)
        }
        for (name in listOf("Harbour Notes 1920\u00D71080.mkv", "2\u00D74 wood.mkv", "4\u00D7", "\u00D7\u044599999999999999\u00D71.mkv")) {
            assertEquals(name, null, parse(name).season)
        }
        assertEquals("Harbour 3\u00D73", parse("Harbour 3\u00D73.mkv").title)
    }

    @Test
    fun `a name that leads with the code takes the show from the caption that names the same episode`() {
        for (name in listOf("4X09.mkv", "4x09 - The Ferry.mkv", "S04E09 The Ferry.mkv", "4\u00D709.mkv")) {
            val read = MediaName.parse(name, "Harbour Notes 4X09", maxYear = 2027)
            assertEquals(name, "Harbour Notes", read.title)
            assertEquals(name, 4 to 9, read.season to read.episode)
        }
        // Another episode's caption, or one with no title, names nothing.
        assertFalse(MediaName.parse("4x09 - The Ferry.mkv", "Harbour Notes 4X10", maxYear = 2027).title == "Harbour Notes")
        assertEquals(MediaName.parse("4x09 - The Ferry.mkv", maxYear = 2027).title, MediaName.parse("4x09 - The Ferry.mkv", "4X09", maxYear = 2027).title)
    }
}
