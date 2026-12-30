package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.media3.common.text.Cue
import androidx.media3.ui.SubtitleView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Subtitles in the small window: inside the frame at its sizes, two lines, right to left, whatever
 * the system's font scale. Writes `build/device-test/review/subtitles-pip.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class SubtitlePipTest {

    private val two = "Where were you last night?\nI waited for an hour."
    private val rtl = "- مرحبا بك.\n- أين كنت الليلة الماضية؟"
    private val long = "I waited for an hour by the station and then I walked all the way home in the rain."

    private fun cues(text: String) = SubtitleCueFit.fit(listOf(Cue.Builder().setText(text).build()), SubtitleStyle(), 1f)

    private val density get() = RuntimeEnvironment.getApplication().resources.displayMetrics.density

    /** The view as the small window of [widthDp] draws it, 16 by 9. */
    private fun draw(widthDp: Int, text: String): Pair<SubtitleView, Bitmap> {
        val width = (widthDp * density).toInt()
        val height = width * 9 / 16
        val view = SubtitleView(RuntimeEnvironment.getApplication())
        val cues = cues(text)
        view.setCues(cues)
        SubtitlePip.apply(view, width, height, SubtitleStyle(), cues)
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return view to bitmap
    }

    private fun inked(bitmap: Bitmap): List<Int> =
        (0 until bitmap.height).filter { y -> (0 until bitmap.width).any { Color.alpha(bitmap.getPixel(it, y)) != 0 } }

    private fun check(widthDp: Int, text: String): Bitmap {
        val (view, bitmap) = draw(widthDp, text)
        assertEquals(View.VISIBLE, view.visibility)
        val rows = inked(bitmap)
        assertTrue("$widthDp: nothing drawn", rows.isNotEmpty())
        assertTrue("$widthDp: cut at the top or bottom", rows.first() > 0 && rows.last() < bitmap.height - 1)
        assertTrue("$widthDp: cut at a side", (0 until bitmap.height).none { Color.alpha(bitmap.getPixel(0, it)) != 0 || Color.alpha(bitmap.getPixel(bitmap.width - 1, it)) != 0 })
        assertTrue("$widthDp: more than half the window", rows.last() - rows.first() < bitmap.height / 2)
        return bitmap
    }

    @Test
    fun twoLinesStayInsideTheWindowInBothDirections() {
        val pictures = listOf(240, 400).flatMap { width -> listOf(two, rtl, long).map { check(width, it) } }
        val sheet = Bitmap.createBitmap(pictures.maxOf { it.width }, pictures.sumOf { it.height + 8 }, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        var top = 0f
        for (picture in pictures) {
            canvas.save()
            canvas.clipRect(0f, top, picture.width.toFloat(), top + picture.height)
            canvas.drawColor(Color.rgb(40, 40, 48))
            canvas.drawBitmap(picture, 0f, top, null)
            canvas.restore()
            top += picture.height + 8
        }
        val file = File("../build/device-test/review/subtitles-pip.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun aLongCueIsMadeSmallerToKeepTwoLines() {
        val width = (400 * density).toInt()
        val size = SubtitlePip.textPx(width, width * 9 / 16, density, SubtitleStyle(), cues(long))
        assertTrue(SubtitlePip.lines(cues(long).first(), size, (width * 0.9f).toInt()) <= SubtitlePip.MAX_LINES)
    }

    @Test
    fun theSystemsFontScaleDoesNotGrowTheLines() {
        val before = SubtitlePip.textPx(480, 270, density, SubtitleStyle(), cues(two))
        RuntimeEnvironment.setFontScale(2f)
        assertEquals(before, SubtitlePip.textPx(480, 270, density, SubtitleStyle(), cues(two)), 0f)
        check(240, two)
    }

    @Test
    fun underTheSmallestWidthTheyAreHidden() {
        assertEquals(View.GONE, draw(160, two).first.visibility)
        assertEquals(View.VISIBLE, draw(SubtitlePip.MIN_WIDTH_DP, two).first.visibility)
    }
}
