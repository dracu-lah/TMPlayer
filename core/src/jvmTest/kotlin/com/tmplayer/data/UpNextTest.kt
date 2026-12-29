package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Continue watching's up next card: the episode after a finished one, for a show with no resume record. */
class UpNextTest {

    private var nextId = 1L
    private val visit = 1_000_000_000L

    private fun video(name: String, chatId: Long = 1, caption: String = "", sizeBytes: Long = 500_000_000) = MediaItem(
        chatId = chatId, messageId = nextId++, fileId = 1, title = name, sizeBytes = sizeBytes, durationSec = 1_400,
        mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = 900_000,
        fileName = name, caption = caption,
    )

    private fun watched(item: MediaItem, at: Long = visit) = WatchedRecord.of(item, "Chat", watchedAt = at, manual = false)

    private fun cards(
        pool: List<MediaItem>,
        watched: List<WatchedRecord>,
        resume: List<ResumeRecord> = emptyList(),
        dismissed: Map<String, Long> = emptyMap(),
    ): List<ResumeRecord> {
        val shows = NewEpisodes.inProgress(resume, watched)
        return UpNext.cards(shows, shows.associate { it.key to pool }, resume, watched, dismissed)
    }

    private fun resume(item: MediaItem) = ResumeRecord(
        chatId = item.chatId, messageId = item.messageId, fileId = 1, title = item.title, chatTitle = "Chat",
        sizeBytes = 1, durationSec = 1_400, positionMs = 300_000, durationMs = 1_400_000, updatedAt = visit, fileName = item.fileName,
    )

    @Test
    fun `the episode after the finished one is a card at the start, dated at the last watch`() {
        val one = video("Harbour.Notes.S01E01.1080p.mkv")
        val two = video("Harbour.Notes.S01E02.1080p.mkv")
        val three = video("Harbour.Notes.S01E03.1080p.mkv")
        val found = cards(listOf(one, two, three), listOf(watched(one), watched(two)))
        assertEquals(listOf(three.messageId), found.map { it.messageId })
        assertEquals(0L, found.single().positionMs)
        assertEquals(visit, found.single().updatedAt)
    }

    @Test
    fun `the last episode of a season goes on to the first of the next`() {
        val last = video("Harbour.Notes.S01E10.1080p.mkv")
        val first = video("Harbour.Notes.S02E01.1080p.mkv")
        val found = cards(listOf(last, first, video("Harbour.Notes.S01E09.1080p.mkv")), listOf(watched(last)))
        assertEquals(listOf(first.messageId), found.map { it.messageId })
    }

    @Test
    fun `the last episode of the show has no card, and nothing wraps back to the start`() {
        val one = video("Harbour.Notes.S01E01.1080p.mkv")
        val two = video("Harbour.Notes.S01E02.1080p.mkv")
        assertTrue(cards(listOf(one, two), listOf(watched(two))).isEmpty())
    }

    @Test
    fun `an episode that is in no chat has no card`() {
        val one = video("Harbour.Notes.S01E01.1080p.mkv")
        val two = video("Harbour.Notes.S01E02.1080p.mkv")
        val four = video("Harbour.Notes.S01E04.1080p.mkv")
        // E03 is missing: only the episode straight after gets a card.
        assertTrue(cards(listOf(one, two, four), listOf(watched(two))).isEmpty())
        assertTrue(cards(listOf(one), listOf(watched(one))).isEmpty())
    }

    @Test
    fun `an episode that names no number has no card`() {
        val odd = video("Harbour Notes finale.mkv")
        assertTrue(cards(listOf(odd, video("Harbour Notes opener.mkv")), listOf(watched(odd))).isEmpty())
    }

    @Test
    fun `season zero is never the next one`() {
        val one = video("Harbour.Notes.S01E01.1080p.mkv")
        val special = video("Harbour.Notes.S00E01.1080p.mkv")
        assertTrue(cards(listOf(one, special), listOf(watched(one))).isEmpty())
    }

    @Test
    fun `of several copies the one most like the watched copy is the card`() {
        val seen = video("Harbour.Notes.S01E01.720p.mkv", sizeBytes = 200_000_000)
        val low = video("Harbour.Notes.S01E02.720p.mkv", sizeBytes = 200_000_000)
        val high = video("Harbour.Notes.S01E02.2160p.mkv", sizeBytes = 4_000_000_000)
        val found = cards(listOf(seen, high, low), listOf(watched(seen)))
        assertEquals(listOf(low.messageId), found.map { it.messageId })
    }

