package com.tmplayer.ui.theme

import android.graphics.Bitmap
import android.graphics.RecordingCanvas
import android.graphics.RenderNode
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.DrainMainLooperRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** [boundedRedraw] records into a node of the element's own size on a hardware canvas, and only there (PC-1). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-port-xhdpi")
class BoundedRedrawTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val drain = DrainMainLooperRule()

    private lateinit var view: View
    private var drawnOn: android.graphics.Canvas? = null
    private var draws = 0
    private var plainDraws = 0

    private fun show() {
        rule.setContent {
            view = LocalView.current
            Box(
                Modifier.padding(20.dp).size(24.dp, 6.dp).boundedRedraw().drawBehind {
                    drawnOn = drawContext.canvas.nativeCanvas
                    draws++
                },
            )
            Box(Modifier.size(24.dp, 6.dp).drawBehind { plainDraws++ })
        }
        rule.waitForIdle()
    }

    /** The page drawn again on [canvas], as a new frame would: how often, and on what. */
    private fun drawOn(canvas: android.graphics.Canvas): Pair<Int, android.graphics.Canvas?> = rule.runOnUiThread {
        drawnOn = null
        draws = 0
        plainDraws = 0
        view.invalidate()
        view.draw(canvas)
        draws to drawnOn
    }

    @Test
    fun `on a hardware canvas the content is drawn once, in a node as big as the element`() {
        show()
        val window = RenderNode("window").apply { setPosition(0, 0, view.width, view.height) }
        val canvas = window.beginRecording()
        val (times, inside) = drawOn(canvas)
        window.endRecording()
        assertEquals(1, times)
        assertTrue("$inside", inside is RecordingCanvas)
        assertNotSame(canvas, inside)
        assertEquals(48, inside!!.width)
        assertEquals(12, inside.height)
    }

    @Test
    fun `on a bitmap it is drawn as usual`() {
        show()
        val canvas = android.graphics.Canvas(Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888))
        val (times, on) = drawOn(canvas)
        assertTrue("drawn", times > 0)
        // Compose itself may draw more than once without a hardware canvas: as often as a plain element.
        assertEquals(plainDraws, times)
        assertTrue("$on", on !is RecordingCanvas)
    }
}
