package com.tmplayer.data

import com.tmplayer.online.releaseDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The table of cases of the plan, "today" being 31 December 2026. Every title is invented. */
class ReleasesTest {

    private val mb = 1024L * 1024
    private val today = day("2026-12-31")
    private var nextId = 1L

    private fun day(text: String) = releaseDay(text)!!

    private fun video(
        name: String,
        posted: String,
        out: String? = null,
        aired: String? = null,
        size: Long = 1400 * mb,
        length: Int = 6000,
        chat: Long = 1,
        show: String = "",
        season: Int = 0,
        episode: Int = 0,
        sensitive: Boolean = false,
    ): LibraryEntry {
        val released = out?.let(::day)
        val own = aired?.let(::day)
        return LibraryEntry(
            chatId = chat, messageId = nextId++, showKey = show, season = season, episode = episode,
            lengthSec = length, date = day(posted) * 86_400, year = MediaName.parse(name).year ?: 0,
            languages = emptyList(), sensitive = sensitive, name = name, sizeBytes = size,
            released = released, aired = own, releasedAt = if (released == null && own == null) 0 else 1,
        )
    }

    private fun episode(
        season: Int,
        number: Int,
        posted: String,
        out: String? = null,
        aired: String? = null,
        show: String = "Harbour Notes",
    ): LibraryEntry {
        val code = "S%02dE%02d".format(season, number)
        return video("$show $code.mkv", posted, out, aired, show = MediaName.parse("$show $code.mkv").titleKey, season = season, episode = number)
    }

    private fun row(
        vararg entries: LibraryEntry,
        done: Set<String> = emptySet(),
        corrections: Map<String, VideoCorrection> = emptyMap(),
        chats: Set<Long> = setOf(1L),
        on: String = "2026-12-31",
    ) = Releases.cards(entries.toList(), day(on), chats, done, corrections)

    private val NewRelease.id: String
        get() = when (val e = entry) {
            is ShelfEntry.File -> e.item.id
            is ShelfEntry.Show -> "show"
        }

    private fun ids(vararg entries: LibraryEntry) = row(*entries).map { it.id }

    private fun posted(card: NewRelease) = card.arrived / 86_400

    @Test
    fun `1 and 2, matched and out this year, the last to arrive first`() {
        val one = video("Coast Run.mkv", "2026-12-24", out = "2026-12-20")
        val two = video("Night Ferry.mkv", "2026-12-30", out = "2026-03-03")
        assertEquals(listOf(two.id, one.id), ids(one, two))
    }

    @Test
    fun `3 and 4, the window is the past 12 months`() {
        val three = video("Coast Run.mkv", "2026-01-02", out = "2025-12-30")
        val four = video("Night Ferry.mkv", "2026-01-05", out = "2025-12-31")
        val newer = video("Salt Road.mkv", "2026-02-01", out = "2026-01-30")
        assertEquals(listOf(newer.id, four.id), ids(three, four, newer))
    }

    @Test
    fun `5, a name of this year with no match`() {
        val five = video("Coast Run 2026.mkv", "2026-12-12")
        val card = row(five).single()
        assertEquals(day("2026-12-12"), posted(card))
        assertEquals(ReleaseDate(2026), card.date)
    }

    @Test
    fun `6 and 7, last year's name after June, and an old one`() {
        val six = video("Coast Run 2025.mkv", "2026-01-10")
        val seven = video("Night Ferry 1994.mkv", "2026-12-31")
        assertEquals(emptyList<String>(), ids(six, seven))
        assertEquals(listOf(six.id), row(six, on = "2026-06-30").map { it.id })
        assertEquals(emptyList<String>(), row(six, on = "2026-07-01").map { it.id })
    }

    @Test
    fun `8, a better copy posted again keeps the first copy's place`() {
        val one = video("Coast Run 2026 1080p.mkv", "2026-12-24", out = "2026-12-20")
        val again = video("Coast Run 2026 2160p.mkv", "2026-12-31", out = "2026-12-20", size = 9000 * mb)
        val card = row(one, again).single()
        assertEquals(day("2026-12-24"), posted(card))
        assertEquals(2, (card.entry as ShelfEntry.File).item.versions.size)
    }

