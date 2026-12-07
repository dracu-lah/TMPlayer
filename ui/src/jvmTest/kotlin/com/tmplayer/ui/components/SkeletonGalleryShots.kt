package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.CardSize
import com.tmplayer.ui.theme.Gutter
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Space
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.Tone
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The skeleton shapes drawn per form factor, the way each device lays them out (UX1): a phone
 * 393 dp wide (light and dark), a television 960 dp wide (1080p at 2x) and a desktop window
 * 1280 wide, each drawn taller than the screen so every shape is in one picture. Each picture is held to having drawn its placeholders; with WRITE_SHOTS=1 it is written
 * to design/ux-system/ as a WebP at quality 88 (docs/agents/screenshots.md) for the gallery there.
 */
class SkeletonGalleryShots {

    @After
    fun reset() {
        Motion.reduced = false
    }

    private class Form(val name: String, val widthDp: Int, val heightDp: Int, val density: Float, val tv: Boolean, val desktop: Boolean, val dark: Boolean)

    private val forms = listOf(
        Form("phone-dark", 393, 1320, 2f, tv = false, desktop = false, dark = true),
        Form("phone-light", 393, 1320, 2f, tv = false, desktop = false, dark = false),
        Form("tv-1080p", 960, 1000, 2f, tv = true, desktop = false, dark = true),
        Form("desktop-1280", 1280, 1000, 1f, tv = false, desktop = true, dark = true),
    )

    @Test
    fun everyFormFactorDrawsItsSkeletons() {
        for (form in forms) {
            val image = render(form)
            val share = shareNotBackground(image)
            assertTrue("${form.name}: placeholders cover ${"%.2f".format(share)} of the picture", share > 0.15f)
            if (System.getenv("WRITE_SHOTS") == "1") {
                val out = File("../design/ux-system/skeleton-${form.name}.webp")
                out.parentFile.mkdirs()
                val data = image.encodeToData(EncodedImageFormat.WEBP, 88) ?: error("WebP encoding failed")
                out.writeBytes(data.bytes)
            }
        }
    }

    private fun render(form: Form): Image {
        val w = (form.widthDp * form.density).toInt()
        val h = (form.heightDp * form.density).toInt()
        val scene = ImageComposeScene(w, h, Density(form.density)) {
            TmMaterialTheme(dark = form.dark) { Gallery(form) }
        }
        try {
            scene.render(0)
            // Halfway through a sweep, so the band shows in the picture.
            return scene.render(SHIMMER_SWEEP_MS / 2 * 1_000_000L)
        } finally {
            scene.close()
        }
    }

    @Composable
    private fun Gallery(form: Form) {
        val shimmer = rememberShimmer()
        val side: Dp = if (form.tv) Gutter.TvHorizontal else Gutter.of(form.widthDp.dp)
        val top: Dp = if (form.tv) Gutter.TvVertical else Space.X4
        val caption = when {
            form.tv -> CardCaption.Tv
            form.desktop -> CardCaption.Desktop
            else -> CardCaption.Touch
        }
        val poster = if (form.desktop) 180.dp else CardSize.poster(touch = !form.tv)
        val wide = if (form.desktop) 280.dp else CardSize.wide(touch = !form.tv)
        Column(
            Modifier.fillMaxSize().background(Tone.background).clipToBounds().padding(start = side, end = side, top = top),
            verticalArrangement = Arrangement.spacedBy(Space.X4),
        ) {
            HeroSkeleton(shimmer, Modifier.fillMaxWidth().height(if (form.tv) 150.dp else 180.dp))
            Label("Posters")
            // Unbounded, as the real rows are lazy rows running off the edge.
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(if (form.tv) TileGrid.TvGap else TileGrid.TouchGap)) {
                repeat(8) { CardSkeleton(shimmer, poster, poster = true, caption = caption, index = it) }
            }
            Label("Wide cards")
            // Unbounded, as the real rows are lazy rows running off the edge.
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(if (form.tv) TileGrid.TvGap else TileGrid.TouchGap)) {
                repeat(5) { CardSkeleton(shimmer, wide, poster = false, caption = caption, index = it) }
            }
            Label("Detail row, chips, lines")
            DetailRowSkeleton(modifier = Modifier.widthIn(max = 560.dp), large = form.tv || form.desktop)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.X2)) {
                listOf(64.dp, 88.dp, 72.dp, 96.dp).forEach { ChipSkeleton(shimmer, width = it) }
            }
            TextLineSkeleton(shimmer, MaterialTheme.typography.bodyMedium, Modifier.widthIn(max = 480.dp), lines = 3, fraction = 0.9f)
            StillLoadingLine(onRetry = {})
        }
    }

    @Composable
    private fun Label(text: String) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = Tone.muted)
    }

    /** The share of the picture whose colour is not the background's (its top left corner). */
    private fun shareNotBackground(image: Image): Float {
        val bitmap = Bitmap.makeFromImage(image)
        val ground = bitmap.getColor(0, 0)
        var other = 0
        var all = 0
        for (y in 0 until bitmap.height step 4) for (x in 0 until bitmap.width step 4) {
            all++
            if (bitmap.getColor(x, y) != ground) other++
        }
        return if (all == 0) 0f else other.toFloat() / all
    }
}
