package com.tmplayer.data

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.tmplayer.player.EngineChoice
import com.tmplayer.player.EnginePick
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/**
 * The engine sheet's "Use for all videos on this device" retired (2026-12-12): a stored device pick
 * moves to Settings' Video decoder or engine choice once, on launch, and the key goes.
 */
class EnginePickMigrationTest {

    private val devicePick = stringPreferencesKey("engine_device_pick")

    private fun launchWith(stored: String?, decoder: VideoDecoder? = null): SettingsStore = runBlocking {
        val dir = Files.createTempDirectory("tm-enginepick").toFile()
        val data = SettingsStore.openDataStore(dir.resolve(SettingsStore.FILE_NAME))
        val store = SettingsStore(data)
        if (decoder != null) store.setVideoDecoder(decoder)
        if (stored != null) data.edit { it[devicePick] = stored }
        store.noteSupportFirstSeen(1_000L)
        assertFalse(devicePick in data.data.first().asMap().keys, "the device pick is gone after launch")
        store
    }

    @Test
    fun `a device HW or SW pick becomes the Video decoder setting`() = runBlocking {
        assertEquals(VideoDecoder.Hardware, launchWith("hw").videoDecoderNow())
        assertEquals(VideoDecoder.Software, launchWith("sw").videoDecoderNow())
        // The pick won over the setting before, so it wins here too.
        assertEquals(VideoDecoder.Software, launchWith("sw", decoder = VideoDecoder.Hardware).videoDecoderNow())
    }

    @Test
    fun `a device VLC pick becomes the engine choice, the system player and mpv Auto`() = runBlocking {
        val vlc = launchWith("vlc")
        assertEquals(EngineChoice.Vlc, vlc.engineChoiceNow())
        assertEquals(VideoDecoder.Automatic, vlc.videoDecoderNow())
        for (other in listOf("system", "mpv", "garbage", "")) {
            val store = launchWith(other)
            assertEquals(VideoDecoder.Automatic, store.videoDecoderNow(), other)
            assertEquals(EngineChoice.Automatic, store.engineChoiceNow(), other)
        }
    }

    @Test
    fun `a launch with nothing stored keeps the settings as they are`() = runBlocking {
        assertEquals(VideoDecoder.Automatic, launchWith(null).videoDecoderNow())
        assertEquals(VideoDecoder.Hardware, launchWith(null, decoder = VideoDecoder.Hardware).videoDecoderNow())
    }

    @Test
    fun `per video picks stay as stored, Auto is no pick`() = runBlocking {
        val store = launchWith(null)
        store.setVideoEnginePick(-100L, 5L, EnginePick.Software)
        store.setVideoEnginePick(-100L, 6L, EnginePick.Vlc)
        assertEquals(EnginePick.Software, store.enginePickNow(-100L, 5L))
        // Stored as it was; the player reads it as Auto in a build without VLC (EngineSwitch.kept).
        assertEquals(EnginePick.Vlc, store.enginePickNow(-100L, 6L))
        store.setVideoEnginePick(-100L, 5L, null)
        assertNull(store.enginePickNow(-100L, 5L))
    }

    @Test
    fun `the decoder setting says what it forces`() {
        assertNull(VideoDecoder.Automatic.forcesSoftware)
        assertEquals(false, VideoDecoder.Hardware.forcesSoftware)
        assertEquals(true, VideoDecoder.Software.forcesSoftware)
        assertEquals(VideoDecoder.Software, VideoDecoder.Hardware.other)
        assertEquals(VideoDecoder.Automatic, VideoDecoder.Software.other)
        assertEquals(VideoDecoder.Hardware, VideoDecoder.from("Hardware"))
    }
}
