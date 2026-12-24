package com.tmplayer.data

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The grouping and matching a large account runs through, timed (HX8): one chat of 20,000 videos
 * arranged into shows and films, the search across chats folding its pages, Home picking its
 * chats out of 3,000. Prints "HX8|" lines; the limits are loose, there to catch a step that grows
 * with the square of the videos.
 */
class ScaleCpuTest {

    private fun report(line: String) = println("HX8| $line")

    /** [n] videos as a big chat posts them: shows with seasons, films with copies, loose clips. */
    private fun chat(n: Int, chatId: Long = 1): List<MediaItem> = (0 until n).map { i ->
        val name = when (i % 4) {
            0, 1 -> "Show.${i % 150}.S0${i % 6 + 1}E${(i / 6) % 24 + 1}.1080p.WEB-DL.mkv"
            2 -> "Film.Title.${i % 900}.${1980 + i % 40}.${if (i % 8 == 2) "720p" else "1080p"}.BluRay.mkv"
            else -> "clip_${i}.mp4"
        }
        MediaItem(
            chatId = chatId, messageId = (n - i).toLong() * 16, fileId = i, title = name.substringBeforeLast('.'),
            sizeBytes = 700L * 1024 * 1024, durationSec = 1_400 + i % 3_000, mimeType = "video/x-matroska",
            thumbnailFileId = 0, miniThumbnail = null, date = 2_000_000_000 - i * 600, fileName = name,
        )
    }

    private inline fun timed(block: () -> Unit): Long {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000_000
    }

    @Test
    fun `a chat of twenty thousand videos is grouped in linear time`() {
        // Warm the JIT first, so the sizes compare like with like.
        repeat(3) { SeriesShelf.arrange(chat(2_000), emptyMap()) }
        val warm = HashMap<Int, Long>()
        val times = listOf(1_000, 5_000, 20_000).associateWith { n ->
            val items = chat(n)
            timed { SeriesShelf.arrange(items, emptyMap()) }.also {
                // Again over the same videos, whose names are read once each ([MediaItem.parsedName]):
                // what a grid pays when a page lands on what it holds.
                warm[n] = timed { SeriesShelf.arrange(items, emptyMap()) }
            }
        }
        report("SeriesShelf.arrange, first time: ${times.entries.joinToString { "${it.key} videos ${it.value} ms" }}; again: ${warm.entries.sortedBy { it.key }.joinToString { "${it.key} ${it.value} ms" }}")
        // A grid read to its end arranges again at every page of 40: the sum over its pages.
        val pages = 20_000 / 40
        report("a 20,000 video grid arranged again at each of its $pages pages: about ${warm.getValue(20_000) * pages / 2 / 1000} s of CPU in all")
        val perItemSmall = times.getValue(1_000).coerceAtLeast(1).toDouble() / 1_000
        val perItemLarge = times.getValue(20_000).toDouble() / 20_000
        assertTrue("grouping grows faster than the videos: $times", perItemLarge < perItemSmall * 8 + 0.05)
    }

    /**
     * The local search of 5,000 names as a word is typed that few names hold. "Before" asks the typed words of
     * every field's text afresh, as [GlobalSearch.matchesLocally] did before it kept the folding.
     */
    @Test
    fun `five thousand names are searched without folding them at every letter`() {
        val typed = listOf("ha", "har", "harb", "harbo", "harbou")
        fun old(items: List<MediaItem>) = typed.forEach { word ->
            val text = GlobalSearch.parse(word).titleWords.joinToString(" ")
            items.count { item ->
                listOf(SeriesShelf.tileTitle(item), item.fileName, item.searchText).any { Fuzzy.score(it, text) > 0 }
            }
        }
        fun now(items: List<MediaItem>) = typed.forEach { GlobalSearch.localVideos(items, GlobalSearch.parse(it, 2030)) }
        repeat(3) { chat(2_000).let { old(it); now(it) } }
        // Names that do not answer are the dear ones: every field is read for them.
        val items = chat(5_000)
        items.forEach { SeriesShelf.tileTitle(it) }
        val before = timed { old(items) }
        val first = timed { now(items) }
        val again = timed { now(items) }
        report("local search of 5,000 names, five searches: before $before ms, now $first ms, again $again ms")
        assertTrue("kept folding is slower: $again against $before", again <= before + 50)
    }

    @Test
    fun `home picks its chats out of three thousand quickly`() {
        val chats = (1L..3_000L).map { ChatSummary(it, "Chat $it", null, 0, ChatKind.Channel, isPinned = it in 11L..15L) }
        val recent = (1L..400L).flatMap { chat(2, it) }
        val starred = (1L..400L step 10).toSet()
        repeat(3) { HomeRows.homeChats(chats, starred, recent) }
        val ms = timed { repeat(10) { HomeRows.homeChats(chats, starred, recent) } } / 10.0
        report("HomeRows.homeChats over 3,000 chats: $ms ms")
        assertTrue(ms < 50)
    }