    @Test
    fun `a show with a resume record already stands in Continue watching`() {
        val one = video("Harbour.Notes.S01E01.1080p.mkv")
        val two = video("Harbour.Notes.S01E02.1080p.mkv")
        val three = video("Harbour.Notes.S01E03.1080p.mkv")
        assertTrue(cards(listOf(one, two, three), listOf(watched(one)), resume = listOf(resume(two))).isEmpty())
    }

    @Test
    fun `the same show in two chats is one card`() {
        val a1 = video("Harbour.Notes.S01E01.1080p.mkv", chatId = 1)
        val a2 = video("Harbour.Notes.S01E02.1080p.mkv", chatId = 1)
        val b1 = video("Harbour.Notes.S01E01.1080p.mkv", chatId = 2)
        val b2 = video("Harbour.Notes.S01E02.1080p.mkv", chatId = 2)
        val records = listOf(watched(a1, visit), watched(b1, visit + 5))
        val shows = NewEpisodes.inProgress(emptyList(), records)
        val pools = shows.associate { it.key to listOf(a1, a2, b1, b2) }
        val found = UpNext.cards(shows, pools, emptyList(), records)
        assertEquals(1, found.size)
        assertEquals(b2.messageId, found.single().messageId)
    }

    @Test
    fun `a removed card stays gone until the show is watched again`() {
        val one = video("Harbour.Notes.S01E01.1080p.mkv")
        val two = video("Harbour.Notes.S01E02.1080p.mkv")
        val key = HomeRows.seriesKeyOf(cards(listOf(one, two), listOf(watched(one))).single())!!
        assertTrue(cards(listOf(one, two), listOf(watched(one)), dismissed = mapOf(key to visit + 1)).isEmpty())
        assertEquals(1, cards(listOf(one, two), listOf(watched(one, visit + 10)), dismissed = mapOf(key to visit + 1)).size)
    }

    @Test
    fun `empty and garbage input gives nothing and never throws`() {
        assertTrue(UpNext.cards(emptyList(), emptyMap(), emptyList(), emptyList()).isEmpty())
        val junk = video("\u0000\u0000....mkv")
        assertTrue(cards(emptyList(), listOf(watched(junk))).isEmpty())
        assertTrue(cards(listOf(junk), listOf(watched(junk))).isEmpty())
    }

    @Test
    fun `ten shows of two thousand videos make their cards in one quick pass, the same as one by one`() {
        val shows = (0 until 10).map { n ->
            val name = "Show.Number.${"abcdefghij"[n]}"
            val seen = video("$name.S01E01.1080p.mkv")
            val after = video("$name.S01E02.1080p.mkv")
            val filler = (3..1_000).map { video("$name.S01E${it.toString().padStart(4, '0')}.1080p.mkv") }
            val noise = (0 until 1_000).map { video("Unrelated clip $n $it.mkv") }
            Triple(seen, after, filler + noise)
        }
        val watchedAll = shows.map { watched(it.first) }
        val found = NewEpisodes.inProgress(emptyList(), watchedAll)
        val pools = found.associate { show ->
            val owner = shows.first { it.first.id == show.item.id }
            show.key to listOf(owner.first, owner.second) + owner.third
        }
        val memo = UpNext.Memo()
        UpNext.cards(found, pools, emptyList(), watchedAll, memo = memo) // the first pass arranges every show
        var out = emptyList<ResumeRecord>()
        // a later pass, the pools the same: nothing is arranged again
        var arrangeCalls = 0
        UpNext.onArrange = { arrangeCalls++ }
        try {
            out = UpNext.cards(found, pools, emptyList(), watchedAll, memo = memo)
        } finally {
            UpNext.onArrange = null
        }
        assertEquals(shows.map { it.second.messageId }.toSet(), out.map { it.messageId }.toSet())
        assertEquals("a memoised pass arranges nothing", 0, arrangeCalls)
        // the same answer with no memo, and when each show is asked alone
        assertEquals(UpNext.cards(found, pools, emptyList(), watchedAll).map { it.messageId }, out.map { it.messageId })
        val alone = found.flatMap { UpNext.cards(listOf(it), pools, emptyList(), watchedAll) }
        assertEquals(alone.map { it.messageId }.toSet(), out.map { it.messageId }.toSet())
    }

