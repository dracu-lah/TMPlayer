package com.tmplayer.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import com.tmplayer.ui.theme.Frost
import com.tmplayer.ui.theme.VideoGlass
import kotlin.math.ceil

/**
 * The page under a frosted surface: recorded once per frame as it draws, so a surface floating
 * over it ([frosted]) can draw it again, blurred, behind its own fill. Made by [rememberBackdrop]
 * only where [Frost.allowed] says a blur may be drawn; null everywhere else.
 */
@Stable
class Backdrop internal constructor(internal val layer: GraphicsLayer) {
    /** Where the page stands in the window, for a surface to find its own place on it. */
    internal var origin by mutableStateOf(Offset.Zero)

    /** Counts the page's frames, so every surface over it redraws when it does. */
    internal var frame by mutableIntStateOf(0)
}

/** The page the floating surfaces here blur; null draws them in their plain fill. */
val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** A [Backdrop] while [Frost.allowed] (and [enabled]), else null. */
@Composable
fun rememberBackdrop(enabled: Boolean = true): Backdrop? {
    if (!enabled || !Frost.allowed || com.tmplayer.ui.theme.rememberReducedMotion()) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

/**
 * The page a [Backdrop] records: drawn as usual, and kept for the surfaces over it. A surface inside
 * the page has no backdrop of its own ([LocalBackdrop] is null in here): one that blurred the page
 * it is part of would draw itself into itself.
 */
@Composable
fun BackdropSource(backdrop: Backdrop?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val recorded = if (backdrop == null) {
        modifier
    } else {
        modifier
            .onGloballyPositioned { backdrop.origin = it.positionInRoot() }
            .drawWithContent {
                backdrop.layer.record { this@drawWithContent.drawContent() }
                drawLayer(backdrop.layer)
                // Written without being read: a read here would redraw the page after every frame.
                Snapshot.withoutReadObservation { backdrop.frame++ }
            }
    }
    Box(recorded) { CompositionLocalProvider(LocalBackdrop provides null) { content() } }
}

/** How many times smaller, each way, the copy of the page is that [frosted] blurs. */
internal const val BLUR_SCALE = 8f

/**
 * A floating surface's ground: the page under it blurred by [Frost.Blur] and [fill] over that at
 * [Frost.FILL_ALPHA], clipped to [shape]. Where there is no [LocalBackdrop] (a blur switched off,
 * a low-end device, a television, Android before 12) it is [fill] alone, opaque.
 */
@Composable
fun Modifier.frosted(fill: Color, shape: Shape): Modifier {
    val backdrop = LocalBackdrop.current ?: return clip(shape).background(fill)
    val blur = rememberGraphicsLayer()
    val radius = with(LocalDensity.current) { Frost.Blur.toPx() }
    val glass = remember { Glass() }
    return this
        .onGloballyPositioned { glass.at = it.positionInRoot() }
        .clip(shape)
        .drawBehind {
            // Read, so the surface redraws with every frame of the page under it.
            val frame = backdrop.frame
            // Both places are state read here, in the draw phase: a bar sliding in on a spring
            // moves without a new frame of the page, and must still redraw its glass.
            val shift = backdrop.origin - glass.at
            // The blur is recorded again only when the page under it, or this surface's place on
            // it, has moved: a press or a ripple on the surface redraws it over the same glass.
            if (glass.stale(frame, shift, radius, size)) {
                // Drawn and blurred on a copy an eighth of the size, then stretched back: a blur this
                // wide leaves no detail to lose, and at full size it cost several passes a frame.
                val soft = radius / BLUR_SCALE
                blur.renderEffect = BlurEffect(soft, soft, TileMode.Clamp)
                val small = IntSize(
                    ceil(size.width / BLUR_SCALE).toInt().coerceAtLeast(1),
                    ceil(size.height / BLUR_SCALE).toInt().coerceAtLeast(1),
                )
                blur.record(size = small) {
                    scale(1f / BLUR_SCALE, pivot = Offset.Zero) { translate(shift.x, shift.y) { drawLayer(backdrop.layer) } }
                }
            }
            scale(BLUR_SCALE, pivot = Offset.Zero) { drawLayer(blur) }
            drawRect(fill.copy(alpha = fill.alpha * Frost.FILL_ALPHA))
        }
}

/**
 * A piece of the player's glass over a video ([VideoGlass], design/player-glass): its fill and
 * hairline, clipped to [shape]. The Compose twin of the Android player's bg_glass_* drawables, for
 * the desktop's player. No blur is drawn behind it: the fill is made to read on its own over a
 * moving picture, which a [Backdrop] would have to record again every frame.
 */
fun Modifier.videoGlass(shape: Shape): Modifier =
    clip(shape).background(VideoGlass.Fill).border(VideoGlass.EdgeWidth, VideoGlass.Edge, shape)

/** Where a frosted surface stands, and what its blur was last recorded from. */
internal class Glass {
    var at by mutableStateOf(Offset.Zero)
    private var frame = -1
    private var size = Size.Unspecified
    private var shift = Offset.Unspecified
    private var radius = -1f

    /** How many times the blur was recorded: for tests. */
    var records = 0
        private set

    /** True, and remembered, when the page's [frame], the [shift] onto it, the [radius] or the surface's [size] changed. */
    fun stale(frame: Int, shift: Offset, radius: Float, size: Size): Boolean {
        if (frame == this.frame && shift == this.shift && radius == this.radius && size == this.size) return false
        this.size = size
        records++
        this.frame = frame
        this.shift = shift
        this.radius = radius
        return true
    }
}
