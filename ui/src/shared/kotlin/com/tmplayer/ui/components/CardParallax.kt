package com.tmplayer.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotionAllowed
import kotlin.math.abs

/**
 * How much the picture inside a card is enlarged so it can slide without showing an edge:
 * [Motion.Parallax] of 0.3 over the frame (1.12). The frame itself never moves.
 */
internal val CARD_PARALLAX_SCALE: Float = 1f + Motion.Parallax * 0.3f

/**
 * Where a card's centre sits against the middle of the screen, along one axis: -1 at the start edge
 * and 1 at the end edge, held inside that range. [viewport] is the screen's extent on that axis.
 */
internal fun parallaxTravel(centre: Float, viewport: Float): Float {
    if (!centre.isFinite() || !viewport.isFinite() || viewport <= 0f) return 0f
    return ((centre - viewport / 2f) / (viewport / 2f)).coerceIn(-1f, 1f)
}

/**
 * How far the picture slides, in px, for a card [extent] px wide or tall at [travel]: against the
 * card's own movement, and never past the room [CARD_PARALLAX_SCALE] leaves, so no edge shows.
 */
internal fun parallaxShift(travel: Float, extent: Float): Float {
    if (!travel.isFinite() || !extent.isFinite()) return 0f
    val room = (CARD_PARALLAX_SCALE - 1f) / 2f * extent
    return -travel.coerceIn(-1f, 1f) * room
}

/**
 * The picture of a card that glides inside its still frame as the card moves across the screen,
 * sideways in a row and up or down with the page. The position is read where the layer is drawn,
 * so a scroll frame redraws the picture and recomposes nothing. Still where motion is not allowed
 * ([rememberMotionAllowed]) and on a television ([Motion.television]).
 */
@Composable
fun ParallaxArt(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val moving = rememberMotionAllowed() && !Motion.television
    if (!moving) {
        Box(modifier) { content() }
        return
    }
    var travelX by remember { mutableFloatStateOf(0f) }
    var travelY by remember { mutableFloatStateOf(0f) }
    Box(
        modifier
            .clipToBounds()
            .onGloballyPositioned { coordinates ->
                val root = coordinates.findRootCoordinates().size
                val at = coordinates.positionInRoot()
                val x = parallaxTravel(at.x + coordinates.size.width / 2f, root.width.toFloat())
                val y = parallaxTravel(at.y + coordinates.size.height / 2f, root.height.toFloat())
                // Not a write per pixel: a step of a hundredth of the travel is not seen.
                if (abs(x - travelX) > 0.01f) travelX = x
                if (abs(y - travelY) > 0.01f) travelY = y
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = CARD_PARALLAX_SCALE
                    scaleY = CARD_PARALLAX_SCALE
                    translationX = parallaxShift(travelX, size.width)
                    translationY = parallaxShift(travelY, size.height)
                },
        ) { content() }
    }
}
