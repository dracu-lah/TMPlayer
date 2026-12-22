package com.tmplayer.ui.browse

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.tmplayer.data.FormFactor
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.BackdropArt
import com.tmplayer.ui.components.Cover
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The hero's words and the bar's tabs over the worst pictures (TH-1): white, a checkerboard and
 * black, on the dark, black and light themes. What stands behind each text is read from a render of
 * the picture and its fades alone, at the 99.5th percentile against the text, and must be 4.5:1.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi")
class TvHeroContrastTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    @After
    fun tearDown() {
        FormFactor.override(false)
        Motion.reduced = false
    }

    private enum class Theme(val dark: Boolean, val black: Boolean) { Dark(true, false), Black(true, true), Light(false, false) }

    private fun picture(kind: String): Bitmap {
        val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(1280 * 720) { i ->
            val x = i % 1280
            val y = i / 1280
            when (kind) {
                "white" -> -1
                "black" -> 0xFF000000.toInt()
                else -> if ((x / 40 + y / 40) % 2 == 0) -1 else 0xFF000000.toInt()
            }
        }
        bitmap.setPixels(pixels, 0, 1280, 0, 0, 1280, 720)
        return bitmap
    }

    private var scene by mutableStateOf<Pair<Theme, String>?>(null)
    private var soft = Color.Unspecified
    private var text = Color.Unspecified
    private var muted = Color.Unspecified

    private fun show() {
        FormFactor.override(true)
        Motion.reduced = true
        rule.setContent {
            val (theme, kind) = scene ?: return@setContent
            TmMaterialTheme(dark = theme.dark, black = theme.black) {
                soft = Tone.soft
                text = Tone.text
                muted = Tone.muted
                val art = remember(kind) { BackdropArt(picture = picture(kind).asImageBitmap()) }
                val ground = remember(theme) { mutableStateOf(Color.Black) }
                Box(Modifier.fillMaxSize().background(Tone.background)) {
                    TvHeroPicture(art, Cover("Orbit Nine", null, 0), ground, topFade = true, Modifier.fillMaxWidth().height(TV_BAR_HEIGHT + tvFeaturedHeight(540.dp)))
                }
            }
        }
    }

    private fun contrast(a: Float, b: Float): Float = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)

    /** The contrast of [ink] against the worst half per cent of what lies in the box (dp). */
    private fun worst(bitmap: Bitmap, left: Int, top: Int, right: Int, bottom: Int, ink: Color): Float {
        val d = rule.activity.resources.displayMetrics.density
        val seen = ArrayList<Float>()
        for (y in (top * d).toInt() until (bottom * d).toInt() step 2) {
            for (x in (left * d).toInt() until (right * d).toInt() step 2) seen += Color(bitmap.getPixel(x, y)).luminance()
        }
        seen.sort()
        val light = ink.luminance() > 0.5f
        val at = if (light) seen[(seen.size * 0.995f).toInt()] else seen[(seen.size * 0.005f).toInt()]
        return contrast(ink.luminance(), at)
    }

    @Test
    fun `facts, description and tabs read on every picture and theme`() {
        show()
        for (theme in Theme.entries) {
            for (kind in listOf("white", "checker", "black")) {
                scene = theme to kind
                rule.waitForIdle()
                // The page's colour is read from the picture off the main thread.
                Thread.sleep(300)
                rule.waitForIdle()
                val bitmap = rule.onRoot().captureToImage().asAndroidBitmap()
                val facts = worst(bitmap, 48, 190, 496, 220, text)
                val desc = worst(bitmap, 48, 215, 496, 278, soft)
                val tabs = worst(bitmap, 96, 39, 600, 63, muted)
                assertTrue("$theme $kind facts $facts", facts >= 4.5f)
                assertTrue("$theme $kind description $desc", desc >= 4.5f)
                assertTrue("$theme $kind tabs $tabs", tabs >= 4.5f)
            }
        }
    }
}
