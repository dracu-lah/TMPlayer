package com.tmplayer.player

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

/** The text track is on after a jump back and off again at the right place. */
@RunWith(RobolectricTestRunner::class)
class SubtitleReplayTest {

    private val exo = ExoPlayer.Builder(ApplicationProvider.getApplicationContext()).build()
    private val group = TrackGroup(Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage("en").build())
    private var position = 0L
    private var hasTrack = true
    private var selected = false

    private val player = object : ForwardingPlayer(exo) {
        private var parameters = exo.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        override fun getCurrentPosition() = position
        override fun getCurrentTracks() = Tracks(
            if (hasTrack) listOf(Tracks.Group(group, false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(selected))) else emptyList(),
        )
        override fun getTrackSelectionParameters() = parameters
        override fun setTrackSelectionParameters(next: TrackSelectionParameters) {
            parameters = next
        }
    }

    private val replay = SubtitleReplay(Handler(Looper.getMainLooper())) { player }

    @After
    fun release() {
        exo.release()
    }

    private val on get() = C.TRACK_TYPE_TEXT !in player.trackSelectionParameters.disabledTrackTypes

    private fun playTo(ms: Long) {
        position = ms
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
    }

    @Test
    fun onAfterAJumpBackAndOffAgainPastThePlaceItWasMadeFrom() {
        position = 90_000
        replay.jumped(100_000, 90_000, "en")
        assertTrue(on)
        assertTrue(replay.showing)
        assertEquals(1, player.trackSelectionParameters.overrides.size)
        playTo(104_000)
        assertTrue(on)
        playTo(105_100)
        assertFalse(on)
        assertFalse(replay.showing)
        assertTrue(player.trackSelectionParameters.overrides.isEmpty())
    }

    @Test
    fun aChoiceKeepsItAndTheNextVideoPutsItBack() {
        position = 90_000
        replay.jumped(100_000, 90_000, "en")
        assertTrue(replay.keep())
        playTo(200_000)
        assertTrue(on)
        position = 90_000
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        replay.jumped(100_000, 90_000, "en")
        replay.stop()
        assertFalse(on)
    }

    @Test
    fun noTrackSubtitlesAlreadyOnOrALongJumpDoNothing() {
        hasTrack = false
        replay.jumped(100_000, 90_000, "en")
        assertFalse(on)
        hasTrack = true
        selected = true
        replay.jumped(100_000, 90_000, "en")
        assertFalse(on)
        selected = false
        replay.jumped(100_000, 40_000, "en")
        assertFalse(on)
    }
}
