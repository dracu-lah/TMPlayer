package com.tmplayer.player

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who gets the AudioTrack speed path (HX105): a phone with the hold on, until a track refuses it. */
class AudioSpeedPathTest {
    @After
    fun tearDown() = AudioSpeedPath.reset()

    @Test
    fun aPhoneWithTheHoldOnUsesTheTrack() {
        assertTrue(AudioSpeedPath.useAudioTrackParams(media3Default = false, isTv = false, holdSpeed = 2f, rejected = false))
    }

    @Test
    fun aPhoneWithTheHoldOffKeepsTheProcessorSoNormalPlaybackIsUnchanged() {
        assertFalse(AudioSpeedPath.useAudioTrackParams(media3Default = false, isTv = false, holdSpeed = 0f, rejected = false))
    }

    @Test
    fun aTelevisionKeepsTheProcessor() {
        assertFalse(AudioSpeedPath.useAudioTrackParams(media3Default = false, isTv = true, holdSpeed = 2f, rejected = false))
    }

    @Test
    fun media3sOwnRequestStillWinsUnlessATrackRefused() {
        assertTrue(AudioSpeedPath.useAudioTrackParams(media3Default = true, isTv = true, holdSpeed = 0f, rejected = false))
        assertFalse(AudioSpeedPath.useAudioTrackParams(media3Default = true, isTv = false, holdSpeed = 2f, rejected = true))
    }

    @Test
    fun aRefusalIsRememberedAndLoggedOnce() {
        assertFalse(AudioSpeedPath.rejected)
        assertTrue("the first refusal is the one that logs", AudioSpeedPath.noteRejected())
        assertFalse("later ones are quiet", AudioSpeedPath.noteRejected())
        assertTrue(AudioSpeedPath.rejected)
        assertFalse(AudioSpeedPath.useAudioTrackParams(media3Default = false, isTv = false, holdSpeed = 2f))
    }

    @Test
    fun aSpeedTheTrackReportsBackIsTakenOnlyWhenItMatches() {
        assertTrue(AudioSpeedPath.taken(2f, 2f))
        assertTrue(AudioSpeedPath.taken(1.5f, 1.505f))
        assertFalse(AudioSpeedPath.taken(2f, 1f))
        assertFalse(AudioSpeedPath.taken(2f, Float.NaN))
        assertFalse(AudioSpeedPath.taken(Float.POSITIVE_INFINITY, 2f))
        assertEquals(false, AudioSpeedPath.taken(4f, 0f))
    }
}
