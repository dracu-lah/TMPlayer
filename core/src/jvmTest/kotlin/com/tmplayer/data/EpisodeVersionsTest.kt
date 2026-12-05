package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.system.measureTimeMillis

/**
 * Issue #43: the 1080p and 720p copies of one episode are one row with a picker, and nothing else
 * is. The grouping itself is [SeriesShelf]'s; these tests pin that the common case groups and the
 * look-alikes (another cut, season, language, episode) do not, and that the picker's order, labels
 * and remembered choice hold up against hostile and huge input.
 */
class EpisodeVersionsTest {

    private fun video(
        message: Long,
        name: String,
        size: Long = 900L shl 20,
        durationSec: Int = 2_700,
        width: Int = 0,
        height: Int = 0,
        chat: Long = 1,
        date: Int = message.toInt(),
    ) = MediaItem(
        chatId = chat, messageId = message, fileId = message.toInt(), title = name, sizeBytes = size,
        durationSec = durationSec, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null,
        date = date, fileName = name, width = width, height = height,
    )

    private fun episodesOf(vararg items: MediaItem): List<SeriesEpisode> =
        SeriesShelf.arrange(items.toList()).filterIsInstance<ShelfEntry.Show>().flatMap { it.series.episodes }

    // ---- what groups ---------------------------------------------------------------------------

    @Test
    fun `1080p and 720p of one episode are one row, another episode is another`() {
        val episodes = episodesOf(
            video(1, "Harbour.Notes.S01E01.1080p.WEB-DL.x265.mkv", size = 1_800L shl 20),
            video(2, "Harbour.Notes.S01E01.720p.WEB-DL.x264.mkv", size = 700L shl 20, durationSec = 2_705),
            video(3, "Harbour.Notes.S01E02.1080p.WEB-DL.x265.mkv"),
            video(4, "Harbour.Notes.S01E02.720p.WEB-DL.x264.mkv", size = 650L shl 20),
            video(5, "Harbour.Notes.S01E03.720p.mkv"),
        )
        assertEquals(listOf(2, 2, 1), episodes.sortedBy { it.episode }.map { it.copies.size })
    }

    @Test
    fun `another season and a different length never join the row`() {
        val season1 = video(1, "Harbour.Notes.S01E01.1080p.mkv")
        val season2 = video(2, "Harbour.Notes.S02E01.720p.mkv")
        val longer = video(3, "Harbour.Notes.S01E01.Extended.720p.mkv", durationSec = 4_300)
        val episodes = episodesOf(season1, season2, longer)
        assertEquals(listOf(1), episodes.filter { it.season == 2 }.map { it.copies.size })
        assertEquals(listOf(1, 1), episodes.filter { it.season == 1 }.map { it.copies.size })
    }

    // ---- order and labels ----------------------------------------------------------------------

    @Test
    fun `versions are ordered by height, then bitrate, then size, and labelled from the file`() {
        val uhd = video(1, "Show.S01E01.2160p.HDR.mkv", size = 6_000L shl 20)
        val fhd = video(2, "Show.S01E01.1080p.mkv", size = 2_000L shl 20)
        val fhdSmall = video(3, "Show.S01E01.1080p.WEB.mkv", size = 1_000L shl 20)
        val hd = video(4, "Show.S01E01.720p.mkv", size = 500L shl 20)
        val ordered = EpisodeVersions.ordered(listOf(hd, fhdSmall, uhd, fhd), allowed = null)
        assertEquals(listOf(uhd.id, fhd.id, fhdSmall.id, hd.id), ordered.map { it.item.id })
        assertEquals("4K  ·  HDR", ordered[0].label)
        assertTrue(ordered[3].label.startsWith("720p"))
        assertEquals(uhd.id, EpisodeVersions.best(listOf(hd, uhd), allowed = null)?.id)
    }

    @Test
    fun `two versions the name cannot tell apart are told apart by size`() {
        val a = video(1, "Show.S01E01.1080p.mkv", size = 1_000L shl 20)
        val b = video(2, "Show.S01E01.1080p.mkv", size = 1_400L shl 20)
        val labels = EpisodeVersions.ordered(listOf(a, b), allowed = null).map { it.label }
        assertEquals(2, labels.distinct().size)
        assertTrue(labels.all { it.startsWith("1080p") })
    }

    @Test
    fun `the same file posted twice is one version and a version of unknown quality says its size`() {
        val a = video(1, "Show.S01E01.1080p.mkv")
        val forwarded = a.copy(chatId = 9, messageId = 77)
        val bare = video(2, "episode one.mkv", size = 300L shl 20)
        assertEquals(2, EpisodeVersions.count(listOf(a, forwarded, bare), allowed = null))
        assertTrue(EpisodeVersions.labelOf(bare).contains("MB"))
    }

    @Test
    fun `a dub is listed under the versions but never counted in the chip`() {
        val english = video(1, "Show.S01E01.1080p.mkv")
        val english2 = video(2, "Show.S01E01.720p.mkv", size = 600L shl 20)
        val tamil = video(3, "Show.S01E01.Tamil.1080p.mkv", size = 1_100L shl 20)
        val ordered = EpisodeVersions.ordered(listOf(tamil, english, english2), allowed = null)
        assertEquals(2, EpisodeVersions.count(listOf(tamil, english, english2), allowed = null))
        assertTrue(ordered.last().otherLanguage)
        assertEquals(tamil.id, ordered.last().item.id)
    }

