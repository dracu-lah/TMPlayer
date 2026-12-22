package com.tmplayer.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import androidx.media3.common.text.Cue
import androidx.media3.ui.SubtitleView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Right to left subtitle lines as the player's SubtitleView draws them, as the file has them on the
 * left and fitted on the right. Writes `build/device-test/review/subtitles-rtl-*.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SubtitleRtlRenderTest {

    private val lines = listOf(
        "Netflix قال إنه سيعود.",
        "2023 كان عاما جيدا.",
        "- مرحبا بك.\n- أهلا.",
        "(يضحك) لا أعرف.",
        "OK, בוא נלך.",
        "TV بند کرو۔",
        "او گفت سلام به Tom.",
    )

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-television-mdpi")
    fun television() = draw("tv")

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi")
    fun phone() = draw("phone")

    private fun draw(form: String) {
        val context = RuntimeEnvironment.getApplication()
        val density = context.resources.displayMetrics.density
        val width = (960 * density).toInt()
        val row = (80 * density).toInt()
        val bitmap = Bitmap.createBitmap(width, row * lines.size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(40, 40, 48))
        val rule = Paint().apply { color = Color.GRAY }
        lines.forEachIndexed { index, line ->
            val raw = listOf(Cue.Builder().setText(line).build())
            listOf(raw, SubtitleCueFit.fit(raw, SubtitleStyle(), 1f)).forEachIndexed { side, cues ->
                val view = SubtitleView(context)
                view.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 22f)
                view.setBottomPaddingFraction(0.05f)
                view.setCues(cues)
                view.measure(
                    View.MeasureSpec.makeMeasureSpec(width / 2, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(row, View.MeasureSpec.EXACTLY),
                )
                view.layout(0, 0, width / 2, row)
                canvas.save()
                canvas.translate((side * width / 2).toFloat(), (index * row).toFloat())
                view.draw(canvas)
                canvas.restore()
            }
            canvas.drawLine(0f, (index * row).toFloat(), width.toFloat(), (index * row).toFloat(), rule)
        }
        canvas.drawLine(width / 2f, 0f, width / 2f, bitmap.height.toFloat(), rule)
        val file = File("../build/device-test/review/subtitles-rtl-$form.png").absoluteFile
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.length() > 0)
    }
}
