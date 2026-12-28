package com.tmplayer.ui

import androidx.compose.foundation.layout.size
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.components.BlurPlan
import com.tmplayer.ui.components.SensitiveCover
import com.tmplayer.ui.theme.TmMaterialTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.math.abs

/** The blur made once ([com.tmplayer.ui.components.BlurredPicture]), and the 18+ cover that stands on it staying closed. */
class StillBlurTest {

    // The v2 rule: an effect back from a background thread goes on here, as the window does it on
    // its own thread. The older rule resumed it on that thread, and the state it set there was at
    // times never composed: the blur was never asked for.
    @get:Rule
    val compose = createComposeRule()

    @After
    fun tearDown() {
        BlurPlan.make = BlurPlan::frost
    }

    /** A preview of hard stripes, its own colour per test so no earlier test's cached copy is found. */
    private fun mini(green: Int): ByteArray {
        val image = BufferedImage(40, 22, BufferedImage.TYPE_INT_RGB)
        for (x in 0 until 40) for (y in 0 until 22) image.setRGB(x, y, (if ((x / 4) % 2 == 0) 0xF00000 else 0x0000F0) or (green shl 8))
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
    }

    private fun cover(bytes: ByteArray) = compose.setContent {
        TmMaterialTheme(dark = true) { SensitiveCover(bytes, Modifier.size(240.dp, 135.dp).testTag("cover")) }
    }

    private fun settle() = repeat(3) {
        compose.waitForIdle()
        Thread.sleep(150)
    }

    /** The preview is decoded and blurred on background threads: a loaded machine takes longer than any fixed sleep. */
    private fun waitFor(done: () -> Boolean) {
        compose.waitUntil(20_000, done)
        settle()
    }

    /** How much red differs across a row near the foot, clear of the label: none on a flat cover. */
    private fun spread(): Float {
        val map = compose.onNodeWithTag("cover").captureToImage().toPixelMap()
        val reds = (0 until map.width).map { map[it, map.height * 9 / 10].red }
        return reds.max() - reds.min()
    }

    private fun sharpestStep(): Float {
        val map = compose.onNodeWithTag("cover").captureToImage().toPixelMap()
        val y = map.height * 9 / 10
        return (0 until map.width - 1).maxOf { abs(map[it, y].red - map[it + 1, y].red) }
    }

    @Test
    fun theCoverIsFlatWhileTheBlurredCopyIsBeingMade() {
        val release = CountDownLatch(1)
        // Where the blur got to, for the failure's message: seen to stall only inside a full run.
        var stage = "not asked for"
        BlurPlan.make = { source, plan ->
            stage = "held"
            release.await(20, TimeUnit.SECONDS)
            runCatching { BlurPlan.frost(source, plan) }.onFailure { stage = "threw $it" }.onSuccess { stage = "made" }.getOrThrow()
        }
        cover(mini(green = 10))
        settle()
        assertTrue("nothing of the picture before its blur is made, spread ${spread()}", spread() < 0.02f)
        release.countDown()
        runCatching { waitFor { spread() > 0.1f } }.onFailure { throw AssertionError("the blur never showed: $stage, spread ${spread()}", it) }
        assertTrue("the blurred picture once made, spread ${spread()}", spread() > 0.1f)
        assertTrue("and no hard edge in it, step ${sharpestStep()}", sharpestStep() < 0.2f)
    }

    @Test
    fun theCoverStaysFlatWhenTheBlurFails() {
        val tried = AtomicInteger()
        BlurPlan.make = { _, _ ->
            tried.incrementAndGet()
            throw OutOfMemoryError("no room")
        }
        cover(mini(green = 20))
        waitFor { tried.get() > 0 }
        assertTrue("the blur was asked for", tried.get() > 0)
        assertTrue("never the clear picture, spread ${spread()}", spread() < 0.02f)
    }

    @Test
    fun oneCopyIsMadeForAPictureAtASize() {
        val made = AtomicInteger()
        BlurPlan.make = { source, plan ->
            made.incrementAndGet()
            BlurPlan.frost(source, plan)
        }
        cover(mini(green = 30))
        waitFor { made.get() > 0 }
        settle()
        assertEquals(1, made.get())
    }

    @Test
    fun theCopyIsSmallAndCroppedToTheFrame() {
        val source = ImageBitmap(180, 320)
        val plan = checkNotNull(BlurPlan.of(source, IntSize(578, 325), 49.5f, BiasAlignment(0f, 0f), 0, 0))
        assertTrue("small: ${plan.outW}x${plan.outH}", plan.outW < 120 && plan.outH < 70)
        assertEquals(180, plan.srcW)
        assertEquals(101, plan.srcH)
        assertEquals((320 - 101 + 1) / 2, plan.srcY)
        assertEquals(plan.key, BlurPlan.of(source, IntSize(578, 325), 49.5f, BiasAlignment(0f, 0f), 0, 0)?.key)
        assertTrue(plan.key != BlurPlan.of(ImageBitmap(180, 320), IntSize(578, 325), 49.5f, BiasAlignment(0f, 0f), 0, 0)?.key)
        // No size yet, or nothing left after the bars are cut: nothing to make.
        assertNull(BlurPlan.of(source, IntSize.Zero, 49.5f, BiasAlignment(0f, 0f), 0, 0))
        assertNull(BlurPlan.of(source, IntSize(10, 10), 49.5f, BiasAlignment(0f, 0f), 200, 200))
    }
}
