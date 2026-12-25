package com.tmplayer.ui.browse

import com.tmplayer.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TickedCopiesTest {

    private fun video(id: Long) = MediaItem(
        chatId = 1, messageId = id, fileId = id.toInt(), title = "Lantern $id", sizeBytes = id * 100L * 1024 * 1024,
        durationSec = 0, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(),
    )

    private val a = video(1)
    private val b = video(2)
    private val folded = b.copy(versions = listOf(b, a))

    @Test
    fun `a ticked video folded into another card stays the one ticked`() {
        val selected = emptyMap<String, MediaItem>().toggled(a)
        assertTrue(selected.ticks(folded))
        assertEquals(listOf(a), selected.values.toList())
    }

    @Test
    fun `unticking a joined card unticks every piece ticked on its own`() {
        val joined = b.copy(pieces = listOf(a, b))
        val pieces = mapOf(a.id to a, b.id to b)
        assertEquals(emptyMap<String, MediaItem>(), pieces.toggled(joined))
    }

    @Test
    fun `unticking the card unticks the copy inside it`() {
        assertEquals(emptyMap<String, MediaItem>(), emptyMap<String, MediaItem>().toggled(a).toggled(folded))
    }
}
