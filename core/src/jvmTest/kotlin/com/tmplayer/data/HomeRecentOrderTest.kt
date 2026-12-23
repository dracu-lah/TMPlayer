package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Home's Recently added over two chosen chats against the chats' own lists (issue 44, point 1).
 *
 * A chat's list is read three searches at a time ([PageHorizon]); Home reads each chosen chat that
 * way, and also asks Telegram once for the newest videos and the newest documents of the whole
 * account ([ChatRepository.recentMedia]), whose two answers reach back very unevenly. The row must
 * list, for each chat, that chat's own newest videos in order, and never a video of a chat above
 * a newer one of the same chat (what the reporter saw: some new, some very old in between, new
 * ones missing).
 */
class HomeRecentOrderTest {

    @After
    fun forget() = VideoCorrections.set(emptyMap())

    private enum class Kind { Video, Document, Animation }

    private class Msg(val kind: Kind, val id: Long, val date: Int, val item: MediaItem?)

    private val mb = 1024L * 1024
    private val vault = 1L
    private val lounge = 2L
    private val flood = 3L

    private var seq = 0

    private fun file(chat: Long, id: Long, date: Int, name: String, size: Long, mime: String) = MediaItem(
        chatId = chat, messageId = id, fileId = 1_000 + seq++, title = name, sizeBytes = size, durationSec = 0, mimeType = mime,
        thumbnailFileId = 0, miniThumbnail = null, date = date, fileName = name,
    )

    /**
     * One chat's posts, newest first, [every] seconds apart. [kind] decides what the n-th post is:
     * a document that is no video (PDF, archive), a video, a video posted as a file, a part of a
     * cut video, a clip too small to show.
     */
    private fun posts(chat: Long, count: Int, every: Int, kind: (Int) -> String?): List<Msg> {
        val top = 1_700_000_000
        return (1..count).map { n ->
            val id = (count - n + 1).toLong() * 1_048_576
            val date = top - (n - 1) * every
            val name = kind(n)
            when {
                name == null -> Msg(Kind.Document, id, date, null)
                name.startsWith("v:") -> Msg(Kind.Video, id, date, file(chat, id, date, name.drop(2), 900 * mb, "video/mp4"))
                name.startsWith("tiny:") -> Msg(Kind.Video, id, date, file(chat, id, date, name.drop(5), 4 * mb, "video/mp4"))
                else -> Msg(Kind.Document, id, date, file(chat, id, date, name, if (".00" in name) 3_900 * mb else 2_000 * mb, "application/octet-stream"))
            }
        }
    }

    /** A vault: films posted as files among PDFs, and cut videos in parts, now and then a video. */
    private val vaultPosts = posts(vault, 1_400, every = 2 * 3600) { n ->
        when {
            n % 41 in 10..15 -> "Midnight.Orchard.${2000 + n / 41}.2160p.WEB-DL.HEVC.mkv.%03d".format(n % 41 - 9)
            n % 9 == 0 -> "v:Harbour.Lights.${1980 + n % 40}.1080p.mp4"
            n % 4 == 0 -> "Salt.Road.${1960 + n % 60}.1080p.BluRay.x264.mkv"
            else -> null
        }
    }

    /** A lounge that posts videos as videos, several a day, and the odd trailer. */
    private val loungePosts = posts(lounge, 900, every = 25 * 60) { n ->
        when {
            n % 17 == 0 -> "tiny:Trailer.$n.mp4"
            n % 3 == 0 -> "v:Paper.Kites.${1970 + n % 50}.720p.WEB.mp4"
            n % 5 == 0 -> "Ember.Hill.${1950 + n % 70}.1080p.mkv"
            else -> null
        }
    }

    /** A busy chat the viewer did not choose: videos every minute, which flood the account-wide video search. */
    private val floodPosts = posts(flood, 3_000, every = 60) { n -> "v:Static.$n.480p.mp4" }

