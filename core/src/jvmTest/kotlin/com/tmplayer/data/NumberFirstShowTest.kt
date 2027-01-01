package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Files named by the episode number first, with a year after the show's name. */
class NumberFirstShowTest {

    private var nextId = 1L

    private fun video(fileName: String) = MediaItem(
        chatId = 7,
        messageId = nextId++,
        fileId = 0,
        title = fileName,
        sizeBytes = 1,
        durationSec = 2400,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = nextId.toInt(),
        fileName = fileName,
    )

    private fun arrange(names: List<String>) = SeriesShelf.arrange(names.map(::video))
    private fun shows(names: List<String>) = arrange(names).filterIsInstance<ShelfEntry.Show>().map { it.series }

    private fun check(names: List<String>, title: String = "Harbour Patrol", season: Int = 1, year: Int? = 2024) {
        val show = shows(names).single()
        assertEquals(names.toString(), title, show.title)
        assertEquals(names.toString(), listOf(1, 2, 3), show.episodes.map { it.episode })
        assertEquals(names.toString(), listOf(season), show.episodes.map { it.season }.distinct())
        assertEquals(names.toString(), listOf(year), show.episodes.map { it.item.parsedName.year }.distinct())
        assertEquals(names.toString(), 1, arrange(names).size)
    }

    private fun three(shape: (String) -> String) = listOf("01", "02", "03").map(shape)

    @Test
    fun `the number first and a year after the name is one show`() {
        check(three { "E$it.Harbour.Patrol.2024.1080p.WEB-DL.x264.mkv" })
        check(three { "E$it Harbour Patrol (2024) 720p.mkv" })
        check(three { "E$it - Harbour Patrol 2024.mp4" })
        check(three { "e${it}_Harbour_Patrol_2024_HEVC.mkv" })
        check(three { "EP$it.Harbour.Patrol.2024.1080p.mkv" })
        check(three { "Ep $it Harbour Patrol 2024 1080p.mkv" })
        check(three { "S01E$it.Harbour.Patrol.2024.1080p.mkv" })
        check(three { "1x$it.Harbour.Patrol.2024.1080p.mkv" })
        check(three { "S03E$it Harbour Patrol 2024.mkv" }, season = 3)
        check(three { "E$it.Harbour.Patrol.1080p.mkv" }, year = null)
    }

    @Test
    fun `one video or two of that shape stay videos`() {
        assertTrue(shows(listOf("E10.Harbour.Patrol.2020.1080p.mkv")).isEmpty())
        assertTrue(shows(listOf("E01.Harbour.Patrol.2020.1080p.mkv", "E02.Harbour.Patrol.2020.1080p.mkv")).isEmpty())
    }

    @Test
    fun `videos with a year and a number, parts and other names stay as they were`() {
        assertTrue(shows(listOf("Harbour Run 1 (2019).mkv", "Harbour Run 2 (2021).mkv", "Harbour Run 3 (2023).mkv")).isEmpty())
        assertTrue(shows(listOf("01 - Harbour Run 2019.mkv", "02 - Harbour Run 2019.mkv", "03 - Harbour Run 2019.mkv")).isEmpty())
        assertTrue(shows(listOf("Harbour Run 2019 Part 1.mkv", "Harbour Run 2019 Part 2.mkv", "Harbour Run 2019 Part 3.mkv")).isEmpty())
        assertTrue(shows(listOf("Harbour Run 2019 CD1.mkv", "Harbour Run 2019 CD2.mkv")).isEmpty())
        // E and digits as part of a title: different names, or different years, are no listing.
        assertTrue(shows(listOf("E11 Harbour Road 2019.mkv", "E12 Night Train 2020.mkv", "E13 Glass Orchard 2021.mkv")).isEmpty())
        assertTrue(shows(listOf("Room E1 Lighting 2019.mkv", "Room E2 Lighting 2019.mkv", "Room E3 Lighting 2019.mkv")).isEmpty())
    }

    @Test
    fun `different shows of one chat stay apart`() {
        val names = three { "E$it.Harbour.Patrol.2024.mkv" } + three { "E$it.Glass.Orchard.2024.mkv" }
        assertEquals(setOf("Harbour Patrol", "Glass Orchard"), shows(names).map { it.title }.toSet())
    }

    @Test
    fun `one name with two years is two shows`() {
        val names = three { "E$it.Harbour.Patrol.2004.mkv" } + three { "E$it.Harbour.Patrol.2024.mkv" }
        assertEquals(setOf("Harbour Patrol (2004)", "Harbour Patrol (2024)"), shows(names).map { it.title }.toSet())
        shows(names).forEach { assertEquals(listOf(1, 2, 3), it.episodes.map { e -> e.episode }) }
    }

    @Test
    fun `garbage after a leading number is read without trouble`() {
        val junk = listOf(
            "E01", "E01.", "E01.2024", "E01 ((((2024", "E999999999999 Harbour 2024.mkv", "E01." + "2024.".repeat(200),
            "E01 " + "x".repeat(5000) + " 2024", "E\u0000\u0001 2024.mkv", "E\uD835\uDFCF Harbour 2024.mkv", "E01 \uD800 2024",
        )
        arrange(junk + junk.map { "$it copy" })
    }
}
