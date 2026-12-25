package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import com.tmplayer.data.Effects
import com.tmplayer.ui.components.BackdropArt
import com.tmplayer.ui.components.Cover
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The television carousel's turn frame by frame: the picture cross-fades and the page's tint glides
 * at Full, and are over in a short fade at Subtle. With WRITE_SHOTS=1 the frames go to
 * `design/motion-2026-12-24/carousel/` as one strip per level.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-mdpi")
class CarouselTurnFilmTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.level = Effects.Full
    }

    private fun picture(colour: Int): BackdropArt {
        val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(colour)
        return BackdropArt(picture = bitmap.asImageBitmap())
    }

    private var art by mutableStateOf(picture(RED))

    /** The frames at [times] ms after the picture changes. */
    private fun turn(level: Effects, times: List<Long>): List<Bitmap> {
        FormFactor.override(true)
        Motion.level = level
        show()
        // The colour is read off the main thread.
        rule.waitForIdle()
        Thread.sleep(300)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        val next = picture(BLUE)
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread {
            art = next
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        // The new picture's colour is read off the main thread.
        rule.mainClock.advanceTimeByFrame()
        Thread.sleep(300)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        var at = 0L
        return times.map { time ->
            rule.mainClock.advanceTimeBy(time - at)
            at = time
            rule.onRoot().captureToImage().asAndroidBitmap()
        }
    }

    private fun show() = rule.setContent {
        TmMaterialTheme(dark = true) {
            val ground = remember { mutableStateOf(androidx.compose.ui.graphics.Color.Black) }
            Box(Modifier.fillMaxSize().background(Tone.background)) {
                TvHeroPicture(art, Cover("Orbit Nine", null, 0), ground, topFade = true, Modifier.fillMaxSize())
            }
        }
    }

    private fun write(name: String, frames: List<Bitmap>) {
        if (System.getenv("WRITE_SHOTS") != "1") return
        val width = frames.first().width / 3
        val height = frames.first().height / 3
        val strip = Bitmap.createBitmap(width, height * frames.size + 4 * (frames.size - 1), Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(strip)
        frames.forEachIndexed { i, frame ->
            canvas.drawBitmap(Bitmap.createScaledBitmap(frame, width, height, true), 0f, i * (height + 4f), null)
        }
        val dir = File("../design/motion-2026-12-24/carousel").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { strip.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** A pixel of the page's tint: at the start edge, where only the page's colour stands. */
    private fun Bitmap.tint() = getPixel(4, height / 4)

    /** A pixel of the picture, clear of the fades. */
    private fun Bitmap.picture() = getPixel(width - 8, height / 3)

    @Test
    fun `full cross-fades the picture and glides the tint`() {
        val frames = turn(Effects.Full, listOf(16L, 60, 120, 320, 480))
        write("tv-full-16-60-120-320-480ms", frames)
        assertNotEquals(frames[1].picture(), frames[4].picture())
        assertNotEquals(frames[1].tint(), frames[2].tint())
        assertNotEquals(frames[2].tint(), frames[4].tint())
    }

    @Test
    fun `subtle is over in a short fade`() {
        val frames = turn(Effects.Subtle, listOf(48L, 300, 480))
        write("tv-subtle-48-300-480ms", frames)
        assertNotEquals(frames[0].picture(), frames[1].picture())
        assertEquals(frames[1].picture(), frames[2].picture())
        assertEquals(frames[1].tint(), frames[2].tint())
    }

    @Test
    fun `the same picture arriving again leaves the fade running`() {
        val frames = turn(Effects.Full, listOf(80L))
        // The bars scan hands the same bitmap over in a new art.
        rule.runOnUiThread {
            art = BackdropArt(picture = art.picture, cropTop = 2, cropFoot = 2)
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        val after = rule.onRoot().captureToImage().asAndroidBitmap()
        rule.mainClock.advanceTimeBy(1_000)
        val done = rule.onRoot().captureToImage().asAndroidBitmap()
        // Still a mix: the red of the picture before shows through the blue.
        val red = { frame: Bitmap -> android.graphics.Color.red(frame.picture()) }
        assertTrue("mid ${red(frames[0])} done ${red(done)}", red(frames[0]) > red(done) + 16)
        assertTrue("after ${red(after)} done ${red(done)}", red(after) > red(done) + 16)
    }

    @Test
    fun `off is final on the first frame, prepared or not`() {
        FormFactor.override(true)
        Motion.level = Effects.Off
        show()
        rule.waitForIdle()
        Thread.sleep(300)
        rule.mainClock.advanceTimeBy(1_000)
        val red = rule.onRoot().captureToImage().asAndroidBitmap().tint()
        rule.mainClock.autoAdvance = false
        // A read off the main thread never comes back: only a read on the spot can tint the first frame.
        val never = java.util.concurrent.CountDownLatch(1)
        val read = heroColourReader
        heroColourReader = {
            if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) never.await()
            read(it)
        }
        // Never seen before, as after Left or Right: its colour has not been read.
        rule.runOnUiThread {
            art = picture(BLUE)
            androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        val first = rule.onRoot().captureToImage().asAndroidBitmap()
        Thread.sleep(300)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeBy(1_000)
        val last = rule.onRoot().captureToImage().asAndroidBitmap()
        heroColourReader = read
        never.countDown()
        write("tv-off-first-and-last", listOf(first, last))
        assertNotEquals("tinted by the new picture", red, first.tint())
        assertEquals(last.picture(), first.picture())
        assertEquals(last.tint(), first.tint())
    }

    private companion object {
        const val RED = 0xFFC03030.toInt()
        const val BLUE = 0xFF3040C0.toInt()
    }
}