    private val chats = mapOf(vault to vaultPosts, lounge to loungePosts, flood to floodPosts)

    // ---- what Telegram answers ----------------------------------------------------------------

    private fun readFrom(messages: List<Msg>, kind: Kind, from: Long, limit: Int): PageHorizon.Read {
        val matching = messages.filter { it.kind == kind }.filter { from == 0L || it.id <= from }
        val page = matching.take(limit)
        val more = matching.size > limit
        val next = if (more) page.last().id else 0L
        return PageHorizon.Read(page.mapNotNull { it.item }, next, done = !more)
    }

    /** Home's read of one chat ([HomeReads.read]): up to two pages of 50 a search, stopping at 20, each page settled by [PageHorizon]. */
    private fun homeRead(messages: List<Msg>): List<MediaItem> {
        var c = MediaCursors()
        val got = ArrayList<MediaItem>()
        var count = 0
        repeat(2) {
            val lanes = listOf(
                PageHorizon.Lane(c.video, c.videoDone), PageHorizon.Lane(c.document, c.documentDone), PageHorizon.Lane(c.animation, c.animationDone),
            )
            val asked = PageHorizon.toAsk(lanes)
            val reads = Kind.entries.mapIndexed { i, kind -> if (asked[i]) readFrom(messages, kind, lanes[i].next, 50) else null }
            val settled = PageHorizon.settle(lanes, asked, reads)
            got += settled.items
            count += settled.items.size
            c = c.copy(
                video = settled.lanes[0].next, document = settled.lanes[1].next, animation = settled.lanes[2].next,
                videoDone = settled.lanes[0].done, documentDone = settled.lanes[1].done, animationDone = settled.lanes[2].done,
            )
            if (c.allDone || count >= 20) return got.filterNot { it.sizeBytes < 50 * mb }
        }
        return got.filterNot { it.sizeBytes < 50 * mb }
    }

    /**
     * [ChatRepository.recentMedia]: one search for the newest videos and one for the newest
     * documents of the whole account, [limit] messages each, then the videos in them. [settled]
     * keeps only what both searches were read back past, as the repository does for chosen chats.
     */
    private fun accountSearch(limit: Int, settled: Boolean = true): List<MediaItem> {
        val found = listOf(Kind.Video, Kind.Document).map { kind ->
            val all = chats.values.flatMap { m -> m.filter { it.kind == kind } }.sortedByDescending { it.date }
            all.take(limit) to (all.size > limit)
        }
        val horizon = if (settled) RecentHorizon.horizon(found.map { (page, more) -> RecentHorizon.Answer(page.map { it.date }, more) }) else null
        return found.flatMap { it.first }.filter { RecentHorizon.settled(it.date, horizon) }.mapNotNull { it.item }.filterNot { it.sizeBytes < 50 * mb }
    }

    // ---- the chats' own lists -----------------------------------------------------------------

    private fun ownList(chat: Long): List<MediaItem> {
        val all = chats.getValue(chat).mapNotNull { it.item }.filterNot { it.sizeBytes < 50 * mb }
        return SeriesShelf.arrange(all).filterIsInstance<ShelfEntry.File>().map { it.item }
            .sortedWith(compareByDescending<MediaItem> { it.date }.thenByDescending { it.messageId })
    }

    private fun rowOf(loaded: Map<Long, List<MediaItem>>, recent: List<MediaItem>?): List<MediaItem> {
        val chosen = listOf(vault, lounge).map { ChatSummary(it, "Chat $it", null, 0, ChatKind.Channel) }
        val rows = HomeRows.build(
            continueWatching = emptyList(), favourites = chosen, loaded = loaded, recent = recent,
            starred = emptySet(), autoFill = true, recentFrom = chosen.map { it.id },
        )
        val row = rows.filterIsInstance<HomeRow.Recent>().single()
        return row.entries.filterIsInstance<ShelfEntry.File>().map { it.item }
    }

