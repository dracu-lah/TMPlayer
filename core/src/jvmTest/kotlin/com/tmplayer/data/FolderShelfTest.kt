package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** A folder page's tiles ([FolderFeed.shelf]): arranged as a chat's grid, in the folder's order. */
class FolderShelfTest {

    private fun video(id: Int, chat: Long, name: String) = MediaItem(
        chatId = chat, messageId = id.toLong(), fileId = id, title = name, sizeBytes = 100L * 1024 * 1024 + id,
        durationSec = 600 + id * 100, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null,
        date = 1_000_000 - id, fileName = name,
    )

    /** Newest first: an episode, a film, an older episode from another chat, the film posted again. */
    private val videos = listOf(
        video(1, 1, "Harbour.Notes.S01E03.1080p.mkv"),
        video(2, 2, "Glass Garden 2019 1080p.mkv"),
        video(3, 2, "Harbour.Notes.S01E02.1080p.mkv"),
        video(4, 1, "Harbour.Notes.S01E01.1080p.mkv"),
        video(5, 3, "Glass Garden 2019 720p.mkv").copy(durationSec = 800),
    )

    private fun names(entries: List<ShelfEntry>) = entries.map {
        when (it) {
            is ShelfEntry.Show -> "show:${it.series.episodeCount}"
            is ShelfEntry.File -> "file:${maxOf(1, it.item.versions.size)}"
        }
    }

    @Test
    fun `a show is one tile and a film's copies one, each where its newest was`() {
        assertEquals(listOf("show:3", "file:2"), names(FolderFeed.shelf(videos)))
    }

    @Test
    fun `while searching every episode stands on its own`() {
        assertEquals(listOf("file:1", "file:2", "file:1", "file:1"), names(FolderFeed.shelf(videos, grouping = false)))
    }

    /** A chat grid's rule: a show is unwatched while no episode of it is watched. */
    @Test
    fun `unwatched lists what a chat's Unwatched would`() {
        assertEquals(listOf("file:2"), names(FolderFeed.shelf(videos, unwatched = true) { it.messageId == 1L }))
        assertEquals(listOf("show:3"), names(FolderFeed.shelf(videos, unwatched = true) { it.messageId == 2L }))
    }
}
