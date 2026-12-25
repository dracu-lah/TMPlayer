package com.tmplayer.ui.components

import com.tmplayer.data.Effects
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import com.tmplayer.data.asSoftware
import com.tmplayer.ui.theme.LocalDarkTheme
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.LocalPureBlack
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmCustomAccent
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberMotionAllowed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * T0.15: Subtle page tint derived from the shown picture's averaged field colour, clamped in
 * chroma and lightness and blended [ART_TINT_BLEND] (8 %) over [Tone.background].
 *
 * - Grey or near-grey art (`chroma < ART_TINT_MIN_CHROMA`) leaves the page background unchanged.
 * - Saturated colours are clamped to [ART_TINT_MAX_CHROMA] and mode-appropriate lightness bounds
 *   (deep in dark themes, toward light in light themes).
 * - Off in Pure black (`black` stays pure black).
 * - Animates over [Motion.Role.FadeLarge], snapping when motion is off, and computed at most once per
 *   page on a television so low-end sticks never run per-frame work.
 */
const val ART_TINT_BLEND = 0.08f
const val ART_TINT_MIN_CHROMA = 0.06f
const val ART_TINT_MAX_CHROMA = 0.55f
const val ART_TINT_DARK_L_MIN = 0.25f
const val ART_TINT_DARK_L_MAX = 0.45f
const val ART_TINT_LIGHT_L_MIN = 0.60f
const val ART_TINT_LIGHT_L_MAX = 0.80f

private const val MAX_DIRECT_PIXELS = 64 * 64
private const val SAMPLE_GRID = 16

/**
 * Pure tint rule: clamps [sample]'s chroma and lightness for [dark] and blends [ART_TINT_BLEND]
 * over [background]. Returns [background] unchanged when [pureBlack] is true, [sample] is missing
 * or non-finite, or [sample] has too little chroma (grey art).
 */
fun artTint(
    sample: Color?,
    background: Color,
    dark: Boolean = true,
    pureBlack: Boolean = false,
): Color {
    val safeBg = sanitizeColor(background) ?: Color.Black
    if (pureBlack || sample == null || !sample.isSpecified) return safeBg
    val clean = sanitizeColor(sample) ?: return safeBg
    if (clean.alpha <= 0f) return safeBg
    val (rawH, rawS, rawL) = TmCustomAccent.hsl(clean)
    if (!rawH.isFinite() || !rawS.isFinite() || !rawL.isFinite()) return safeBg
    if (rawS < ART_TINT_MIN_CHROMA) return safeBg

    val clampedS = rawS.coerceIn(0f, ART_TINT_MAX_CHROMA)
    val clampedL = if (dark) {
        rawL.coerceIn(ART_TINT_DARK_L_MIN, ART_TINT_DARK_L_MAX)
    } else {
        rawL.coerceIn(ART_TINT_LIGHT_L_MIN, ART_TINT_LIGHT_L_MAX)
    }
    val hue = ((rawH % 360f) + 360f) % 360f
    val clamped = Color.hsl(hue, clampedS, clampedL)
    return lerp(safeBg, clamped, ART_TINT_BLEND)
}

/**
 * Averages an ARGB [pixels] buffer into one opaque [Color], ignoring transparent pixels. If all
 * alpha bytes are zero while RGB data is present (an image buffer without alpha), treats every
 * pixel as opaque. Null when empty or all transparent.
 */
fun averageArtPixels(pixels: IntArray, count: Int = pixels.size): Color? {
    val limit = minOf(count, pixels.size)
    if (limit <= 0) return null
    var rSum = 0.0
    var gSum = 0.0
    var bSum = 0.0
    var wSum = 0.0
    var anyRgb = false
    for (i in 0 until limit) {
        val c = pixels[i]
        val a = (c ushr 24) and 0xFF
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        if ((r or g or b) != 0) anyRgb = true
        if (a > 16) {
            val w = a / 255.0
            rSum += (r / 255.0) * w
            gSum += (g / 255.0) * w
            bSum += (b / 255.0) * w
            wSum += w
        }
    }
    if (wSum <= 0.0) {
        if (!anyRgb) return null
        for (i in 0 until limit) {
            val c = pixels[i]
            rSum += ((c shr 16) and 0xFF) / 255.0
            gSum += ((c shr 8) and 0xFF) / 255.0
            bSum += (c and 0xFF) / 255.0
        }
        wSum = limit.toDouble()
    }
    val rOut = (rSum / wSum).toFloat()
    val gOut = (gSum / wSum).toFloat()
    val bOut = (bSum / wSum).toFloat()
    if (!rOut.isFinite() || !gOut.isFinite() || !bOut.isFinite()) return null
    return Color(rOut.coerceIn(0f, 1f), gOut.coerceIn(0f, 1f), bOut.coerceIn(0f, 1f), 1f)
}

