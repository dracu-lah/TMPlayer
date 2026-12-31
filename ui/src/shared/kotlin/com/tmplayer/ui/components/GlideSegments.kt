package com.tmplayer.ui.components

import androidx.compose.material3.ExperimentalMaterial3Api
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

/**
 * On a Material segmented button row: the chosen segment's fill, gliding to the one picked
 * ([GlideMark]). Each segment takes `glideSlot(mark, selected)` and [glideSegmentColors].
 */
@Composable
fun Modifier.glideSegments(mark: GlideMark): Modifier {
    val fill = MaterialTheme.colorScheme.primary
    // Kept from frame to frame, and filled anew as the fill travels.
    val outline = remember { Path() }
    val box = remember { Path() }
    val cut = remember { Path() }
    return glideMark(mark) { rect, alpha ->
        // The whole cell: every caller's segments fill the row's height (`fillMaxHeight` under
        // `IntrinsicSize.Min`), which forces their drawn box up to the 48 dp touch target.
        val top = rect.top
        val height = rect.height
        // The row's own pill outline, so the first and last segments stay round at the ends.
        val corner = CornerRadius(height / 2)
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
fun glideSegmentColors(): SegmentedButtonColors = SegmentedButtonDefaults.colors(
    activeContainerColor = Color.Transparent,
    activeContentColor = MaterialTheme.colorScheme.onPrimary,
    // The chosen segment lies on top of its neighbours' outlines: its own is the fill's colour, so nothing rims it.
    activeBorderColor = MaterialTheme.colorScheme.primary,
)
