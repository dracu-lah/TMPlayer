package com.tmplayer.player

import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where subtitles stand while the row is up. The numbers are a 1080 px television (48 dp off the
 * edge at 2x is 96 px, a row 340 px tall, the play disc's foot at 612) and a phone held sideways.
 */
class SubtitleLiftTest {

    private val tvTextBottom = 1080 - 96
    private val tvRowTop = 1080 - 340

    @Test
    fun `with the row down the lines stay where they are`() {
        val place = SubtitleLift.place(false, false, tvTextBottom, tvRowTop, room = 10, gap = 16, tv = true)
        assertEquals(SubtitleLift.Place(0, hidden = false), place)
    }

    @Test
    fun `a television's lines sit just over the raised row instead of fading`() {
        // Room for one line under the disc: 984 - 54 - 16 - 612 = 302, more than the 260 needed.
        val place = SubtitleLift.place(true, false, tvTextBottom, tvRowTop, room = 302, gap = 16, tv = true)
        assertFalse(place.hidden)
        assertEquals(tvTextBottom + 16 - tvRowTop, place.lift)
    }

    @Test
    fun `a television climbs only as far as clearing the row takes, not the row's whole height`() {
        val place = SubtitleLift.place(true, false, tvTextBottom, tvRowTop, room = null, gap = 16, tv = true)
        assertEquals(260, place.lift)
    }

    @Test
    fun `lines already clear of the row do not move`() {
        val place = SubtitleLift.place(true, false, textBottom = 600, rowTop = tvRowTop, room = 302, gap = 16, tv = true)
        assertEquals(SubtitleLift.Place(0, hidden = false), place)
    }

    @Test
    fun `with no room at all between the row and the centre buttons the lines give way`() {
        val place = SubtitleLift.place(true, false, tvTextBottom, tvRowTop, room = 120, gap = 16, tv = true)
        assertTrue(place.hidden)
    }

    @Test
    fun `an open track picker keeps them showing, since it previews them`() {
        val place = SubtitleLift.place(true, true, tvTextBottom, tvRowTop, room = 120, gap = 16, tv = true)
        assertFalse(place.hidden)
    }

    @Test
    fun `a phone's lines climb clear of the row and come back`() {
        val up = SubtitleLift.place(true, false, textBottom = 1000, rowTop = 880, room = null, gap = 16, tv = false)
        assertEquals(SubtitleLift.Place(136, hidden = false), up)
        assertEquals(SubtitleLift.Place(0, hidden = false), SubtitleLift.place(false, false, 1000, 880, null, gap = 16, tv = false))
    }

    @Test
    fun `a phone's lines already clear of the row do not move, and never fade`() {
        assertEquals(SubtitleLift.Place(0, hidden = false), SubtitleLift.place(true, false, 700, 880, room = null, gap = 16, tv = false))
        assertEquals(SubtitleLift.Place(136, hidden = false), SubtitleLift.place(true, false, 1000, 880, room = 0, gap = 16, tv = false))
        assertEquals(SubtitleLift.Place(0, hidden = false), SubtitleLift.place(true, false, 1000, null, room = null, gap = 16, tv = false))
    }

    @Test
    fun `a phone's lines start down only once the row has faded, and go up at once`() {
        for (shown in listOf(Effects.Full, Effects.Subtle)) {
            // What the row's own fade out takes (PlayerControls.hide).
            val fade = Motion.length(Motion.Role.Part, shown, entering = false, tv = false).toLong()
            assertTrue(fade > 0)
            assertEquals(fade, SubtitleLift.comeDownDelay(false, from = -136f, to = 0f, shown))
            assertEquals(0L, SubtitleLift.comeDownDelay(false, from = 0f, to = -136f, shown))
            assertEquals(0L, SubtitleLift.comeDownDelay(false, from = -136f, to = -136f, shown))
            assertEquals(0L, SubtitleLift.comeDownDelay(true, from = -136f, to = 0f, shown))
        }
        // With no motion the row goes at once, so the lines do too.
        assertEquals(0L, SubtitleLift.comeDownDelay(false, from = -136f, to = 0f, Effects.Off))
    }

    @Test
    fun `asking again during the fade keeps the first deadline`() {
        val shown = Effects.Full
        val fade = SubtitleLift.comeDownDelay(false, from = -136f, to = 0f, shown)
        val fall = SubtitleLift.Fall()
        fun ask(now: Long, up: Boolean = false, to: Float = 0f) = fall.delay(now, up, false, -136f, to, shown)
        assertEquals(fade, ask(1000))
        assertEquals(fade - 40, ask(1040))
        assertEquals(0L, ask(1000 + fade + 5))
        // Another place to fall to waits anew.
        assertEquals(fade, ask(2000, to = -20f))
        // The row shown again ends the wait, and its next fade is waited for whole.
        assertEquals(0L, ask(2010, up = true, to = -20f))
        assertEquals(fade, ask(2020, to = -20f))
    }

    private fun centreLift(linesHeight: Int, tv: Boolean = false) = SubtitleLift.place(
        true, false, textBottom = 1000, rowTop = 880, room = null, gap = 8, tv = tv,
        linesHeight = linesHeight, centreFoot = 700, maxCentreLift = 56,
    ).centreLift

    @Test
    fun `a phone's centre buttons move up by what the lines miss, and only so far`() {
        // The lines end at 872 once lifted: 164 high leaves them exactly clear of a foot at 700.
        assertEquals(0, centreLift(164))
        assertEquals(40, centreLift(204))
        assertEquals(56, centreLift(400))
        assertEquals(0, centreLift(0))
        assertEquals(0, centreLift(204, tv = true))
    }
}
