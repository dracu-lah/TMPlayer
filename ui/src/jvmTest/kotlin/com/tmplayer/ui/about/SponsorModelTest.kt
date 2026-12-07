package com.tmplayer.ui.about

import com.tmplayer.data.SponsorPrompt
import com.tmplayer.data.SponsorState
import com.tmplayer.data.SupporterBilling
import com.tmplayer.data.SupporterStep
import com.tmplayer.i18n.Translator
import com.tmplayer.ui.components.ClayArtMotion
import com.tmplayer.ui.components.ClayHold
import com.tmplayer.ui.components.ClayMotion
import com.tmplayer.ui.components.ToastTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sponsor sheet's rules away from Compose: which way a build gets, the notches, the words. */
class SponsorModelTest {

    private val s = Translator.english()

    private val prices = SupporterBilling.STEPS.mapIndexed { i, id -> SupporterStep(id, listOf("$0.99", "$1.99", "$2.99", "$5.99")[i]) }

    @Test
    fun `the build's gates pick the way, and Play without a price shows no ask`() {
        assertTrue(SponsorWays.of(links = true, india = true, steps = emptyList(), s = s) is SponsorWay.Upi)
        assertEquals(SponsorWay.Coffee, SponsorWays.of(links = true, india = false, steps = emptyList(), s = s))
        // The Play build never links out, whatever the store says or where the device is.
        assertTrue(SponsorWays.of(links = false, india = true, steps = prices, s = s) is SponsorWay.Play)
        assertTrue(SponsorWays.of(links = false, india = false, steps = prices, s = s) is SponsorWay.Play)
        // Before the store answers, or with no store: nothing to offer, so no sheet.
        assertNull(SponsorWays.of(links = false, india = true, steps = emptyList(), s = s))
        assertNull(SponsorWays.of(links = false, india = true, steps = SupporterBilling.STEPS.map { SupporterStep(it, null) }, s = s))
    }

    @Test
    fun `rupee notches are 0 49 99 199 499 and the suggested one says so`() {
        val notches = SponsorWays.rupees(s)
        assertEquals(SponsorPrompt.NOTCHES, notches.map { it.amount })
        assertEquals("₹99", notches[2].label)
        assertEquals(s.supportSliderValueSuggested(99), notches[2].spoken)
        assertEquals(s.supportSliderValue(199), notches[3].spoken)
        assertEquals(s.supportSliderZero, notches[0].spoken)
        assertTrue(notches.all { it.offered && it.productId == null })
    }

    @Test
    fun `Play notches carry the store's own prices, never a rupee of ours`() {
        val notches = SponsorWays.play(prices + SupporterStep("unknown_id", "$9"), s)
        assertEquals(listOf(0, 49, 99, 199, 499), notches.map { it.amount })
        assertEquals(listOf("0", "$0.99", "$1.99", "$2.99", "$5.99"), notches.map { it.label })
        assertEquals(listOf(null) + SupporterBilling.STEPS, notches.map { it.productId })
        assertEquals("$1.99, ${s.supportSliderSuggested}", notches[2].spoken)
        assertFalse(notches.any { "₹" in it.label })
    }

    @Test
    fun `a step the store does not price is not offered, blank counts as none`() {
        val notches = SponsorWays.play(listOf(SupporterStep("supporter_49", " "), SupporterStep("supporter_99", "$1")), s)
        assertEquals(listOf(true, false, true, false, false), notches.map { it.offered })
    }

    @Test
    fun `the slider starts on the suggested notch, or the first offered paid one`() {
        assertEquals(2, SponsorSlider.defaultIndex(SponsorWays.rupees(s)))
        val noDefault = SponsorWays.play(listOf(SupporterStep("supporter_199", "$3")), s)
        assertEquals(3, SponsorSlider.defaultIndex(noDefault))
        assertEquals(0, SponsorSlider.defaultIndex(SponsorWays.play(emptyList(), s)))
        assertEquals(0, SponsorSlider.defaultIndex(emptyList()))
    }

