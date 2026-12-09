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
    fun `a place carries across versions only where the lengths agree within 1_5 per cent or 20 seconds`() {
        assertEquals(600_000L, EpisodeVersions.carried(600_000, 2_700, 2_710))
        // 1.5% of the longer (2 740 s) is 41.1 s: 40 s apart still agrees, 42 s does not.
        assertEquals(600_000L, EpisodeVersions.carried(600_000, 2_700, 2_740))
        assertNull(EpisodeVersions.carried(600_000, 2_700, 2_742))
        // A short clip: 20 s is the larger allowance (1.5% of 600 s is 9 s).
        assertEquals(100_000L, EpisodeVersions.carried(100_000, 600, 620))
        assertNull(EpisodeVersions.carried(100_000, 600, 621))
        // The same either way round, never scaled.
        assertEquals(600_000L, EpisodeVersions.carried(600_000, 2_740, 2_700))
        assertNull(EpisodeVersions.carried(600_000, 2_700, 4_300))
        assertNull(EpisodeVersions.carried(0, 2_700, 2_700))
        assertNull(EpisodeVersions.carried(-5, 2_700, 2_700))
        // Unknown or garbage length: nothing says the versions match, so nothing is carried.
        assertNull(EpisodeVersions.carried(600_000, 0, 2_700))
        assertNull(EpisodeVersions.carried(600_000, 2_700, -1))
        assertNull(EpisodeVersions.carriedMs(Long.MAX_VALUE, Long.MAX_VALUE, 1))
    }

    private fun resume(item: MediaItem, positionMs: Long, at: Long) = ResumeRecord(
        item.chatId, item.messageId, item.fileId, item.title, "Show", item.sizeBytes, item.durationSec,
        positionMs, item.durationSec * 1000L, updatedAt = at, fileName = item.fileName,
    )

    @Test
    fun `version B resumes where A stopped only when the lengths match, else from its own progress`() {
        val a = video(1, "Harbour.Notes.S01E01.1080p.mkv", durationSec = 2_700)
        val same = video(2, "Harbour.Notes.S01E01.720p.mkv", size = 500L shl 20, durationSec = 2_715)
        val longer = video(3, "Harbour.Notes.S01E01.480p.mkv", size = 300L shl 20, durationSec = 2_760)
        val at40 = 2_700_000L * 40 / 100
        val records = listOf(resume(a, at40, at = 100))
        assertEquals(at40, VideoCopies.resumeOf(same, records)?.positionMs)
        // 60 s longer: another cut, so no carried place, and no own progress either.
        assertNull(VideoCopies.resumeOf(longer, records))
        // With its own progress, that is what it starts from, even when A was watched more recently.
        val own = resume(longer, 90_000, at = 50)
        assertEquals(90_000L, VideoCopies.resumeOf(longer, records + own)?.positionMs)
        // A film keeps the looser allowance (a 25 fps copy runs 4% short): scaled, not refused.
        val film = video(10, "Night.Train.2019.1080p.mkv", durationSec = 7_200)
        val filmFps = video(11, "Night.Train.2019.720p.mkv", durationSec = 6_912)
        assertEquals(576_000L, VideoCopies.resumeOf(filmFps, listOf(resume(film, 600_000, at = 1)))?.positionMs)
    }

    @Test
    fun `a carried place never lies past the end of the shorter version`() {
        // Watched to 44:50 of 45:00, switched to a 44:40 version (inside the 20 s allowance): 5 s before its end, not past it.
        assertEquals(2_680_000L - EpisodeVersions.END_MARGIN_MS, EpisodeVersions.carried(2_690_000, 2_700, 2_680))
        // Inside the length it is untouched.
        assertEquals(2_000_000L, EpisodeVersions.carried(2_000_000, 2_700, 2_680))
        // A place that is nothing once the margin is taken (a tiny clip) is not carried.
        assertNull(EpisodeVersions.carriedMs(3_000, 10_000, 4_000))
        val a = video(1, "Harbour.Notes.S01E01.1080p.mkv", durationSec = 2_700)
        val shorter = video(2, "Harbour.Notes.S01E01.720p.mkv", size = 500L shl 20, durationSec = 2_680)
        val got = VideoCopies.resumeOf(shorter, listOf(resume(a, 2_690_000, at = 100)))?.positionMs
        assertEquals(2_675_000L, got)
    }

    @Test
    fun `a version of unknown length is not carried to but starts from its own progress, never from 0 when it has some`() {
        val a = video(1, "Harbour.Notes.S01E01.1080p.mkv", durationSec = 2_700)
        val unknown = video(2, "Harbour.Notes.S01E01.720p.mkv", size = 500L shl 20, durationSec = 0)
        assertNull(VideoCopies.carryFor(unknown, 600_000, 2_700_000, 0))
        // No progress of its own: nothing to resume (the caller starts at the post's start).
        assertNull(VideoCopies.resumeOf(unknown, listOf(resume(a, 600_000, at = 100))))
        // Its own progress, even though the other version was played more recently.
        assertEquals(90_000L, VideoCopies.resumeOf(unknown, listOf(resume(a, 600_000, at = 100), resume(unknown, 90_000, at = 50)))?.positionMs)
    }

    @Test
    fun `an unwatched version in another chat is marked under its own chat's name, or none when it is not known`() {
        val a = video(1, "Harbour.Notes.S01E01.1080p.mkv")
        val b = video(2, "Harbour.Notes.S01E01.720p.mkv", size = 500L shl 20, chat = 2)
        val c = video(3, "Harbour.Notes.S01E01.480p.mkv", size = 300L shl 20, chat = 3)
        val d = video(4, "Harbour.Notes.S01E01.360p.mkv", size = 200L shl 20)
        CopyHandoff.offer(listOf(a, b, c, d), mapOf(2L to "Chat B"))
        val along = EpisodeVersions.markedAlong(WatchedRecord.of(a, "Chat A", 5_000, true), listOf(a, b, c, d), allowed = null).associateBy { it.messageId }
        assertEquals("Chat B", along.getValue(2).chatTitle)
        assertEquals("", along.getValue(3).chatTitle)
        assertEquals("Chat A", along.getValue(4).chatTitle)
    }

    @Test
    fun `marks along are capped, newest first, and only for the chats the viewer can see`() {
        val lead = video(1, "Harbour.Notes.S01E01.1080p.mkv")
        val many = (2..500).map { video(it.toLong(), "Harbour.Notes.S01E01.$it.mkv", chat = if (it % 2 == 0) 1 else 2) }
        val record = WatchedRecord.of(lead, "Show", 5_000, true)
        val all = EpisodeVersions.markedAlong(record, listOf(lead) + many, allowed = null)
        assertEquals(EpisodeVersions.MAX_ALONG, all.size)
        // The newest posts (highest date) win the places.
        assertEquals((500 downTo 441).toList(), all.map { it.messageId.toInt() })
        // A hidden chat (2) is never written.
        val visible = EpisodeVersions.markedAlong(record, listOf(lead) + many, allowed = setOf(1L))
        assertEquals(EpisodeVersions.MAX_ALONG, visible.size)
        assertTrue(visible.all { it.chatId == 1L })
    }

    @Test
    fun `a remembered pick in a chat the profile hides is not played`() {
        val hd = video(1, "Harbour.Notes.S01E01.1080p.mkv")
        val hidden = video(2, "Harbour.Notes.S01E01.720p.mkv", size = 500L shl 20, chat = 9)
        val episode = SeriesEpisode(hd, 1, 1, listOf(hd, hidden))
        val picks = mapOf(VideoCopies.keyOf(hd)!! to hidden.id)
        assertEquals(hidden.id, EpisodeVersions.resolve(episode, picks, hd, allowed = null).id)
        assertEquals(hidden.id, EpisodeVersions.resolve(episode, picks, hd, allowed = setOf(1L, 9L)).id)
        assertEquals(hd.id, EpisodeVersions.resolve(episode, picks, hd, allowed = setOf(1L)).id)
    }

    // ---- one rule for the order ----------------------------------------------------------------

    @Test
    fun `byQuality orders by height, then bitrate, then size, and is total`() {
        val tall = video(1, "Show.S01E01.1080p.mkv", size = 1_000L shl 20, durationSec = 2_700)
        val denser = video(2, "Show.S01E01.1080p.REMUX.mkv", size = 1_000L shl 20, durationSec = 2_000)
        val bigger = video(3, "Show.S01E01.1080p.mkv", size = 4_000L shl 20, durationSec = 2_700)
        val low = video(4, "Show.S01E01.720p.mkv", size = 9_000L shl 20, durationSec = 2_700)
        val unknown = video(5, "episode one.mkv", size = 9_999L shl 20, durationSec = 2_700)
        val sorted = listOf(unknown, low, tall, bigger, denser).sortedWith(EpisodeVersions.byQuality)
        // Same 1080p: by bitrate (the 4 GB one, then the one packing 1 GB into fewer seconds, then the rest);
        // a lower picture never beats a higher one, however large; no stated picture goes last.
        assertEquals(sorted.map { it.id }, listOf(denser, low, unknown, bigger, tall).sortedWith(EpisodeVersions.byQuality).map { it.id })
        assertEquals(listOf(3L, 2L, 1L, 4L, 5L), sorted.map { it.messageId })
        // The picker's list is that order.
        assertEquals(sorted.map { it.id }, EpisodeVersions.ordered(listOf(unknown, low, tall, bigger, denser), allowed = null).map { it.item.id })
        // Garbage: negative and zero sizes and lengths never throw, and the sort is stable across draws.
        val odd = listOf(tall.copy(sizeBytes = -1), tall.copy(messageId = 9, durationSec = 0), tall.copy(messageId = 8, durationSec = -4))
        assertEquals(odd.sortedWith(EpisodeVersions.byQuality).map { it.id }, odd.reversed().sortedWith(EpisodeVersions.byQuality).map { it.id })
    }

    // ---- watched as a whole --------------------------------------------------------------------

    private fun watchedAt(item: MediaItem, manual: Boolean = true) = WatchedRecord.of(item, "Show", 5_000, manual)

    @Test
    fun `marking an episode watched marks its other versions, a film's copies and garbage get none`() {
        val a = video(1, "Harbour.Notes.S01E01.1080p.mkv")
        val b = video(2, "Harbour.Notes.S01E01.720p.mkv", size = 500L shl 20)
        val c = video(3, "Harbour.Notes.S01E01.480p.mkv", size = 300L shl 20)
        val along = EpisodeVersions.markedAlong(watchedAt(a), listOf(a, b, c, b))
        assertEquals(listOf(3L, 2L), along.map { it.messageId }) // newest first
        assertTrue(along.all { it.watchedAt == 5_000L && it.manual })
        assertTrue(EpisodeVersions.markedAlong(watchedAt(a), listOf(a)).isEmpty())
        assertTrue(EpisodeVersions.markedAlong(watchedAt(a), emptyList()).isEmpty())
        // A film's copies keep the one mark.
        val film = video(10, "Night.Train.2019.1080p.mkv")
        val filmCopy = video(11, "Night.Train.2019.720p.mkv")
        assertTrue(EpisodeVersions.markedAlong(watchedAt(film), listOf(film, filmCopy)).isEmpty())
        // A copy with no message id is skipped, never thrown over.
        assertEquals(listOf(2L), EpisodeVersions.markedAlong(watchedAt(a), listOf(a, b, c.copy(messageId = 0))).map { it.messageId })
        // Thousands of versions stay quick.
        val many = (1..5_000).map { video(it.toLong(), "Harbour.Notes.S01E01.$it.mkv") }
        val ms = measureTimeMillis { EpisodeVersions.markedAlong(watchedAt(many[0]), many) }
        assertTrue("took $ms ms", ms < 3_000)
    }

    @Test
    fun `deleting a download names its version only for an episode with other versions`() {
        val a = video(1, "Harbour.Notes.S01E01.1080p.mkv")
        val b = video(2, "Harbour.Notes.S01E01.720p.mkv", size = 500L shl 20)
        assertTrue(EpisodeVersions.hasOtherVersions(a.copy(versions = listOf(a, b))))
        assertTrue(!EpisodeVersions.hasOtherVersions(a))
        assertTrue(!EpisodeVersions.hasOtherVersions(a.copy(versions = listOf(a, a.copy(chatId = 9, messageId = 77)))))
        val film = video(10, "Night.Train.2019.1080p.mkv")
        val filmCopy = video(11, "Night.Train.2019.720p.mkv")
        assertTrue(!EpisodeVersions.hasOtherVersions(film.copy(versions = listOf(film, filmCopy))))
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
        assertTrue("took $ms ms", ms < 30_000)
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
