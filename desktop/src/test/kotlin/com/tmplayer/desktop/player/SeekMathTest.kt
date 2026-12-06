package com.tmplayer.desktop.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekMathTest {

    @Test
    fun `seeks stay inside the video`() {
        assertEquals(0L, SeekMath.clampSeek(3_000, -10_000, 100_000))
        assertEquals(99_000L, SeekMath.clampSeek(95_000, 10_000, 100_000))
        assertEquals(60_000L, SeekMath.clampSeek(50_000, 10_000, 100_000))
        // Unknown length: only the floor applies.
        assertEquals(500_000L, SeekMath.clampSeek(490_000, 10_000, 0))
    }

    @Test
    fun `the focused time bar steps 5 s, Home and End go to the ends`() {
        val key = androidx.compose.ui.input.key.Key
        assertEquals(57_000L, SeekMath.barKey(key.DirectionLeft, 62_000, 600_000))
        assertEquals(67_000L, SeekMath.barKey(key.DirectionRight, 62_000, 600_000))
        assertEquals(0L, SeekMath.barKey(key.DirectionLeft, 2_000, 600_000))
        assertEquals(599_000L, SeekMath.barKey(key.DirectionRight, 598_000, 600_000))
        assertEquals(0L, SeekMath.barKey(key.MoveHome, 62_000, 600_000))
        assertEquals(599_000L, SeekMath.barKey(key.MoveEnd, 62_000, 600_000))
        assertNull(SeekMath.barKey(key.Spacebar, 62_000, 600_000))
    }

    @Test
    fun `the double click time is the system's, between 300 ms and a second`() {
        assertEquals(300L, doubleClickMs { null })
        assertEquals(300L, doubleClickMs { "slow" })
        assertEquals(300L, doubleClickMs { 200 })
        assertEquals(500L, doubleClickMs { 500 })
        assertEquals(1_000L, doubleClickMs { 5_000 })
        assertEquals(300L, doubleClickMs { error("no toolkit") })
    }

    @Test
    fun `tenths need a known length`() {
        assertNull(SeekMath.tenth(0, 5))
        assertEquals(0L, SeekMath.tenth(7_200_000, 0))
        assertEquals(3_600_000L, SeekMath.tenth(7_200_000, 5))
        assertEquals(6_480_000L, SeekMath.tenth(7_200_000, 9))
    }

    @Test
    fun `hover time maps the cursor onto the bar`() {
        assertEquals(0L, SeekMath.timeAt(-5f, 200f, 60_000))
        assertEquals(30_000L, SeekMath.timeAt(100f, 200f, 60_000))
        assertEquals(60_000L, SeekMath.timeAt(400f, 200f, 60_000))
        assertEquals(0L, SeekMath.timeAt(100f, 0f, 60_000))
    }

    @Test
    fun `volume is clamped`() {
        assertEquals(100, SeekMath.volume(98, 5))
        assertEquals(0, SeekMath.volume(3, -5))
        assertEquals(55, SeekMath.volume(50, 5))
    }

    @Test
    fun `up from 100 turns the boost on after a pause, down turns it off first`() {
        val quiet = SeekMath.BOOST_QUIET_MS
        assertEquals(SeekMath.VolumeMove(100, true), SeekMath.volumeMove(100, 5, boost = false, quietMs = quiet))
        // A held key or a fast wheel stops at 100.
        assertEquals(SeekMath.VolumeMove(100, null), SeekMath.volumeMove(100, 5, boost = false, quietMs = 50))
        // Short of 100 it is the volume, and the step that reaches 100 does not cross.
        assertEquals(SeekMath.VolumeMove(100, null), SeekMath.volumeMove(98, 5, boost = false, quietMs = quiet))
        // On, up at 100 does nothing more; down at 100 leaves the boost, then lowers the volume.
        assertEquals(SeekMath.VolumeMove(100, null), SeekMath.volumeMove(100, 5, boost = true, quietMs = quiet))
        assertEquals(SeekMath.VolumeMove(100, false), SeekMath.volumeMove(100, -5, boost = true, quietMs = 0))
        assertEquals(SeekMath.VolumeMove(95, null), SeekMath.volumeMove(100, -5, boost = false, quietMs = quiet))
        // Muted or silent, and a stored figure out of range, never turn it on.
        assertEquals(SeekMath.VolumeMove(5, null), SeekMath.volumeMove(0, 5, boost = false, quietMs = quiet))
        assertEquals(SeekMath.VolumeMove(100, true), SeekMath.volumeMove(900, 5, boost = false, quietMs = quiet))
        assertEquals(SeekMath.VolumeMove(100, null), SeekMath.volumeMove(100, 5, boost = false, quietMs = quiet, boostable = false))
    }

    @Test
    fun `the wheel turns volume, or seeks with shift`() {
        assertEquals(PlayerAction.VolumeBy(5), SeekMath.wheel(-1f, seek = false))
        assertEquals(PlayerAction.VolumeBy(-5), SeekMath.wheel(1f, seek = false))
        assertEquals(PlayerAction.SeekBy(10_000), SeekMath.wheel(-1f, seek = true))
        assertEquals(PlayerAction.SeekBy(-10_000), SeekMath.wheel(2f, seek = true))
        assertNull(SeekMath.wheel(0f, seek = false))
    }

    @Test
    fun `fine speed steps round and clamp`() {
        assertEquals(1.1f, SeekMath.fineSpeed(1f, up = true))
        assertEquals(0.9f, SeekMath.fineSpeed(1f, up = false))
        assertEquals(SeekMath.MAX_SPEED, SeekMath.fineSpeed(4f, up = true))
        assertEquals(SeekMath.MIN_SPEED, SeekMath.fineSpeed(0.3f, up = false))
        assertEquals("1.1x", SeekMath.speedLabel(1.1f))
        assertEquals("1.25x", SeekMath.speedLabel(1.25f))
        assertEquals("2x", SeekMath.speedLabel(2f))
        assertEquals(1.25f, SeekMath.nextSpeedStop(1f))
    }

    @Test
    fun `remaining time`() {
        assertEquals("-1:00", SeekMath.remaining(60_000, 120_000))
    }

    @Test
    fun `track cycling treats subtitles off as a stop`() {
        fun sub(id: Int, selected: Boolean) = MediaTrack(id, TrackType.Subtitle, null, "en", "ass", null, selected, false, false)
        val none = listOf(sub(1, false), sub(2, false))
        assertEquals(1, none.cycle(TrackType.Subtitle, forward = true)?.id)
        val first = listOf(sub(1, true), sub(2, false))
        assertEquals(2, first.cycle(TrackType.Subtitle, forward = true)?.id)
        assertNull(first.cycle(TrackType.Subtitle, forward = false))
        val last = listOf(sub(1, false), sub(2, true))
        assertNull(last.cycle(TrackType.Subtitle, forward = true))
    }

    @Test
    fun `wheel actions follow the wheel seeks setting`() {
        // Default: vertical is volume, Shift (vertical or the swapped horizontal delta) seeks.
        assertEquals(PlayerAction.VolumeBy(5), SeekMath.wheelAction(0f, -1f, shift = false, wheelSeeks = false))
        assertEquals(PlayerAction.SeekBy(-10_000), SeekMath.wheelAction(0f, 1f, shift = true, wheelSeeks = false))
        assertEquals(PlayerAction.SeekBy(-10_000), SeekMath.wheelAction(1f, 0f, shift = true, wheelSeeks = false))
        // The setting swaps them.
        assertEquals(PlayerAction.SeekBy(10_000), SeekMath.wheelAction(0f, -1f, shift = false, wheelSeeks = true))
        assertEquals(PlayerAction.VolumeBy(-5), SeekMath.wheelAction(1f, 0f, shift = true, wheelSeeks = true))
        // A real horizontal wheel always seeks, right going forward.
        assertEquals(PlayerAction.SeekBy(10_000), SeekMath.wheelAction(1f, 0f, shift = false, wheelSeeks = false))
        assertEquals(PlayerAction.SeekBy(-10_000), SeekMath.wheelAction(-1f, 0f, shift = false, wheelSeeks = true))
        assertNull(SeekMath.wheelAction(0f, 0f, shift = false, wheelSeeks = false))
    }
}
