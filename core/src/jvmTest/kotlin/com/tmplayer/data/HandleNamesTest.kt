package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

/**
 * A channel's "@Handle" stapled to a name must go without taking the title with it: the handle can
 * hold underscores and so can the name, "@CineTamilOfficial_Unidentified_2006_HQ_HDRip_1080p.mkv".
 */
private const val MB = 1_000_000L

class HandleNamesTest {

    private var nextId = 1L

    @After
    fun forget() = VideoCorrections.set(emptyMap())

    private fun video(fileName: String, caption: String = "", size: Long = 1_500 * MB) = MediaItem(
        chatId = 7,
        messageId = nextId++,
        fileId = nextId.toInt() + 1000,
        title = fileName.ifBlank { caption },
        sizeBytes = size,
        durationSec = 0,
        mimeType = "video/x-matroska",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = nextId.toInt(),
        fileName = fileName,
        caption = caption,
    )

    private fun title(name: String) = MediaName.parse(name, maxYear = 2030).title
    private fun year(name: String) = MediaName.parse(name, maxYear = 2030).year

    @Test
    fun `the handle ends where the title begins`() {
        val long = "@CineTamilOfficial_Unidentified_2006_HQ_HDRip_1080p_x264_Tamil_Eng_AAC_2.0.mkv"
        assertEquals("Unidentified", title(long))
        assertEquals(2006, year(long))
        assertEquals("Title", title("@Chan_Title_2006_1080p.mkv"))
        assertEquals(2006, year("@Chan_Title_2006_1080p.mkv"))
        assertEquals("Sub Title", title("@Chan_Sub_Title_2026_720p.mkv"))
        assertEquals("Fall 2 Deadpoint", title("@CineTamilOfficial_Fall_2_Deadpoint_2026_1080p_WEB-DL_Part1.mkv"))
        assertEquals("BEAST", title("@TamilMob_LinkZz_BEAST_2022_Tamil.mkv"))
        assertEquals("Title", title("[@Chan] Title (2026).mkv"))
        assertEquals("Title", title("Title_(2026)_@Chan.mkv"))
        assertEquals("Title", title("@Chan - Title 2026.mkv"))
        assertEquals("Title", title("www.Site.com - Title.2026.mkv"))
        assertEquals("Title", title("@Chan9_Title_2026_720p.mkv"))
        assertEquals("Title", title("t.me/Chan - Title 2026.mkv"))
    }

    @Test
    fun `a handle with nothing after it but the year stays untitled`() {
        val p = MediaName.parse("@Chan_2006_1080p.mkv", maxYear = 2030)
        assertTrue(p.title, !p.title.contains("Chan"))
        assertTrue(p.title, p.title.isEmpty() || p.title.startsWith("2006"))
    }

    @Test
    fun `a handle of other scripts or only digits is cut off`() {
        assertEquals("Title", title("@தமிழ்_Title_2026_720p.mkv"))
        assertEquals("Title", title("@12345_Title_2026_720p.mkv"))
    }

    @Test
    fun `the caption names a video the file name does not`() {
        val p = MediaName.parse(
            "@Chan_2006_HQ_HDRip_1080p_x264.mkv",
            "Unidentified (2006) HQ HDRip - 1080p - x264 - [Tamil + Eng] - (AAC 2.0)",
            maxYear = 2030,
        )
        assertEquals("Unidentified", p.title)
        assertEquals(2006, p.year)
        // A good title in the file name is kept over a different caption.
        assertEquals(
            "Night Lantern",
            MediaName.parse("Night.Lantern.2022.1080p.mkv", "Something Else Entirely (2019) 720p", maxYear = 2030).title,
        )
    }

    @Test
    fun `a long caption does not replace a good file name title`() {
        val caption = "Other Words ".repeat(10_000)
        assertEquals("Night Lantern", MediaName.parse("Night Lantern (2022) 1080p.mkv", caption, maxYear = 2030).title)
    }

    @Test
    fun `three qualities of one handled video are one tile`() {
        val items = listOf(
            video("@CineTamilOfficial_Unidentified_2006_HQ_HDRip_1080p_x264_Tamil_Eng_AAC_2.0.mkv", size = 1_400 * MB),
            video("@CineTamilOfficial_Unidentified_2006_HQ_HDRip_720p_x264_Tamil_Eng_AAC_2.0.mkv", size = 823 * MB),
            video("@CineTamilOfficial_Unidentified_2006_HQ_HDRip_480p_x264_Tamil_Eng_AAC_2.0.mkv", size = 344 * MB),
        )
        val shelf = SeriesShelf.arrange(items, emptyMap())
        assertEquals(1, shelf.size)
        val file = shelf.single() as ShelfEntry.File
        assertEquals(3, file.item.versions.size)
    }

    private fun layout(items: List<MediaItem>) = SeriesShelf.arrange(items, emptyMap()).map { entry ->
        when (entry) {
            is ShelfEntry.Show -> "show:${entry.series.key}"
            is ShelfEntry.File -> entry.item.versions.ifEmpty { listOf(entry.item) }.joinToString("+") { it.fileName }
        }
    }

    @Test
    fun `a handled video in two parts and the same video whole are one tile`() {
        val items = listOf(
            video("@CineTamilOfficial_Fall_2_Deadpoint_2026_1080p_WEB-DL_Part1.mkv", size = 3_000 * MB),
            video("@CineTamilOfficial_Fall_2_Deadpoint_2026_1080p_WEB-DL_Part2.mkv", size = 3_100 * MB),
            video("Fall.2.Deadpoint.2026.720p.WEB-DL.mkv", size = 2_800 * MB),
        )
        assertEquals(layout(items).toString(), 1, layout(items).size)
    }

    @Test
    fun `parts of a handled video and parts of the plain one are one tile`() {
        val items = listOf(
            video("@CineTamilOfficial_Fall_2_Deadpoint_2026_1080p_WEB-DL_Part1.mkv", size = 3_000 * MB),
            video("@CineTamilOfficial_Fall_2_Deadpoint_2026_1080p_WEB-DL_Part2.mkv", size = 3_100 * MB),
            video("Fall.2.Deadpoint.2026.720p.WEB-DL.Part1.mkv", size = 1_400 * MB),
            video("Fall.2.Deadpoint.2026.720p.WEB-DL.Part2.mkv", size = 1_400 * MB),
        )
        assertEquals(layout(items).toString(), 1, layout(items).size)
    }

    @Test
    fun `garbage names do not throw or hang`() {
        val long = "@" + "Ab_".repeat(40_000) + "Title_2026.mkv"
        val garbage = listOf(
            "@", "@_", "@@", "@@@ ++ 12", "____", "@____", "@_2026_", "\u0000\u0000@\u0000_Title_2026\u0000", "@\u0000", "@Chan",
            "@Chan_", "@Chan_2006_1080p", "@12_34_56", "t.me/", "www.", "www.a.com", "@" + "1".repeat(50_000), long,
        )
        val ms = measureTimeMillis {
            for (name in garbage) {
                MediaName.parse(name, maxYear = 2030)
                MediaName.parse(name, "@_ ____", maxYear = 2030)
                MediaName.tileTitle(name, maxYear = 2030)
            }
        }
        assertTrue("took $ms ms", ms < 5000)
    }
}
