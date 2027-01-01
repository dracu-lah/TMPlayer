package com.tmplayer.ui.browse

import androidx.lifecycle.viewModelScope
import com.tmplayer.data.HomeCache
import com.tmplayer.data.HomeRow
import com.tmplayer.data.MediaItem
import com.tmplayer.data.ShelfEntry
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** When New releases' cards may change under a Home that is up ([HomeViewModel.offerReleases]). */
class HomeReleasesHoldTest {

    private val source = object : HomeSource {
        override suspend fun chatMedia(chatId: Long): List<MediaItem> = emptyList()
        override suspend fun recentMedia(): List<MediaItem> = emptyList()
        override suspend fun mediaItem(chatId: Long, messageId: Long): MediaItem? = null
    }

    @After
    fun tearDown() {
        HomeReleasesHold.held = false
    }

    private fun shelf(range: IntRange) = range.map { n ->
        ShelfEntry.File(
            MediaItem(
                chatId = 7, messageId = n + 1L, fileId = n + 1, title = "Clip $n", sizeBytes = 900_000_000, durationSec = 5_400,
                mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_000, fileName = "Clip $n.mp4",
            ),
        )
    }

    private fun recent() = HomeRow.Recent(shelf(20 until 25), loaded = true, starredOnly = false, chatIds = listOf(7L))

    @Test
    fun `a row is never put into a Home being looked at, and joins once it is left`() {
        val model = HomeViewModel(source)
        model.noteBuiltRows(listOf(recent()))
        val cards = shelf(0 until 5)
        model.offerReleases(cards)
        assertEquals(null, model.releases.value)
        model.shown = false
        assertEquals(cards, model.releases.value)
        // Up already: swapped unless the remote or a finger is on it.
        model.shown = true
        model.noteBuiltRows(listOf(HomeRow.Releases(cards, listOf(7L)), recent()))
        HomeReleasesHold.held = true
        model.offerReleases(shelf(1 until 6))
        assertEquals(cards, model.releases.value)
        HomeReleasesHold.held = false
        model.offerReleases(shelf(2 until 7))
        assertEquals(shelf(2 until 7).map { it.key }, model.releases.value?.map { it.key })
    }

    @Test
    fun `a Home drawn from the cache leads its carousel with the saved row`() {
        val row = HomeRow.Releases(shelf(0 until 5), listOf(7L))
        val drawn = HomeLiveMerge.filterCachedRows(listOf(row, recent()), null, null, null, null)
        assertEquals(row.entries, drawn.filterIsInstance<HomeRow.Recent>().single().lead)
    }

    @Test
    fun `the saved row stands until the library has answered`() {
        val kept = HomeRow.Releases(shelf(0 until 5), listOf(7L))
        val previous = listOf(kept, recent())
        val next = listOf(recent())
        val held = HomeLiveMerge.merge(previous, next, holdReleases = true)
        assertEquals(listOf("new-releases", "recent"), held.rows.map { it.key })
        assertEquals(listOf("recent"), HomeLiveMerge.merge(previous, next).rows.map { it.key })
    }

    @Test
    fun `a saved row is drawn from the start`() {
        val file = java.io.File.createTempFile("home-cache", ".json")
        HomeCache.file = file
        try {
            com.tmplayer.data.ChatGate.set(null)
            com.tmplayer.data.AddedChats.set(com.tmplayer.data.AddedChoice())
            val kept = HomeRow.Releases(shelf(0 until 5), listOf(7L))
            HomeCache.save(
                HomeCache.Snapshot(
                    loaded = emptyMap(), recent = emptyList(), partial = emptySet(), art = emptyMap(),
                    savedAt = System.currentTimeMillis(), rows = listOf(kept, recent()),
                ),
            )
            val model = HomeViewModel(source, cached = true)
            val drawn = model.lastRows.filterIsInstance<HomeRow.Releases>().single()
            assertEquals(kept.entries.map { it.key }, drawn.entries.map { it.key })
            model.viewModelScope.cancel()
        } finally {
            HomeCache.file = null
            file.delete()
        }
    }
}