    /**
     * The picker builds its rows in composition, so the cost lands on the frame the viewer is
     * typing into: a search over an account of 3,000 chats ranks every title (HX27). A television
     * stick is some ten times slower than this machine, so the budget is set where that still
     * leaves a frame's room.
     */
    @Test
    fun `the picker lists three thousand chats, searched, inside a frame`() {
        val chats = (1L..3_000L).map { ChatSummary(it, "Chat $it", null, 0, ChatKind.Channel, isArchived = it > 1_500) }
        val starred = (1L..3_000L step 75).toSet()
        val recommended = (1L..30L).toList()
        fun rows(query: String) = ChatPicking.rows(
            chats = chats,
            added = emptySet(),
            starred = starred,
            recommended = recommended,
            query = query,
            listComplete = true,
        )
        repeat(3) { rows("chat 1"); rows("") }
        val plain = timed { repeat(10) { rows("") } } / 10.0
        val searched = timed { repeat(10) { rows("chat 17") } } / 10.0
        report("ChatPicking.rows over 3,000 chats: $plain ms as listed, $searched ms searched")
        assertTrue("as listed: $plain ms", plain < 20)
        assertTrue("searched: $searched ms", searched < 60)
    }

    @Test
    fun `the search across chats folds three hundred cards quickly`() {
        val query = GlobalSearch.parse("Show")
        val pages = (0 until 10).map { p -> chat(60, chatId = p + 1L) }
        repeat(2) { val _ = pages.fold(emptyList<ResultGroup>()) { acc, page -> GlobalSearch.merge(acc, page, query) } }
        var groups = emptyList<ResultGroup>()
        val ms = timed { pages.forEach { page -> groups = GlobalSearch.merge(groups, page, query) } }
        report("GlobalSearch.merge: 10 pages of 60 into ${groups.size} cards in $ms ms")
        assertTrue(ms < 2_000)
    }

    /**
     * A refreshed answer is new instances of the same videos: one new post read every name again
     * (HX73). [MediaItem.carryReads] keeps the held ones, so the build after it reads only the new.
     */
    @Test
    fun `a refreshed answer is not parsed again`() {
        repeat(3) { SeriesShelf.arrange(chat(1_000), emptyMap()) }
        val held = chat(2_000)
        SeriesShelf.arrange(held, emptyMap())
        val byId = held.associateBy { it.id }
        // The same videos, newly made, one of them now on the device.
        val answer = held.mapIndexed { i, item -> if (i == 5) item.copy(onDevice = true) else item.copy() }
        val fromScratch = timed { SeriesShelf.arrange(answer.map { it.copy() }, emptyMap()) }
        val carried = MediaItem.carryReads(answer, byId::get)
        val again = timed { SeriesShelf.arrange(carried, emptyMap()) }
        report("arrange of 2000 refreshed videos: $fromScratch ms read again, $again ms carried")
        assertTrue("an unchanged video is the one held", carried[0] === held[0])
        assertTrue("a changed video is the new one", carried[5] !== held[5] && carried[5].onDevice)
        assertTrue(SeriesShelf.arrange(carried, emptyMap()) == SeriesShelf.arrange(answer.map { it.copy() }, emptyMap()))
        assertTrue("carried $again ms against $fromScratch ms", again * 2 < fromScratch)
    }

    /**
     * Where a title ends is found in one pass over its soft tags (HX73): checked once per tag, a
     * name with many (the languages of a dubbed release, its edition words) read its tail again
     * for each, which grows with the square of the tags. Here eight times the tags may cost about
     * eight times as much (about five measured, twelve allowed for noise), not sixty four (the old check measured twenty five).
     */
    @Test
    fun `a name with many soft tags is read in time that grows with its length`() {
        val words = listOf("Tamil", "Telugu", "Hindi", "Malayalam", "Kannada", "Uncut", "Complete", "Extended")
        // A word of the title after each tag, so no tag ends it and every one is looked at: the
        // worst case, which descriptive names of creator uploads come close to.
        fun names(tags: Int) = (0 until 2_000).map { i -> "Harbour Notes $i " + List(tags) { words[(it + i) % words.size] + " Part" }.joinToString(" ") + ".mkv" }
        val few = names(4)
        val many = names(32)
        repeat(3) { few.forEach { MediaName.parse(it, maxYear = 2027) }; many.forEach { MediaName.parse(it, maxYear = 2027) } }
        // This thread's CPU time, not the wall clock, and the best of five rounds each: a loaded
        // machine (a build beside the tests) stretches the wall clock of one side more than the other.
        val cpu = java.lang.management.ManagementFactory.getThreadMXBean()
        fun cpuMs(names: List<String>): Long = (1..5).minOf {
            val start = cpu.currentThreadCpuTime
            names.forEach { MediaName.parse(it, maxYear = 2027) }
            (cpu.currentThreadCpuTime - start) / 1_000_000
        }
        val fewMs = cpuMs(few).coerceAtLeast(1)
        val manyMs = cpuMs(many)
        report("MediaName.parse, 2,000 names, best of five, CPU: 4 soft tags $fewMs ms, 32 soft tags $manyMs ms")
        assertTrue("names read in time growing faster than their tags: $fewMs ms against $manyMs ms", manyMs < fewMs * 12)
        assertTrue(many.all { MediaName.parse(it, maxYear = 2027).title.startsWith("Harbour Notes") })
    }
}
