package com.tmplayer.ui.online

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.components.MarkBox
import com.tmplayer.ui.components.TitleMark
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Every place a title logo or name stands, against every shape of logo and every hard name: ink on
 * all four sides stays inside the box, no logo comes out tiny, one that would not read is inked,
 * and a name is at most two lines with none of its glyphs cut. The sheets are written to
 * `build/device-test/review/titles-*.png`.
 */
class TitleShapesRenderTest {

    @get:Rule
    val compose = createComposeRule()

    /** A place's box, as its screen passes it. */
    private data class Place(val name: String, val width: Dp, val height: Dp, val mark: MarkBox)

    private val places = listOf(
        Place("phone", 260.dp, 96.dp, MarkBox.Hero),
        Place("phoneSideways", 260.dp, 64.dp, MarkBox.Hero),
        Place("tvShort", 340.dp, 52.dp, MarkBox.Detail),
        Place("tvRoomy", 340.dp, 80.dp, MarkBox.Hero),
        Place("desktop", 420.dp, 130.dp, MarkBox.Hero),
        Place("detail", 320.dp, 96.dp, MarkBox.Detail),
        Place("detailTv", 380.dp, 120.dp, MarkBox.Detail),
        Place("card", 120.dp, 40.dp, MarkBox.Card),
    )

    private val navy = Color(0xFF1A237E)

    /** A logo of [w] by [h] with a mark of its own colour inside each corner of its ink, [margin] clear around it. */
    private data class Shape(val name: String, val w: Int, val h: Int, val ink: Color, val margin: Int = 0)

    private val shapes = listOf(
        Shape("8to1", 800, 100, Color(0xFFE8A030)),
        Shape("3to1", 600, 200, Color(0xFFE8A030)),
        Shape("square", 300, 300, Color(0xFFE8A030)),
        Shape("1to2", 200, 400, Color(0xFFE8A030)),
        Shape("margins", 500, 200, Color(0xFFE8A030), margin = 120),
        Shape("black", 500, 160, Color.Black),
        Shape("navy", 500, 160, navy),
        Shape("white", 500, 160, Color.White),
    )

    private fun picture(shape: Shape): ImageBitmap {
        val w = shape.w + 2 * shape.margin
        val h = shape.h + 2 * shape.margin
        val bitmap = ImageBitmap(w, h, hasAlpha = true)
        val canvas = Canvas(bitmap)
        val paint = Paint().apply { color = shape.ink }
        val left = shape.margin.toFloat()
        val top = shape.margin.toFloat()
        val bar = shape.h / 5f
        // A top and a bottom bar and two posts: ink on all four sides of the box.
        canvas.drawRect(left, top, left + shape.w, top + bar, paint)
        canvas.drawRect(left, top + shape.h - bar, left + shape.w, top + shape.h, paint)
        canvas.drawRect(left, top, left + bar, top + shape.h, paint)
        canvas.drawRect(left + shape.w - bar, top, left + shape.w, top + shape.h, paint)
        return bitmap
    }

    @Test
    fun everyShapeGetsRoomAndStaysInsideItsBox() {
        for (place in places) for (shape in shapes) {
            val scan = scanLogo(picture(shape))
            val w = place.width.value.toInt()
            val h = place.height.value.toInt()
            val drawn = logoDrawn(scan.width, scan.height, w, h)
            val what = "${place.name} ${shape.name} $drawn"
            assertTrue(what, drawn.width in 1..w && drawn.height in 1..h)
            // Never tiny: as tall as the box, or at least 60 % of its width.
            assertTrue("$what is tiny in $w x $h", drawn.height >= h * 0.9f || drawn.width >= w * 0.6f)
            assertTrue("$what is stretched past sharp", drawn.width <= scan.width * 1.5f + 1)
        }
    }

    @Test
    fun aLogoThatWouldNotReadIsInked() {
        val dark = 0.007f
        val light = 0.9f
        fun reads(color: Color, ground: Float) = scanLogo(picture(Shape("c", 100, 40, color))).reads(ground)
        assertTrue(!reads(navy, dark) && !reads(Color.Black, dark) && !reads(Color(0xFF1B1B4D), dark))
        assertTrue(!reads(Color.White, light) && !reads(Color(0xFFFFF176), light))
        assertTrue(reads(Color(0xFFE50914), dark) && reads(Color(0xFFD2821E), light) && reads(Color.White, dark) && reads(navy, light))
        // Half white, half navy: enough of it reads, so it keeps its colours.
        val both = ImageBitmap(100, 40, hasAlpha = true)
        Canvas(both).drawRect(0f, 0f, 50f, 40f, Paint().apply { color = Color.White })
        Canvas(both).drawRect(50f, 0f, 100f, 40f, Paint().apply { color = navy })
        assertTrue(scanLogo(both).reads(dark))
    }