/** Each picture's average, read once and kept as long as the picture itself lives, never the picture. */
private val artAverages = java.util.Collections.synchronizedMap(java.util.WeakHashMap<ImageBitmap, Color>())

/**
 * Averages [bitmap] safely: reads the whole buffer when it is small (such as [ArtBackdrop]'s 32 px
 * field) and samples a 16x16 grid row-by-row for larger bitmaps so memory stays bounded. Returns
 * null on decode/read failure or empty dimensions.
 *
 * Read once per picture: a hardware picture has to be copied whole into software to be read, which
 * a page opened again, or a card scrolled back into view, must not pay for a second time.
 */
fun averageArtBitmap(bitmap: ImageBitmap?): Color? {
    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) return null
    artAverages[bitmap]?.let { return it }
    return runCatching {
        val readable = bitmap.asSoftware()
        val w = readable.width
        val h = readable.height
        if (w <= 0 || h <= 0) return@runCatching null
        if (w.toLong() * h.toLong() <= MAX_DIRECT_PIXELS) {
            val buf = IntArray(w * h)
            readable.readPixels(buf)
            averageArtPixels(buf)
        } else {
            val rows = minOf(SAMPLE_GRID, h)
            val cols = minOf(SAMPLE_GRID, w)
            val rowBuf = IntArray(w)
            val samples = IntArray(rows * cols)
            var out = 0
            for (ry in 0 until rows) {
                val y = ((ry + 0.5f) * h / rows).toInt().coerceIn(0, h - 1)
                readable.readPixels(rowBuf, startX = 0, startY = y, width = w, height = 1)
                for (cx in 0 until cols) {
                    val x = ((cx + 0.5f) * w / cols).toInt().coerceIn(0, w - 1)
                    samples[out++] = rowBuf[x]
                }
            }
            averageArtPixels(samples, out)
        }
    }.getOrNull()?.also { artAverages[bitmap] = it }
}

/**
 * Composable page tint for [art] (preferring [BackdropArt.field], the 32 px field [ArtBackdrop]
 * already decoded, then [BackdropArt.picture]), animated over [Motion.Role.FadeLarge] and snapping when
 * motion is off. On TV, computed once per [pageKey] and never updated again on that page.
 */
@Composable
fun rememberArtTint(
    art: BackdropArt?,
    pageKey: Any? = art,
): Color {
    val background = Tone.background
    val dark = LocalDarkTheme.current
    val pureBlack = LocalPureBlack.current
    val tv = Motion.television || LocalFocusStyle.current.tv
    val motionAllowed = rememberMotionAllowed()

    var sampled by remember(pageKey) { mutableStateOf<Color?>(null) }
    var settledForPage by remember(pageKey) { mutableStateOf(false) }

    val candidate = art?.field ?: art?.picture
    LaunchedEffect(pageKey, if (tv && settledForPage) Unit else candidate, pureBlack) {
        if (pureBlack) {
            sampled = null
            return@LaunchedEffect
        }
        if (tv && settledForPage) return@LaunchedEffect
        val bmp = candidate ?: return@LaunchedEffect
        val avg = withContext(Dispatchers.Default) { averageArtBitmap(bmp) }
        sampled = avg
        if (tv && avg != null) settledForPage = true
    }

    val target = remember(sampled, background, dark, pureBlack) {
        artTint(sampled, background, dark = dark, pureBlack = pureBlack)
    }
    val spec = Motion.enter<Color>(Motion.Role.FadeLarge, if (motionAllowed && !tv) Effects.Full else Effects.Off)
    val animated by animateColorAsState(targetValue = target, animationSpec = spec, label = "artTint")
    return animated
}

private fun sanitizeColor(c: Color): Color? {
    if (!c.red.isFinite() || !c.green.isFinite() || !c.blue.isFinite() || !c.alpha.isFinite()) return null
    if (c.red !in 0f..1f || c.green !in 0f..1f || c.blue !in 0f..1f || c.alpha !in 0f..1f) return null
    return c
}
