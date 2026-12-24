package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's rows as Settings turns them on and off, and Recently added read from the added chats. */
class HomeLayoutTest {

    private var nextId = 1L

    private fun video(chatId: Long, name: String = "Holiday ${nextId}x.mp4") = MediaItem(
        chatId = chatId, messageId = nextId, fileId = 1, title = name, sizeBytes = 1, durationSec = 60,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = (nextId++).toInt(), fileName = name,
    )

    private fun chat(id: Long) = ChatSummary(id, "Chat $id", null, 0, ChatKind.Channel)

    private fun resume(item: MediaItem) = ResumeRecord(
        chatId = item.chatId, messageId = item.messageId, fileId = 1, title = item.title, chatTitle = "",
        sizeBytes = 1, durationSec = 60, positionMs = 10_000, durationMs = 60_000, updatedAt = 1,
    )

    private fun ids(row: HomeRow): List<String> = when (row) {
        is HomeRow.Chat -> row.entries
        is HomeRow.Recent -> row.entries
        else -> emptyList()
    }.flatMap { entry ->
        when (entry) {
            is ShelfEntry.File -> listOf(entry.item.id)
            is ShelfEntry.Show -> entry.series.episodes.flatMap { it.copies }.map { it.id }
        }
    }

    private val chats = listOf(chat(1), chat(2), chat(3))
    private val one = video(1)
    private val loaded = mapOf(1L to listOf(one, video(1)), 2L to listOf(video(2), video(2)), 3L to listOf(video(3)))
    private val recent = loaded.values.flatten()

    private fun build(layout: HomeLayout, home: List<ChatSummary> = chats.take(2), recentFrom: List<Long>? = null, noneChosen: Boolean = false, hidden: HideWatched = HideWatched.NONE) =
        HomeRows.build(
            continueWatching = listOf(resume(one)), favourites = home, loaded = loaded, recent = recent,
            recentMinStarred = 1, starred = setOf(1, 2), autoFill = true,
            layout = layout, recentFrom = recentFrom, noneChosen = noneChosen, hidden = hidden,
        )

    @Test
    fun `every row on is Home as it was`() {
        val rows = build(HomeLayout())
        assertEquals(listOf("continue", "recent", "chat-1", "chat-2"), rows.map { it.key })
        assertTrue((rows[1] as HomeRow.Recent).asRow)
    }

    @Test
    fun `a row turned off is not built`() {
        assertEquals(listOf("recent", "chat-1", "chat-2"), build(HomeLayout(continueWatching = false)).map { it.key })
        assertEquals(listOf("continue", "recent"), build(HomeLayout(starredRows = false)).map { it.key })
        // Recently added and the carousel both off: no Recently added at all.
        assertEquals(listOf("continue", "chat-1", "chat-2"), build(HomeLayout(recentlyAdded = false, carousel = false)).map { it.key })
        assertTrue(build(HomeLayout(false, false, false, false)).isEmpty())
        assertTrue(HomeLayout(false, false, false, false).allOff)
    }

    @Test
    fun `the row off with the carousel on is kept for the carousel and not drawn`() {
        val recent = build(HomeLayout(recentlyAdded = false)).filterIsInstance<HomeRow.Recent>().single()
        assertFalse(recent.asRow)
        assertTrue(recent.entries.isNotEmpty())
    }

    @Test
    fun `Continue watching off leaves the video part way through in its chat's row`() {
        val on = build(HomeLayout()).filterIsInstance<HomeRow.Chat>().first { it.chatId == 1L }
        assertFalse(one.id in ids(on))
        val off = build(HomeLayout(continueWatching = false)).filterIsInstance<HomeRow.Chat>().first { it.chatId == 1L }
        assertTrue(one.id in ids(off))
    }

