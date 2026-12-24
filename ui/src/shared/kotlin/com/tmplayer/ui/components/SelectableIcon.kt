package com.tmplayer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPainter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.ui.icons.FilledIcon
import com.tmplayer.ui.icons.TmIcons
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * A bar's or a rail's icon that fills in when its place is chosen, as Telegram's and WhatsApp's
 * tabs do: the filled glyph, with the inner detail (a door, a speech bubble's lines) left cut out
 * of it, grows into place over the outline ([Motion.Role.Small]) and the outline goes with it.
 * Letting go of the place fades the fill back to the outline, quicker than it came.
 *
 * The filled glyph is [TmIcons.selectedOf] the outline; an icon with no twin keeps its outline and
 * only takes the colour. The first draw does not animate, only a change does. Subtle only fades
 * the fill and Off lands at once ([rememberMotion]). Mirrored icons stay mirrored, since
 * both glyphs are drawn through their own painters in this layout's direction.
 *
 * @param tint the outline's colour, which the caller animates as it already did.
 * @param fill the colour the glyph fills with; the tint by default, so both land in the accent.
 */
@Composable
fun SelectableIcon(
    icon: ImageVector,
    selected: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    fill: Color = tint,
    filled: FilledIcon? = TmIcons.selectedOf(icon),
) {
    val motion = rememberMotion()
    val outline = rememberVectorPainter(icon)
    val body = filled?.let { rememberVectorPainter(it.body) }
    val cut = filled?.cut?.let { rememberVectorPainter(it) }
    // How strongly the fill shows over the outline.
    val shown = remember { Animatable(if (selected) 1f else 0f) }
    val scale = remember { Animatable(1f) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(selected, motion) {
        if (first[0]) {
            first[0] = false
            return@LaunchedEffect
        }
        val to = if (selected) 1f else 0f
        if (motion == Effects.Off || body == null) {
            scale.snapTo(1f)
            shown.snapTo(to)
            return@LaunchedEffect
        }
        coroutineScope {
            // Subtle: the fill fades in whole, nothing grows.
            if (selected && motion == Effects.Full) {
                scale.snapTo(Motion.IconSwapScale)
                launch { scale.animateTo(1f, Motion.enter(Motion.Role.Small, motion)) }
            } else {
                scale.snapTo(1f)
            }
            shown.animateTo(to, if (selected) Motion.enter(Motion.Role.Small, motion) else Motion.leave(Motion.Role.Small, motion))
        }
    }
    Spacer(
        modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .drawBehind {
                val tinted = ColorFilter.tint(tint)
                val a = shown.value
                if (body == null || a <= 0f) {
                    draw(outline, tinted)
                    return@drawBehind
                }
                // The outline fades out as the fill fades in, so a fill that is leaving never
                // leaves a hole behind it.
                if (a < 1f) draw(outline, tinted, alpha = 1f - a)
                val bounds = Rect(Offset.Zero, this.size)
                drawIntoCanvas { canvas ->
                    canvas.saveLayer(bounds, Paint().apply { alpha = a })
                    draw(body, ColorFilter.tint(fill))
                    if (cut != null) {
                        // The detail is knocked out of the fill, not painted over it, so it
                        // reads in the bar's own colour, whatever that is.
                        canvas.saveLayer(bounds, Paint().apply { blendMode = BlendMode.DstOut })
                        draw(cut, ColorFilter.tint(Color.Black))
                        canvas.restore()
                    }
                    canvas.restore()
                }
            },
    )
}

private fun DrawScope.draw(painter: VectorPainter, filter: ColorFilter, alpha: Float = 1f) {
    with(painter) { draw(this@draw.size, alpha = alpha, colorFilter = filter) }
}
