package com.tmplayer.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.platform.testTag
import com.tmplayer.ui.player.loaderDrifts
import com.tmplayer.ui.player.loaderFadeMs
import com.tmplayer.ui.theme.Motion
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The loaders: the placeholder pulse, the spinner's still arc and the player loader's drift rule. */
class LoaderMotionTest {

    @get:Rule
    val compose = createComposeRule()

    @After
    fun reset() {
        Motion.reduced = false
        Motion.lowEnd = false
        Motion.television = false
    }

    @Test
    fun theTelevisionPulseMovesWhenAllowedAndStandsStillUnderReduceMotion() {
        Motion.television = true
        val moving = mutableListOf<Boolean>()
        val phase = androidx.compose.runtime.mutableStateOf(0)
        compose.setContent {
            MaterialTheme { phase.value.let { moving += rememberShimmer().moving } }
        }
        compose.waitForIdle()
        Motion.reduced = true
        phase.value = 1
        compose.waitForIdle()
        assertTrue(moving.first())
        assertFalse(moving.last())
    }

    @Test
    fun pulseLevelIsATriangleAndGarbageReadsAsRest() {
        assertEquals(0f, pulseLevel(0f), 0.0001f)
        assertEquals(1f, pulseLevel(0.5f), 0.0001f)
        assertEquals(0f, pulseLevel(1f), 0.0001f)
        assertEquals(0.5f, pulseLevel(0.25f), 0.0001f)
        assertEquals(0f, pulseLevel(Float.NaN), 0f)
        assertEquals(0f, pulseLevel(Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, pulseLevel(-5f), 0f)
        assertEquals(0f, pulseLevel(9f), 0f)
    }

    @Test
    fun theSpinnerComposesWithMotionAndUnderReduceMotion() {
        val shown = androidx.compose.runtime.mutableStateOf(0)
        compose.setContent {
            MaterialTheme {
                shown.value.let { IndeterminateSpinner(Modifier.testTag("spin")) }
            }
        }
        compose.onNodeWithTag("spin").assertExists()
        // Still arc under Reduce motion: no running animation, so the clock idles.
        Motion.reduced = true
        compose.waitForIdle()
        compose.onNodeWithTag("spin").assertExists()
    }

    @Test
    fun thePlayerLoaderDriftsOnlyOnAPhoneWithMotionAndAGoodGpu() {
        assertTrue(loaderDrifts(motion = true, tv = false, weakGpu = false))
        assertFalse(loaderDrifts(motion = false, tv = false, weakGpu = false))
        assertFalse(loaderDrifts(motion = true, tv = true, weakGpu = false))
        assertFalse(loaderDrifts(motion = true, tv = false, weakGpu = true))
        assertEquals(300, loaderFadeMs(tv = true))
        assertEquals(600, loaderFadeMs(tv = false))
    }
}
