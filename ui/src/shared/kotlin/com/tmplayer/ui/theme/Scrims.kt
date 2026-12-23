package com.tmplayer.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

/**
 * The gradients that sit between a picture and the text on it.
 *
 * Text on a picture never gets a plate or a box. It gets a long, soft fade instead, so the
 * picture runs into the page with no edge anywhere. Two- and three-stop fades band visibly over a
 * few hundred dp, which is why the long ones here carry seven stops on an eased curve: almost
 * nothing for the first third, then most of the opacity arriving late, under the text.
 *
 * [bottomLong] and [startLong] fade into [Tone.scrim], the page's own background, so they follow
 * light and dark. [tileFoot] is black in both themes, because it sits inside a tile, where the
 * page is not what the picture meets. [headerTop] is black in both themes too: it is what a page
 * header ([Tone.onArt] words and icons) stands on while a hero's picture runs up behind it.
 *
 * Apply one with `Modifier.background(brush)` on a box drawn over the picture.
 */
object Scrims {

    /**
     * [anchors] (position, alpha) joined by a monotone cubic (Fritsch and Carlson), sampled
     * [SAMPLES_PER_SEGMENT] times between neighbours. A gradient drawn through a few stops is
     * straight between them, and the eye finds every change of slope as a visible step; a curve
     * whose slope changes smoothly has none, which is how the big streaming apps lay a scrim.
     * Every anchor is kept exactly (the contrast each curve promises is at its anchors), the
     * result never overshoots between two of them, and a flat stretch stays exactly flat.
     */
    internal fun smooth(anchors: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
        val n = anchors.size
        if (n < 3) return anchors
        val h = FloatArray(n - 1) { anchors[it + 1].first - anchors[it].first }
        val d = FloatArray(n - 1) { (anchors[it + 1].second - anchors[it].second) / h[it] }
        val m = FloatArray(n)
        m[0] = d[0]
        m[n - 1] = d[n - 2]
        for (k in 1 until n - 1) {
            m[k] = if (d[k - 1] * d[k] <= 0f) 0f else {
                // Harmonic mean of the two secants, weighted by the segment lengths.
                val w1 = 2f * h[k] + h[k - 1]
                val w2 = h[k] + 2f * h[k - 1]
                (w1 + w2) / (w1 / d[k - 1] + w2 / d[k])
            }
        }
        val out = ArrayList<Pair<Float, Float>>(n * SAMPLES_PER_SEGMENT)
        for (i in 0 until n - 1) {
            val (x0, y0) = anchors[i]
            val (_, y1) = anchors[i + 1]
            out += x0 to y0
            if (y0 == y1) continue
            for (j in 1 until SAMPLES_PER_SEGMENT) {
                val t = j.toFloat() / SAMPLES_PER_SEGMENT
                val t2 = t * t
                val t3 = t2 * t
                val y = (2 * t3 - 3 * t2 + 1) * y0 + (t3 - 2 * t2 + t) * h[i] * m[i] +
                    (-2 * t3 + 3 * t2) * y1 + (t3 - t2) * h[i] * m[i + 1]
                out += (x0 + t * h[i]) to y.coerceIn(minOf(y0, y1), maxOf(y0, y1))
            }
        }
        out += anchors[n - 1]
        return out
    }

    private const val SAMPLES_PER_SEGMENT = 8

    /**
     * The long curve, as (position, alpha) pairs from the clear end to the solid end. At its foot
     * it reaches 0.84 of the background by the last sixth, which is what keeps text there at
     * 4.5:1 over any picture.
     */
    internal val LongCurve: List<Pair<Float, Float>> = smooth(
        listOf(
            0f to 0f,
            0.16f to 0.04f,
            0.32f to 0.14f,
            0.50f to 0.34f,
            0.68f to 0.62f,
            0.84f to 0.84f,
            1f to 1f,
        ),
    )

    /** The foot of a tile, as (position, alpha) pairs of black down the tile's height. */
    internal val FootCurve: List<Pair<Float, Float>> = smooth(
        listOf(
            0f to 0f,
            0.45f to 0f,
            0.60f to 0.70f,
            1f to 0.95f,
        ),
    )

    /**
     * The foot of a Continue watching card, which carries only a progress pill on its art (the
     * name sits under the picture): clear for the top 45 per cent, then one long ease in to 0.50
     * of black at the bottom, just enough for the pill to read over a bright picture (user,
     * 2026-12-07: "just enough for the visibility", "not seamless, it feels like steps"). The
     * three anchors are joined by [smooth], so there is no corner anywhere on it. [FootCurve]
     * reaches 0.70 within 15 per cent of the height, which is for a title drawn on the art and
     * read as a black band here.
     */
    internal val ProgressFootCurve: List<Pair<Float, Float>> = smooth(
        listOf(
            0f to 0f,
            0.45f to 0f,
            0.75f to 0.14f,
            1f to 0.50f,
        ),
    )