    @Test
    fun `a show with a resume record is skipped without being worked out`() {
        val one = video("Harbour.Notes.S01E01.1080p.mkv")
        val two = video("Harbour.Notes.S01E02.1080p.mkv")
        val three = video("Harbour.Notes.S01E03.1080p.mkv")
        var worked = 0
        val shows = NewEpisodes.inProgress(listOf(resume(two)), listOf(watched(one)))
        val found = UpNext.cards(shows, shows.associate { it.key to listOf(one, two, three) }, listOf(resume(two)), listOf(watched(one)), onShow = { worked++ })
        assertTrue(found.isEmpty())
        assertEquals(0, worked)
    }

    @Test
    fun `the memo notices a changed caption`() {
        val seen = video("Harbour.Notes.S01E01.1080p.mkv")
        val after = video("Harbour.Notes.S01E02.1080p.mkv")
        val show = NewEpisodes.inProgress(emptyList(), listOf(watched(seen))).first()
        val memo = UpNext.Memo()
        var calls = 0
        UpNext.onArrange = { calls++ }
        try {
            val pool = listOf(seen, after)
            UpNext.cards(listOf(show), mapOf(show.key to pool), emptyList(), listOf(watched(seen)), memo = memo)
            UpNext.cards(listOf(show), mapOf(show.key to pool), emptyList(), listOf(watched(seen)), memo = memo)
            assertEquals(1, calls)
            val edited = listOf(seen, after.copy(caption = "new caption"))
            UpNext.cards(listOf(show), mapOf(show.key to edited), emptyList(), listOf(watched(seen)), memo = memo)
            assertEquals(2, calls)
        } finally {
            UpNext.onArrange = null
        }
    }

    @Test
    fun `a show not watched for over a month has no card`() {
        val one = video("Harbour.Notes.S01E01.1080p.mkv")
        val pool = listOf(one, video("Harbour.Notes.S01E02.1080p.mkv"))
        val watched = listOf(watched(one))
        val shows = NewEpisodes.inProgress(emptyList(), watched)
        fun after(days: Int) = UpNext.cards(shows, shows.associate { it.key to pool }, emptyList(), watched, now = visit + days * 86_400_000L)
        assertEquals(1, after(29).size)
        assertTrue(after(365).isEmpty())
    }

    @Test
    fun `a pool that holds only the newest episodes never jumps ahead to one of them`() {
        val all = (1..30).map { video("Harbour.Notes.S01E%02d.1080p.mkv".format(it)) }
        val found = cards(all.takeLast(10) + all[4], listOf(watched(all[4])))
        assertTrue(found.toString(), found.isEmpty())
    }

    @Test
    fun `an episode finished in one chat is not up next from another`() {
        val four = video("Harbour.Notes.S01E04.1080p.mkv", chatId = 2)
        val otherFive = video("Harbour.Notes.S01E05.1080p.mkv", chatId = 2)
        val five = video("Harbour.Notes.S01E05.1080p.mkv", chatId = 1)
        val watched = listOf(watched(four, visit - 10), watched(five))
        val shows = NewEpisodes.inProgress(emptyList(), watched)
        val pools = shows.associate { show -> show.key to listOf(four, otherFive, five).filter { it.chatId == show.chatId } }
        val found = UpNext.cards(shows, pools, emptyList(), watched)
        assertTrue(found.toString(), found.isEmpty())
    }

    @Test
    fun `with 25 shows the eleventh still gets its card from a row at hand, and a removed card stays away`() {
        fun episode(show: Int, number: Int) = video("Show$show Story S01E0$number.mkv")
        val records = (1..25).map { WatchedRecord.of(episode(it, 1), "Chat", watchedAt = 10_000_000L - it, manual = false) }
        val shows = NewEpisodes.inProgress(emptyList(), records, limit = NewEpisodes.UP_NEXT_LIMIT)
        assertEquals(25, shows.size)
        val eleventh = shows[10]
        val pools = mapOf(eleventh.key to listOf(episode(11, 2)))
        val cards = UpNext.cards(shows, pools, emptyList(), records, now = 10_000_000L)
        assertEquals(listOf("Show11 Story S01E02.mkv"), cards.map { it.fileName })
        val removed = mapOf(HomeRows.seriesKeyOf(cards.single())!! to 10_000_000L)
        assertEquals(emptyList<ResumeRecord>(), UpNext.cards(shows, pools, emptyList(), records, removed, now = 10_000_000L))
    }
}
