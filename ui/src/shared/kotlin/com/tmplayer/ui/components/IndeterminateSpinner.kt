package com.tmplayer.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The one "something is loading" circle. On Android it is the platform's own progress bar in a
 * view, which Android animates on the RenderThread: it keeps turning at an even pace while the main
 * thread is busy composing a heavy screen (a Compose animation freezes and then jumps there, which
 * made the cold-start loader look broken on a 1 GB TV). On the desktop and iPhone it is Material's.
 *
 * Under Reduce motion or with the system's animations off it is a still arc, three quarters round,
 * with no animation running at all. Wherever a caller drew [CircularProgressIndicator] with no
 * progress, use this.
 *
 * @param strokeWidth the arc's thickness where the platform lets it be set (not the Android view's).
 */
@Composable
fun IndeterminateSpinner(
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    strokeWidth: Dp = 4.dp,
) {
    @Suppress("NAME_SHADOWING")
    val color = if (color.isSpecified) color else MaterialTheme.colorScheme.primary
    if (rememberLessMotion()) {
        Canvas(modifier.progressSemantics().size(DEFAULT_SIZE)) {
            val stroke = strokeWidth.toPx()
            val inset = stroke / 2f
            drawArc(
                color = color,
                startAngle = STILL_START,
                sweepAngle = STILL_SWEEP,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(size.width - stroke, size.height - stroke),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
        }
        return
    }
    platformSpinner(modifier.progressSemantics().size(DEFAULT_SIZE), color, strokeWidth)
}

private val DEFAULT_SIZE = 48.dp
private const val STILL_START = -90f
private const val STILL_SWEEP = 270f
