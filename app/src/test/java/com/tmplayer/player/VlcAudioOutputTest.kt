package com.tmplayer.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The audio output libVLC is started with, and the retry after a start that never got Ready (Mi TV, 2026-12-06). */
class VlcAudioOutputTest {

    @Test
    fun `automatic adds nothing, the others name their module first and the other one as the way out`() {
        assertFalse(VlcOptions().arguments().any { it.startsWith("--aout") })
        val sles = VlcOptions(audioOutput = VlcAudioOutput.OpenSles).arguments().single { it.startsWith("--aout") }
        assertEquals("--aout=opensles_android,android_audiotrack", sles)
        val track = VlcOptions(audioOutput = VlcAudioOutput.AudioTrack).arguments().single { it.startsWith("--aout") }
        assertEquals("--aout=android_audiotrack,opensles_android", track)
    }

    @Test
    fun `the retry goes to OpenSL ES first and then to AudioTrack, never to itself`() {
        assertEquals(VlcAudioOutput.OpenSles, VlcAudioOutput.Auto.other())
        assertEquals(VlcAudioOutput.AudioTrack, VlcAudioOutput.OpenSles.other())
        assertEquals(VlcAudioOutput.OpenSles, VlcAudioOutput.AudioTrack.other())
        assertTrue(VlcAudioOutput.entries.none { it.other() == it })
    }

    @Test
    fun `a stored key reads back, garbage reads as automatic`() {
        for (output in VlcAudioOutput.entries) assertEquals(output, VlcAudioOutput.from(output.key))
        for (junk in listOf(null, "", "  ", "alsa", "OPENSLES", "\u0000", "a".repeat(10_000))) assertEquals(VlcAudioOutput.Auto, VlcAudioOutput.from(junk))
    }
}
