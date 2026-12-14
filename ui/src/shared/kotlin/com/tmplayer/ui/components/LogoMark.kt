package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

/**
 * The app's mark (C01 Cool Slate and Sky), drawn rather than loaded so every platform shares one
 * vector geometry and the playhead can move: a continuous superellipse slate tile, a borderless
 * inner squircle card with the Hugeicons play glyph, and the sky-blue progress bar along the foot.
 *
 * [progress] places the playhead along the bar, 0 at its start and 1 at its end; read in the draw
 * pass only, so an animation of it redraws the mark and never recomposes it.
 */
@Composable
fun LogoMark(size: Dp, modifier: Modifier = Modifier, progress: () -> Float = { RESTING }) {
    Spacer(
        modifier
            .size(size)
            .semantics { contentDescription = BRAND_NAME }
            .drawWithCache {
                val u = this.size.width / VIEWPORT
                val v = this.size.height / VIEWPORT
                val tilePath = Path().apply { buildOuterSquircle(u, v) }
                val cardPath = Path().apply { buildInnerSquircleCard(u, v) }
                val playPath = Path().apply { buildHugePlay(u, v) }
                val tileBrush = Brush.linearGradient(
                    colors = TILE_COLORS,
                    start = Offset.Zero,
                    end = Offset(this.size.width, this.size.height),
                )
                val bar = BAR_STROKE * u
                val dotRadius = DOT_RADIUS * u
                val barY = BAR_Y * v
                val startOffset = Offset(BAR_START * u, barY)
                val endOffset = Offset(BAR_END * u, barY)

                onDrawBehind {
                    drawPath(path = tilePath, brush = tileBrush)
                    drawPath(path = cardPath, color = SCREEN)
                    drawPath(path = playPath, color = INK)

                    val headX = BAR_START + (BAR_END - BAR_START) * progress().coerceIn(0f, 1f)
                    val headOffset = Offset(headX * u, barY)
                    if (headX < BAR_END) {
                        drawLine(TRACK, headOffset, endOffset, strokeWidth = bar, cap = StrokeCap.Round)
                    }
                    if (headX > BAR_START) {
                        drawLine(PROGRESS, startOffset, headOffset, strokeWidth = bar, cap = StrokeCap.Round)
                    }
                    drawCircle(INK, radius = dotRadius, center = headOffset)
                }
            },
    )
}

/** Continuous superellipse clip matching the outer 1024-unit squircle of the app mark. */
val LogoSquircleShape: Shape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path().apply {
            buildOuterSquircle(size.width / VIEWPORT, size.height / VIEWPORT)
        }
        return Outline.Generic(path)
    }
}

private fun Path.buildOuterSquircle(sx: Float, sy: Float) {
    reset()
    moveTo(512f * sx, 0f)
    cubicTo(830f * sx, 0f, 926f * sx, 16f * sy, 968f * sx, 58f * sy)
    cubicTo(1008f * sx, 98f * sy, 1024f * sx, 194f * sy, 1024f * sx, 512f * sy)
    cubicTo(1024f * sx, 830f * sy, 1008f * sx, 926f * sy, 968f * sx, 968f * sy)
    cubicTo(926f * sx, 1008f * sy, 830f * sx, 1024f * sy, 512f * sx, 1024f * sy)
    cubicTo(194f * sx, 1024f * sy, 98f * sx, 1008f * sy, 58f * sx, 968f * sy)
    cubicTo(16f * sx, 926f * sy, 0f, 830f * sy, 0f, 512f * sy)
    cubicTo(0f, 194f * sy, 16f * sx, 98f * sy, 58f * sx, 58f * sy)
    cubicTo(98f * sx, 16f * sy, 194f * sx, 0f, 512f * sx, 0f)
    close()
}

private fun Path.buildInnerSquircleCard(sx: Float, sy: Float) {
    reset()
    moveTo(512f * sx, 118.2f * sy)
    cubicTo(767.6f * sx, 118.2f * sy, 845f * sx, 130.8f * sy, 873.8f * sx, 159.6f * sy)
    cubicTo(897.2f * sx, 183f * sy, 897.2f * sx, 249.6f * sy, 897.2f * sx, 409.8f * sy)
    cubicTo(897.2f * sx, 570f * sy, 897.2f * sx, 636.6f * sy, 873.8f * sx, 660f * sy)
    cubicTo(845f * sx, 688.8f * sy, 767.6f * sx, 701.4f * sy, 512f * sx, 701.4f * sy)
    cubicTo(256.4f * sx, 701.4f * sy, 179f * sx, 688.8f * sy, 150.2f * sx, 660f * sy)
    cubicTo(126.8f * sx, 636.6f * sy, 126.8f * sx, 570f * sy, 126.8f * sx, 409.8f * sy)
    cubicTo(126.8f * sx, 249.6f * sy, 126.8f * sx, 183f * sy, 150.2f * sx, 159.6f * sy)
    cubicTo(179f * sx, 130.8f * sy, 256.4f * sx, 118.2f * sy, 512f * sx, 118.2f * sy)
    close()
}

private fun Path.buildHugePlay(sx: Float, sy: Float) {
    reset()
    moveTo(641.13f * sx, 423.38f * sy)
    cubicTo(635.53f * sx, 444.65f * sy, 609.07f * sx, 459.69f * sy, 556.15f * sx, 489.75f * sy)
    cubicTo(504.99f * sx, 518.82f * sy, 479.41f * sx, 533.35f * sy, 458.8f * sx, 527.51f * sy)
    cubicTo(450.27f * sx, 525.09f * sy, 442.51f * sx, 520.51f * sy, 436.25f * sx, 514.19f * sy)
    cubicTo(421.1f * sx, 498.9f * sy, 421.1f * sx, 469.26f * sy, 421.1f * sx, 409.98f * sy)
    cubicTo(421.1f * sx, 350.7f * sy, 421.1f * sx, 321.06f * sy, 436.25f * sx, 305.77f * sy)
    cubicTo(442.51f * sx, 299.46f * sy, 450.27f * sx, 294.87f * sy, 458.8f * sx, 292.45f * sy)
    cubicTo(479.41f * sx, 286.61f * sy, 504.99f * sx, 301.14f * sy, 556.15f * sx, 330.21f * sy)
    cubicTo(609.07f * sx, 360.27f * sy, 635.53f * sx, 375.31f * sy, 641.13f * sx, 396.58f * sy)
    cubicTo(643.44f * sx, 405.36f * sy, 643.44f * sx, 414.6f * sy, 641.13f * sx, 423.38f * sy)
    close()
}

/** Where the playhead rests when nothing moves it: where the launcher icon has it. */
const val RESTING = (636f - 154f) / (870f - 154f)

private const val VIEWPORT = 1024f

/** Approximate rounded-rect corner share where a plain radius fallback is needed; prefer [LogoSquircleShape]. */
const val TILE_CORNER = 0.22f

private const val BAR_START = 189.8f
private const val BAR_END = 834.2f
private const val BAR_Y = 825.6f
private const val BAR_STROKE = 41.4f
private const val DOT_RADIUS = 72f

private val TILE_TOP = Color(0xFF3B4256)
private val TILE_BOTTOM = Color(0xFF2A3040)
private val TILE_COLORS = listOf(TILE_TOP, TILE_BOTTOM)
private val SCREEN = Color(0xFF0E1016)
private val TRACK = Color(0x3BFFFFFF)
private val PROGRESS = Color(0xFF38B6FF)
private val INK = Color(0xFFFFFFFF)
