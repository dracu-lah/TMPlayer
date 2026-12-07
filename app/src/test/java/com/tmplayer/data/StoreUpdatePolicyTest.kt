package com.tmplayer.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** When and how an update from a store is offered: flexible by default, immediate when it matters, no nagging. */
class StoreUpdatePolicyTest {

    @Test
    fun `flexible unless the update is high priority`() {
        for (priority in 0..3) assertEquals(false, StoreUpdatePolicy.immediate(priority, immediateAllowed = true, flexibleAllowed = true))
        for (priority in 4..5) assertEquals(true, StoreUpdatePolicy.immediate(priority, immediateAllowed = true, flexibleAllowed = true))
    }

    @Test
    fun `the one flow that is allowed is the one used, and none means no offer`() {
        assertEquals(true, StoreUpdatePolicy.immediate(0, immediateAllowed = true, flexibleAllowed = false))
        assertEquals(false, StoreUpdatePolicy.immediate(5, immediateAllowed = false, flexibleAllowed = true))
        assertNull(StoreUpdatePolicy.immediate(5, immediateAllowed = false, flexibleAllowed = false))
    }

    @Test
    fun `garbage priorities do not break the rule`() {
        assertEquals(true, StoreUpdatePolicy.immediate(Int.MAX_VALUE, immediateAllowed = true, flexibleAllowed = true))
        assertEquals(false, StoreUpdatePolicy.immediate(-7, immediateAllowed = true, flexibleAllowed = true))
        assertEquals(false, StoreUpdatePolicy.immediate(Int.MIN_VALUE, immediateAllowed = true, flexibleAllowed = true))
    }

    private fun offer(priority: Int = 0, days: Int? = null, immediate: Boolean = false) =
        StoreOffer(1_290_099, immediate, priority, days)

    @Test
    fun `a release that just reached Play shows the dot but does not open the dialog`() {
        assertFalse(StoreUpdatePolicy.popsUp(offer(days = 0)))
        assertFalse(StoreUpdatePolicy.popsUp(offer(days = null)))
        assertFalse(StoreUpdatePolicy.popsUp(offer(days = StoreUpdatePolicy.POPUP_AFTER_DAYS - 1)))
    }

    @Test
    fun `after a few days, or at once when it matters, the dialog opens by itself`() {
        assertTrue(StoreUpdatePolicy.popsUp(offer(days = StoreUpdatePolicy.POPUP_AFTER_DAYS)))
        assertTrue(StoreUpdatePolicy.popsUp(offer(days = 40)))
        assertTrue(StoreUpdatePolicy.popsUp(offer(priority = StoreUpdatePolicy.POPUP_PRIORITY, days = 0)))
        assertTrue(StoreUpdatePolicy.popsUp(offer(priority = 5, immediate = true)))
    }

    @Test
    fun `only a flexible update can be skipped`() {
        assertTrue(StoreUpdatePolicy.canSkip(offer()))
        assertTrue(StoreUpdatePolicy.canSkip(null))
        assertFalse(StoreUpdatePolicy.canSkip(offer(priority = 5, immediate = true)))
    }

    @Test
    fun `the release carries a name, the Play page and no notes`() {
        val release = StoreUpdatePolicy.releaseFor(1_290_099)
        assertEquals("1.29.0", release.version)
        assertEquals(StoreUpdatePolicy.PLAY_PAGE, release.pageUrl)
        assertTrue(release.notes.isEmpty() && release.changes.isEmpty())
        assertEquals("0", StoreUpdatePolicy.releaseFor(0).version)
        assertEquals("-3", StoreUpdatePolicy.releaseFor(-3).version)
    }
}
