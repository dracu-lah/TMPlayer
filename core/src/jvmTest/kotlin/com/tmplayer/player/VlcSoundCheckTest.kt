package com.tmplayer.player

import com.tmplayer.player.VlcSoundCheck.Action
import com.tmplayer.player.VlcSoundCheck.Verdict
import org.junit.Assert.assertEquals
import org.junit.Test

/** Mi TV, 2026-12-07: libVLC's "failed to create audio output", the picture playing on in silence. */
class VlcSoundCheckTest {

    @Test
    fun `pictures going by and not one buffer played is a lost sound`() {
        assertEquals(Verdict.Silent, VlcSoundCheck.verdict(audioTracks = 1, audioSelected = true, pictures = 240, playedAudio = 0))
        assertEquals(Verdict.Silent, VlcSoundCheck.verdict(audioTracks = 3, audioSelected = true, pictures = VlcSoundCheck.MIN_PICTURES, playedAudio = 0))
    }

    @Test
    fun `one buffer played is sound, and too few pictures is too early`() {
        assertEquals(Verdict.Sound, VlcSoundCheck.verdict(1, true, pictures = 240, playedAudio = 1))
        assertEquals(Verdict.Sound, VlcSoundCheck.verdict(1, true, pictures = 0, playedAudio = 30))
        assertEquals(Verdict.Wait, VlcSoundCheck.verdict(1, true, pictures = VlcSoundCheck.MIN_PICTURES - 1, playedAudio = 0))
    }

    @Test
    fun `a video with no soundtrack, the sound turned off, or an engine that does not count is never called silent`() {
        assertEquals(Verdict.Nothing, VlcSoundCheck.verdict(0, false, pictures = 240, playedAudio = 0))
        assertEquals(Verdict.Nothing, VlcSoundCheck.verdict(2, false, pictures = 240, playedAudio = 0))
        assertEquals(Verdict.Nothing, VlcSoundCheck.verdict(1, true, pictures = null, playedAudio = null))
        assertEquals(Verdict.Nothing, VlcSoundCheck.verdict(1, true, pictures = 240, playedAudio = null))
    }

    @Test
    fun `garbage counts are read as nothing counted yet`() {
        assertEquals(Verdict.Wait, VlcSoundCheck.verdict(1, true, pictures = -5, playedAudio = 0))
        assertEquals(Verdict.Wait, VlcSoundCheck.verdict(1, true, pictures = Int.MIN_VALUE, playedAudio = -1))
        assertEquals(Verdict.Nothing, VlcSoundCheck.verdict(-3, true, pictures = 240, playedAudio = 0))
        assertEquals(Verdict.Silent, VlcSoundCheck.verdict(Int.MAX_VALUE, true, pictures = Int.MAX_VALUE, playedAudio = 0))
    }

    @Test
    fun `silent once starts libVLC again over the other output, silent again says so, anything else does nothing`() {
        assertEquals(Action.RetryOtherOutput, VlcSoundCheck.action(Verdict.Silent, outputRetried = false))
        assertEquals(Action.SayNoSound, VlcSoundCheck.action(Verdict.Silent, outputRetried = true))
        for (v in listOf(Verdict.Wait, Verdict.Sound, Verdict.Nothing)) {
            assertEquals(Action.None, VlcSoundCheck.action(v, outputRetried = false))
            assertEquals(Action.None, VlcSoundCheck.action(v, outputRetried = true))
        }
    }

    @Test
    fun `the looks end by themselves, about half a minute after Ready`() {
        val total = VlcSoundCheck.LOOK_EVERY_MS * VlcSoundCheck.MAX_LOOKS
        assertEquals(true, total in 10_000L..60_000L)
    }
}
