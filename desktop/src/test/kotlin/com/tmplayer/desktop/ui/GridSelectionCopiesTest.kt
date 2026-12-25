package com.tmplayer.desktop.ui

import com.tmplayer.data.MediaItem
import com.tmplayer.data.Series
import com.tmplayer.data.SeriesEpisode
import com.tmplayer.data.SeriesPack
import com.tmplayer.data.SeriesSeason
import com.tmplayer.data.heldIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridSelectionCopiesTest {

    private fun video(id: Long) = MediaItem(
        chatId = 1, messageId = id, fileId = id.toInt(), title = "Lantern $id", sizeBytes = id * 100L * 1024 * 1024,
        durationSec = 0, mimeType = "video/x-matroska", thumbnailFileId = 0, miniThumbnail = null, date = id.toInt(),
    )

    private val a = video(1)
    private val b = video(2)

    /** [b]'s card after a new page folded [a] into it. */
    private val folded = b.copy(versions = listOf(b, a))
    private var cards = listOf(a, b)
    private val selection = GridSelection(copiesAt = { cards.getOrNull(it)?.heldIds().orEmpty().toList() }) { cards.getOrNull(it)?.id }

    @Test
    fun `a ticked video folded into another card is acted on as itself`() {
        selection.toggle(0)
        cards = listOf(folded)
        val chosen = tickedItems(cards, selection.ids)
        assertEquals(listOf(a.id), chosen.map { it.id })
        assertEquals(listOf(a.fileId to a.sizeBytes), chosen.map { it.fileId to it.sizeBytes })
        assertTrue(selection.isTicked(folded))
    }

    @Test
    fun `a ticked episode copy and season pack are found in their show`() {
        val pack = video(3)
        val episode = SeriesEpisode(b, season = 1, episode = 1, copies = listOf(b, a))
        val show = Series("lantern", "Lantern", listOf(SeriesSeason(1, listOf(episode))), listOf(SeriesPack(pack, 1)))
        val chosen = tickedItems(emptyList(), setOf(a.id, pack.id), listOf(show))
        assertEquals(listOf(a.id, pack.id), chosen.map { it.id })
    }

    @Test
    fun `a ticked split video survives a missing piece that changes its card's id`() {
        val before = a.copy(pieces = listOf(a))
        val after = b.copy(pieces = listOf(a, b))
        cards = listOf(before)
        selection.toggle(0)
        cards = listOf(after)
        assertTrue(selection.isTicked(after))
        assertEquals(listOf(after.id), tickedItems(cards, selection.ids).map { it.id })
        selection.toggle(0)
        assertEquals(emptySet<String>(), selection.ids)
    }

    @Test
    fun `unticking the card unticks the copy inside it`() {
        selection.toggle(0)
        cards = listOf(folded)
        selection.toggle(0)
        assertEquals(emptySet<String>(), selection.ids)
    }
}
