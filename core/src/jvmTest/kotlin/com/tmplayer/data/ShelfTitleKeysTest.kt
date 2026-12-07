package com.tmplayer.data

import java.util.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Issue 29 hardening: the shelf and Home rows key maps by names a chat chose. No title, however it
 * reads ("Background", "show:background", empty, blank, a thousand copies), may throw out of
 * [SeriesShelf.arrange] or [HomeRows.foldCopies], and no video may vanish from the shelf.
 */
class ShelfTitleKeysTest {

    private var nextId = 1L

    private fun video(fileName: String, caption: String = "") = MediaItem(
        chatId = 7,
        messageId = nextId++,
        fileId = 0,
        title = fileName.ifBlank { caption.lineSequence().firstOrNull().orEmpty() },
        sizeBytes = 1,
        durationSec = 60,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = nextId.toInt(),
        fileName = fileName,
        caption = caption,
    )

    private fun ids(entries: List<ShelfEntry>): Set<String> = buildSet {
        for (entry in entries) when (entry) {
            is ShelfEntry.File -> {
                add(entry.item.id)
                entry.item.versions.forEach { add(it.id) }
                entry.item.parts.forEach { add(it.id) }
                entry.item.pieces.forEach { add(it.id) }
            }
            is ShelfEntry.Show -> {
                entry.series.episodes.forEach { e -> e.copies.forEach { c -> add(c.id); c.pieces.forEach { add(it.id) }; c.parts.forEach { add(it.id) } } }
                entry.series.packs.forEach { add(it.item.id) }
            }
        }
    }

    private fun assertKeepsEverything(items: List<MediaItem>) {
        val shelf = SeriesShelf.arrange(items)
        val seen = ids(shelf)
        val lost = items.filter { it.id !in seen }
        assertTrue("videos missing from the shelf: ${lost.map { it.fileName }.take(5)}", lost.isEmpty())
    }

    private val titles = listOf(
        "Background", "background", "BACKGROUND", "Background Story", "Background Story Part Two", "Background Noise",
        "show:background", "video:background", "episode:kung fu panda|1|3", "episode:kung fu p", "Kung Fu Panda", "photo S01E01", "background S01E02", "extra:1", "episode:s01e01", "date:2020-01-01", "alias", "other", "photo",
        "", " ", "   ", "\t", ".", "..", "-", "_", "A", "1", "2024", "720p", "S01E01", "E05", "Ep 04", "Trailer", "Sample",
        "Kerala Crime Files", "Kerala Crime Files Shiju Parayil Veedu Neendakara", "Ben 10", "Ben 10 Alien Force",
        "Kathanayakan", "Kadhanayakan", "١٢٣", "𝟎𝟏", "१२", "കഥ",
    )

    private fun episodeNames(title: String, count: Int, season: Int = 1) =
        (1..count).map { "$title S%02dE%02d 720p.mkv".format(season, it) }

    @Test
    fun `a show called Background is a show, not a throw`() {
        val names = episodeNames("Background", 3)
        val items = (names + names.map { it.replace("720p", "1080p") }).map { video(it) }
        val shelf = SeriesShelf.arrange(items)
        val show = shelf.filterIsInstance<ShelfEntry.Show>().single().series
        assertEquals(3, show.episodes.size)
        assertKeepsEverything(items)
    }

    @Test
    fun `a season pack of a show called Background joins the show`() {
        val items = (episodeNames("Background", 2) + "Background S01 Complete 720p.mkv").map { video(it) }
        assertKeepsEverything(items)
    }

    @Test
    fun `prefix chains of one title in three lengths keep every video`() {
        val items = listOf("Background Story", "Background Story Part Two", "Background Story Part Two Finale")
            .flatMap { episodeNames(it, 4) }.map { video(it) }
        assertKeepsEverything(items)
    }

