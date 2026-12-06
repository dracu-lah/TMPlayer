package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule behind a group report (1.28.x, "Continue watching items appear in Recently added"): a
 * video shown in Continue watching is never also shown in Recently added, unless the viewer turned
 * Continue watching off. Stated over [HomeRows.build] with every shape of data Home gets.
 *
 * The hero carousel on phone and TV Home starts on the video being resumed on purpose (PL-1); that
 * is the carousel, not the Recently added row, and is not tested here.
 */
class HomeContinueNotInRecentTest {

    private var nextId = 1L

    private fun video(chatId: Long, fileName: String, date: Int = nextId.toInt()) = MediaItem(
        chatId = chatId, messageId = nextId++, fileId = 1, title = fileName, sizeBytes = 1, durationSec = 60,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = date, fileName = fileName,
    )

    /** A name part with no digits, so no file is mistaken for an episode. */
    private fun tag(n: Int) = "" + ('a' + n % 26) + ('a' + n / 26 % 26) + ('a' + n / 676 % 26)

    private fun chat(id: Long) = ChatSummary(id, "Chat $id", null, 0, ChatKind.Channel)

    private fun resume(item: MediaItem, updatedAt: Long = 0) = ResumeRecord(
        chatId = item.chatId, messageId = item.messageId, fileId = 1, title = item.title, chatTitle = "",
        sizeBytes = 1, durationSec = 60, positionMs = 10_000, durationMs = 60_000, updatedAt = updatedAt,
    )

    private fun recentIds(rows: List<HomeRow>): List<Long> = rows.filterIsInstance<HomeRow.Recent>().flatMap { row ->
        row.entries.flatMap { entry ->
            when (entry) {
                is ShelfEntry.File -> listOf(entry.item.messageId)
                is ShelfEntry.Show -> emptyList()
            }
        }
    }

    private fun continueIds(rows: List<HomeRow>): List<Long> =
        rows.filterIsInstance<HomeRow.Continue>().flatMap { it.records.map { r -> r.messageId } }

    private fun build(
        continueWatching: List<ResumeRecord>,
        recent: List<MediaItem>?,
        loaded: Map<Long, List<MediaItem>> = emptyMap(),
        chats: List<Long> = listOf(1L, 2L),
        layout: HomeLayout = HomeLayout(),
    ) = HomeRows.build(
        continueWatching = continueWatching,
        favourites = chats.map(::chat),
        loaded = loaded,
        recent = recent,
        layout = layout,
    )

    @Test
    fun `nothing shown in continue is also in recently added`() {
        val started = (1..6).map { video(1 + it % 2L, "Film ${tag(it)} 2020.mp4") }
        val fresh = (1..12).map { video(1 + it % 2L, "New Clip ${tag(it)}.mp4") }
        val rows = build(started.map(::resume), recent = started + fresh, loaded = mapOf(1L to started + fresh, 2L to started + fresh))
        val inContinue = continueIds(rows).toSet()
        assertEquals(started.map { it.messageId }.toSet(), inContinue)
        assertTrue(recentIds(rows).none { it in inContinue })
        assertTrue(recentIds(rows).isNotEmpty())
    }

    @Test
    fun `the same film saved in another chat is still not in recently added`() {
        val original = video(1, "Some Film 2019 1080p.mp4")
        val forwarded = video(2, "Some Film 2019 1080p.mp4")
        val rows = build(listOf(resume(original)), recent = listOf(original, forwarded, video(2, "Other Clip.mp4")))
        assertTrue(recentIds(rows).none { it == original.messageId || it == forwarded.messageId })
    }

    @Test
    fun `with continue watching turned off the started video is back in recently added`() {
        val started = video(1, "Plain Clip.mp4")
        val rows = build(
            listOf(resume(started)),
            recent = listOf(started, video(2, "Another Clip.mp4")),
            layout = HomeLayout(continueWatching = false),
        )
        assertTrue(rows.none { it is HomeRow.Continue })
        assertTrue(started.messageId in recentIds(rows))
    }

    @Test
    fun `empty data builds nothing and does not throw`() {
        assertEquals(emptyList<HomeRow>(), build(emptyList(), recent = emptyList(), chats = emptyList()))
        val rows = build(emptyList(), recent = null)
        assertTrue(rows.none { it is HomeRow.Continue })
    }

    @Test
    fun `a huge account keeps the rule, the shown continue cards stay out of recent`() {
        val started = (1..400).map { video(1 + it % 3L, "Held Film ${tag(it)}.mp4") }
        val others = (1..3000).map { video(1 + it % 3L, "Clip ${tag(it)}.mp4") }
        val records = started.mapIndexed { i, v -> resume(v, updatedAt = (400 - i).toLong()) }
        val rows = build(records, recent = started + others, loaded = mapOf(1L to started + others), chats = listOf(1L, 2L, 3L))
        val shown = continueIds(rows).toSet()
        assertEquals(HomeRows.LIMIT, shown.size)
        assertTrue(recentIds(rows).none { it in shown })
    }

    @Test
    fun `right to left, emoji, zero width and punctuation only names obey the rule too`() {
        val names = listOf("فيلم رائع 2021.mp4", "‏‮תסריט.mp4", "🎬🎬🎬.mp4", "....mp4", "___.mkv", "\u0000\u0001.mp4", "")
        val started = names.map { video(1, it) }
        val rows = build(started.map(::resume), recent = started + video(2, "Fresh.mp4"), loaded = mapOf(1L to started))
        val shown = continueIds(rows).toSet()
        assertTrue(recentIds(rows).none { it in shown })
    }

    @Test
    fun `duplicate records and records for videos Telegram no longer lists do not break the rule`() {
        val started = video(1, "Dupe Film 2018.mp4")
        val gone = video(9, "Gone Film.mp4")
        val rows = build(
            listOf(resume(started), resume(started), resume(gone)),
            recent = listOf(started, video(2, "Fresh.mp4")),
        )
        assertEquals(1, continueIds(rows).count { it == started.messageId })
        assertTrue(started.messageId !in recentIds(rows))
    }
}
