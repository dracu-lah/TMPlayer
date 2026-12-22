package com.tmplayer.player

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SoundDelayTest {

    @Test
    fun aFilesOwnDelayWinsOverTheDevices() {
        val none = SyncDelays()
        val own = SyncDelays(audioMs = 300)
        val zeroed = SyncDelays(audioMs = 300).withAudio(0)
        // file, device, heard
        val table = listOf(
            Triple(none, 0L, 0L),
            Triple(own, 0L, 300L),
            Triple(none, 200L, 200L),
            Triple(own, 200L, 300L),
            Triple(zeroed, 200L, 0L),
            // Only the subtitles were set for this file: the sound is still the device's.
            Triple(SyncDelays(subtitleMs = 500), 200L, 200L),
        )
        for ((file, device, heard) in table) assertEquals(heard, file.heardAudioMs(device), "$file with $device")
    }

    @Test
    fun zeroSetByHandIsStoredAndOldValuesStillRead() {
        assertNull(SyncDelays().encode())
        assertEquals("0,0,own", SyncDelays(audioMs = 100).withAudio(0).encode())
        assertEquals(SyncDelays(400, 0, audioOwn = true), SyncDelays.decode("400,0,own"))
        assertEquals("100,-300", SyncDelays(100, -300).encode())
        assertEquals(SyncDelays(100, -300), SyncDelays.decode("100,-300"))
        // Written before a zero could be chosen: the sound follows the device.
        assertEquals(200L, SyncDelays.decode("300,0").heardAudioMs(200))
    }

    @Test
    fun garbageReadsAsNoDelay() {
        for (text in listOf(null, "", ",", "a,b", "1,2,3", "0,5,own", "0,0,mine", "1,2,3,4", "9".repeat(10_000))) {
            assertEquals(0L, SyncDelays.decode(text).audioMs, "$text")
        }
        assertEquals(SyncDelays.AUDIO_MAX_MS, SyncDelays.decode("0,99999999").audioMs)
        assertEquals(SyncDelays.AUDIO_MAX_MS, SyncDelays.audio(Long.MAX_VALUE / 2))
        assertEquals(0L, SyncDelays.audio(null))
        assertEquals(VideosOpen.Sideways, VideosOpen.from("Diagonal"))
        assertEquals(VideosOpen.Upright, VideosOpen.from("Upright"))
    }

    @Test
    fun theSwitchNeverMovesTheSoundOfTheFilePlaying() {
        val inheriting = SyncDelays()
        assertEquals(true, inheriting.usedEverywhere(200))
        assertEquals(200L, inheriting.keepingAudio(200).heardAudioMs(0))
        assertEquals(false, SyncDelays(audioMs = 300).usedEverywhere(200))
        assertEquals(SyncDelays(audioMs = 300), SyncDelays(audioMs = 300).keepingAudio(200))
        assertEquals(false, inheriting.usedEverywhere(0))
    }
}
