package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** A removed or watched place must not come back from the sync file. */
class RemovedPlaceSyncTest {

    private val now = 1_000_000_000_000L
    private val day = 86_400_000L

    private fun place(at: Long) = ResumeRecord(
        chatId = -100L, messageId = 5L, fileId = 1, title = "Harbour.Notes.S01E05.mkv", chatTitle = "Show",
        sizeBytes = 1, durationSec = 2_700, positionMs = 2_376_000L, durationMs = 2_700_000L, updatedAt = at,
    )

    private fun mark(at: Long) = WatchedRecord(
        chatId = -100L, messageId = 5L, fileId = 1, title = "Harbour.Notes.S01E05.mkv", chatTitle = "Show",
        sizeBytes = 1, durationSec = 2_700, watchedAt = at, manual = true,
    )

    @Test
    fun `a removal travels although the last sync never held the place`() {
        val local = SyncDocuments.collect(
            settings = mapOf(SyncDocuments.RESUME_REMOVAL_PREFIX + "-100_5" to now - 1_000),
            watched = emptyMap(), base = SyncBase(), remoteFavourites = emptyMap(), account = 1, now = now, appVersion = "t",
        )
        val merged = SyncDocuments.merge(SyncDocument(account = 1, resume = listOf(place(now - day))), local, now)
        assertEquals(emptyList<ResumeRecord>(), merged.resume)
    }

    @Test
    fun `a place older than the watched mark stays gone, a rewatch stays`() {
        val marked = SyncDocument(account = 1, watched = listOf(mark(now - 1_000)))
        val older = SyncDocument(account = 1, resume = listOf(place(now - day)))
        val merged = SyncDocuments.merge(older, marked, now)
        assertEquals(emptyList<ResumeRecord>(), merged.resume)
        // And the device still holding it lets it go.
        assertEquals(setOf("-100_5"), SyncDocuments.apply(older, merged).resumeOut.keys)
        val rewatch = SyncDocument(account = 1, resume = listOf(place(now)))
        assertEquals(1, SyncDocuments.merge(rewatch, marked, now).resume.size)
    }
}
