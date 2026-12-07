package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When an empty Home is its answer ([HomeRows.answered], [hasContent]): never while the chats it
 * reads are still out, stalled or not. The Mi TV showed "Nothing to show from your chosen chats
 * yet" for 4 to 5 s before its rows on a slow cold start (2026-12-06): the stall's empty stand-ins
 * built an empty Home, and chosen chats settled Home on the first build whatever had answered.
 */
class HomeSettleTest {

    private fun chat(id: Long) = ChatSummary(id, "Chat $id", null, 0, ChatKind.Channel)

    private fun video(chatId: Long, messageId: Long) = MediaItem(
        chatId = chatId,
        messageId = messageId,
        fileId = 1,
        title = "Holiday $messageId.mp4",
        sizeBytes = 1,
        durationSec = 60,
        mimeType = "video/mp4",
        thumbnailFileId = 0,
        miniThumbnail = null,
        date = messageId.toInt(),
        fileName = "Holiday $messageId.mp4",
    )

    private val chosen = (1L..3L).map(::chat)

    /** Home's build for chosen chats, as rememberHomeRows calls it. */
    private fun build(loaded: Map<Long, List<MediaItem>>, recent: List<MediaItem>?) = HomeRows.build(
        continueWatching = emptyList(), favourites = chosen, loaded = loaded, recent = recent,
        starred = emptySet(), autoFill = true, recentFrom = chosen.map { it.id },
    )

    /** What rememberHomeRows draws: the stall's stand-ins, unless they leave Home empty before an answer. */
    private fun shown(loaded: Map<Long, List<MediaItem>>, recent: List<MediaItem>?, stalled: Boolean): Pair<List<HomeRow>, Boolean> {
        val answered = HomeRows.answered(false, recent != null, chosen.map { it.id }, loaded.keys, chatsKnown = true)
        val standIns = if (stalled) loaded + chosen.filter { it.id !in loaded }.associate { it.id to emptyList() } else loaded
        val rows = HomeRows.buildStalled(stalled, answered) { stand ->
            if (stand) build(standIns, recent ?: emptyList()) else build(loaded, recent)
        }
        return rows to (rows.any { it.hasContent() } || answered)
    }

    @Test
    fun `a slow cold start shows placeholders, never the empty card, until the chats answer`() {
        // Nothing back yet: Recently added holds its place as loading.
        val (start, startSettled) = shown(emptyMap(), null, stalled = false)
        assertEquals(listOf("recent"), start.map { it.key })
        assertFalse(start.single().hasContent())
        assertFalse(startSettled)
        // Four seconds without an answer: the stall must not turn into an empty, settled Home.
        val (stall, stallSettled) = shown(emptyMap(), null, stalled = true)
        assertTrue(stall.isNotEmpty())
        assertFalse(stallSettled)
        // One chat in, with videos: rows, settled.
        val (one, oneSettled) = shown(mapOf(1L to listOf(video(1, 10))), null, stalled = true)
        assertTrue(one.any { it is HomeRow.Recent && it.entries.isNotEmpty() })
        assertTrue(oneSettled)
    }

    @Test
    fun `chats that all answered with nothing are a real empty Home`() {
        val none = chosen.associate { it.id to emptyList<MediaItem>() }
        val (rows, settled) = shown(none, emptyList(), stalled = false)
        assertTrue(rows.isEmpty())
        assertTrue(settled)
    }

    @Test
    fun `a stall with some chats still out and the rest empty keeps waiting`() {
        val (rows, settled) = shown(mapOf(1L to emptyList()), null, stalled = true)
        assertTrue(rows.isNotEmpty())
        assertTrue(rows.none { it.hasContent() })
        assertFalse(settled)
    }

    @Test
    fun `only the chats read at once are waited on`() {
        val many = (1L..5_000L).toList()
        val answered = many.take(HomeRows.CHOSEN_WAIT).toSet()
        assertTrue(HomeRows.answered(false, false, many, answered, chatsKnown = true))
        assertFalse(HomeRows.answered(false, false, many, answered - many[3], chatsKnown = true))
    }

    @Test
    fun `an unknown chat list is no answer, an empty choice is`() {
        assertFalse(HomeRows.answered(false, false, emptyList(), emptySet(), chatsKnown = false))
        assertTrue(HomeRows.answered(false, false, emptyList(), emptySet(), chatsKnown = true))
    }

    @Test
    fun `Home picking its own chats waits on the search across chats`() {
        assertFalse(HomeRows.answered(true, false, listOf(1, 2), setOf(1, 2), chatsKnown = true))
        assertTrue(HomeRows.answered(true, true, emptyList(), emptySet(), chatsKnown = false))
    }

    @Test
    fun `garbage ids do not settle Home or throw`() {
        // Duplicates, negative and huge ids, answers for chats Home never asked.
        val home = listOf(Long.MIN_VALUE, -1L, -1L, 0L, Long.MAX_VALUE)
        assertFalse(HomeRows.answered(false, false, home, setOf(42L, 7L), chatsKnown = true))
        assertTrue(HomeRows.answered(false, false, home, home.toSet(), chatsKnown = true))
    }

    @Test
    fun `placeholders are not content, loaded rows and the none chosen line are`() {
        assertFalse(HomeRow.Recent(emptyList(), loaded = false).hasContent())
        assertFalse(HomeRow.Chat(1, "a", emptyList(), loaded = false).hasContent())
        assertTrue(HomeRow.Recent(emptyList(), loaded = true, noneChosen = true).hasContent())
        assertTrue(HomeRow.Chat(1, "a", emptyList(), loaded = true).hasContent())
        assertTrue(HomeRow.NewEpisodes(emptyList()).hasContent())
    }
}
