package com.tmplayer.ui.browse

import com.tmplayer.data.HideWatched
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ProgressKeys
import com.tmplayer.data.ShelfEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeLiveMergeTest {

    private fun film(id: Long, name: String) = MediaItem(
        chatId = 1, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 900L * 1024 * 1024, durationSec = 5_400,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = byteArrayOf(1, 2), date = 1_000 - id.toInt(),
        fileName = "$name.2024.1080p.mp4",
    )

    @Test
    fun `a held hero does not revive a copy of a watched film known only by its caption`() {
        // The year stands in the caption alone, and the mark is a bare id: only the videos read say which film it is.
        val watched = film(1, "Night Ferry").copy(fileName = "Night Ferry.mkv", caption = "Night Ferry (2024)")
        val copy = film(2, "Night Ferry").copy(fileName = "Night Ferry.mp4", caption = "Night Ferry (2024)", sizeBytes = 5)
        val kept = ShelfEntry.File(film(3, "Quiet Coast"))
        val hidden = HideWatched.of(emptyList(), emptyList(), setOf(ProgressKeys.of(1, 1))).learning(sequenceOf(watched))
        fun recent(vararg entries: ShelfEntry) = HomeRow.Recent(entries.toList(), loaded = true, starredOnly = true, chatIds = listOf(1L))
        val merged = HomeLiveMerge.merge(previous = listOf(recent(ShelfEntry.File(copy), kept)), next = listOf(recent(kept)), hidden = hidden)
        assertEquals(listOf(kept), (merged.rows.single() as HomeRow.Recent).entries)
    }

    @Test
    fun `a video watched between two builds is gone after the merge, dwell held or not`() {
        val seen = ShelfEntry.File(film(1, "Night Ferry"))
        val kept = ShelfEntry.File(film(2, "Quiet Coast"))
        val hidden = HideWatched.of(emptyList(), emptyList(), setOf(ProgressKeys.of(1, 1)))
        fun recent(vararg entries: ShelfEntry) = HomeRow.Recent(entries.toList(), loaded = true, starredOnly = true, chatIds = listOf(1L))
        fun chat(vararg entries: ShelfEntry) = HomeRow.Chat(1, "Chat", entries.toList(), loaded = true, fetched = 2)
        for (dwell in listOf(true, false)) {
            val merged = HomeLiveMerge.merge(
                previous = listOf(recent(seen, kept), chat(seen, kept)),
                next = listOf(recent(kept), chat(kept)),
                holdHeroDwell = dwell,
                hidden = hidden,
            )
            assertEquals(false, merged.heroDeferred)
            assertEquals(listOf(kept), (merged.rows[0] as HomeRow.Recent).entries)
            assertEquals(listOf(kept), (merged.rows[1] as HomeRow.Chat).entries)
        }
        // A chat row held for a chat that has not answered yet drops it as well.
        val held = HomeLiveMerge.merge(
            previous = listOf(chat(seen, kept)), next = emptyList(), holdUnansweredChats = true, hidden = hidden,
        )
        assertEquals(listOf(kept), (held.rows.single() as HomeRow.Chat).entries)
    }

    @Test
    fun `a video folded into another card does not come back beside it`() {
        val gone = film(1, "Night Ferry")
        val kept = film(2, "Quiet Coast")
        val card = ShelfEntry.File(kept.copy(versions = listOf(kept, gone)))
        fun recent(vararg entries: ShelfEntry) = HomeRow.Recent(entries.toList(), loaded = true, starredOnly = true, chatIds = listOf(1L))
        val merged = HomeLiveMerge.merge(previous = listOf(recent(ShelfEntry.File(gone), ShelfEntry.File(kept))), next = listOf(recent(card)))
        assertEquals(listOf(card), (merged.rows.single() as HomeRow.Recent).entries)
    }

    @Test
    fun `a held hero still draws beside New releases as the build says`() {
        val first = ShelfEntry.File(film(1, "Night Ferry"))
        val second = ShelfEntry.File(film(2, "Quiet Coast"))
        fun recent(beside: List<ShelfEntry>?) =
            HomeRow.Recent(listOf(first, second), loaded = true, starredOnly = true, chatIds = listOf(1L), beside = beside)
        for (dwell in listOf(true, false)) {
            val merged = HomeLiveMerge.merge(previous = listOf(recent(null)), next = listOf(recent(listOf(second))), holdHeroDwell = dwell)
            val row = merged.rows.single() as HomeRow.Recent
            assertEquals(listOf(second), row.drawn)
            assertEquals(listOf(first, second), row.entries)
            assertEquals(false, merged.heroDeferred)
        }
    }

    @Test
    fun `kept New releases cards pass the kids lock and the added chats again`() {
        val entries = (1L..4L).map { ShelfEntry.File(film(it, "Title $it").copy(chatId = if (it == 4L) 2L else 1L)) }
        val rows = listOf<HomeRow>(
            HomeRow.Releases(entries, listOf(1L, 2L)),
            HomeRow.Recent(entries, loaded = true, chatIds = listOf(1L, 2L), beside = entries.takeLast(2)),
        )
        val kept = HomeLiveMerge.filterCachedRows(rows, allowedChats = setOf(1L), addedChats = null, minBytes = null, maxBytes = null)
        assertEquals(entries.take(3), (kept[0] as HomeRow.Releases).entries)
        assertEquals(listOf(entries[2]), (kept[1] as HomeRow.Recent).drawn)
        // Down to one card there is no row, and an 18+ card never comes back.
        val marked = HomeRow.Releases(listOf(entries[0], ShelfEntry.File(film(2, "Marked").copy(sensitive = true))), listOf(1L))
        assertEquals(emptyList<HomeRow>(), HomeLiveMerge.filterCachedRows(listOf(marked), setOf(1L), null, null, null))
    }
}