    /**
     * The one soft foot of the named scrims ([heroFoot], [detailFoot] and [cardFoot]): eight stops
     * (position, alpha toward the ground colour) joined by [smooth], so no line shows where the
     * fade meets the ground. The last tenth changes by no more than 0.05.
     */
    internal val SoftFootCurve: List<Pair<Float, Float>> = smooth(
        listOf(
            0f to 0f,
            0.20f to 0.10f,
            0.38f to 0.30f,
            0.52f to 0.52f,
            0.66f to 0.72f,
            0.78f to 0.86f,
            0.90f to 0.95f,
            1f to 1f,
        ),
    )

    /** Where [heroFoot] starts, as a share of the art's height. */
    const val HERO_FOOT_START = 0.45f

    /** How far past the art's foot a hero or detail foot runs, as a share of the art's height: the dots and the first row heading sit on the tail. */
    const val FOOT_OVERHANG = 0.25f

    /** The share of the art's height [detailFoot] covers, from the bottom edge up. */
    const val DETAIL_FOOT_SHARE = 0.55f

    /** The share of a 16:9 card's height [cardFoot] covers, from the bottom edge up. */
    const val CARD_FOOT_SHARE = 0.45f

    /** The most alpha [heroTop] reaches: the flat 0.55 band it replaces was darker than a light picture needs. */
    const val HERO_TOP_CAP = 0.45f

    /** The pixels a foot spans: [share] of the art plus [overhang] of it, drawn in a box that starts [share] up from the art's foot. */
    internal fun footLength(artHeight: Float, share: Float, overhang: Float): Float = artHeight * (share + overhang)

    private fun softFoot(color: Color, length: Float): Brush = Brush.verticalGradient(
        colorStops = SoftFootCurve.map { (at, alpha) -> at to color.copy(alpha = alpha) }.toTypedArray(),
        startY = 0f,
        endY = length,
    )

    /**
     * The foot of a hero's picture: draw it in a box of [heroFootLength] that starts
     * [HERO_FOOT_START] of the way down the art, so it runs [FOOT_OVERHANG] of the art past its foot.
     */
    @Composable
    @ReadOnlyComposable
    fun heroFoot(artHeight: Float): Brush = softFoot(Tone.scrim, heroFootLength(artHeight))

    /** The height of the box [heroFoot] is drawn in. */
    fun heroFootLength(artHeight: Float): Float = footLength(artHeight, 1f - HERO_FOOT_START, FOOT_OVERHANG)

    /** The foot of a detail page's art over its bottom [DETAIL_FOOT_SHARE], with the same overhang; the box is [detailFootLength] tall. */
    @Composable
    @ReadOnlyComposable
    fun detailFoot(artHeight: Float): Brush = softFoot(Tone.scrim, detailFootLength(artHeight))

    /** The height of the box [detailFoot] is drawn in. */
    fun detailFootLength(artHeight: Float): Float = footLength(artHeight, DETAIL_FOOT_SHARE, FOOT_OVERHANG)

    /** The foot of a 16:9 card (a logo or a text mark on it) over its bottom [CARD_FOOT_SHARE]: black, the card being all art. */
    val cardFoot: Brush = Brush.verticalGradient(
        colorStops = SoftFootCurve.map { (at, alpha) -> at to Color.Black.copy(alpha = alpha) }.toTypedArray(),
    )

    /** [headerTop] capped at [HERO_TOP_CAP], for a hero's top under the status bar, fixed at [height] px. */
    fun heroTop(height: Float): Brush = Brush.verticalGradient(
        colorStops = HeroTopCurve.map { (at, alpha) -> at to Color.Black.copy(alpha = alpha) }.toTypedArray(),
        startY = 0f,
        endY = height,
    )

    /**
     * [SoftFootCurve] mirrored from top (`1f`) to bottom (`0f`), for a status-bar ground once a
     * hero's art has scrolled away, so the bar's ground melts out with no hard line in the top 48 dp.
     */
    internal val StatusTopCurve: List<Pair<Float, Float>> =
        SoftFootCurve.asReversed().map { (at, alpha) -> (1f - at) to alpha }

