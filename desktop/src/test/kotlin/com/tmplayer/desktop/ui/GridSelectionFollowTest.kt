package com.tmplayer.desktop.ui

import com.tmplayer.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Test

class GridSelectionFollowTest {

    private fun video(id: Long) = MediaItem(
        chatId = 1, messageId = id, fileId = id.toInt(), title = "Lantern $id", sizeBytes = 900L * 1024 * 1024,
        durationSec = 0, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(),
    )

    @Test
    fun `a ticked video folded into a card stays ticked, on that card`() {
        val one = video(1)
        val two = video(2)
        var cards = listOf(one, two)
        val selection = GridSelection { cards.getOrNull(it)?.id }
        selection.toggle(1)
        cards = listOf(one.copy(versions = listOf(one, two)))
        selection.follow(cards)
        assertEquals(setOf(one.id), selection.ids)
    }
}
