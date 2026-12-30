package com.tmplayer.player

import com.tmplayer.player.JumpBackSubtitles.Turn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JumpBackSubtitlesTest {

    private val rule = JumpBackSubtitles()

    @Test
    fun aShortJumpBackShowsThemUntilThePlaceItWasMadeFromAndFiveSecondsMore() {
        assertEquals(Turn.On, rule.jumped(100_000, 90_000, canShow = true))
        assertNull(rule.at(104_999))
        assertEquals(Turn.Off, rule.at(105_000))
        assertNull(rule.at(106_000))
    }

    @Test
    fun threeJumpsInARowKeepTheFirstPlace() {
        assertEquals(Turn.On, rule.jumped(100_000, 90_000, true))
        assertNull(rule.jumped(90_000, 80_000, false))
        assertNull(rule.jumped(80_000, 70_000, false))
        assertNull(rule.at(70_000))
        assertNull(rule.at(104_000))
        assertEquals(Turn.Off, rule.at(105_000))
    }

    @Test
    fun aLongJumpNoTrackOrAJumpForwardShowsNothing() {
        assertNull(rule.jumped(100_000, 40_000, true))
        assertNull(rule.jumped(100_000, 90_000, canShow = false))
        assertNull(rule.jumped(100_000, 110_000, true))
        assertFalse(rule.showing)
    }

    @Test
    fun aJumpPastTheEndOrFarBackTurnsThemOff() {
        rule.jumped(100_000, 90_000, true)
        assertNull(rule.jumped(90_000, 100_000, false))
        assertEquals(Turn.Off, rule.jumped(100_000, 110_000, false))
        rule.jumped(100_000, 90_000, true)
        assertEquals(Turn.Off, rule.jumped(90_000, 20_000, false))
    }

    @Test
    fun aSeekFarBeforeTheJumpByAnotherRoadTurnsThemOff() {
        rule.jumped(100_000, 90_000, true)
        assertNull(rule.at(85_000))
        assertEquals(Turn.Off, rule.at(10_000))
    }

    @Test
    fun aChoiceByTheViewerKeepsTheTrackAndTheNextVideoDropsIt() {
        rule.jumped(100_000, 90_000, true)
        rule.keep()
        assertNull(rule.at(200_000))
        assertNull(rule.stop())
        rule.jumped(100_000, 90_000, true)
        assertEquals(Turn.Off, rule.stop())
    }

    @Test
    fun theThirdShortJumpBackWithinAMinuteIsTheTimeToOffer() {
        assertFalse(rule.offerDue(0, 100_000, 90_000))
        assertFalse(rule.offerDue(20_000, 90_000, 80_000))
        assertFalse(rule.offerDue(30_000, 80_000, 180_000))
        assertFalse(rule.offerDue(70_000, 80_000, 70_000))
        assertTrue(rule.offerDue(75_000, 70_000, 60_000))
    }
}