    /** Soft status-bar ground in [color] fading smoothly to clear at [height] px. */
    fun statusTop(color: Color, height: Float): Brush = Brush.verticalGradient(
        colorStops = StatusTopCurve.map { (at, alpha) -> at to color.copy(alpha = alpha) }.toTypedArray(),
        startY = 0f,
        endY = height,
    )

    /**
     * The top of a hero's picture where a page header sits over it, as (position, alpha) pairs
     * of black from the top edge down. The header fills the first [HEADER_SHARE] of the height,
     * where the black never drops under 0.66: enough for [Tone.onArtMuted] at 4.5:1 over a white
     * picture, and [Tone.onArt] at 7:1. Under the header it eases out to clear in a short step, so
     * it stops before the hero's own words below the header.
     */
    internal val TopCurve: List<Pair<Float, Float>> = smooth(
        listOf(
            0f to 0.74f,
            0.40f to 0.70f,
            HEADER_SHARE to 0.66f,
            0.90f to 0.42f,
            0.95f to 0.16f,
            1f to 0f,
        ),
    )

    /** [TopCurve] held to [HERO_TOP_CAP]. */
    internal val HeroTopCurve: List<Pair<Float, Float>> = TopCurve.map { (at, alpha) -> at to minOf(alpha, HERO_TOP_CAP) }

    /**
     * [TopCurve] down whatever it is drawn across: a header's own height stretched by
     * [HEADER_REACH], so the header sits in its dark part and the picture shows clear under it.
     * Draw it behind the header with [androidx.compose.ui.draw.drawBehind], sized
     * `size.height * HEADER_REACH`.
     */
    val headerTop: Brush = Brush.verticalGradient(
        colorStops = TopCurve.map { (at, alpha) -> at to Color.Black.copy(alpha = alpha) }.toTypedArray(),
    )

    /**
     * [headerTop] with its end fixed at [height] px. A brush with an open end spans the size of the
     * draw scope it is used in, not the rect drawn with it, so drawing [headerTop] taller than its
     * header still ended the fade at the header's foot, and in the light theme the header's second
     * line stood on white.
     */
    fun headerTop(height: Float): Brush = Brush.verticalGradient(
        colorStops = TopCurve.map { (at, alpha) -> at to Color.Black.copy(alpha = alpha) }.toTypedArray(),
        startY = 0f,
        endY = height,
    )

    /** The share of [headerTop]'s height the header itself takes. */
    const val HEADER_SHARE = 0.85f

    /** How much taller than the header [headerTop] is drawn: the header over its first [HEADER_SHARE]. */
    const val HEADER_REACH = 1f / HEADER_SHARE

    /**
     * The fade at the foot of a hero or a page backdrop: clear above the last [height] of
     * whatever it is drawn across, then [LongCurve] down to the background at the bottom edge.
     */
    @Composable
    @ReadOnlyComposable
    fun bottomLong(height: Dp): Brush {
        val reach = with(LocalDensity.current) { height.toPx() }
        return LongBrush(Tone.scrim, reach, Edge.Bottom)
    }

    /**
     * The same curve across a wide backdrop, never quite the page's own colour outright at the
     * start edge ([cap] short of it, see [START_CAP]) and clear by [reach] of the width, for text
     * that sits on the start half. A hint of the picture always shows through even under the
     * words, so a title page's hero reads as the picture settling into the page rather than a
     * panel laid over it (user, 2026-11-01). It starts from the right in a right to left layout,
     * where the text does.
     */
    @Composable
    @ReadOnlyComposable
    fun startLong(reach: Float = START_REACH, cap: Float = START_CAP): Brush {
        val edge = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Edge.Right else Edge.Left
        return LongBrush(Tone.scrim, -reach, edge, cap)
    }

    /**
     * [startLong] where the words run further than it reaches, a television's detail page: the same
     * cap at the start edge, still [TEXT_ALPHA] deep at [textEnd] from it, so text reads over any
     * picture to the end of its column, then [LongCurve] out to nothing by [TEXT_CLEAR] of the width.
     */
    @Composable
    @ReadOnlyComposable
    fun startText(textEnd: Dp): Brush {
        val px = with(LocalDensity.current) { textEnd.toPx() }
        return TextBrush(Tone.scrim, px, fromRight = LocalLayoutDirection.current == LayoutDirection.Rtl)
    }

    /**
     * The foot of a tile: clear for the top 45 per cent, black at 70 per cent by 0.6 of the
     * height and at 95 per cent at the bottom, for a title and a progress line drawn on the art.
     */
    val tileFoot: Brush = Brush.verticalGradient(
        colorStops = FootCurve.map { (at, alpha) -> at to Color.Black.copy(alpha = alpha) }.toTypedArray(),
    )


