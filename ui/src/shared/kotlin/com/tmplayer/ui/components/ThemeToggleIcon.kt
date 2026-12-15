package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.dp

/**
 * The intro's theme toggle glyph (UR-10 row 16), filled, on a 24 unit grid: a sun at [morph] 0 that
 * becomes a moon at 1. The core grows from r 5 to 8.8 while a bite (r 7) slides in from the end and
 * the whole turns -45 degrees, so the bite lands at the top end; ray k shrinks and fades at
 * clamp(1.6 m - 0.075 k). [morph] is read in the draw phase only. The glyph shows the theme the
 * press gives: a sun on dark, a moon on light. Decorative: its button carries the name.
 */
@Composable
fun ThemeToggleIcon(morph: () -> Float, color: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier
            .size(24.dp)
            .drawWithCache {
                val core = Path()
                val bite = Path()
                val moon = Path()
                val u = size.minDimension / GRID
                val middle = Offset(GRID / 2f, GRID / 2f)
                onDrawBehind {
                    val m = stageClamp(morph())
                    withTransform({
                        scale(u, u, pivot = Offset.Zero)
                        rotate(-45f * m, pivot = middle)
                    }) {
                        core.rewind()
                        core.addOval(Rect(middle, 5f + 3.8f * m))
                        bite.rewind()
                        bite.addOval(Rect(Offset(28f - 9.5f * m, GRID / 2f), 7f))
                        moon.op(core, bite, PathOperation.Difference)
                        drawPath(moon, color)
                        for (k in 0 until RAYS) {
                            val gone = stageClamp(1.6f * m - 0.075f * k)
                            if (gone >= 1f) continue
                            rotate(k * 45f, pivot = middle) {
                                scale(1f - gone, 1f - gone, pivot = Offset(GRID / 2f, 3.25f)) {
                                    drawRoundRect(color, RAY_AT, RAY_SIZE, RAY_CORNER, alpha = 1f - gone)
                                }
                            }
                        }
                    }
                }
            },
    )
}

private const val GRID = 24f
private const val RAYS = 8
private val RAY_AT = Offset(11f, 1.5f)
private val RAY_SIZE = Size(2f, 3.5f)
private val RAY_CORNER = CornerRadius(1f)
