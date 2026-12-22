package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Typeface
import android.text.BidiFormatter
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.StyleSpan
import androidx.media3.common.text.Cue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class SubtitleCueFitTest {

    private fun fit(cues: List<Cue>) = SubtitleCueFit.fit(cues, SubtitleStyle(), 1f)

    private fun cue(text: CharSequence) = Cue.Builder().setText(text).build()

    /**
     * Whether [line]'s full stop is drawn left of its first letter, laid out as SubtitleView lays
     * it out: Media3 1.11's BidiUtils.wrapText first, then a StaticLayout.
     */
    private fun stopOnTheLeft(line: CharSequence): Boolean {
        val wrapped = BidiFormatter.getInstance().unicodeWrap(line.toString(), TextDirectionHeuristics.LTR)
        val layout = StaticLayout.Builder.obtain(wrapped, 0, wrapped.length, TextPaint(), 2000).build()
        val first = wrapped.indexOfFirst { it in '\u0590'..'\u08FF' && it.isLetter() }
        return layout.getPrimaryHorizontal(wrapped.lastIndexOf('.')) < layout.getPrimaryHorizontal(first)
    }

    private fun checkLines() {
        for (line in listOf("مرحبا بك.", "- مرحبا بك.", "Netflix قال إنه سيعود.", "\u200Fمرحبا بك.", "OK, בוא נלך.")) {
            assertFalse("the problem this fixes: $line", stopOnTheLeft(line))
            assertTrue(line, stopOnTheLeft(fit(listOf(cue(line))).single().text!!))
        }
    }

    @Test
    fun rightToLeftLinesPutTheirFullStopOnTheLeft() = checkLines()

    @Test
    @Config(sdk = [34], qualifiers = "ar")
    fun andOnADeviceSetToArabic() = checkLines()

    @Test
    fun spansKeepTheirLetters() {
        val text = SpannableStringBuilder("Tom قال إنه سيعود غدا")
        text.setSpan(StyleSpan(Typeface.BOLD), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val out = fit(listOf(cue(text))).single().text as Spanned
        val span = out.getSpans(0, out.length, StyleSpan::class.java).single()
        assertEquals("Tom", out.substring(out.getSpanStart(span), out.getSpanEnd(span)))
        assertEquals("Tom قال إنه سيعود غدا", text.toString())
    }

    @Test
    fun theSameListComesBackWhenNothingChanges() {
        val latin = listOf(cue("Hello there."), cue("He said مرحبا."))
        assertSame(latin, fit(latin))
        val picture = listOf(Cue.Builder().setBitmap(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)).build())
        assertSame(picture, fit(picture))
        val fitted = fit(listOf(cue("Tom قال إنه سيعود")))
        assertSame(fitted, fit(fitted))
    }

    @Test
    fun aLineWithItsOwnPlaceKeepsIt() {
        val placed = Cue.Builder().setText("Tom قال إنه سيعود").setLine(0.1f, Cue.LINE_TYPE_FRACTION).setPosition(0.3f).build()
        val out = fit(listOf(placed)).single()
        assertEquals(0.1f, out.line)
        assertEquals(0.3f, out.position)
        assertEquals("\u202BTom قال إنه سيعود\u202C", out.text.toString())
    }
}