    /**
     * How far across a backdrop [startLong] reaches by default: past the text column, and now
     * that the backdrop it is drawn on is full-bleed ([com.tmplayer.ui.browse.BACKDROP_SHARE]),
     * the same reach as the Home carousel's own start fade
     * ([com.tmplayer.ui.components.EDGE_SHARE]'s start fade), so a title page's hero and the
     * carousel it was opened from read as the same picture treatment (user, 2026-11-01).
     */
    const val START_REACH = 0.72f

    /** The deepest point of [startLong]'s default [cap], short of the page's own colour outright. */
    const val START_CAP = 0.82f

    /** 4.5:1 for the page's text colour over pure white needs about 0.6 in the dark themes. */
    private const val TEXT_ALPHA = 0.7f

    /** Where [startText] is clear, as a share of the width: the rest of the picture is untouched. */
    private const val TEXT_CLEAR = 0.92f

    private data class TextBrush(val color: Color, val textEnd: Float, val fromRight: Boolean) : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            val held = (textEnd / size.width).coerceIn(0f, 1f)
            val clear = maxOf(TEXT_CLEAR, held)
            // From the start edge inwards: the curve read backwards, from its solid end to its clear one.
            val out = LongCurve.asReversed().map { (at, alpha) -> held + (clear - held) * (1f - at) to alpha * TEXT_ALPHA }
            val stops = listOf(0f to START_CAP) + out
            val edge = if (fromRight) size.width else 0f
            return LinearGradientShader(
                from = Offset(edge, 0f),
                to = Offset(size.width - edge, 0f),
                colors = stops.map { color.copy(alpha = it.second) },
                colorStops = stops.map { it.first },
            )
        }
    }

    private enum class Edge { Bottom, Left, Right }

    /**
     * [LongCurve] in [color], solid at [edge] and clear [reach] away from it: a length in pixels
     * when positive, a share of the width when negative (the start fade's form). Its own deepest
     * point is [cap] of [color]'s alpha rather than all of it, so what sits behind it never fully
     * disappears; 1 (the default) is solid at the edge, as [bottomLong] stays.
     *
     * A brush that is handed its size, rather than a plain gradient with fixed end points, so the
     * same brush serves a box of any height and stays clear above the fade.
     */
    private class LongBrush(val color: Color, val reach: Float, val edge: Edge, val cap: Float = 1f) : ShaderBrush() {
        override fun createShader(size: Size): Shader {
            val length = if (reach < 0f) size.width * -reach else reach
            val (from, to) = when (edge) {
                Edge.Bottom -> Offset(0f, size.height - length) to Offset(0f, size.height)
                Edge.Left -> Offset(length, 0f) to Offset(0f, 0f)
                Edge.Right -> Offset(size.width - length, 0f) to Offset(size.width, 0f)
            }
            return LinearGradientShader(
                from = from,
                to = to,
                colors = LongCurve.map { color.copy(alpha = it.second * cap) },
                colorStops = LongCurve.map { it.first },
            )
        }

        override fun equals(other: Any?): Boolean =
            other is LongBrush && other.color == color && other.reach == reach && other.edge == edge && other.cap == cap

        override fun hashCode(): Int = ((color.hashCode() * 31 + reach.hashCode()) * 31 + edge.hashCode()) * 31 + cap.hashCode()
    }
}

/**
 * [Scrims.tileFoot] drawn over only the part of the tile where it is not clear: the same picture,
 * but the top 45 per cent of every tile is no longer filled with a transparent gradient. A
 * TV stick's GPU paid for every pixel of the old full-tile rectangle on every frame.
 */
fun Modifier.tileFootScrim(): Modifier = footScrim(Scrims.FootCurve)

/** [Scrims.ProgressFootCurve] over a Continue watching card's art, drawn like [tileFootScrim]. */
fun Modifier.progressFootScrim(): Modifier = footScrim(Scrims.ProgressFootCurve)

private fun Modifier.footScrim(curve: List<Pair<Float, Float>>): Modifier = drawWithCache {
    // Where the curve stops being clear: only the band below it is drawn.
    val clear = curve.lastOrNull { it.second == 0f }?.first ?: 0f
    val top = size.height * clear
    val stops = curve.filter { it.first >= clear }
        .map { (at, alpha) -> (at - clear) / (1f - clear) to Color.Black.copy(alpha = alpha) }.toTypedArray()
    val brush = Brush.verticalGradient(colorStops = stops, startY = top, endY = size.height)
    onDrawBehind { drawRect(brush, topLeft = Offset(0f, top), size = Size(size.width, size.height - top)) }
}