    @Test
    fun `added chats feed Recently added alone`() {
        val rows = build(HomeLayout(), home = listOf(chat(3)) + chats.take(2), recentFrom = listOf(3))
        val recentRow = rows.filterIsInstance<HomeRow.Recent>().single()
        assertTrue(recentRow.entries.isNotEmpty())
        assertTrue(recentRow.entries.all { it is ShelfEntry.File && it.item.chatId == 3L })
        assertEquals(listOf(3L), recentRow.chatIds)
        // The starred chats keep their rows; the added one, not starred, has none.
        assertEquals(listOf(1L, 2L), rows.filterIsInstance<HomeRow.Chat>().map { it.chatId })
    }

    @Test
    fun `added chats draw Recently added from their own videos before the search across chats answers`() {
        // A cached Home on a slow TV (Mi TV, 2026-12-07): the chats' rows are in, the search is not.
        fun recentRow(recent: List<MediaItem>?, loaded: Map<Long, List<MediaItem>>) = HomeRows.build(
            continueWatching = emptyList(), favourites = listOf(chat(3)), loaded = loaded, recent = recent,
            recentMinStarred = 1, starred = emptySet(), autoFill = true, recentFrom = listOf(3),
        ).filterIsInstance<HomeRow.Recent>().single()
        val drawn = recentRow(recent = null, loaded = loaded)
        assertTrue(drawn.loaded)
        assertEquals(loaded.getValue(3).map { it.id }, ids(drawn))
        // Nothing of the chats in yet, and no search: still loading, never an empty Home.
        assertFalse(recentRow(recent = null, loaded = mapOf(3L to emptyList())).loaded)
        // Home picking its own chats still waits for the search: it is what picks them.
        val own = HomeRows.build(
            continueWatching = emptyList(), favourites = chats, loaded = loaded, recent = null,
            recentMinStarred = 1, starred = setOf(1, 2), autoFill = true,
        ).filterIsInstance<HomeRow.Recent>().single()
        assertFalse(own.loaded)
    }

    @Test
    fun `none added says so in the row's place`() {
        val layout = HomeLayout()
        val recentRow = build(layout, recentFrom = emptyList(), noneChosen = true).filterIsInstance<HomeRow.Recent>().single()
        assertTrue(recentRow.noneChosen)
        assertTrue(recentRow.loaded)
        assertFalse(recentRow.hasMore)
        // Added chats not in the list yet (it is on its way): loading, not the line.
        val waiting = build(layout, recentFrom = emptyList()).filterIsInstance<HomeRow.Recent>().single()
        assertFalse(waiting.loaded)
        assertFalse(waiting.noneChosen)
    }

    @Test
    fun `added chats that were left are skipped, and the list is bounded`() {
        assertEquals(listOf(1L, 3L), HomeLayout.chosenChats(chats, setOf(3, 1, 99)).map { it.id })
        assertTrue(HomeLayout.chosenChats(chats, emptySet()).isEmpty())
        val many = (1L..3_000L).map { chat(it) }
        assertEquals(HomeLayout.CHOSEN_MAX, HomeLayout.chosenChats(many, many.mapTo(HashSet()) { it.id }).size)
    }

    @Test
    fun `Hide watched takes a watched video out of Recently added and the carousel, off keeps it`() {
        val seen = loaded.getValue(1)[1]
        val keys = HideWatched.of(
            listOf(WatchedRecord(seen.chatId, seen.messageId, 1, seen.title, "", 1, 60, 1, true)), emptyList(),
        )
        fun recentIds(layout: HomeLayout) = ids(build(layout, hidden = keys).filterIsInstance<HomeRow.Recent>().single())
        assertTrue(seen.id in recentIds(HomeLayout()))
        assertFalse(seen.id in recentIds(HomeLayout(hideWatched = true)))
        // The carousel reads the same row: carousel on, Recently added off.
        val carousel = build(HomeLayout(hideWatched = true, recentlyAdded = false), hidden = keys).filterIsInstance<HomeRow.Recent>().single()
        assertFalse(seen.id in ids(carousel))
        assertTrue(carousel.entries.isNotEmpty())
        // A starred chat's row drops it too, and shows it with the switch off.
        fun chatIds(layout: HomeLayout) = build(layout, hidden = keys).filterIsInstance<HomeRow.Chat>().filter { it.chatId == 1L }.flatMap(::ids)
        assertFalse(seen.id in chatIds(HomeLayout(hideWatched = true)))
        assertTrue(seen.id in chatIds(HomeLayout()))
    }

