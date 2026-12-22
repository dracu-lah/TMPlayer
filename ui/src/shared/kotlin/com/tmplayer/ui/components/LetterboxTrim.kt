package com.tmplayer.ui.components

import androidx.compose.ui.graphics.ImageBitmap

/**
 * Black bars baked into a video's own thumbnail (a frame of a widescreen film inside a taller
 * picture). Cropped to a hero they showed as a hard black band under the status bar on Home and
 * on a title's page (user, 2026-12-18), so they are cut off before the picture is drawn.
 */
internal object LetterboxTrim {
    /** A row whose brightest sampled pixel is at or under this (0 to 255) is part of a bar. */
    const val DARK = 24

    /** A bar under this share of the height is not cut: it is the picture's own dark edge. */
    const val MIN_SHARE = 0.03f

    /** The most of a side that may be taken for a bar; a picture that is mostly dark is left whole. */
    const val MAX_SHARE = 0.3f

    /** The widest picture scanned; only the rows of its two outer bands are read, so a large one is cheap. */
    const val MAX_WIDTH = 4000

    /**
     * The bars at the top and the foot, in rows, from which rows are [dark]. 0 for a side whose bar
     * is under [MIN_SHARE], and both 0 when the bars together would leave under half the picture.
     */
    fun bands(dark: BooleanArray): Pair<Int, Int> {
        val n = dark.size
        if (n < 8) return 0 to 0
        val cap = (n * MAX_SHARE).toInt()
        var top = 0
        while (top < n && dark[top]) top++
        var foot = 0
        while (foot < n && dark[n - 1 - foot]) foot++
        if (top >= n) return 0 to 0
        val min = (n * MIN_SHARE).toInt().coerceAtLeast(2)
        val t = if (top in min..cap) top else 0
        val f = if (foot in min..cap) foot else 0
        return if (n - t - f < n / 2) 0 to 0 else t to f
    }

    /** The rows of [pixels] (ARGB, [width] across) that are dark. */
    fun darkRows(pixels: IntArray, width: Int, height: Int): BooleanArray =
        BooleanArray(height) { y -> darkRow(pixels, y * width, width) }

    private fun darkRow(pixels: IntArray, start: Int, width: Int): Boolean {
        var bright = 0
        var x = 0
        while (x < width) {
            val p = pixels[start + x]
            val luma = maxOf((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
            if (luma > bright) bright = luma
            x += 2
        }
        return bright <= DARK
    }

    private val done = java.util.Collections.synchronizedMap(java.util.WeakHashMap<ImageBitmap, Pair<Int, Int>>())

    /** The bars [bars] has found in [picture] if it has been asked, else none; reads no pixels. */
    fun known(picture: ImageBitmap): Pair<Int, Int> = done[picture] ?: (0 to 0)

    private val means = java.util.Collections.synchronizedMap(java.util.WeakHashMap<ImageBitmap, Int>())

    /** The mean colour of a [picture] [bars] has read, weighted by saturation; null before that. */
    fun mean(picture: ImageBitmap): Int? = means[picture]

    /**
     * [pixels] (ARGB, [width] by [height]) as a 16 by 9 copy's mean colour, each cell weighted by its
     * saturation, so a grey sky does not wash out the one strong colour. 0 for no pixels.
     */
    fun weightedMean(pixels: IntArray, width: Int, height: Int): Int {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return 0
        var r = 0.0
        var g = 0.0
        var b = 0.0
        var weight = 0.0
        for (cellY in 0 until 9) {
            val y = ((cellY + 0.5f) * height / 9).toInt().coerceIn(0, height - 1)
            for (cellX in 0 until 16) {
                val x = ((cellX + 0.5f) * width / 16).toInt().coerceIn(0, width - 1)
                val p = pixels[y * width + x]
                val pr = (p shr 16) and 0xFF
                val pg = (p shr 8) and 0xFF
                val pb = p and 0xFF
                val high = maxOf(pr, pg, pb)
                val w = 0.05 + if (high == 0) 0.0 else (high - minOf(pr, pg, pb)) / high.toDouble()
                r += pr * w
                g += pg * w
                b += pb * w
                weight += w
            }
        }
        return (0xFF shl 24) or ((r / weight).toInt() shl 16) or ((g / weight).toInt() shl 8) or (b / weight).toInt()
    }

    /**
     * The rows of black bar at the top and at the foot of [picture], 0 to 0 when it has none, is
     * large, or cannot be read. The picture is read once, so call it off the main thread; the
     * answer is kept for the picture, and a picture is drawn without the bars with [BackdropArt.cropTop]
     * and [BackdropArt.cropFoot] (a hardware bitmap cannot be copied, so it is cropped as it is drawn).
     */
    fun bars(picture: ImageBitmap): Pair<Int, Int> {
        done[picture]?.let { return it }
        val found = look(picture)
        done[picture] = found
        return found
    }

    private fun look(picture: ImageBitmap): Pair<Int, Int> {
        val w = picture.width
        val h = picture.height
        if (w <= 0 || h < 8 || w > MAX_WIDTH) return 0 to 0
        return runCatching {
            // One read of the whole picture: on a hardware bitmap every readPixels call copies the
            // full bitmap off the GPU, so a row at a time cost hundreds of copies per picture.
            val pixels = IntArray(w * h)
            picture.readPixels(pixels, 0, 0, w, h)
            means[picture] = weightedMean(pixels, w, h)
            val reach = (h * MAX_SHARE).toInt() + 1
            val dark = BooleanArray(h)
            for (y in 0 until h) {
                if (y > reach && y < h - reach) continue
                dark[y] = darkRow(pixels, y * w, w)
            }
            bands(dark)
        }.getOrDefault(0 to 0)
    }
}

/** [picture]'s own colour for the page behind it, read once; call it off the main thread. Null when it cannot be read. */
fun pictureColour(picture: ImageBitmap): androidx.compose.ui.graphics.Color? {
    LetterboxTrim.bars(picture)
    return LetterboxTrim.mean(picture)?.takeIf { it != 0 }?.let { androidx.compose.ui.graphics.Color(it) }
}
