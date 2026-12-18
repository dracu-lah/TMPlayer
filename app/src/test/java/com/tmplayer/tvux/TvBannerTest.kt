package com.tmplayer.tvux

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * The TV launcher banner shows the mark and the name "TMPlayer", and keeps both inside the margin
 * a launcher crops for its focus animation. Renders at 320x180 and 640x360 into
 * `design/tv-banner/` so a person can look at it.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "xhdpi")
class TvBannerTest {
    private fun render(width: Int, height: Int): Bitmap {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val drawable = checkNotNull(ResourcesCompat.getDrawable(context.resources, R.drawable.tv_banner, null))
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(Canvas(bitmap))
        return bitmap
    }

    private fun ink(pixel: Int): Boolean {
        val r = pixel shr 16 and 0xFF
        val g = pixel shr 8 and 0xFF
        val b = pixel and 0xFF
        return r < 0x40 && g < 0x40 && b < 0x48
    }

    /** The bounds of the dark pixels (the name on the soft white banner), or null when there are none. */
    private fun brightBounds(bitmap: Bitmap, fromX: Int): IntArray? {
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = -1
        var maxY = -1
        for (y in 0 until bitmap.height) for (x in fromX until bitmap.width) {
            if (!ink(bitmap.getPixel(x, y))) continue
            if (x < minX) minX = x
            if (x > maxX) maxX = x
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        return if (maxX < 0) null else intArrayOf(minX, minY, maxX, maxY)
    }

    @Test
    fun bannerShowsTheNameInsideTheCropMargin() {
        val dir = File("../design/tv-banner").absoluteFile.also { it.mkdirs() }
        for ((w, h) in listOf(320 to 180, 640 to 360)) {
            val bitmap = render(w, h)
            FileOutputStream(File(dir, "tv-banner-${w}x$h.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertEquals(w, bitmap.width)
            // The name sits right of the mark (the mark ends near 31% of the width).
            val name = brightBounds(bitmap, fromX = w * 33 / 100)
            assertTrue("no name drawn at ${w}x$h", name != null)
            val (minX, minY, maxX, maxY) = name!!
            assertTrue("name too small at ${w}x$h", maxX - minX > w * 40 / 100)
            // Inside the 5 percent margin a launcher may crop.
            assertTrue(minX >= w * 5 / 100 && maxX <= w * 95 / 100)
            assertTrue(minY >= h * 5 / 100 && maxY <= h * 95 / 100)
        }
    }


}