    @Test
    fun `9, an old show's first episode posted today`() {
        assertEquals(emptyList<String>(), ids(episode(1, 1, "2026-12-31", out = "2008-09-01")))
        assertEquals(emptyList<String>(), ids(episode(1, 1, "2026-12-31", show = "Harbour Notes 2008")))
    }

    @Test
    fun `10 and 11, a new season of an old show, once its date is known`() {
        val show = "Harbour Notes 2008"
        val known = episode(9, 1, "2026-12-20", out = "2026-11-02", show = show)
        val other = episode(9, 2, "2026-12-20", show = show)
        // One file looked up dates every file of its season.
        assertEquals(1, row(other, known).size)
        assertEquals(emptyList<String>(), ids(other, episode(9, 3, "2026-12-20", show = show)))
    }

    @Test
    fun `12, a long runner's episode of this week counts by its own day`() {
        val premiere = episode(1, 900, "2026-12-31", out = "1999-10-20", show = "Harbour Notes 1999")
        assertEquals(emptyList<String>(), ids(premiere))
        val aired = premiere.copy(aired = day("2026-12-27"))
        assertEquals(ReleaseDate(2026, day("2026-12-27")), row(aired).single().date)
    }

    @Test
    fun `13 and 14, a date after the upload`() {
        val thirteen = video("Coast Run.mkv", "2026-12-28", out = "2027-01-20")
        assertEquals(ReleaseDate(2026, day("2026-12-28")), row(thirteen).single().date)
        val fourteen = video("Night Ferry 2019.mkv", "2026-12-31", out = "2027-10-01")
        assertEquals(emptyList<String>(), ids(fourteen))
    }

    @Test
    fun `15, the name wins over a match more than a year away`() {
        assertEquals(emptyList<String>(), ids(video("Coast Run 1981.mkv", "2026-12-31", out = "2026-05-01")))
    }

    @Test
    fun `16, 17 and 18, what is no title stays out`() {
        val sixteen = video("VID_20261224.mp4", "2026-12-31", size = 2000 * mb)
        val dated = video("VID 2026.mp4", "2026-12-31", size = 2000 * mb)
        val seventeen = video("Wedding 2026.mp4", "2026-12-31", size = 90 * mb)
        val short = video("Coast Run 2026.mp4", "2026-12-31", length = 300)
        val trailer = video("Night Ferry 2026 Trailer.mp4", "2026-12-31")
        val eighteen = video("Lesson 14.mp4", "2026-12-31")
        assertEquals(emptyList<String>(), ids(sixteen, dated, seventeen, short, trailer, eighteen))
    }

    @Test
    fun `19, a wrong match taken back counts by its name`() {
        val nineteen = video("Coast Run 2026.mkv", "2026-12-01", out = "1981-05-05")
        val card = row(nineteen, corrections = mapOf(nineteen.id to VideoCorrection(wrongMatch = true))).single()
        assertEquals(ReleaseDate(2026), card.date)
    }

    @Test
    fun `20, a whole season at once is one card`() {
        val season = (1..12).map { episode(3, it, "2026-12-31", out = "2026-12-01") }
        val card = row(*season.toTypedArray()).single()
        assertEquals(12, (card.entry as ShelfEntry.Show).series.episodes.size)
    }

    @Test
    fun `21, 18 plus and a chat Recently added does not read`() {
        val adult = video("Coast Run 2026.mkv", "2026-12-31", sensitive = true)
        val elsewhere = video("Night Ferry 2026.mkv", "2026-12-31", chat = 2)
        assertEquals(emptyList<String>(), ids(adult, elsewhere))
    }

    @Test
    fun `22, watched to the end leaves the row`() {
        val one = video("Coast Run.mkv", "2026-12-20", out = "2026-12-01")
        assertEquals(emptyList<NewRelease>(), row(one, done = setOf(ProgressKeys.of(one.chatId, one.messageId))))
    }