    // ---- the remembered pick -------------------------------------------------------------------

    @Test
    fun `the remembered version plays, a gone or garbage one falls back`() {
        val hd = video(1, "Harbour.Notes.S01E01.1080p.mkv")
        val sd = video(2, "Harbour.Notes.S01E01.720p.mkv", size = 500L shl 20)
        val episode = SeriesEpisode(hd, 1, 1, listOf(hd, sd))
        val key = VideoCopies.keyOf(hd)!!
        assertEquals(sd.id, EpisodeVersions.resolve(episode, mapOf(key to sd.id), hd).id)
        assertEquals(hd.id, EpisodeVersions.resolve(episode, mapOf(key to "9:999"), hd).id)
        assertEquals(hd.id, EpisodeVersions.resolve(episode, mapOf(key to ""), hd).id)
        assertEquals(hd.id, EpisodeVersions.resolve(episode, mapOf("nothing" to sd.id), hd).id)
        assertEquals(hd.id, EpisodeVersions.resolve(episode, emptyMap(), hd).id)
        // One copy never reads the map.
        assertEquals(hd.id, EpisodeVersions.resolve(SeriesEpisode(hd, 1, 1), mapOf(key to sd.id), hd).id)
    }

    @Test
    fun `a place carries across versions only where the lengths agree`() {
        assertEquals(600_000L, EpisodeVersions.carried(600_000, 2_700, 2_710))
        assertNull(EpisodeVersions.carried(600_000, 2_700, 4_300))
        assertNull(EpisodeVersions.carried(0, 2_700, 2_700))
        // Unknown length: taken as it is.
        assertEquals(600_000L, EpisodeVersions.carried(600_000, 0, 2_700))
    }

    // ---- ungroup -------------------------------------------------------------------------------

    @Test
    fun `ungrouped gives every version a row of its own and leaves single episodes alone`() {
        val hd = video(1, "Show.S01E01.1080p.mkv")
        val sd = video(2, "Show.S01E01.720p.mkv", size = 500L shl 20)
        val single = video(3, "Show.S01E02.720p.mkv")
        val rows = listOf(SeriesEpisode(hd, 1, 1, listOf(hd, sd)), SeriesEpisode(single, 1, 2))
        val out = EpisodeVersions.ungrouped(rows)
        assertEquals(listOf(hd.id, sd.id, single.id), out.map { it.item.id })
        assertTrue(out.all { it.copies.size == 1 })
        val none = listOf(rows[1])
        assertTrue(EpisodeVersions.ungrouped(none) === none)
    }

    // ---- garbage and scale ---------------------------------------------------------------------

    @Test
    fun `hostile, empty and other script names never throw`() {
        val names = listOf(
            "", " ", "\u0000\u0000", "ح".repeat(5_000), "مسلسل.S01E01.1080p.mkv", "ドラマ S01E01 720p",
            "../../etc/passwd", "S01E01", "💥".repeat(300), "a".repeat(100_000),
        )
        val items = names.mapIndexed { i, n ->
            video(i + 1L, n, size = if (i % 2 == 0) 0 else -5, durationSec = if (i % 3 == 0) 0 else -1)
        }
        val ordered = EpisodeVersions.ordered(items, allowed = null)
        assertEquals(items.size, ordered.size)
        assertTrue(ordered.all { it.label.isNotEmpty() })
        EpisodeVersions.count(items, allowed = null)
        EpisodeVersions.best(items, allowed = null)
        assertEquals(emptyList<EpisodeVersions.Version>(), EpisodeVersions.ordered(emptyList(), allowed = null))
        assertEquals(1, EpisodeVersions.count(emptyList(), allowed = null))
    }

    @Test
    fun `twelve versions and a huge list stay fast and in order`() {
        val twelve = (1..12).map { video(it.toLong(), "Show.S01E01.${360 + it * 100}p.mkv", size = it * 100L shl 20) }
        val ordered = EpisodeVersions.ordered(twelve, allowed = null)
        assertEquals(12, ordered.size)
        assertEquals(ordered.map { it.height }, ordered.map { it.height }.sortedByDescending { it ?: -1 })
        val many = (1..20_000).map {
            video(it.toLong(), "Show.S01E01.${if (it % 2 == 0) 720 else 1080}p.$it.mkv", size = (it % 997 + 1) * 1_000_000L)
        }
        val ms = measureTimeMillis { EpisodeVersions.ordered(many, allowed = null) }
        assertTrue("took $ms ms", ms < 5_000)
    }

    @Test
    fun `a version that arrives later joins the row without moving the others`() {
        val hd = video(1, "Harbour.Notes.S01E01.1080p.mkv")
        val first = video(0, "Harbour.Notes.S01E00.720p.mkv")
        val last = video(5, "Harbour.Notes.S01E02.720p.mkv")
        val before = episodesOf(first, hd, last)
        val after = episodesOf(first, hd, last, video(6, "Harbour.Notes.S01E01.720p.mkv", size = 500L shl 20))
        assertEquals(before.map { it.code }, after.map { it.code })
        assertEquals(2, after.first { it.episode == 1 }.copies.size)
    }
}
