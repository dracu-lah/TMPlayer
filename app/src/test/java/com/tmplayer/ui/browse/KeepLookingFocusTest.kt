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
    fun `the first video the reading added takes the remote once it had to be put back`() {
        assertEquals("media-8", KeepLookingFocus.landingKey(shelf, from = 8, holding = true, holder = "media-7", standingOn = "media-7"))
    }

    @Test
    fun `the remote is left alone when it was never lost, was moved, or nothing came`() {
        // Never lost: the button kept it.
        assertNull(KeepLookingFocus.landingKey(shelf, from = 8, holding = false, holder = "media-7", standingOn = "media-7"))
        // The viewer went to another tile while it read.
        assertNull(KeepLookingFocus.landingKey(shelf, from = 8, holding = true, holder = "media-7", standingOn = "media-3"))
        // Nothing was added.
        assertNull(KeepLookingFocus.landingKey(shelf, from = 12, holding = true, holder = "media-7", standingOn = "media-7"))
        // Garbage: no press, an empty shelf.
        assertNull(KeepLookingFocus.landingKey(shelf, from = -1, holding = true, holder = null, standingOn = null))
        assertNull(KeepLookingFocus.landingKey(emptyList(), from = 0, holding = true, holder = null, standingOn = null))
    }

    @Test
    fun `a press is remembered until it is done`() {
        val focus = KeepLookingFocus()
        assertFalse(focus.pending)
        focus.pressed(40, "media-39")
        assertTrue(focus.pending)
        assertEquals(40, focus.from)
        assertEquals("media-39", focus.holder)
        focus.done()
        assertFalse(focus.pending)
        assertNull(focus.holder)
    }

    @Test
    fun `a Compact poster's caption holds one fact, the versions, else the year, else the size`() {
        assertEquals("8 versions", tinyPosterFact(copies = 8, size = "8 versions", year = "2005"))
        assertEquals("2005", tinyPosterFact(copies = 1, size = "467 MB", year = "2005"))
        assertEquals("467 MB", tinyPosterFact(copies = 1, size = "467 MB", year = null))
        assertNull(tinyPosterFact(copies = 1, size = "", year = null))
    }
}
