package com.tmplayer.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified

/**
 * On a Material segmented button row: the chosen segment's fill, gliding to the one picked
 * ([GlideMark]). Each segment takes `glideSlot(mark, selected)` and [glideSegmentColors].
 */
@Composable
fun Modifier.glideSegments(mark: GlideMark): Modifier {
    val fill = MaterialTheme.colorScheme.secondaryContainer
    val least = LocalMinimumInteractiveComponentSize.current
    // Kept from frame to frame, and filled anew as the fill travels.
    val outline = remember { Path() }
    val box = remember { Path() }
    val cut = remember { Path() }
    return glideMark(mark) { rect, alpha ->
        // A segment's place takes in its touch target; its drawn box is 40 dp inside that.
        val touch = if (least.isSpecified) least.toPx() else 0f
        val height = if (rect.height <= touch) minOf(40.dp.toPx(), rect.height) else rect.height
        // The row's own pill outline, so the first and last segments stay round at the ends.
        val corner = CornerRadius(height / 2)
        val top = rect.center.y - height / 2
        outline.reset()
        outline.addRoundRect(RoundRect(0f, top, size.width, top + height, corner))
        box.reset()
        box.addRect(Rect(rect.left, top, rect.right, top + height))
        // The part of the fill inside the outline, filled as one shape: a path clip is not smoothed
        // on Android, and the two ends would show stair steps.
        if (cut.op(outline, box, PathOperation.Intersect)) drawPath(cut, fill, alpha = alpha)
    }
}

/** A segment's own colours with the chosen one's fill left to [glideSegments]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun glideSegmentColors(): SegmentedButtonColors = SegmentedButtonDefaults.colors(activeContainerColor = Color.Transparent)