    @Test
    fun `watched keys come from the Watched list and from a resume point past the watched line`() {
        val a = loaded.getValue(2)[0]
        val b = loaded.getValue(2)[1]
        val done = resume(a).copy(positionMs = 59_000, durationMs = 60_000)
        val part = resume(b)
        assertEquals(setOf(ProgressKeys.of(a.chatId, a.messageId)), HideWatched.of(emptyList(), listOf(done, part)).keys)
        assertEquals(HideWatched.NONE, HideWatched.of(emptyList(), emptyList()))
    }

    @Test
    fun `a watched video picked up again is in progress and is not hidden`() {
        val a = loaded.getValue(2)[0]
        val record = WatchedRecord(a.chatId, a.messageId, 1, a.title, "", 1, 60, 1, true)
        val again = resume(a).copy(positionMs = 20_000, durationMs = 60_000)
        assertTrue(HideWatched.of(listOf(record), listOf(again)).keys.isEmpty())
        assertEquals(setOf(ProgressKeys.of(a.chatId, a.messageId)), HideWatched.of(listOf(record), emptyList()).keys)
    }

    private fun mark(item: MediaItem, fileName: String? = item.fileName, title: String = item.title) =
        WatchedRecord(item.chatId, item.messageId, 1, title, "", 1, 60, 1, true, fileName)

    private fun rowsWith(videos: Map<Long, List<MediaItem>>, hidden: HideWatched, resume: List<ResumeRecord> = emptyList()) =
        HomeRows.build(
            continueWatching = resume, favourites = chats.take(2), loaded = videos, recent = videos.values.flatten(),
            recentMinStarred = 1, starred = setOf(1, 2), autoFill = true, layout = HomeLayout(hideWatched = true), hidden = hidden,
        )

    private fun shownIds(rows: List<HomeRow>) = rows.filterNot { it is HomeRow.Continue }.flatMap(::ids).toSet()

    @Test
    fun `a watched film leaves no copy of itself in any chat`() {
        val best = video(1, "Quiet.Coast.2021.1080p.mkv")
        val small = video(1, "Quiet.Coast.2021.720p.mkv")
        val other = video(2, "Quiet Coast (2021) 480p.mp4")
        val kept = video(2, "Night.Ferry.2020.mkv")
        val videos = mapOf(1L to listOf(best, small), 2L to listOf(other, kept))
        for (hidden in listOf(
            HideWatched.of(listOf(mark(best)), emptyList()),
            // An old mark with no file name, and one with a bare id (the web).
            HideWatched.of(listOf(mark(best, fileName = null, title = "Quiet Coast 2021")), emptyList()),
            HideWatched.of(emptyList(), emptyList(), setOf(ProgressKeys.of(best.chatId, best.messageId))),
        )) assertEquals(setOf(kept.id), shownIds(rowsWith(videos, hidden.learning(videos.values.asSequence().flatten()))))
    }

    @Test
    fun `a film begun again in another copy is not hidden by its watched copy`() {
        val best = video(1, "Quiet.Coast.2021.1080p.mkv")
        val small = video(2, "Quiet.Coast.2021.720p.mkv")
        val again = resume(small).copy(fileName = small.fileName)
        val hidden = HideWatched.of(listOf(mark(best)), listOf(again))
        assertFalse(hidden.hides(small))
        // The folded tile (and so the watched copy too) stays with Continue watching off.
        assertFalse(hidden.hides(best))
        assertFalse(hidden.hides(best.copy(versions = listOf(best, small))))
        val rows = HomeRows.build(
            continueWatching = listOf(again), favourites = chats.take(2), loaded = mapOf(1L to listOf(best), 2L to listOf(small)),
            recent = listOf(best, small), recentMinStarred = 1, starred = setOf(1, 2), autoFill = true,
            layout = HomeLayout(hideWatched = true, continueWatching = false), hidden = hidden,
        )
        assertTrue(rows.any { it.hasContent() })
    }

