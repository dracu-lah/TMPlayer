package com.tmplayer.ui.browse

import com.tmplayer.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Test

class WithLocalitiesTest {

    private fun video(message: Long) = MediaItem(
        chatId = 7, messageId = message, fileId = message.toInt(), title = "Clip $message", sizeBytes = 100, durationSec = 60,
        mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1_700_000_000, fileName = "Clip.mp4",
    )

    @Test
    fun `badges go on the list as it is now, a page come in meanwhile kept`() {
        val now = listOf(video(1), video(2), video(3))
        val out = withLocalities(now, mapOf((7L to 1L) to MediaItem.Locality.Cached, (7L to 2L) to MediaItem.Locality.Remote))
        assertEquals(listOf(1L, 2L, 3L), out.map { it.messageId })
        assertEquals(MediaItem.Locality.Cached, out[0].locality)
        assertEquals(now.drop(1), out.drop(1))
    }
}
