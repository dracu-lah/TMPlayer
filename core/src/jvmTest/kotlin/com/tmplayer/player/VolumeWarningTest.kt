package com.tmplayer.player

import com.tmplayer.data.SettingsStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import kotlin.math.max
import kotlin.math.min

/** The volume above 100 per cent: the yellow zone, the colour token and the rule for the warning line. */
class VolumeWarningTest {

    private val s = 1_000L

    // ---- the colour -------------------------------------------------------------------------

    @Test
    fun `the colour changes exactly at 100 and not at 101`() {
        assertFalse(VolumeWarning.isAbove(99))
        assertFalse(VolumeWarning.isAbove(100))
        assertTrue(VolumeWarning.isAbove(101))
        assertTrue(VolumeWarning.isAbove(200))
        assertEquals(0f, VolumeWarning.aboveShare(100), 0f)
        assertEquals(0.5f, VolumeWarning.aboveShare(150), 0f)
        assertEquals(1f, VolumeWarning.aboveShare(200), 0f)
        assertEquals(0f, VolumeWarning.aboveShare(40), 0f)
    }

    @Test
    fun `the crossfade is 150 ms and none when motion is reduced`() {
        assertEquals(150, VolumeWarning.crossfadeMs(reduceMotion = false))
        assertEquals(0, VolumeWarning.crossfadeMs(reduceMotion = true))
    }

    @Test
    fun `the yellow token is one value and holds AA 3 to 1 against the dark scrim and black`() {
        assertEquals(0xFFFFD600L, VolumeWarning.YELLOW_ARGB)
        assertEquals("#FFD600", VolumeWarning.YELLOW_HEX)
        val yellow = luminance(0xFFD600)
        // The gauge's scrim #101014 at full strength (the worst case is a light frame behind it at 80 per cent).
        assertTrue(contrast(yellow, luminance(0x101014)) >= 3.0)
        assertTrue(contrast(yellow, luminance(0x000000)) >= 3.0)
        // Over a white frame through the scrim's 80 per cent: 0.8 of #101014 plus 0.2 white.
        val blended = (0x10 * 0.8 + 255 * 0.2).toInt()
        assertTrue(contrast(yellow, luminance((blended shl 16) or (blended shl 8) or (0x14 * 8 / 10 + 51))) >= 3.0)
    }

