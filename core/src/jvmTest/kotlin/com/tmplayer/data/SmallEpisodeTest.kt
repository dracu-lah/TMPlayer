package com.tmplayer.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Under the default floor a small episode or a long video is no clip; a picked floor holds. */
class SmallEpisodeTest {

    private val mb = 1024L * 1024

    private fun video(name: String, size: Long, duration: Int) = MediaItem(
        chatId = 7, messageId = 1, fileId = 1, title = name, sizeBytes = size, durationSec = duration,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1, fileName = name,
    )

    private fun shows(item: MediaItem) = SizeFilter.passes(item, SizeFilter.DEFAULT_MIN, SizeFilter.DEFAULT_MAX)

    @After
    fun forget() {
        SizeFilter.minPicked = false
    }

    @Test
    fun `a small episode or a long video shows`() {
        assertTrue(shows(video("Night.Show.S01E05.480p.mp4", 42 * mb, 0)))
        assertTrue(shows(video("Night lesson.mp4", 42 * mb, 8 * 60)))
        assertEquals(0, SizeFilter.shown(listOf(video("Night.Show.S01E05.mp4", 42 * mb, 0)), SizeFilter.DEFAULT_MIN, SizeFilter.DEFAULT_MAX).hidden)
    }

    @Test
    fun `clips, trailers and samples stay hidden`() {
        assertFalse(shows(video("Night clip.mp4", 20 * mb, 60)))
        assertFalse(shows(video("Night Train 2019 Trailer.mp4", 40 * mb, 9 * 60)))
        assertFalse(shows(video("Night.Train.2019.sample.mkv", 40 * mb, 9 * 60)))
        assertFalse(shows(video("Night Train 2019.mp4", 40 * mb, 0)))
    }

    @Test
    fun `a picked floor is strict, the same 50 MB too`() {
        val episode = video("Night.Show.S01E05.mp4", 42 * mb, 30 * 60)
        SizeFilter.readMin(SizeFilter.CLIP_MIN)
        assertFalse(shows(episode))
        SizeFilter.readMin(null)
        assertTrue(shows(episode))
        assertFalse(SizeFilter.passes(episode, 100 * mb, SizeFilter.DEFAULT_MAX))
    }
}
