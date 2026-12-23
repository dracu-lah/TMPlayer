package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MB = 1_000_000L

/**
 * Names Telegram cut at 64 characters, and names with nothing to look up. A cut that lands inside a
 * bracketed year leaves "(20" at the end, which must not stay in the title (a poster search for
 * "Night Lantern (20" finds nothing); a cut name is the same video as its full-name sibling in the
 * same chat. Titles are invented, with the shape of the real ones.
 */
class CutNamesTest {

    private var nextId = 1L

    @After
    fun forget() = VideoCorrections.set(emptyMap())

    private fun video(fileName: String, caption: String = "", size: Long = 1_500 * MB, seconds: Int = 0, chat: Long = 7) = MediaItem(
        chatId = chat,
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

    private fun parsed(name: String) = MediaName.parse(name, maxYear = 2030)
    private fun layout(items: List<MediaItem>) = SeriesShelf.arrange(items, emptyMap()).map { entry ->
        when (entry) {
            is ShelfEntry.Show -> "show:${entry.series.key}"
            is ShelfEntry.File -> entry.item.versions.ifEmpty { listOf(entry.item) }.joinToString("+") { it.fileName }
        }
    }

    @Test
    fun `a bracketed year cut in the middle leaves no open bracket in the title`() {
        for (name in listOf("Night Lantern (20", "Night Lantern (2", "Night Lantern (", "Night Lantern [20", "Night Lantern.(20", "Night Lantern (20.mkv", "Night Lantern (201")) {
            assertEquals(name, "Night Lantern", parsed(name).title)
        }
        // A year that is whole is read as before, and a bracket with its partner stays.
        assertEquals("Night Lantern", parsed("Night Lantern (2019) 1080p.mkv").title)
        assertEquals(2019, parsed("Night Lantern (2019) 1080p.mkv").year)
        assertEquals("Hum Tum (Bobby)", parsed("Hum Tum (Bobby) (").title)
    }

    @Test
    fun `a closing bracket of two or more words becomes the second title`() {
        val p = parsed("O.M Operation Mole (Udhiram The Blood Wood) (2026) 1080p.mkv")
        assertEquals("O.M Operation Mole", p.title)
        assertEquals("Udhiram The Blood Wood", p.altTitle)
        assertEquals(2026, p.year)
        // One word, a digit, a language or a tag stays in place; so does a head with no letters.
        for (name in listOf("Hum Tum (Bobby) 2004.mkv", "Night Train (Part 2) 2021.mkv", "Night Train (Tamil Hindi) 2021.mkv", "Night Train (Director Cut 2) 2021.mkv", "(Two Words) 2021.mkv")) {
            assertEquals(name, null, parsed(name).altTitle)
        }
    }

    @Test
    fun `garbage brackets never make a second title`() {
        for (name in listOf("( )", "(((", "Title (a b", "Title (a b) c)", "Title ()", "Title (( a b ))", "Title (\u0000 \u0000)", "(" + "a b ".repeat(500) + ")")) {
            parsed(name)
        }
        assertEquals(null, parsed("Title (a b").altTitle)
        assertEquals(null, parsed("Title ()").altTitle)
    }

    private val full = "Harbour Lights of the Northern Coast and the Hidden Lantern (2019) 1080p BluRay.mkv"

    @Test
    fun `a sixty four character name cut inside the year keeps its title`() {
        val cut = full.take(64)
        assertEquals(64, cut.length)
        assertTrue(cut, cut.endsWith("(201"))
        assertEquals("Harbour Lights of the Northern Coast and the Hidden Lantern", parsed(cut).title)
        assertEquals(parsed(full).title, parsed(cut).title)
    }

    @Test
    fun `a cut name and its full name in the same chat are one tile`() {
        val items = listOf(video(full, size = 2_000 * MB), video(full.take(64), size = 1_000 * MB))
        assertEquals(layout(items).toString(), 1, layout(items).size)
        // Either order, and with a third unrelated film beside them.
        val other = video("Other Film Entirely (2020) 1080p.mkv")
        assertEquals(2, layout(listOf(video(full.take(64)), video(full), other)).size)
    }

    @Test
    fun `a cut name in another chat is not folded into the full one`() {
        val items = listOf(video(full, chat = 7), video(full.take(64), chat = 8))
        assertEquals(layout(items).toString(), 2, layout(items).size)
    }

    @Test
    fun `a cut name that is a prefix of two different films joins neither`() {
        val items = listOf(
            video("Harbour Lights of the Northern Coast and the Hidden Lantern (2019) 1080p BluRay.mkv"),
            video("Harbour Lights of the Northern Coast and the Hidden Lantern (2018) 1080p BluRay.mkv"),
            video("Harbour Lights of the Northern Coast and the Hidden Lantern (201"),
        )
        assertEquals(layout(items).toString(), 3, layout(items).size)
    }

    private val stem = "Harbour Lights of the Northern Coast and the Hidden Lantern"
    private fun release(year: Int, chat: Long = 7, quality: String = "1080p") = video("$stem ($year) $quality BluRay.mkv", chat = chat)

    /** The cards of [items] in every order, as sets of years ("cut" for the name with none). */
    private fun cardsInEveryOrder(vararg items: MediaItem): List<String> {
        fun orders(rest: List<MediaItem>): List<List<MediaItem>> =
            if (rest.size < 2) listOf(rest) else rest.flatMap { head -> orders(rest - head).map { listOf(head) + it } }
        return orders(items.toList()).map { order ->
            SeriesShelf.arrange(order, emptyMap()).map { entry ->
                (entry as ShelfEntry.File).item.let { card -> card.versions.ifEmpty { listOf(card) } }
                    .map { parsed(it.fileName).year?.toString() ?: "cut" }.sorted().joinToString("+")
            }.sorted().joinToString()
        }.distinct()
    }

    @Test
    fun `a cut name of three titles joins none of them, in any order`() {
        val cut = video(full.take(64))
        assertEquals(listOf("2017, 2018, 2019, cut"), cardsInEveryOrder(release(2017), release(2018), release(2019), cut))
        assertEquals(listOf("2018, 2019, cut"), cardsInEveryOrder(release(2018), release(2019), cut))
        assertEquals(listOf("2019, cut"), cardsInEveryOrder(release(2019, chat = 8), cut))
        // Full names of two chats are still one card a year apart, and a cut name elsewhere stays out of it.
        assertEquals(listOf("2018+2019, cut"), cardsInEveryOrder(release(2018), release(2019, chat = 8), video(full.take(64), chat = 9)))
        // It does not ride along with a short yearless copy that does join.
        val short = video("$stem 720p.mkv", chat = 8)
        assertEquals(listOf("2019+cut, cut"), cardsInEveryOrder(release(2019), short, video(full.take(64), chat = 9)))
    }

    @Test
    fun `a cut name with an online match joins only the video of its match`() {
        val old = release(2018)
        val new = release(2019)
        val cut = video(full.take(64))
        fun cards(vararg matches: Pair<MediaItem, String>): Int {
            val by = matches.associate { it.first.id to TitleMatch(it.second, null) }
            return listOf(listOf(old, new, cut), listOf(cut, new, old)).map { order ->
                val claims = order.map { TitleMerge.Claim(it, SeriesShelf.candidateKey(it, emptyMap())) }
                val merged = TitleMerge.merge(claims, emptyMap()) { by[it.id] }
                claims.map { merged.key(it) }.toSet().size
            }.distinct().single()
        }
        // Two titles online: the cut goes to its own, or to neither.
        assertEquals(2, cards(old to "a", new to "b", cut to "b"))
        assertEquals(3, cards(old to "a", new to "b"))
        assertEquals(3, cards(old to "a", new to "b", cut to "c"))
        // One title online: the years join by themselves, and the cut only with the same match.
        assertEquals(1, cards(old to "a", new to "a", cut to "a"))
        assertEquals(2, cards(old to "a", new to "a"))
        // A match on the cut alone never joins the two years.
        assertEquals(3, cards(cut to "a"))
        // A matched cut takes no other yearless copy with it.
        val bare = video("$stem 720p.mkv", chat = 8)
        val by = mapOf(old.id to TitleMatch("a", null), new.id to TitleMatch("b", null), cut.id to TitleMatch("b", null))
        val claims = listOf(old, new, cut, bare).map { TitleMerge.Claim(it, SeriesShelf.candidateKey(it, emptyMap())) }
        val merged = TitleMerge.merge(claims, emptyMap()) { by[it.id] }
        assertEquals(3, claims.map { merged.key(it) }.toSet().size)
    }

    @Test
    fun `a cut name beside episodes joins no episode and no film`() {
        val episodes = listOf(video("$stem S01E01 1080p.mkv"), video("$stem S01E02 1080p.mkv"))
        val cut = video(full.take(64))
        for (items in listOf(episodes + cut, listOf(cut) + episodes.reversed())) {
            val shelf = SeriesShelf.arrange(items, emptyMap())
            assertEquals(layout(items).toString(), 2, shelf.size)
            assertEquals(3, SameVideo.group(items, emptyMap()).size)
        }
        // Nor does it join the film of the name while the chat has a show of it.
        assertEquals(3, SeriesShelf.arrange(episodes + release(2019, chat = 8) + cut, emptyMap()).size)
    }

    @Test
    fun `a short name that begins another film is not folded into it`() {
        val items = listOf(video("Fast Five (2011) 1080p.mkv"), video("Fast Five 2 (2013) 1080p.mkv"), video("Fast.mkv"))
        assertEquals(layout(items).toString(), 3, layout(items).size)
    }

    @Test
    fun `screen recordings and camera files ask no poster question, with or without a caption`() {
        for (name in listOf("Screen Recording 2024-03-05 at 12.14.50.mp4", "Screenrecording_20240305-121450.mp4", "VID_20240101_120000.mp4", "IMG_3936.MOV")) {
            assertNull(name, video(name).metaQuery)
        }
        // A caption that names the video is still asked about.
        assertEquals("Night Lantern", video("VID_20240101_120000.mp4", caption = "Night Lantern (2022)").copy(title = "Night Lantern (2022)").metaQuery?.title)
    }

    @Test
    fun `names with nothing to look up give no open bracket and never throw`() {
        val names = listOf(
            "", " ", ".mkv", "video.mp4", "1080p.mkv", "VID_20240101_120000.mp4", "IMG_3936.MOV",
            "Screen Recording 2024-03-05 at 12.14.50.mp4", "Screenrecording_20240305-121450.mp4",
            "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08.mp4", "AQPUK8FDl3oZb4kXn2vYtWqHc7Jm1Rs0.mp4",
            "(", "((((", "(20", "[", "-", "@", "@@@@", "___",
        )
        for (name in names) {
            val p = parsed(name)
            assertTrue("$name -> ${p.title}", p.title.none { it == '(' || it == '[' })
        }
        for (hash in listOf("9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08.mp4", "video.mp4", "IMG_3936.MOV", "")) {
            assertNull(hash, video(hash).metaQuery)
        }
    }
}
