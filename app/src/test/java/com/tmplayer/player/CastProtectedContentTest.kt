package com.tmplayer.player

import com.tmplayer.player.ExternalPlay.BuiltInWhy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * LG5: Cast, DLNA and another app get a video only when Telegram says its chat lets it be saved;
 * a chat that restricts saving, and a question not answered, both stay local.
 */
class CastProtectedContentTest {

    @Test
    fun `a protected video is refused, a savable one is allowed`() {
        assertFalse(HandOffGate.allowed(carriedProtected = false, lookup = false))
        assertFalse(HandOffGate.allowed(carriedProtected = true, lookup = true))
        assertTrue(HandOffGate.allowed(carriedProtected = false, lookup = true))
    }

    @Test
    fun `an answer that has not come, or could not be had, is a no`() {
        assertFalse(HandOffGate.allowed(carriedProtected = false, lookup = null))
    }

    @Test
    fun `a cast running when the video turns out protected stops and plays here`() {
        assertTrue(HandOffGate.mustStopCast(casting = true, allowed = false))
        assertFalse(HandOffGate.mustStopCast(casting = true, allowed = true))
        assertFalse(HandOffGate.mustStopCast(casting = false, allowed = false))
    }

    @Test
    fun `the external player hand off is refused for a protected video whatever the choice`() {
        val vlc = ExternalApp("org.videolan.vlc", "org.videolan.vlc.gui.video.VideoPlayerActivity", "VLC")
        for (choice in listOf(PlayerChoice.Ask, vlc.choice)) {
            for (force in listOf(false, true)) {
                val plan = ExternalPlay.plan(choice, listOf(vlc), kidsLocked = false, casting = false, forceAsk = force, protectedVideo = true)
                assertEquals(ExternalPlay.Plan.BuiltIn(BuiltInWhy.Protected), plan)
            }
        }
        val allowed = ExternalPlay.plan(PlayerChoice.Ask, listOf(vlc), kidsLocked = false, casting = false, forceAsk = true, protectedVideo = false)
        assertTrue(allowed is ExternalPlay.Plan.Ask)
    }
}
