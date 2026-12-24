package com.tmplayer.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GenreFacetTest {

    private fun entry(id: Long) = ShelfEntry.File(
        MediaItem(
            chatId = 1L, messageId = id, fileId = id.toInt(), title = "Clip $id", durationSec = 600, sizeBytes = 100L,
            mimeType = "video/mp4", thumbnailFileId = 0, miniThumbnail = null, date = 1,
        ),
    )

    @Test
    fun aGenreKeepsOnlyTheVideosThatHaveIt() {
        val screened = VideoFaceting.screen(listOf(entry(1), entry(2), entry(3)), VideoFacets(genre = 2), 0, mapOf("1:1" to 4L, "1:2" to 2L))
        assertEquals(listOf("media-1:1"), screened.shown.map { it.key })
        assertEquals(2, screened.hidden)
    }

    @Test
    fun aStoredGarbageGenreReadsAsNone() {
        for (raw in listOf("gen=", "gen=x", "gen=64", "gen=-1", "gen=999999999999")) assertNull(VideoFacets.decode(raw).genre, raw)
        assertEquals(5, VideoFacets.decode(VideoFacets(genre = 5).encode()).genre)
    }
}
