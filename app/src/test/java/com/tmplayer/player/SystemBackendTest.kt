package com.tmplayer.player

import android.os.Looper
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.data.PlayerEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource

/**
 * The system player engine (T9) over Robolectric's MediaPlayer: it opens at the place asked, plays,
 * seeks, pauses, and a source the platform cannot open ends as a decoding failure on the player
 * (the status sheet then offers HW), never a crash. Real decoding is a device check.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SystemBackendTest {

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun engine(): BackendEngine =
        BackendEngine(SystemBackend(ApplicationProvider.getApplicationContext()), kind = PlayerEngine.System, decoderName = "MediaPlayer")

    @Test
    fun `opens at the place asked, plays, seeks and pauses`() {
        val path = "/downloads/system-video.mp4"
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(path), ShadowMediaPlayer.MediaInfo(120_000, 0))
        val engine = engine()
        engine.play()
        engine.prepare(EngineSource.File(path), 30_000L)
        idle()
        assertEquals(Player.STATE_READY, engine.player.playbackState)
        assertTrue(engine.isPlaying)
        assertEquals(120_000L, engine.durationMs)
        assertTrue("started near 30 s: ${engine.positionMs}", engine.positionMs >= 30_000L)
        engine.seekTo(60_000L)
        idle()
        assertTrue("moved to 60 s: ${engine.positionMs}", engine.positionMs >= 60_000L)
        engine.speed = 1.5f
        assertEquals(1.5f, engine.speed, 0.001f)
        engine.pause()
        idle()
        assertFalse(engine.isPlaying)
        engine.release()
        engine.release()
    }

    @Test
    fun `a source the platform cannot open is a decoding failure, not a crash`() {
        val engine = engine()
        engine.play()
        engine.prepare(EngineSource.Stream("http://127.0.0.1:1/nothing-registered"), 0L)
        idle()
        val error = engine.player.playerError
        assertNotNull(error)
        assertEquals(androidx.media3.common.PlaybackException.ERROR_CODE_DECODING_FAILED, error!!.errorCode)
        assertFalse(engine.isPlaying)
        engine.release()
    }

    @Test
    fun `calls before the video is open are kept, never thrown`() {
        val backend = SystemBackend(ApplicationProvider.getApplicationContext())
        backend.seekTo(5_000L)
        backend.pause()
        backend.rate = 2f
        backend.volumePercent = 250
        assertEquals(100, backend.volumePercent)
        assertEquals(-1L, backend.timeMs)
        assertEquals(0L, backend.lengthMs)
        assertTrue(backend.tracks().isEmpty())
        assertFalse(backend.setSpuTrack(1))
        backend.attach(null)
        backend.setVideoTrackEnabled(false)
        backend.release()
    }
}