    @Test
    fun `a named list's Home row leaves out what was watched, and goes when nothing is left`() {
        val watched = video(1, "Quiet.Coast.2021.1080p.mkv")
        val kept = video(2, "Night.Ferry.2020.mkv")
        fun line(item: MediaItem) = WatchLaterRecord(
            item.chatId, item.messageId, 1, item.title, item.fileName, "", 1, 60, "video/x-matroska", 1,
        )
        fun list(id: String, vararg items: MediaItem) = VisibleList(ListInfo(id, id, 1), items.map(::line))
        fun rows(layout: HomeLayout) = HomeRows.build(
            continueWatching = emptyList(), favourites = emptyList(), loaded = emptyMap(), recent = null,
            layout = layout, lists = listOf(list("mixed", watched, kept), list("done", watched)),
            hidden = HideWatched.of(listOf(mark(watched)), emptyList()),
        ).filterIsInstance<HomeRow.Listed>()
        val shown = rows(HomeLayout(hideWatched = true))
        assertEquals(listOf("mixed"), shown.map { it.listId })
        assertEquals(listOf(kept.messageId), shown.single().records.map { it.messageId })
        assertEquals(listOf("mixed", "done"), rows(HomeLayout()).map { it.listId })
    }

    @Test
    fun `a name that says neither year nor episode hides only itself`() {
        val a = video(1, "Lecture.mp4")
        // Another size: the same name and size would be one file, forwarded.
        val b = video(2, "Lecture.mp4").copy(sizeBytes = 2)
        assertEquals(setOf(b.id), shownIds(rowsWith(mapOf(1L to listOf(a), 2L to listOf(b)), HideWatched.of(listOf(mark(a)), emptyList()))))
    }

    @Test
    fun `a show stays whole while one episode is unwatched, and goes when none is`() {
        val one = video(1, "Harbour.Notes.S01E01.mkv")
        val two = video(1, "Harbour.Notes.S01E02.mkv")
        val videos = mapOf(1L to listOf(one, two))
        val some = shownIds(rowsWith(videos, HideWatched.of(listOf(mark(one)), emptyList())))
        assertEquals(setOf(one.id, two.id), some)
        assertTrue(rowsWith(videos, HideWatched.of(listOf(mark(one), mark(two)), emptyList())).none { it.hasContent() })
    }

    @Test
    fun `everything watched leaves no row and no empty carousel, and many marks and garbage names are read`() {
        val videos = mapOf(1L to listOf(video(1, "Night.Ferry.2020.mkv")), 2L to emptyList())
        val marks = videos.getValue(1).map { mark(it) } +
            (1L..5_000L).map { WatchedRecord(9, it, 1, "\u0000 )( $it", "", 1, 60, 1, true, if (it % 2 == 0L) "" else null) }
        val rows = rowsWith(videos, HideWatched.of(marks, emptyList()))
        assertTrue(rows.none { it is HomeRow.Recent || it is HomeRow.Chat })
    }

    @Test
    fun `an old stored layout reads Hide watched off`() {
        assertFalse(HomeLayout.of(true, true, true, true, order = null).hideWatched)
        assertFalse(HomeLayout.of(false, null, null, null).hideWatched)
        assertTrue(HomeLayout.of(null, null, null, null, hideWatched = true).hideWatched)
    }

    @Test
    fun `values not stored read as the defaults`() {
        assertEquals(HomeLayout(), HomeLayout.of(null, null, null, null))
        assertEquals(HomeLayout(carousel = false), HomeLayout.of(false, null, null, null))
    }
}