    private fun check(label: String, shown: List<MediaItem>, mayWait: Boolean = false) {
        // A row with nothing it can order yet waits as a placeholder: better than a wrong order.
        assertTrue("$label: row is empty", mayWait || shown.isNotEmpty())
        // Newest first overall.
        assertEquals("$label: newest first", shown.map { it.date }.sortedDescending(), shown.map { it.date })
        // Each chat's tiles are that chat's own newest, none skipped, none older put ahead.
        for (chat in listOf(vault, lounge)) {
            val mine = shown.filter { it.chatId == chat }
            val own = ownList(chat).take(mine.size)
            assertEquals("$label: chat $chat tiles are its own newest, in order", own.map { it.messageId }, mine.map { it.messageId })
        }
    }

    // ---- tests --------------------------------------------------------------------------------

    @Test
    fun `settled rows over two chats are the chats own newest`() {
        val loaded = listOf(vault, lounge).associateWith { homeRead(chats.getValue(it)) }
        check("loaded and the account search", rowOf(loaded, accountSearch(40)))
        check("loaded alone", rowOf(loaded, emptyList()))
    }

    @Test
    fun `an unsettled account search is what listed old documents among newer videos`() {
        val failed = runCatching { check("unsettled", rowOf(emptyMap(), accountSearch(40, settled = false))) }.exceptionOrNull()
        assertTrue("the uneven search depth must show without the horizon", failed is AssertionError)
    }

    @Test
    fun `the account search alone over two chats is the chats own newest`() {
        check("account search before the chats are read", rowOf(emptyMap(), accountSearch(40)), mayWait = true)
    }

    @Test
    fun `one chat read and the other not yet`() {
        val loaded = mapOf(vault to homeRead(vaultPosts))
        check("vault read only", rowOf(loaded, accountSearch(40)))
    }

    // ---- chats read to different depths --------------------------------------------------------

    private val words = listOf("Amber", "Birch", "Cedar", "Delta", "Ember", "Fjord", "Grove", "Heron", "Iris", "Juniper")

    /** A film of its own: no two names differ by a number alone, so none reads as an episode. */
    private fun film(n: Int) = "v:${words[n % 10]}.${words[(n / 10) % 10]}.${words[(n / 100) % 10]}.2001.1080p.mp4"

    /** A chat that posted a season this morning, films before it, and another with a film every five hours. */
    private val binge = posts(vault, 200, every = 600) { n -> if (n <= 60) "v:Harbour.Watch.S01E%02d.720p.mp4".format(n) else film(n + 500) }
    private val steady = posts(lounge, 100, every = 5 * 3600) { n -> film(n) }

    private fun recentRow(loaded: Map<Long, List<MediaItem>>, partial: Set<Long>): List<ShelfEntry> {
        val chosen = listOf(vault, lounge).map { ChatSummary(it, "Chat $it", null, 0, ChatKind.Channel) }
        val rows = HomeRows.build(
            continueWatching = emptyList(), favourites = chosen, loaded = loaded, recent = emptyList(), partial = partial,
            starred = emptySet(), autoFill = true, recentFrom = chosen.map { it.id },
        )
        return rows.filterIsInstance<HomeRow.Recent>().single().entries
    }

    /** No video of either chat that is newer than the oldest one drawn is left out of the row. */
    private fun checkNoHole(shown: List<ShelfEntry>, chatsPosted: List<List<Msg>>) {
        val covered = shown.flatMap { entry ->
            when (entry) {
                is ShelfEntry.File -> listOf(entry.item)
                is ShelfEntry.Show -> entry.series.episodes.flatMap { it.copies }
            }
        }.map { it.id }.toSet()
        val oldest = shown.filterIsInstance<ShelfEntry.File>().minOfOrNull { it.item.date } ?: return
        val missing = chatsPosted.flatten().mapNotNull { it.item }.filter { it.date > oldest && it.id !in covered }
        assertEquals("newer videos left out above the oldest one shown", emptyList<String>(), missing.map { it.fileName }.take(5))
    }