    @Test
    fun `a show leaves once its new episodes are watched`() {
        val first = episode(2, 1, "2026-12-01", out = "2026-11-01")
        val second = episode(2, 2, "2026-12-08", out = "2026-11-01")
        val key = { e: LibraryEntry -> ProgressKeys.of(e.chatId, e.messageId) }
        assertEquals(1, row(first, second, done = setOf(key(first))).size)
        assertEquals(0, row(first, second, done = setOf(key(first), key(second))).size)
    }

    @Test
    fun `23, a show is dated by the newest episode held and placed by its arrival`() {
        val held = (1..3).map { episode(4, it, "2026-12-%02d".format(it + 7), aired = "2026-12-0$it") }
        val card = row(*held.toTypedArray()).single()
        assertEquals(ReleaseDate(2026, day("2026-12-03")), card.date)
        assertEquals(day("2026-12-10"), posted(card))
    }

    @Test
    fun `24, a day that is none reads as unknown`() {
        val base = video("Coast Run.mkv", "2026-12-31")
        val junk = listOf(0, Int.MIN_VALUE, Int.MAX_VALUE, 9_999_999).map {
            base.copy(messageId = nextId++, released = it, aired = it, releasedAt = 1)
        }
        assertEquals(emptyList<String>(), ids(*junk.toTypedArray()))
        assertEquals(emptyList<String>(), ids(video("", "2026-12-31"), video("\u0000 9999-99-99 ;;;;;;;;;;.", "2026-12-31")))
    }

    @Test
    fun `next year in a name counts in December only`() {
        val one = video("Coast Run 2027.mkv", "2026-11-30")
        assertEquals(1, row(one).size)
        assertEquals(0, row(one, on = "2026-11-30").size)
    }

    @Test
    fun `a clock that runs behind the newest upload is moved on`() {
        val one = video("Coast Run 2026.mkv", "2026-12-12")
        assertEquals(1, row(one, on = "2001-01-01").size)
    }

    @Test
    fun `at most ten cards`() {
        val many = (1..30).map { video("Story ${'A' + it % 26}${it} 2026.mkv", "2026-12-%02d".format(it % 28 + 1)) }
        assertEquals(10, row(*many.toTypedArray()).size)
    }

    @Test
    fun `release dates of every video, episodes by their season`() {
        val one = video("Coast Run 1994.mkv", "2026-12-31")
        val known = episode(2, 1, "2026-12-01", out = "2025-11-01")
        val other = episode(2, 2, "2026-12-01")
        val none = video("Lesson 14.mp4", "2026-12-31")
        val dates = Releases.dates(listOf(one, known, other, none), today)
        assertEquals(ReleaseDate(1994), dates[one.id])
        assertEquals(dates[known.id], dates[other.id])
        assertEquals(null, dates[none.id])
    }

    @Test
    fun `20,000 videos are worked through quickly`() {
        val random = Random(7)
        val words = listOf("Coast", "Night", "Salt", "Road", "Ferry", "Harbour", "Stone", "Lamp", "River", "Kite")
        fun title() = List(3) { words[random.nextInt(words.size)] }.joinToString(" ")
        val entries = List(20_000) { i ->
            val posted = "2026-%02d-%02d".format(random.nextInt(1, 13), random.nextInt(1, 29))
            when {
                // The survey's library: some 300 titles of this year, the rest older, undated or episodes of old shows.
                i % 70 == 0 -> video("${title()} 2026 1080p.mkv", posted)
                i % 3 == 0 -> episode(random.nextInt(1, 5), random.nextInt(1, 20), posted, show = title() + " 2009")
                i % 3 == 1 -> video("${title()} ${random.nextInt(1970, 2024)} 720p.mkv", posted)
                else -> video("Lesson $i.mp4", posted)
            }
        }
        var best = Long.MAX_VALUE
        repeat(8) {
            val start = System.nanoTime()
            assertEquals(10, Releases.cards(entries, today, setOf(1L)).size)
            best = minOf(best, System.nanoTime() - start)
        }
        println("Releases.cards over 20,000: ${best / 1_000_000} ms")
        // About 20 ms on a quiet PC. Wide on purpose: a busy machine must pass, a walk that grows with the square must not.
        assertTrue("${best / 1_000_000} ms", best < 600_000_000)
    }
}
