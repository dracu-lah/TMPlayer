package com.tmplayer.ui.browse

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.DrainMainLooperRule
import com.tmplayer.ui.components.SensitiveCover
import com.tmplayer.ui.theme.TMPlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Below Android 12 `Modifier.blur` draws nothing, so the cover's blur is made by the app
 * ([com.tmplayer.ui.components.BlurredPicture]): the minithumbnail blurred with the "18+" label,
 * and never the sharp picture. The shot is API 26 (the oldest native-graphics Robolectric has
 * here): the code path is the same for API 23 to 30.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SensitiveFallbackRenderTest {

    @get:Rule
    val drain = DrainMainLooperRule()

    @Test
    @Config(sdk = [26], qualifiers = "w411dp-h891dp-port-night-xhdpi")
    fun `the cover is the blurred minithumbnail and the label below Android 12 too`() {
        // Stripes in the preview: blurred they are soft bands.
        val mini = Bitmap.createBitmap(40, 22, Bitmap.Config.ARGB_8888).also { bmp ->
            val paint = Paint()
            for (x in 0 until 40) {
                paint.color = if ((x / 4) % 2 == 0) Color.rgb(0xC0, 0x30, 0x30) else Color.rgb(0x30, 0x30, 0xC0)
                Canvas(bmp).drawRect(x.toFloat(), 0f, x + 1f, 22f, paint)
            }
        }
        val bytes = ByteArrayOutputStream().also { mini.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent {
            TMPlayerTheme { Box(Modifier.size(360.dp, 203.dp)) { SensitiveCover(bytes) } }
        }
        val root = activity.window.decorView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        // Here the card is laid out as it is drawn, and its blurred copy is made off the main
        // thread once it has a size: drawn, left to work in real time, then drawn again.
        repeat(3) {
            repeat(20) {
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100))
                Thread.sleep(25)
            }
            root.draw(Canvas(bitmap))
        }
        val file = File("../build/device-test/review/sensitive-fallback-api26.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
        // The cover is drawn: more than one colour across a row of the card (not a blank tile).
        val y = (bitmap.height * 0.15f).toInt()
        val colours = (0 until bitmap.width step 4).map { bitmap.getPixel(it, y) }.toSet()
        assertTrue("expected the preview's bands, got ${colours.size} colours", colours.size > 2)
        assertEquals(bitmap.width, root.width)
    }
}
