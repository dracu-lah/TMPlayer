package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Frost
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmSchemes
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val WIDTH = 1080
private const val HEIGHT = 720
private const val DENSITY = 2.75f

/** How far one channel of one pixel of the glass may be from the full size blur's, of 255. */
private const val TOLERANCE = 6

/**
 * The glass is blurred on a copy an eighth of the size: it must look as the full size blur did. With
 * `BLUR_SHOTS=<folder>` it writes old and new side by side there.
 */
@OptIn(InternalComposeUiApi::class)
class FrostedTest {

    @Before
    fun glassOn() {
        Motion.level = Effects.Full
        Motion.television = false
        Frost.highContrast = false
    }

    @Test
    fun `over a half white, half black page it matches the full size blur`() =
        same("halves") { frost -> Halves { Bar(frost, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(64.dp)) } }

    @Test
    fun `a moved surface keeps the page under it in place`() =
        same("moved") { frost -> Halves { Bar(frost, Modifier.offset(x = 103.dp, y = 57.dp).size(181.dp, 61.dp)) } }

    @Test
    fun `right to left keeps the page under the surface in place`() = same("rtl") { frost ->
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Halves { Bar(frost, Modifier.align(Alignment.CenterStart).size(150.dp, 64.dp)) }
        }
    }

    @Test
    fun `over posters and text it matches the full size blur in both themes`() {
        for (dark in listOf(false, true)) {
            same(if (dark) "posters-dark" else "posters-light", dark) { frost ->
                Posters(dark) {
                    Bar(frost, Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth().height(64.dp), dark)
                    Bar(frost, Modifier.padding(16.dp).size(48.dp), dark)
                }
            }
        }
    }

    @Test
    fun `a surface smaller than the scale draws`() {
        render {
            Halves {
                Bar(Frosting.New, Modifier.size(2.dp))
                Bar(Frosting.New, Modifier.align(Alignment.Center).size(0.dp))
            }
        }
    }

    @Test
    fun `the blur is not recorded again while nothing behind it changes`() {
        val glass = Glass()
        val size = Size(900f, 180f)
        repeat(5) { glass.stale(1, Offset.Zero, 55f, size) }
        assertEquals(1, glass.records)
        glass.stale(2, Offset.Zero, 55f, size)
        assertEquals(2, glass.records)
    }

    /**
     * A phone rasterises the small copy at its small size, where the desktop may not: this draws it
     * that way (bilinear, no mipmaps) and slides the page under a bar a pixel at a time.
     */
    @Test
    fun `rasterised small as a phone does it, it neither shimmers nor changes shade`() {
        for (dark in listOf(false, true)) {
            val page = render(HEIGHT + 64) { Posters(dark) {} }
            val fill = (if (dark) TmSchemes.Dark else TmSchemes.Light).surfaceContainerLow.toArgb()
            var lastFull: IntArray? = null
            var lastSmall: IntArray? = null
            var worst = 0
            var stepFull = 0
            var stepSmall = 0
            var shade = 0.0
            var inside = 0
            for (scroll in 0..48) {
                val under = page.getSubimage(44, 400 + scroll, 992, 176)
                val full = filled(blurred(under, 1), fill)
                val small = filled(blurred(under, BLUR_SCALE.toInt()), fill)
                worst = maxOf(worst, maxDiff(full, small))
                lastFull?.let { stepFull = maxOf(stepFull, maxDiff(it, full)) }
                lastSmall?.let { stepSmall = maxOf(stepSmall, maxDiff(it, small)) }
                val edge = (Frost.Blur.value * DENSITY).roundToInt()
                val fullInside = within(full, under.width, edge)
                val smallInside = within(small, under.width, edge)
                inside = maxOf(inside, maxDiff(fullInside, smallInside))
                shade = maxOf(shade, abs(mean(fullInside) - mean(smallInside)))
                lastFull = full
                lastSmall = small
                if (scroll == 0) shot("phone-${if (dark) "dark" else "light"}", image(under.width, under.height, full), image(under.width, under.height, small))
            }
            val told = "dark=$dark worst=$worst inside=$inside stepFull=$stepFull stepSmall=$stepSmall shade=$shade"
            println(told)
            System.getenv("BLUR_SHOTS")?.let { File(it, "numbers-${if (dark) "dark" else "light"}.txt").writeText(told) }
            assertTrue(told, inside <= TOLERANCE)
            // Within a radius of an edge a blur repeats the edge's own row: one pixel at full size, so it
            // jumps with every stripe that passes, and the average of eight on the small copy. So the two
            // may differ there by no more than the full size glass itself moves in a pixel of scroll.
            assertTrue(told, worst <= stepFull + 2)
            assertTrue(told, stepSmall <= stepFull)
            assertTrue(told, shade < 1.0)
        }
    }

    private enum class Frosting { Old, New }

    private fun same(name: String, dark: Boolean = false, content: @Composable (Frosting) -> Unit) {
        val old = render { content(Frosting.Old) }
        val new = render { content(Frosting.New) }
        shot(name, old, new)
        val diff = maxDiff(pixels(old), pixels(new))
        assertTrue("$name dark=$dark: a pixel is $diff apart", diff <= TOLERANCE)
    }

    private fun render(height: Int = HEIGHT, content: @Composable () -> Unit): BufferedImage {
        val scene = ImageComposeScene(WIDTH, height, Density(DENSITY), content = content)
        try {
            var bytes = ByteArray(0)
            for (frame in 0..4) bytes = scene.render(frame * 16_000_000L).encodeToData()!!.bytes
            return ImageIO.read(ByteArrayInputStream(bytes))
        } finally {
            scene.close()
        }
    }

    @Composable
    private fun Bar(frosting: Frosting, modifier: Modifier, dark: Boolean = false) {
        val fill = (if (dark) TmSchemes.Dark else TmSchemes.Light).surfaceContainerLow
        val shape = RoundedCornerShape(50)
        Box(modifier.then(if (frosting == Frosting.New) Modifier.frosted(fill, shape) else Modifier.fullSize(fill, shape)))
    }

    /** [frosted] as it was: the blur at the surface's own size. */
    @Composable
    private fun Modifier.fullSize(fill: Color, shape: Shape): Modifier {
        val backdrop = LocalBackdrop.current!!
        val blur = rememberGraphicsLayer()
        val radius = with(LocalDensity.current) { Frost.Blur.toPx() }
        var at by remember { mutableStateOf(Offset.Zero) }
        return this
            .onGloballyPositioned { at = it.positionInRoot() }
            .clip(shape)
            .drawBehind {
                backdrop.frame
                val shift = backdrop.origin - at
                blur.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
                blur.record { translate(shift.x, shift.y) { drawLayer(backdrop.layer) } }
                drawLayer(blur)
                drawRect(fill.copy(alpha = fill.alpha * Frost.FILL_ALPHA))
            }
    }

    @Composable
    private fun Page(page: @Composable () -> Unit, over: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
        val backdrop = rememberBackdrop()!!
        Box(Modifier.fillMaxSize()) {
            BackdropSource(backdrop, Modifier.fillMaxSize()) { page() }
            CompositionLocalProvider(LocalBackdrop provides backdrop) { Box(Modifier.fillMaxSize()) { over() } }
        }
    }

    @Composable
    private fun Halves(over: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) = Page(
        page = {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxSize().background(Color.White))
                Box(Modifier.weight(1f).fillMaxSize().background(Color.Black))
            }
        },
        over = over,
    )

    /** Bright posters with fine stripes and words on them, the hardest thing to shrink. */
    @Composable
    private fun Posters(dark: Boolean, over: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) = Page(
        page = {
            val colours = listOf(Color(0xFFFFE600), Color(0xFF00C2FF), Color(0xFFFF2D55), Color.White, Color(0xFF34C759))
            val ground = (if (dark) TmSchemes.Dark else TmSchemes.Light).surface
            Column(Modifier.fillMaxSize().background(ground), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(4) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        repeat(4) { column ->
                            val colour = colours[(row * 4 + column) % colours.size]
                            Box(
                                Modifier.width(88.dp).height(120.dp)
                                    .background(Brush.verticalGradient(listOf(colour, Color.Black)))
                                    .drawBehind {
                                        var y = 0f
                                        while (y < size.height / 2) {
                                            drawRect(Color.White, Offset(0f, y), Size(size.width, 3f))
                                            y += 11f
                                        }
                                    },
                            ) { BasicText("Night Lantern $row$column", style = TextStyle(color = Color.White, fontSize = 13.sp)) }
                        }
                    }
                }
            }
        },
        over = over,
    )

    /** [under] blurred as the glass blurs it, on a copy [scale] times smaller. */
    private fun blurred(under: BufferedImage, scale: Int): IntArray {
        val png = ByteArrayOutputStream().also { ImageIO.write(under, "png", it) }.toByteArray()
        val source = Image.makeFromEncoded(png)
        val width = (under.width + scale - 1) / scale
        val height = (under.height + scale - 1) / scale
        val copy = Surface.makeRasterN32Premul(width, height)
        copy.canvas.drawImageRect(
            source,
            Rect.makeWH(source.width.toFloat(), source.height.toFloat()),
            Rect.makeWH(source.width / scale.toFloat(), source.height / scale.toFloat()),
            SamplingMode.LINEAR, Paint(), true,
        )
        // Compose's radius to Skia's sigma.
        val sigma = Frost.Blur.value * DENSITY / scale * 0.57735f + 0.5f
        val soft = Surface.makeRasterN32Premul(width, height)
        soft.canvas.drawImage(copy.makeImageSnapshot(), 0f, 0f, Paint().apply { imageFilter = ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP) })
        val back = Surface.makeRasterN32Premul(under.width, under.height)
        back.canvas.drawImageRect(
            soft.makeImageSnapshot(),
            Rect.makeWH(width.toFloat(), height.toFloat()),
            Rect.makeWH(width * scale.toFloat(), height * scale.toFloat()),
            SamplingMode.LINEAR, Paint(), true,
        )
        val bytes = back.makeImageSnapshot().encodeToData()!!.bytes
        return pixels(ImageIO.read(ByteArrayInputStream(bytes)))
    }

    private fun filled(under: IntArray, fill: Int) = IntArray(under.size) { i ->
        var mixed = 0xFF shl 24
        for (shift in listOf(16, 8, 0)) {
            val value = (fill shr shift and 0xFF) * Frost.FILL_ALPHA + (under[i] shr shift and 0xFF) * (1 - Frost.FILL_ALPHA)
            mixed = mixed or (value.roundToInt() shl shift)
        }
        mixed
    }

    private fun pixels(image: BufferedImage): IntArray = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)

    private fun image(width: Int, height: Int, pixels: IntArray) =
        BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply { setRGB(0, 0, width, height, pixels, 0, width) }

    private fun maxDiff(a: IntArray, b: IntArray): Int = a.indices.maxOf { i ->
        maxOf(abs((a[i] shr 16 and 0xFF) - (b[i] shr 16 and 0xFF)), abs((a[i] shr 8 and 0xFF) - (b[i] shr 8 and 0xFF)), abs((a[i] and 0xFF) - (b[i] and 0xFF)))
    }

    /** The rows at least [edge] from the top and the bottom. */
    private fun within(a: IntArray, width: Int, edge: Int) = a.copyOfRange(edge * width, a.size - edge * width)

    private fun mean(a: IntArray) = a.sumOf { (it shr 16 and 0xFF) + (it shr 8 and 0xFF) + (it and 0xFF) } / (3.0 * a.size)

    /** Old on the left (above, when wide), new on the right (below). */
    private fun shot(name: String, old: BufferedImage, new: BufferedImage) {
        val folder = System.getenv("BLUR_SHOTS") ?: return
        val both = BufferedImage(old.width * 2 + 16, old.height, BufferedImage.TYPE_INT_RGB)
        val canvas = both.createGraphics()
        canvas.color = java.awt.Color.MAGENTA
        canvas.fillRect(0, 0, both.width, both.height)
        canvas.drawImage(old, 0, 0, null)
        canvas.drawImage(new, old.width + 16, 0, null)
        canvas.dispose()
        ImageIO.write(both, "png", File(folder, "$name.png").apply { parentFile.mkdirs() })
    }
}