    /** Issue 44 again: a season folds to one tile, and the other chat's old films stood where this one's unread ones belong. */
    @Test
    fun `a chat read a short way back holds the other chats older videos back`() {
        val loaded = mapOf(vault to homeRead(binge), lounge to homeRead(steady))
        val shown = recentRow(loaded, partial = setOf(vault, lounge))
        assertTrue("row is empty", shown.isNotEmpty())
        checkNoHole(shown, listOf(binge, steady))
    }

    @Test
    fun `a chat read to its end holds nothing back`() {
        val short = posts(vault, 3, every = 60) { n -> film(n + 900) }
        val shown = recentRow(mapOf(vault to homeRead(short), lounge to homeRead(steady)), partial = setOf(lounge))
        assertEquals(HomeRows.LIMIT, shown.size)
    }

    /** A cut video's older pieces are searched for past the read ([HomeViewModel]): they do not count as read depth. */
    @Test
    fun `an old piece of a cut video does not count as how far the chat was read`() {
        val read = homeRead(binge)
        val piece = file(vault, 1L, read.last().date - 900 * 3600, "Old.Reel.2001.1080p.mkv.001", 2_000 * mb, "application/octet-stream")
        val shown = recentRow(mapOf(vault to read + piece, lounge to homeRead(steady)), partial = setOf(vault, lounge))
        checkNoHole(shown.filterNot { it is ShelfEntry.File && it.item.fileName.startsWith("Old.Reel") }, listOf(binge, steady))
    }

    /** A copy posted again (forwarded, another quality) is the newest post: the tile stands where it stands. */
    @Test
    fun `copies of one film stand where the newest of them was posted`() {
        val posted = posts(vault, 3, every = 3600) { n -> listOf("v:Salt.Road.1999.720p.mp4", "v:Paper.Kites.2001.1080p.mp4", "v:Salt.Road.1999.2160p.mp4")[n - 1] }
        val items = posted.mapNotNull { it.item }
        val shown = recentRow(mapOf(vault to items, lounge to emptyList()), partial = emptySet()).map { (it as ShelfEntry.File).item }
        assertEquals(2, shown.size)
        assertEquals(setOf(items[0].id, items[2].id), shown[0].versions.map { it.id }.toSet())
        assertEquals(items[1].id, shown[1].id)
    }

    @Test
    fun `the horizon is the newest of the full searches oldest dates`() {
        val videos = RecentHorizon.Answer(listOf(900, 880, 860), more = true)
        val documents = RecentHorizon.Answer(listOf(500, 400, 300), more = true)
        assertEquals(860, RecentHorizon.horizon(listOf(videos, documents)))
        assertTrue(RecentHorizon.settled(861, 860))
        assertTrue(!RecentHorizon.settled(860, 860))
        assertTrue(!RecentHorizon.settled(500, 860))
    }

    @Test
    fun `a search that ran out holds nothing back, and no search with more means no horizon`() {
        val ranOut = RecentHorizon.Answer(listOf(900, 880), more = false)
        val documents = RecentHorizon.Answer(listOf(500, 400, 300), more = true)
        assertEquals(300, RecentHorizon.horizon(listOf(ranOut, documents)))
        assertEquals(null, RecentHorizon.horizon(listOf(ranOut, RecentHorizon.Answer(emptyList(), more = false))))
        // A failed or empty answer that claims more has no date to hold anything back with.
        assertEquals(null, RecentHorizon.horizon(listOf(RecentHorizon.Answer(emptyList(), more = true))))
        assertEquals(null, RecentHorizon.horizon(emptyList()))
        assertTrue(RecentHorizon.settled(Int.MIN_VALUE, null))
    }
}
