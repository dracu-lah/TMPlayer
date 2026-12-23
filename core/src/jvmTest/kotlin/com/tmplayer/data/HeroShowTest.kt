package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The hero's page for a show being watched opens the series page, never the episode's own (sleepy_wolf, 1.29.11). */
class HeroShowTest {
    private var nextId = 1L

    private fun video(name: String, chatId: Long = 7): MediaItem = nextId++.let { id ->
        MediaItem(
            chatId = chatId, messageId = id, fileId = id.toInt(), title = name, sizeBytes = 900_000_000,
            durationSec = 2_400, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null,
            date = (1000 - id).toInt(), fileName = name,
        )
    }

    private fun resumePick(item: MediaItem) = FeaturedPick(ShelfEntry.File(item))

    private fun recent(vararg items: MediaItem) = listOf(HomeRow.Recent(entries = SeriesShelf.arrange(items.toList()), loaded = true))

    private fun Series.holds(item: MediaItem) = episodes.any { episode -> episode.copies.any { it.id == item.id } }

    @Test
    fun `an episode being watched that the rows no longer hold joins the show the rows do`() {
        val watched = video("Harbour.Lights.S03E14.1080p.mkv")
        val rows = recent(video("Harbour.Lights.S03E21.1080p.mkv"), video("Harbour.Lights.S03E22.1080p.mkv"))
        val show = assertNotNull(HomeFeatured.showOf(resumePick(watched), rows) { emptyList() })
        assertEquals(3, show.episodeCount)
        assertEquals(true, show.holds(watched))
    }

    @Test
    fun `a row holding one episode of the show still gives the series page`() {
        val watched = video("Harbour.Lights.S03E14.1080p.mkv")
        val rows = recent(video("Harbour.Lights.S03E22.1080p.mkv"), video("Other.Video.2019.1080p.mkv"))
        val show = assertNotNull(HomeFeatured.showOf(resumePick(watched), rows) { emptyList() })
        assertEquals(true, show.holds(watched))
    }

    @Test
    fun `an episode only in Continue watching takes the episodes read elsewhere, or stands as a show of one`() {
        val watched = video("Harbour.Lights.S03E14.1080p.mkv")
        val other = video("Harbour.Lights.S03E15.1080p.mkv")
        assertEquals(2, HomeFeatured.showOf(resumePick(watched), emptyList()) { listOf(other) }?.episodeCount)
        val alone = assertNotNull(HomeFeatured.showOf(resumePick(watched), emptyList()) { emptyList() })
        assertEquals(listOf(3), alone.seasons.map { it.number })
        assertEquals(listOf(14), alone.episodes.map { it.episode })
        assertEquals(SeriesShelf.arrange(listOf(watched, other)).filterIsInstance<ShelfEntry.Show>().single().series.key, alone.key)
    }

    @Test
    fun `the same name in another chat is not mixed in`() {
        val watched = video("Harbour.Lights.S03E14.1080p.mkv")
        val rows = recent(video("Harbour.Lights.S03E21.mkv", chatId = 99), video("Harbour.Lights.S03E22.mkv", chatId = 99))
        assertEquals(1, HomeFeatured.showOf(resumePick(watched), rows) { emptyList() }?.episodeCount)
    }

    @Test
    fun `a whole show's page is itself, and a video that is no episode has no series page`() {
        val rows = recent(video("Harbour.Lights.S01E01.mkv"), video("Harbour.Lights.S01E02.mkv"))
        val entry = rows.single().entries.single() as ShelfEntry.Show
        assertEquals(entry.series, HomeFeatured.showOf(FeaturedPick(entry), rows) { emptyList() })
        assertNull(HomeFeatured.showOf(resumePick(video("Quiet.Harbour.2019.1080p.mkv")), rows) { emptyList() })
    }
}
