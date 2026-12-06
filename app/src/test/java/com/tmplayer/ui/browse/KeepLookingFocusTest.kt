package com.tmplayer.ui.browse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the remote goes across Keep looking (Mi TV, 2026-12-06: it jumped to the back arrow), and the tiny caption rule. */
class KeepLookingFocusTest {

    private val shelf = (0 until 12).map { "media-$it" }

    @Test
    fun `the first video the reading added takes the remote, wherever the system put it meanwhile`() {
        val before = shelf.take(8).toSet()
        assertEquals("media-8", KeepLookingFocus.landingKey(shelf, from = 8, viewerMoved = false, before = before))
        // Without the keys listed before, the tile at the count listed before.
        assertEquals("media-8", KeepLookingFocus.landingKey(shelf, from = 8, viewerMoved = false))
    }

    @Test
    fun `the first new video is the one after the last listed before, not a video posted on top meanwhile`() {
        val before = shelf.take(8).toSet()
        // A video posted while the pages were read lands on top, the page read lands after media-7.
        val now = listOf("posted") + shelf
        assertEquals("media-8", KeepLookingFocus.landingKey(now, from = 8, viewerMoved = false, before = before))
        // A sort that put a new one first and an old one last: still a new one, never an old one.
        val mixed = listOf("media-9") + shelf.take(8) + listOf("media-8")
        assertEquals("media-8", KeepLookingFocus.landingKey(mixed, from = 8, viewerMoved = false, before = before))
    }

    @Test
    fun `the remote is left alone when the viewer moved it, no press waits, or nothing came`() {
        val before = shelf.take(8).toSet()
        // The viewer pressed an arrow while it read.
        assertNull(KeepLookingFocus.landingKey(shelf, from = 8, viewerMoved = true, before = before))
        // Nothing was added (the episodes read folded into a show listed before).
        assertNull(KeepLookingFocus.landingKey(shelf, from = 12, viewerMoved = false, before = shelf.toSet()))
        assertNull(KeepLookingFocus.landingKey(shelf, from = 12, viewerMoved = false))
        // Garbage: no press, an empty shelf.
        assertNull(KeepLookingFocus.landingKey(shelf, from = -1, viewerMoved = false))
        assertNull(KeepLookingFocus.landingKey(emptyList(), from = 0, viewerMoved = false, before = before))
    }

    @Test
    fun `a press is remembered until it is done, and where the remote was held replaces where it stood`() {
        val focus = KeepLookingFocus()
        assertFalse(focus.pending)
        focus.pressed(40, "media-39", listOf("media-1", "media-39"))
        assertTrue(focus.pending)
        assertEquals(40, focus.from)
        assertEquals("media-39", focus.holder)
        assertEquals(setOf("media-1", "media-39"), focus.before)
        focus.viewerMoved = true
        focus.held("media-1")
        assertTrue(focus.holding)
        assertEquals("media-1", focus.holder)
        focus.done()
        assertFalse(focus.pending)
        assertFalse(focus.viewerMoved)
        assertNull(focus.holder)
        assertTrue(focus.before.isEmpty())
        // A new press starts clean.
        focus.pressed(41, null)
        assertFalse(focus.viewerMoved)
        assertFalse(focus.holding)
    }

    @Test
    fun `a Compact poster's caption holds one fact, the versions, else the year, else the size`() {
        assertEquals("8 versions", tinyPosterFact(copies = 8, size = "8 versions", year = "2005"))
        assertEquals("2005", tinyPosterFact(copies = 1, size = "467 MB", year = "2005"))
        assertEquals("467 MB", tinyPosterFact(copies = 1, size = "467 MB", year = null))
        assertNull(tinyPosterFact(copies = 1, size = "", year = null))
    }
}
