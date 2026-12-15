package com.tmplayer.ui.about

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import com.tmplayer.data.decodeImage

/**
 * The sponsor flow's clay cut-outs on the desktop (S6), from `design/clay/out/cutout` 13, 15 and 16.
 * Each is a lossless PNG on the classpath at 1x and 2x of the widest size the desktop draws it:
 * `clay/<name>.png` and `clay/<name>@2x.png`. The Android app has its own (`drawable-nodpi`).
 */
enum class ClayPicture(internal val file: String, internal val dp: Int) {
    /** The sheet's picture (the coffee cup with a heart), 120 dp on a computer's two-pane sheet; the cards' 44. */
    Sponsor("sponsor", 120),

    /** The thank-you's picture (the heart badge), 112 dp. */
    Thanks("thanks", 112),

    /** The supporter medal, 88 to 96 dp. */
    Medal("medal", 96),
}

/**
 * [picture] as a painter for this screen: the 2x file from 1.25 density up (a HiDPI screen, or a
 * scaled one), else the 1x one. Null when the file is missing or does not decode, so the parts
 * draw their heart instead (never a crash).
 */
@Composable
fun clayPainter(picture: ClayPicture): Painter? {
    val twice = LocalDensity.current.density > HIDPI_FROM
    return remember(picture, twice) { loadClay(clayFileName(picture, twice))?.let { BitmapPainter(it, filterQuality = FilterQuality.High) } }
}

/** The classpath name of [picture] at 1x or ([twice]) 2x. */
fun clayFileName(picture: ClayPicture, twice: Boolean): String = if (twice) "${picture.file}@2x.png" else "${picture.file}.png"

internal fun loadClay(name: String): ImageBitmap? {
    val bytes = runCatching { ClayPicture::class.java.getResourceAsStream("/clay/$name")?.use { it.readBytes() } }.getOrNull() ?: return null
    return runCatching { decodeImage(bytes) }.getOrNull()
}

private const val HIDPI_FROM = 1.25f
