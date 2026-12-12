package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import androidx.fragment.app.FragmentActivity
import com.tmplayer.data.FormFactor
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The double tap and key jump answer: two stroked chevrons, "10s" and a shadow, no plate. Renders to build/device-test/review. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SeekRippleRenderTest {

    @After
    fun resetForm() = FormFactor.override(false)

    /** Draws the jump on a bright frame (the hard case for white strokes) and returns the bitmap. */
    private fun render(out: String, tv: Boolean, zone: TapZone, seconds: Long, bright: Boolean = true): Bitmap {
        FormFactor.override(tv)
        val activity = Robolectric.buildActivity(FragmentActivity::class.java).setup().get()
        val root = FrameLayout(activity).apply { setBackgroundColor(if (bright) Color.rgb(0xE8, 0xE4, 0xD8) else Color.rgb(0x20, 0x30, 0x40)) }
        activity.setContentView(root)
        val feedback = PlayerFeedback(root, null)
        val decor = activity.window.decorView
        val w = decor.width
        val h = decor.height
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        feedback.jump(zone, seconds)
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        decor.draw(Canvas(bitmap))
        val file = File("../build/device-test/review/$out").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return bitmap
    }

    /** Count of near-white pixels in [x0, x1) of the bitmap's middle band: the strokes, over a frame that is not white. */
    private fun ink(bitmap: Bitmap, x0: Int, x1: Int): Int {
        var n = 0
        for (y in bitmap.height / 4 until bitmap.height * 3 / 4) for (x in x0 until x1) {
            if (Color.red(bitmap.getPixel(x, y)) > 250 && Color.green(bitmap.getPixel(x, y)) > 250 && Color.blue(bitmap.getPixel(x, y)) > 250) n++
        }
        return n
    }

    private fun suite(tv: Boolean) {
        val name = if (tv) "tv" else "phone"
        val fwd = render("seek-ripple-$name-forward.png", tv, TapZone.Right, 10, bright = false)
        val back = render("seek-ripple-$name-back.png", tv, TapZone.Left, 20, bright = false)
        val half = fwd.width / 2
        assertTrue("$name forward ink right", ink(fwd, half, fwd.width) > 40)
        assertEquals("$name forward nothing left", 0, ink(fwd, 0, half))
        assertTrue("$name back ink left", ink(back, 0, half) > 40)
        assertEquals("$name back nothing right", 0, ink(back, half, back.width))
        render("seek-ripple-$name-forward-bright.png", tv, TapZone.Right, 10)
        render("seek-ripple-$name-back-bright.png", tv, TapZone.Left, 30)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-mdpi")
    fun `forward and back draw on their own side on a phone`() = suite(tv = false)

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-mdpi")
    fun `forward and back draw on their own side on a television`() = suite(tv = true)

    @Test
    fun `the figure is the short seconds form`() {
        assertEquals("10s", seekLabel(10, 1f, back = false))
        assertEquals("30s", seekLabel(30, 1f, back = true))
    }
}
