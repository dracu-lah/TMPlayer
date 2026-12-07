package com.tmplayer.player

import android.view.KeyEvent
import com.tmplayer.player.PlayerSponsorRule.Key
import com.tmplayer.player.PlayerSponsorRule.Moment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the player may offer its sponsor card (S3b) and what a television's keys do while it is up.
 * The shared rule's part (real use, the clock, the ladder, the gates) is in [PlayerSponsorTest].
 */
class PlayerSponsorRuleTest {

    private val end = Moment(finished = true)

    @Test
    fun onlyARealEndThatTheViewerSees() {
        assertTrue(PlayerSponsorRule.mayOffer(end))
        assertFalse("not over a playing, buffering or stopped-short video", PlayerSponsorRule.mayOffer(Moment(finished = false)))
        assertFalse("not at a missing piece", PlayerSponsorRule.mayOffer(end.copy(piecesMissing = true)))
        assertFalse("not to nobody", PlayerSponsorRule.mayOffer(end.copy(unseen = true)))
        assertFalse(PlayerSponsorRule.mayOffer(end.copy(pictureInPicture = true)))
        assertFalse(PlayerSponsorRule.mayOffer(end.copy(casting = true)))
        assertFalse(PlayerSponsorRule.mayOffer(end.copy(locked = true)))
        assertFalse("not over a sheet or a panel", PlayerSponsorRule.mayOffer(end.copy(otherUp = true)))
        assertFalse("not to someone who gave through Play", PlayerSponsorRule.mayOffer(end.copy(supporter = true)))
    }

    @Test
    fun neverInASeriesThatPlaysOnOrInTheMiddleOfAQueue() {
        // The next-up card was put away: autoplay is still on, the viewer is in a series.
        assertFalse(PlayerSponsorRule.mayOffer(end.copy(hasNext = true, autoplay = true)))
        assertFalse(PlayerSponsorRule.mayOffer(end.copy(hasNext = true, playAll = true)))
        // The last of the queue, or a next episode the viewer starts by hand: the end is the end.
        assertTrue(PlayerSponsorRule.mayOffer(end.copy(hasNext = false, autoplay = true, playAll = true)))
        assertTrue(PlayerSponsorRule.mayOffer(end.copy(hasNext = true, autoplay = false)))
    }

    @Test
    fun theRemoteReachesTheCardOnlyByMovingToIt() {
        // Not engaged: OK, Left and Up stay Watch again's; Right and Down walk on; Back puts it away.
        assertEquals(Key.Ignore, PlayerSponsorRule.key(KeyEvent.KEYCODE_DPAD_CENTER, engaged = false))
        assertEquals(Key.Ignore, PlayerSponsorRule.key(KeyEvent.KEYCODE_ENTER, engaged = false))
        assertEquals(Key.Ignore, PlayerSponsorRule.key(KeyEvent.KEYCODE_DPAD_LEFT, engaged = false))
        assertEquals(Key.Ignore, PlayerSponsorRule.key(KeyEvent.KEYCODE_DPAD_UP, engaged = false))
        assertEquals(Key.Engage, PlayerSponsorRule.key(KeyEvent.KEYCODE_DPAD_RIGHT, engaged = false))
        assertEquals(Key.Engage, PlayerSponsorRule.key(KeyEvent.KEYCODE_DPAD_DOWN, engaged = false))
        assertEquals(Key.Dismiss, PlayerSponsorRule.key(KeyEvent.KEYCODE_BACK, engaged = false))
        // Engaged: OK is Sponsor, Left and Up walk back, Right and Down go nowhere, Back still puts it away.
        assertEquals(Key.Pass, PlayerSponsorRule.key(KeyEvent.KEYCODE_DPAD_CENTER, engaged = true))
        assertEquals(Key.Release, PlayerSponsorRule.key(KeyEvent.KEYCODE_DPAD_LEFT, engaged = true))
        assertEquals(Key.Release, PlayerSponsorRule.key(KeyEvent.KEYCODE_DPAD_UP, engaged = true))
        assertEquals(Key.Stay, PlayerSponsorRule.key(KeyEvent.KEYCODE_DPAD_RIGHT, engaged = true))
        assertEquals(Key.Stay, PlayerSponsorRule.key(KeyEvent.KEYCODE_DPAD_DOWN, engaged = true))
        assertEquals(Key.Dismiss, PlayerSponsorRule.key(KeyEvent.KEYCODE_BACK, engaged = true))
        // The media keys and the rest keep their meanings.
        for (other in listOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO)) {
            assertEquals(Key.Ignore, PlayerSponsorRule.key(other, engaged = true))
            assertEquals(Key.Ignore, PlayerSponsorRule.key(other, engaged = false))
        }
    }
}
