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

    private fun build(layout: HomeLayout, home: List<ChatSummary> = chats.take(2), recentFrom: List<Long>? = null, noneChosen: Boolean = false, watchedKeys: Set<String> = emptySet()) =
        HomeRows.build(
            continueWatching = listOf(resume(one)), favourites = home, loaded = loaded, recent = recent,
            recentMinStarred = 1, starred = setOf(1, 2), autoFill = true,
            layout = layout, recentFrom = recentFrom, noneChosen = noneChosen, watchedKeys = watchedKeys,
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
        val keys = HomeRows.watchedKeys(
            listOf(WatchedRecord(seen.chatId, seen.messageId, 1, seen.title, "", 1, 60, 1, true)), emptyList(),
        )
        fun recentIds(layout: HomeLayout) = ids(build(layout, watchedKeys = keys).filterIsInstance<HomeRow.Recent>().single())
        assertTrue(seen.id in recentIds(HomeLayout()))
        assertFalse(seen.id in recentIds(HomeLayout(hideWatched = true)))
        // The carousel reads the same row: carousel on, Recently added off.
        val carousel = build(HomeLayout(hideWatched = true, recentlyAdded = false), watchedKeys = keys).filterIsInstance<HomeRow.Recent>().single()
        assertFalse(seen.id in ids(carousel))
        assertTrue(carousel.entries.isNotEmpty())
        // The chat's own row still shows it.
        assertTrue(seen.id in ids(build(HomeLayout(hideWatched = true), watchedKeys = keys).filterIsInstance<HomeRow.Chat>().first { it.chatId == 1L }))
    }

    @Test
    fun `watched keys come from the Watched list and from a resume point past the watched line`() {
        val a = loaded.getValue(2)[0]
        val b = loaded.getValue(2)[1]
        val done = resume(a).copy(positionMs = 59_000, durationMs = 60_000)
        val part = resume(b)
        assertEquals(setOf(ProgressKeys.of(a.chatId, a.messageId)), HomeRows.watchedKeys(emptyList(), listOf(done, part)))
        assertTrue(HomeRows.watchedKeys(emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun `a watched video picked up again is in progress and is not hidden`() {
        val a = loaded.getValue(2)[0]
        val record = WatchedRecord(a.chatId, a.messageId, 1, a.title, "", 1, 60, 1, true)
        val again = resume(a).copy(positionMs = 20_000, durationMs = 60_000)
        assertTrue(HomeRows.watchedKeys(listOf(record), listOf(again)).isEmpty())
        assertEquals(setOf(ProgressKeys.of(a.chatId, a.messageId)), HomeRows.watchedKeys(listOf(record), emptyList()))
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