    private fun luminance(rgb: Int): Double {
        fun lin(c: Int): Double = (c / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin((rgb shr 16) and 0xFF) + 0.7152 * lin((rgb shr 8) and 0xFF) + 0.0722 * lin(rgb and 0xFF)
    }

    private fun contrast(a: Double, b: Double) = (max(a, b) + 0.05) / (min(a, b) + 0.05)

    @Test
    fun `garbage levels clamp to 0 to 200`() {
        assertEquals(0, VolumeWarning.clamp(Float.NaN))
        assertEquals(0, VolumeWarning.clamp(-40f))
        assertEquals(200, VolumeWarning.clamp(500f))
        assertEquals(200, VolumeWarning.clamp(Float.POSITIVE_INFINITY))
        assertEquals(0, VolumeWarning.clamp(Float.NEGATIVE_INFINITY))
        assertEquals(200, VolumeWarning.clamp(Int.MAX_VALUE))
        assertEquals(0, VolumeWarning.clamp(Int.MIN_VALUE))
        assertEquals(150, VolumeWarning.percentOfLevel(1.5f))
        assertEquals(0, VolumeWarning.percentOfLevel(Float.NaN))
        assertEquals(200, VolumeWarning.percentOfLevel(9f))
        assertFalse(VolumeWarning.isAbove(-5))
        assertTrue(VolumeWarning.isAbove(500))
    }

    // ---- the rule ---------------------------------------------------------------------------

    @Test
    fun `passing 100 upwards shows once, with the tick and 2 and a half seconds`() {
        val rule = VolumeWarningRule()
        rule.sync(90f)
        assertEquals(VolumeWarning.Decision.NONE, rule.observe(95f, 0))
        val shown = rule.observe(101f, 1 * s)
        assertTrue(shown.show)
        assertTrue(shown.haptic)
        assertEquals(2_500L, shown.holdMs)
    }

    @Test
    fun `exactly 100 is not above`() {
        val rule = VolumeWarningRule()
        rule.sync(50f)
        assertFalse(rule.observe(100f, 0).show)
        assertTrue(rule.observe(101f, 1).show)
    }

    @Test
    fun `staying above does not repeat`() {
        val rule = VolumeWarningRule()
        rule.sync(90f)
        assertTrue(rule.observe(120f, 0).show)
        for (i in 1..40) assertFalse(rule.observe(100f + 2 * i, i * 1_000L).show)
        assertFalse(rule.observe(200f, 60 * s).show)
    }

    @Test
    fun `down to 100 and up again shows after the 10 second gap, not before`() {
        val rule = VolumeWarningRule()
        rule.sync(90f)
        assertTrue(rule.observe(130f, 0).show)
        assertFalse(rule.observe(100f, 2 * s).show)
        // Back up inside the gap: lost, not queued.
        assertFalse(rule.observe(140f, 5 * s).show)
        assertFalse(rule.observe(150f, 9 * s).show)
        assertFalse(rule.observe(100f, 9_500L).show)
        assertFalse(rule.observe(110f, 9_999L).show)
        assertFalse(rule.observe(100f, 10_100L).show)
        assertTrue(rule.observe(110f, 10_000L + 1_000L).show)
    }

    @Test
    fun `a drag that starts above 100 is not a crossing`() {
        val rule = VolumeWarningRule()
        rule.sync(180f)
        assertFalse(rule.observe(170f, 0).show)
        assertFalse(rule.observe(185f, 1).show)
        // Down to 100 and further, then up: that one is.
        assertFalse(rule.observe(60f, 2).show)
        assertTrue(rule.observe(101f, 3).show)
    }

    @Test
    fun `the first level seen without a start is not judged`() {
        val rule = VolumeWarningRule()
        assertFalse(rule.observe(150f, 0).show)
        assertFalse(rule.observe(160f, 1).show)
    }

    @Test
    fun `garbage levels clamp and never throw`() {
        val rule = VolumeWarningRule()
        rule.sync(Float.NaN)
        assertFalse(rule.observe(Float.NaN, 0).show)
        assertTrue(rule.observe(500f, 1).show)
        assertFalse(rule.observe(-20f, 2).show)
        assertFalse(rule.observe(Float.POSITIVE_INFINITY.coerceAtMost(100f), 3).show)
        assertTrue(rule.observe(Float.POSITIVE_INFINITY, 20 * s).show)
    }

    @Test
    fun `the first time on an install keeps the line for 4 seconds`() {
        val rule = VolumeWarningRule()
        rule.sync(80f)
        assertEquals(4_000L, rule.observe(120f, 0, firstTime = true).holdMs)
    }

    @Test
    fun `with the setting off nothing shows and no tick, but the level is still followed`() {
        val rule = VolumeWarningRule()
        rule.sync(80f)
        val off = rule.observe(150f, 0, enabled = false)
        assertEquals(VolumeWarning.Decision.NONE, off)
        // Turned on while above: staying above is not a crossing.
        assertFalse(rule.observe(160f, 1 * s).show)
        // And the gap was never started by the silenced crossing.
        assertFalse(rule.observe(90f, 2 * s).show)
        assertTrue(rule.observe(110f, 3 * s).show)
    }

    @Test
    fun `where the boost is not applied the rule stays quiet for the existing note to speak`() {
        val rule = VolumeWarningRule()
        rule.sync(80f)
        assertEquals(VolumeWarning.Decision.NONE, rule.observe(150f, 0, applied = false))
    }

    @Test
    fun `the TV and desktop switch is a jump from 100 to the boosted level and warns`() {
        val rule = VolumeWarningRule()
        rule.sync(100f)
        assertTrue(rule.observe(200f, 0).show)
        // Off and on again within 10 seconds: quiet; after: warns again.
        rule.observe(100f, 3 * s)
        assertFalse(rule.observe(200f, 6 * s).show)
        rule.observe(100f, 12 * s)
        assertTrue(rule.observe(200f, 13 * s).show)
    }

    @Test
    fun `a clock that went backwards never locks the warning out`() {
        val rule = VolumeWarningRule()
        rule.sync(90f)
        assertTrue(rule.observe(120f, 100 * s).show)
        rule.observe(90f, 101 * s)
        assertTrue(rule.observe(120f, 5 * s).show)
    }

    // ---- the haptic -------------------------------------------------------------------------

    @Test
    fun `the tick is for a phone with the warning on, haptics on and motion not reduced`() {
        assertTrue(VolumeWarning.hapticAllowed(phone = true, warningOn = true, appHaptics = true, reduceMotion = false))
        assertFalse(VolumeWarning.hapticAllowed(phone = false, warningOn = true, appHaptics = true, reduceMotion = false))
        assertFalse(VolumeWarning.hapticAllowed(phone = true, warningOn = false, appHaptics = true, reduceMotion = false))
        assertFalse(VolumeWarning.hapticAllowed(phone = true, warningOn = true, appHaptics = false, reduceMotion = false))
        assertFalse(VolumeWarning.hapticAllowed(phone = true, warningOn = true, appHaptics = true, reduceMotion = true))
    }

    // ---- the setting ------------------------------------------------------------------------

    @Test
    fun `the setting is on by default and kept per device`() = runBlocking {
        val file = Files.createTempDirectory("tm-vw").resolve(SettingsStore.FILE_NAME).toFile()
        val settings = SettingsStore(SettingsStore.openDataStore(file))
        assertTrue(settings.volumeWarning.first())
        assertTrue(settings.volumeWarningNow())
        settings.setVolumeWarning(false)
        assertFalse(settings.volumeWarning.first())
        assertFalse(settings.volumeWarningNow())
    }
}
