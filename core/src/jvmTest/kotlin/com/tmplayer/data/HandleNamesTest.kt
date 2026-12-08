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

    private fun video(fileName: String, caption: String = "", size: Long = 1_500 * MB, seconds: Int = 0) = MediaItem(
        chatId = 7,
        messageId = nextId++,
        fileId = nextId.toInt() + 1000,
        title = fileName.ifBlank { caption },
        sizeBytes = size,
        durationSec = seconds,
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
    fun `lower case words after the handle belong to it when a capital follows`() {
        assertEquals("Extra Ordinary Man", title("@sillunu_oru_movies_Extra_Ordinary_Man_2023_Tamil_HQ_HDRip_1080p.mkv"))
        assertEquals("Extra Ordinary Man", title("@chan_oru_movies_Extra_Ordinary_Man_2023.mkv"))
        assertEquals("Jailer 2", title("@chan_my_movies_hub_Jailer_2_2026.mkv"))
        assertEquals(2026, year("@chan_my_movies_hub_Jailer_2_2026.mkv"))
        assertEquals("the matrix", title("@chan_the_Matrix_1999.mkv").lowercase())
        assertEquals("Unidentified", title("@CineTamilOfficial_Unidentified_2006.mkv"))
    }

    @Test
    fun `lower case words with no capital to anchor on stay as they were`() {
        assertEquals("some movie", title("@chan_some_movie_2020_720p.mkv"))
        assertEquals("some movie", title("@chan_some_movie.mkv"))
        assertEquals("oru movies", title("@chan_oru_movies_2023.mkv"))
        for (name in listOf("@a_b_C", "@chan_oru_", "@chan_oru_movies_Extra_2023_".repeat(5_000), "@chan_" + "oru_".repeat(50_000) + "X_2023")) {
            MediaName.parse(name, maxYear = 2030)
        }
    }

    @Test
    fun `parts of a video and a whole file of it are one tile, either way round`() {
        val parts = listOf(
            video("Fall.2.Deadpoint.2026.1080p.WEB-DL.Part1.mkv", size = 3_000 * MB, seconds = 3_600),
            video("Fall.2.Deadpoint.2026.1080p.WEB-DL.Part2.mkv", size = 3_100 * MB, seconds = 3_600),
        )
        val whole = video("Fall 2 Deadpoint (2026) 240p.mkv", size = 2_800 * MB, seconds = 7_200)
        assertEquals(layout(parts + whole).toString(), 1, layout(parts + whole).size)
        assertEquals(layout(listOf(whole) + parts).toString(), 1, layout(listOf(whole) + parts).size)
        val shown = SameTitle.dedupe(SeriesShelf.arrange(parts + whole, emptyMap()))
        assertEquals(1, shown.size)
    }

    @Test
    fun `a tile of parts and a tile of one file fold on Home`() {
        val parts = SeriesShelf.arrange(
            listOf(
                video("Fall.2.Deadpoint.2026.1080p.WEB-DL.Part1.mkv", size = 3_000 * MB, seconds = 3_600),
                video("Fall.2.Deadpoint.2026.1080p.WEB-DL.Part2.mkv", size = 3_100 * MB, seconds = 3_600),
            ),
            emptyMap(),
        )
        val single = SeriesShelf.arrange(listOf(video("Fall 2 Deadpoint (2026) 240p.mkv", size = 2_800 * MB, seconds = 7_200)), emptyMap())
        assertEquals(1, SameTitle.dedupe(parts + single).size)
        assertEquals(1, SameTitle.dedupe(single + parts).size)
    }

    @Test
    fun `two sets of parts of one video are one tile and two other films stay two`() {
        val items = listOf(
            video("Fall.2.Deadpoint.2026.1080p.Part1.mkv", size = 3_000 * MB, seconds = 3_600),
            video("Fall.2.Deadpoint.2026.1080p.Part2.mkv", size = 3_000 * MB, seconds = 3_600),
            video("Fall.2.Deadpoint.2026.720p.Part1.mkv", size = 1_500 * MB, seconds = 3_600),
            video("Fall.2.Deadpoint.2026.720p.Part2.mkv", size = 1_500 * MB, seconds = 3_600),
        )
        assertEquals(layout(items).toString(), 1, layout(items).size)
        val other = items.take(2) + video("Other.Film.2026.1080p.Part1.mkv", seconds = 3_600) + video("Other.Film.2026.1080p.Part2.mkv", seconds = 3_600)
        assertEquals(2, layout(other).size)
        assertEquals(2, SameTitle.dedupe(SeriesShelf.arrange(other, emptyMap())).size)
    }

    @Test
    fun `the and and are no part of a spelling key, other neighbours stay apart`() {
        assertEquals(MediaName.spellingKey("Doraemon Nobita and the Castle of the Undersea"), MediaName.spellingKey("Doraemon: Nobita & Castle of Undersea"))
        assertEquals(MediaName.spellingKey("Pride and Prejudice"), MediaName.spellingKey("Pride & Prejudice"))
        assertTrue(MediaName.spellingKey("Fast Five") != MediaName.spellingKey("Fast X"))
        assertTrue(MediaName.spellingKey("Fast Five") != MediaName.spellingKey("Fast Six"))
        assertTrue(MediaName.spellingKey("Doraemon Nobita Castle of Undersea") != MediaName.spellingKey("Doraemon Nobita Castle of Undersea Devil"))
        assertEquals("the", MediaName.spellingKey("The"))
        assertEquals("", MediaName.spellingKey(""))
        MediaName.spellingKey("the and the and ".repeat(20_000))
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
