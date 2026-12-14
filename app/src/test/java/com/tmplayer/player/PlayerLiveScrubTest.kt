package com.tmplayer.player

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ScrubbingModeParameters
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.TimeBar
import com.tmplayer.R
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PlayerLiveScrubTest {

    private class FakeExo {
        var currentPosition = 12_000L
        var seekParameters: SeekParameters = SeekParameters.CLOSEST_SYNC
        var scrubbingModeEnabled = false
        var scrubbingModeParameters: ScrubbingModeParameters? = null
        val scrubbingModeHistory = mutableListOf<Boolean>()
        val seeks = mutableListOf<Long>()
        val seekParamsHistory = mutableListOf<SeekParameters>()

        val proxy: ExoPlayer = Proxy.newProxyInstance(
            ExoPlayer::class.java.classLoader,
            arrayOf(ExoPlayer::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getDuration" -> 600_000L
                "getCurrentPosition" -> currentPosition
                "isPlaying", "getPlayWhenReady" -> true
                "getSeekParameters" -> seekParameters
                "setSeekParameters" -> {
                    val p = (args?.firstOrNull() as? SeekParameters) ?: SeekParameters.DEFAULT
                    seekParameters = p
                    seekParamsHistory += p
                    null
                }
                "isScrubbingModeEnabled" -> scrubbingModeEnabled
                "setScrubbingModeEnabled" -> {
                    val enabled = args?.firstOrNull() as? Boolean ?: false
                    scrubbingModeEnabled = enabled
                    scrubbingModeHistory += enabled
                    null
                }
                "getScrubbingModeParameters" -> scrubbingModeParameters ?: ScrubbingModeParameters.DEFAULT
                "setScrubbingModeParameters" -> {
                    scrubbingModeParameters = args?.firstOrNull() as? ScrubbingModeParameters
                    null
                }
                "seekTo" -> {
                    val pos = when (args?.size) {
                        1 -> args[0] as Long
                        2 -> args[1] as Long
                        else -> 0L
                    }
                    seeks += pos
                    currentPosition = pos
                    null
                }
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    java.lang.Float.TYPE -> 0f
                    else -> null
                }
            }
        } as ExoPlayer
    }

    private fun openControls(exo: FakeExo, barWidthPx: Int = 800): Pair<DefaultTimeBar, PlayerControls> {
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply {
            id = R.id.player_root
            setBackgroundColor(Color.BLACK)
        }
        LayoutInflater.from(activity).inflate(R.layout.player_controls, root, true)
        activity.setContentView(root)
        val bar = root.findViewById<DefaultTimeBar>(R.id.controls_timebar)
        bar.measure(
            View.MeasureSpec.makeMeasureSpec(barWidthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY),
        )
        bar.layout(0, 0, barWidthPx, 48)
        val controls = PlayerControls(
            root = root,
            isTv = false,
            player = { exo.proxy },
            onVisibility = {},
            onTogglePlay = {},
            onPickSubtitles = {},
            onPickAudio = {},
            onPickSpeed = {},
            onCycleOrientation = {},
            onPlayEpisode = {},
        )
        controls.show()
        return bar to controls
    }

    private fun scrubListeners(bar: DefaultTimeBar): List<TimeBar.OnScrubListener> {
        val field = DefaultTimeBar::class.java.getDeclaredField("listeners").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        return (field.get(bar) as Collection<TimeBar.OnScrubListener>).toList()
    }

    @Test
    fun bufferedOrLocalDragEnablesLiveScrubWithProportionalToleranceAndCommitsOnRelease() {
        val exo = FakeExo()
        val (bar, controls) = openControls(exo, barWidthPx = 800)
        controls.canLiveScrub = { true }
        val listeners = scrubListeners(bar)

        listeners.forEach { it.onScrubStart(bar, 30_000L) }
        assertTrue(exo.scrubbingModeEnabled)
        val params = exo.scrubbingModeParameters
        assertNotNull(params)
        val expectedTolerance = 2.0 * bar.resources.displayMetrics.density / 800.0
        assertEquals(expectedTolerance, params!!.fractionalSeekToleranceBefore!!, 1e-6)
        assertEquals(expectedTolerance, params.fractionalSeekToleranceAfter!!, 1e-6)
        assertTrue(C.TRACK_TYPE_AUDIO in params.disabledTrackTypes)
        assertTrue(C.TRACK_TYPE_METADATA in params.disabledTrackTypes)
        assertTrue(C.TRACK_TYPE_TEXT in params.disabledTrackTypes)

        listeners.forEach { it.onScrubMove(bar, 45_000L) }
        listeners.forEach { it.onScrubMove(bar, 60_000L) }
        assertEquals(listOf(30_000L, 45_000L, 60_000L), exo.seeks)

        listeners.forEach { it.onScrubStop(bar, 62_500L, false) }
        assertFalse(exo.scrubbingModeEnabled)
        assertEquals(SeekParameters.CLOSEST_SYNC, exo.seekParameters)
        assertEquals(listOf(30_000L, 45_000L, 60_000L, 62_500L), exo.seeks)
    }

    @Test
    fun unbufferedCloudDragDoesNotEnableLiveScrubMidDragAndSeeksOnceOnRelease() {
        val exo = FakeExo()
        val (bar, controls) = openControls(exo, barWidthPx = 800)
        controls.canLiveScrub = { false }
        val listeners = scrubListeners(bar)

        listeners.forEach { it.onScrubStart(bar, 120_000L) }
        listeners.forEach { it.onScrubMove(bar, 180_000L) }
        listeners.forEach { it.onScrubMove(bar, 240_000L) }

        assertFalse(exo.scrubbingModeEnabled)
        assertTrue(exo.scrubbingModeHistory.isEmpty())
        assertNull(exo.scrubbingModeParameters)
        assertTrue(exo.seeks.isEmpty())

        listeners.forEach { it.onScrubStop(bar, 240_000L, false) }
        assertFalse(exo.scrubbingModeEnabled)
        assertEquals(listOf(240_000L), exo.seeks)
    }

    @Test
    fun draggingFromBufferedIntoUnbufferedStopsLiveSeeksUntilRelease() {
        val exo = FakeExo()
        val (bar, controls) = openControls(exo, barWidthPx = 800)
        controls.canLiveScrub = { pos -> pos <= 50_000L }
        val listeners = scrubListeners(bar)

        listeners.forEach { it.onScrubStart(bar, 20_000L) }
        assertTrue(exo.scrubbingModeEnabled)
        listeners.forEach { it.onScrubMove(bar, 40_000L) }
        assertTrue(exo.scrubbingModeEnabled)

        listeners.forEach { it.onScrubMove(bar, 90_000L) }
        assertFalse(exo.scrubbingModeEnabled)
        assertEquals(listOf(20_000L, 40_000L), exo.seeks)

        listeners.forEach { it.onScrubStop(bar, 150_000L, false) }
        assertFalse(exo.scrubbingModeEnabled)
        assertEquals(listOf(20_000L, 40_000L, 150_000L), exo.seeks)
    }

    @Test
    fun canceledLiveScrubDisablesModeAndRestoresStartingPosition() {
        val exo = FakeExo().apply { currentPosition = 12_000L }
        val (bar, controls) = openControls(exo, barWidthPx = 800)
        controls.canLiveScrub = { true }
        val listeners = scrubListeners(bar)

        listeners.forEach { it.onScrubStart(bar, 30_000L) }
        listeners.forEach { it.onScrubMove(bar, 45_000L) }
        listeners.forEach { it.onScrubStop(bar, 45_000L, true) }

        assertFalse(exo.scrubbingModeEnabled)
        assertEquals(12_000L, exo.seeks.last())
    }

    @Test
    fun cancelLiveScrubResetsScrubbingModeWhenInterruptedMidDrag() {
        val exo = FakeExo()
        val (bar, controls) = openControls(exo, barWidthPx = 800)
        controls.canLiveScrub = { true }
        val listeners = scrubListeners(bar)

        listeners.forEach { it.onScrubStart(bar, 30_000L) }
        assertTrue(exo.scrubbingModeEnabled)

        controls.cancelLiveScrub()
        assertFalse(exo.scrubbingModeEnabled)
        assertEquals(SeekParameters.CLOSEST_SYNC, exo.seekParameters)
    }

    @Test
    fun scrubbingToleranceHandlesZeroAndNarrowWidths() {
        assertEquals(PlayerControls.DEFAULT_SCRUB_TOLERANCE, PlayerControls.scrubbingTolerance(0, 2f), 1e-9)
        assertEquals(PlayerControls.DEFAULT_SCRUB_TOLERANCE, PlayerControls.scrubbingTolerance(800, 0f), 1e-9)
        assertEquals(1.0, PlayerControls.scrubbingTolerance(2, 3f), 1e-9)
        assertEquals(0.005, PlayerControls.scrubbingTolerance(800, 2f), 1e-9)
    }
}