    @Test
    fun `stepping and snapping skip what is not offered and stop at the ends`() {
        val notches = SponsorWays.play(listOf(SupporterStep("supporter_49", "$1"), SupporterStep("supporter_499", "$6")), s)
        // offered: 0, 49, -, -, 499
        assertEquals(4, SponsorSlider.step(notches, 1, 1))
        assertEquals(1, SponsorSlider.step(notches, 4, -1))
        assertEquals(4, SponsorSlider.step(notches, 4, 1))
        assertEquals(0, SponsorSlider.step(notches, 0, -1))
        // A drag that stops between offered notches lands on the nearest one.
        assertEquals(1, SponsorSlider.snap(notches, 2, from = 1))
        assertEquals(4, SponsorSlider.snap(notches, 3, from = 1))
        assertEquals(4, SponsorSlider.snap(notches, 3, from = 4))
        assertEquals(0, SponsorSlider.snap(notches, -5, from = 1))
        assertEquals(4, SponsorSlider.snap(notches, 99, from = 1))
        assertEquals(0, SponsorSlider.snap(emptyList(), 2, from = 0))
    }

    @Test
    fun `Sponsor names the amount, and 0 reads Continue`() {
        val notches = SponsorWays.rupees(s)
        assertEquals(s.supportSponsorAmount("₹99"), SponsorCopy.sponsor(s, notches[2]))
        assertEquals(s.supportSheetContinue, SponsorCopy.sponsor(s, notches[0]))
        assertEquals(s.supportSheetContinue, SponsorCopy.sponsor(s, null))
    }

    @Test
    fun `Remind me climbs 7, 14, 30 days and then is gone`() {
        assertEquals(s.supportRemindDays(7), SponsorCopy.remind(s, 0))
        assertEquals(s.supportRemindDays(14), SponsorCopy.remind(s, 1))
        assertEquals(s.supportRemindDays(30), SponsorCopy.remind(s, 2))
        assertNull(SponsorCopy.remind(s, 3))
        assertNull(SponsorCopy.remind(s, 99))
        assertEquals(s.supportRemindDays(7), SponsorCopy.remind(s, -4))
    }

    @Test
    fun `the warm decline line matches what was pressed`() {
        val now = 1_000_000_000L
        val fresh = SponsorState(firstSeenAt = 0L)
        assertEquals(s.supportDeclineLaterDays(7), SponsorCopy.decline(s, SponsorPrompt.remindLater(fresh, now)))
        assertEquals(s.supportDeclineLaterDays(30), SponsorCopy.decline(s, SponsorPrompt.remindLater(fresh.copy(step = 2), now)))
        assertEquals(s.supportDeclineNever, SponsorCopy.decline(s, SponsorPrompt.dontAskAgain(fresh)))
        assertEquals(s.supportDeclineLater, SponsorCopy.decline(s, SponsorPrompt.remindLater(fresh.copy(step = 3), now)))
    }

    @Test
    fun `the Undo stays as long as an action toast does, 10 s`() {
        assertEquals(10_000L, SponsorCopy.UNDO_MS)
        assertEquals(SponsorCopy.UNDO_MS, ToastTimeout.forNotice(s.supportDeclineLaterDays(7), hasAction = true))
    }

    @Test
    fun `the medal's date is there only with a date`() {
        assertNull(SponsorCopy.since(s, 0L))
        assertNull(SponsorCopy.since(s, -1L))
        val since = SponsorCopy.since(s, 1_765_000_000_000L)
        assertTrue(since, since != null && "2025" in since)
    }

    @Test
    fun `the clay float rises and comes back over 3 s, and stands still without motion`() {
        assertEquals(0f, ClayArtMotion.lift(0), 1e-4f)
        assertEquals(1f, ClayArtMotion.lift(ClayArtMotion.FLOAT_MS / 2), 1e-4f)
        assertEquals(0f, ClayArtMotion.lift(ClayArtMotion.FLOAT_MS), 1e-4f)
        assertEquals(ClayArtMotion.lift(250), ClayArtMotion.lift(250 + 5 * ClayArtMotion.FLOAT_MS), 1e-4f)
        assertTrue(ClayArtMotion.lift(-700) in 0f..1f)
        assertTrue(ClayArtMotion.Rise.value in 4f..6f)
        assertFalse(ClayArtMotion.moves(ClayMotion.Float, allowed = false))
        assertFalse(ClayArtMotion.moves(ClayMotion.Still, allowed = true))
        assertTrue(ClayArtMotion.moves(ClayMotion.SettleThenFloat, allowed = true))
    }

    @Test
    fun `a D-pad key holds the float for a moment, then lets go`() {
        val hold = ClayHold()
        assertFalse(hold.holding(0L))
        hold.noteKey(1_000_000_000L)
        assertTrue(hold.holding(1_000_000_000L + 100_000_000L))
        assertFalse(hold.holding(1_000_000_000L + ClayArtMotion.HOLD_AFTER_KEY_MS * 1_000_000L))
    }
}