    @Test
    fun `titles equal to internal keys, empty, blank and odd digits never throw`() {
        for (title in titles) {
            assertKeepsEverything(episodeNames(title, 3).map { video(it) })
            assertKeepsEverything(listOf(video(title), video("$title.mp4"), video("", caption = title)))
        }
    }

    @Test
    fun `every pair of titles in one chat keeps every video`() {
        for (a in titles) for (b in titles) {
            assertKeepsEverything((episodeNames(a, 2) + episodeNames(b, 2) + "$a $b E05.mkv").map { video(it) })
        }
    }

    @Test
    fun `duplicates of one file keep every copy`() {
        val items = (1..200).map { video("Background S01E01 720p.mkv") } + (1..200).map { video("Background S01E02 720p.mkv") }
        assertKeepsEverything(items)
    }

    @Test
    fun `a huge chat of one title and of random titles keeps every video`() {
        assertKeepsEverything((1..3000).map { video("Background S01E%03d 1080p.mkv".format(it % 400 + 1)) })
        val random = Random(29)
        val pieces = titles + listOf("Part", "Complete", "S01", "S02", "E01", "E02", "720p", "1080p")
        val items = (1..4000).map {
            val name = (1..1 + random.nextInt(4)).joinToString(" ") { pieces[random.nextInt(pieces.size)] }
            video(name + if (random.nextBoolean()) ".mkv" else "", caption = if (random.nextInt(4) == 0) pieces[random.nextInt(pieces.size)] else "")
        }
        assertKeepsEverything(items)
    }

    @Test
    fun `random chats of mixed names never throw`() {
        val random = Random(1129)
        val pieces = titles + listOf("S01E01", "S01E02", "S02E01", "E03", "Part 1", "Complete", "x264", "2019")
        repeat(300) {
            val items = (1..2 + random.nextInt(40)).map {
                val name = (1..1 + random.nextInt(3)).joinToString(" ") { pieces[random.nextInt(pieces.size)] }
                video(name + ".mkv", caption = if (random.nextInt(3) == 0) pieces[random.nextInt(pieces.size)] else "")
            }
            assertKeepsEverything(items)
        }
    }

    @Test
    fun `Continue watching folds copies of titles that read as keys`() {
        val records = titles.flatMap { title ->
            (1..2).map { n ->
                ResumeRecord(
                    chatId = 7, messageId = nextId++, fileId = 0, title = title, chatTitle = "Background", sizeBytes = 1,
                    durationSec = 60, positionMs = 1000L * n, durationMs = 60_000, updatedAt = n.toLong(),
                    fileName = "$title S01E01 ${n}p.mkv",
                )
            }
        }
        val folded = HomeRows.foldCopies(records)
        assertTrue(folded.size <= records.size)
        assertTrue(HomeRows.foldCopies(emptyList()).isEmpty())
    }

    /**
     * Sentry TMPLAYER-ANDROID-50 ("Key episode:kung fu p... is missing in the map"): foldCopies read
     * each record's key twice, once to fill its map and once to look it up, and the key comes from
     * the viewer's corrections and the grouping, which can change in between. A grouping that
     * names a different key on every read is that race made certain: the old code threw.
     */
    @Test
    fun `Continue watching survives a key that changes between two reads`() {
        val before = VideoCopies.grouping
        var reads = 0
        VideoCopies.grouping = VideoGrouping { "episode:kung fu panda|1|${reads++}" }
        try {
            val records = (1..50).map { n ->
                ResumeRecord(
                    chatId = 7, messageId = nextId++, fileId = 0, title = "Kung Fu Panda", chatTitle = "Background", sizeBytes = 1,
                    durationSec = 60, positionMs = 1000L * n, durationMs = 60_000, updatedAt = n.toLong(),
                    fileName = "Kung Fu Panda S01E01 ${n}p.mkv",
                )
            }
            assertEquals(records.size, HomeRows.foldCopies(records).size)
        } finally {
            VideoCopies.grouping = before
        }
    }
}
