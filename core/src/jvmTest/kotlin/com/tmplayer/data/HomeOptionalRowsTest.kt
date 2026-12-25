package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeOptionalRowsTest {

    private fun video(id: Long, sensitive: Boolean = false) = MediaItem(
        chatId = 1L, messageId = id, fileId = id.toInt(), title = "Clip $id", durationSec = 600,
        sizeBytes = 100L, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(), sensitive = sensitive,
    )

    private fun rows(layout: HomeLayout, unwatched: List<MediaItem>) = HomeRows.build(
        continueWatching = emptyList(), favourites = emptyList(), loaded = emptyMap(), recent = emptyList(),
        autoFill = true, layout = layout, unwatched = unwatched,
    )

    @Test
    fun theRowsStartOff() {
        val layout = HomeLayout.of(null, null, null, null)
        for (key in HomeOrder.OPTIONAL) assertFalse(layout.isOn(key), key)
        assertNull(rows(layout, listOf(video(1))).firstOrNull { it is HomeRow.Unwatched })
    }

    @Test
    fun aRowSwitchedOnHoldsNoSensitiveVideo() {
        val layout = HomeLayout.of(null, null, null, null, added = "unwatched")
        val row = rows(layout, listOf(video(2, sensitive = true), video(1))).filterIsInstance<HomeRow.Unwatched>().single()
        assertEquals(listOf("1:1"), row.entries.map { (it as ShelfEntry.File).item.id })
    }

    @Test
    fun aGarbageStoredValueAddsNothing() {
        val layout = HomeLayout.of(null, null, null, null, added = "continue,,!!,\u0000,carousel," + "x".repeat(10_000))
        assertEquals(emptySet(), layout.added)
    }

    @Test
    fun theSavedHomeKeepsNoUnwatchedRow() {
        val row = HomeRow.Unwatched(listOf(ShelfEntry.File(video(1))))
        val kept = HomeCache.decodeBinary(HomeCache.encodeBinary(HomeCache.Snapshot(loaded = emptyMap(), recent = null, partial = emptySet(), art = emptyMap(), savedAt = 1L, rows = listOf(row))))
        assertEquals(emptyList<HomeRow>(), kept?.rows)
    }

    @Test
    fun editHomeListsThem() {
        val keys = HomeOrder.editorRows(emptyList(), emptyList()).map { it.key }
        assertTrue(keys.containsAll(HomeOrder.OPTIONAL))
    }

    @Test
    fun aHomeWithOnlyAnAddedRowOnIsNotEmpty() {
        val off = HomeLayout(carousel = false, continueWatching = false, recentlyAdded = false, starredRows = false)
        assertTrue(off.allOff)
        assertFalse(off.copy(added = setOf(HomeOrder.WATCH_LATER)).allOff)
    }
}