    @OptIn(ExperimentalLayoutApi::class)
    private fun sheet(name: String, widthDp: Int, heightDp: Int, dark: Boolean) {
        val pictures = shapes.map { it to picture(it) }
        val scans = pictures.associate { (shape, bitmap) -> shape to scanLogo(bitmap) }
        var ground = 0f
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                TmMaterialTheme(dark = dark) {
                    ground = Tone.background.luminance()
                    FlowRow(
                        Modifier.requiredSize(widthDp.dp, heightDp.dp).background(Tone.background).testTag(SHEET).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (place in places) for ((shape, bitmap) in pictures) {
                            Box(Modifier.size(place.width.coerceAtMost((widthDp - 8).dp), place.height).border(1.dp, Color.Gray)) {
                                TitleLogoImage(TitleLogo(bitmap, scans.getValue(shape)), place.width, place.height)
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        save("titles-logos-$name", compose.onNodeWithTag(SHEET).captureToImage())
        assertTrue(ground >= 0f)
    }

    @Test fun phoneSheet() = sheet("phone-360x640", 360, 3000, dark = true)

    @Test fun phoneLightSheet() = sheet("phone-393x851-light", 393, 3000, dark = false)

    @Test fun tvSheet() = sheet("tv-960x540", 960, 1500, dark = true)

    @Test fun tabletSheet() = sheet("tablet-800x1280", 800, 1800, dark = true)

    @Test fun desktopSheet() = sheet("desktop-1280x800", 1280, 1200, dark = true)

    /** An inked logo really is drawn in the page's ink, and ink on all four edges is on screen. */
    @Test
    fun aNavyLogoIsDrawnInThePageInkWithAllItsSides() {
        val bitmap = picture(Shape("navy", 500, 160, navy))
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1f)) {
                TmMaterialTheme(dark = true) {
                    Box(Modifier.size(340.dp, 80.dp).background(Tone.background).testTag(SHEET), contentAlignment = Alignment.BottomStart) {
                        TitleLogoImage(TitleLogo(bitmap, scanLogo(bitmap)), 340.dp, 80.dp)
                    }
                }
            }
        }
        val map = compose.onNodeWithTag(SHEET).captureToImage().toPixelMap()
        val lit = (0 until map.width).flatMap { x -> (0 until map.height).map { y -> x to y } }.filter { (x, y) -> map[x, y].luminance() > 0.4f }
        assertTrue("nothing bright drawn", lit.isNotEmpty())
        val width = lit.maxOf { it.first } - lit.minOf { it.first } + 1
        val height = lit.maxOf { it.second } - lit.minOf { it.second } + 1
        val wanted = logoDrawn(500, 160, 340, 80)
        assertTrue("$width x $height drawn, wanted $wanted", kotlin.math.abs(width - wanted.width) <= 2 && kotlin.math.abs(height - wanted.height) <= 2)
    }

    private val names = listOf(
        "The Very Long Journey of the Lighthouse Keeper and Her Seven Paper Boats Across the Northern Sea (2019)",
        "Pneumonoultramicroscopicsilicovolcanokon",
        "നീലക്കടലിന്റെ അക്കരെ ഒരു ചെറിയ വിളക്കുമാടവും അതിന്റെ കാവൽക്കാരിയും",
        "رحلة طويلة جدا لحارس المنارة وقواربه الورقية عبر البحر الشمالي البعيد",
        "灯台守と七つの紙の船が北の海をどこまでも旅していくとても長い物語",
        "Harbour Lights [Director's Cut] (Extended Edition) (2021)",
    )

    private fun names(scale: Float) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                TmMaterialTheme(dark = true) {
                    Column(Modifier.requiredSize(1280.dp, 2400.dp).background(Tone.background).testTag(SHEET), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        names.forEachIndexed { i, name ->
                            Text(listOf("phone 328", "tv 340", "card 110").joinToString(), color = Tone.muted)
                            for ((width, box) in listOf(328 to MarkBox.Hero, 340 to MarkBox.Detail, 110 to MarkBox.Card)) {
                                TitleMark(name, box, Modifier.width(width.dp).border(1.dp, Color.Gray).testTag("name$i-$width"))
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        for (i in names.indices) for (width in listOf(328, 340, 110)) {
            val node = compose.onNodeWithTag("name$i-$width", useUnmergedTree = true).fetchSemanticsNode()
            val text = node.children.first()
            val layouts = mutableListOf<TextLayoutResult>()
            text.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
            val layout = layouts.first()
            val what = "${names[i]} at $width, font $scale"
            assertTrue("$what: ${layout.lineCount} lines", layout.lineCount in 1..2)
            if (layout.lineCount == 2) assertTrue("$what: ellipsis in the middle", !layout.isLineEllipsized(0))
            assertTrue("$what: cut at the foot", text.size.height >= layout.size.height && layout.getLineBottom(layout.lineCount - 1) <= text.size.height + 0.5f)
            assertTrue("$what: cut at the top ${layout.getLineTop(0)} ${layout.size.height} ${text.size.height} ${layout.getLineBottom(layout.lineCount - 1)}", layout.getLineTop(0) >= -0.5f)
            assertTrue("$what: wider than its place", text.size.width <= width)
        }
        save("titles-names-font-$scale", compose.onNodeWithTag(SHEET).captureToImage())
    }

    @Test fun namesAtFontOne() = names(1f)

    @Test fun namesAtFontOnePointThree() = names(1.3f)

    @Test fun namesAtFontTwo() = names(2f)

    private fun save(name: String, picture: ImageBitmap) {
        val file = File("../build/device-test/review/$name.png").absoluteFile
        file.parentFile?.mkdirs()
        val png = Image.makeFromBitmap(picture.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG) ?: return
        file.writeBytes(png.bytes)
    }
}

private const val SHEET = "titleSheet"
