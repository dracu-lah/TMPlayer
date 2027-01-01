package com.tmplayer.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.text.Layout
import android.view.View
import androidx.media3.common.text.Cue
import androidx.media3.ui.SubtitleView
import androidx.test.core.app.ApplicationProvider
import com.tmplayer.R
import com.tmplayer.data.FormFactor
import com.tmplayer.data.MediaItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * A television's subtitles stay where they were once the controls have come and gone (reported as
 * vanishing with them, 2027-01-01, never reproduced): the real [PlayerActivity], the drawn pixels
 * compared before the row came up and after it went, by its timeout and by Back.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvSubtitlesAfterControlsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @After fun reset() = FormFactor.override(false)

    private fun item() = MediaItem(1L, 2L, 3, "Clip", 1_000_000L, 60, "video/mp4", 0, null, 0)

    private fun field(o: Any, n: String) = o.javaClass.getDeclaredField(n).apply { isAccessible = true }
    private fun idle(ms: Long) = repeat((ms / 20).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20)) }

    private fun cues(): Map<String, List<Cue>> {
        val picture = Bitmap.createBitmap(400, 60, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        fun text(s: String) = Cue.Builder().setText(s)
        return linkedMapOf(
            "text" to listOf(text("One line here\nand a second one").build()),
            "ssaLow" to listOf(
                text("Styled line").setLine(0.95f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_END)
                    .setPosition(0.5f).setPositionAnchor(Cue.ANCHOR_TYPE_MIDDLE).setTextAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setTextSize(0.06f, Cue.TEXT_SIZE_TYPE_FRACTIONAL_IGNORE_PADDING).build(),
            ),
            "ssaTop" to listOf(text("Top sign").setLine(0.05f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START).build()),
            "picture" to listOf(
                Cue.Builder().setBitmap(picture).setLine(0.88f, Cue.LINE_TYPE_FRACTION).setLineAnchor(Cue.ANCHOR_TYPE_START)
                    .setPosition(0.3f).setPositionAnchor(Cue.ANCHOR_TYPE_START).setSize(0.4f).setBitmapHeight(0.06f).build(),
            ),
        )
    }

    /** Where the lines draw on the screen: how many light pixels, and from which row to which. */
    private fun ink(root: View, subs: View): String {
        val b = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.translate(subs.left + subs.translationX, subs.top + subs.translationY)
        if (subs.isShown && subs.alpha > 0.01f) subs.draw(c)
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
        var n = 0
        var top = -1
        var bottom = -1
        for (i in px.indices) {
            if (Color.alpha(px[i]) > 128 && Color.red(px[i]) > 128) {
                n++
                if (top < 0) top = i / b.width
                bottom = i / b.width
            }
        }
        return "n=$n y=$top..$bottom"
    }

    private fun linesStayAfterTheRow() {
        FormFactor.override(true)
        val controller = Robolectric.buildActivity(PlayerActivity::class.java, PlayerActivity.intent(context, item()))
        val activity = controller.create().start().resume().visible().get()
        idle(200)
        activity.findViewById<View>(R.id.status_overlay).visibility = View.GONE
        val root = activity.findViewById<View>(R.id.player_root)
        val subs = activity.findViewById<SubtitleView>(R.id.subtitles)
        val row = field(activity, "controls").get(activity) as PlayerControls
        val show = PlayerActivity::class.java.getDeclaredMethod("showCues", List::class.java).apply { isAccessible = true }
        // No video plays here, so the row's own timer is run by hand.
        val timeout = field(row, "hide").get(row) as Runnable
        val ways = mapOf("timeout" to { timeout.run() }, "Back" to { activity.onBackPressedDispatcher.onBackPressed() })
        row.hideNow()
        idle(600)
        for ((kind, list) in cues()) {
            for ((way, hide) in ways) {
                show.invoke(activity, list)
                val before = ink(root, subs)
                assertTrue("$kind draws with the controls down", !before.startsWith("n=0"))
                row.show()
                idle(600)
                assertTrue("the row is up", row.visible)
                hide()
                idle(1000)
                assertTrue("$way hides the row", !row.visible)
                assertEquals("$kind, hidden by $way", before, ink(root, subs))
            }
        }
        controller.pause().stop().destroy()
    }

    @Test @Config(sdk = [30], qualifiers = "w960dp-h540dp-land-television-xhdpi")
    fun `at 1080p the lines stay once the controls have hidden`() = linesStayAfterTheRow()

    @Test @Config(sdk = [30], qualifiers = "w960dp-h540dp-land-television-mdpi")
    fun `at 540p the lines stay once the controls have hidden`() = linesStayAfterTheRow()
}
