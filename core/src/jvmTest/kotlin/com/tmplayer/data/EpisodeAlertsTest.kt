package com.tmplayer.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** A new episode far down a busy chat is still announced, and once. */
class EpisodeAlertsTest {

    private fun video(id: Long, title: String) = MediaItem(
        chatId = 1, messageId = id, fileId = id.toInt(), title = title, sizeBytes = 500_000_000L,
        durationSec = 0, mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 0,
    )

    private val shows = EpisodeAlerts.shows(listOf(EpisodeAlerts.Watching(1, "Harbour Notes S01E01.mkv", "Harbour Notes S01E01", null)))

    @Test
    fun `an episode at place 25 of a busy chat is announced, and not told again`() = runBlocking {
        // Newest first: 24 other videos, then the episode, then what was seen before.
        val posts = (130L downTo 101L).map { video(it, if (it == 106L) "Harbour Notes S01E02" else "Clip $it") }
        var page = 0
        val latest = NewestSince.read(105L) { cursors ->
            val items = posts.drop(page * 10).take(10)
            page++
            MediaPage(items, cursors.copy(video = items.last().messageId), page == 3)
        }
        val diff = EpisodeAlerts.diff(listOf(1L), shows, mapOf(1L to 105L), mapOf(1L to latest), emptyMap(), emptySet())
        assertEquals(listOf(106L), diff.found.map { it.item.messageId })
        assertEquals(mapOf(1L to 130L), diff.seen)

        val told = diff.found.map { EpisodeAlerts.toldKey(it.show.key, it.season, it.episode) }.toSet()
        val again = EpisodeAlerts.diff(listOf(1L), shows, mapOf(1L to 105L), mapOf(1L to latest), emptyMap(), told)
        assertEquals(0, again.found.size)
    }
}
