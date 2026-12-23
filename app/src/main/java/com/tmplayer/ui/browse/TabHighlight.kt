package com.tmplayer.ui.browse

import android.os.SystemClock
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotion
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The one focus fill of the television bar's tabs: a pill that travels from tab to tab. The edge in
 * the direction of travel reaches the new tab first ([lead]) and the other follows ([trail]), ease
 * out, no bounce, mirrored right to left by the geometry itself. A key pressed mid travel starts the
 * next one from where the pill is now. Coming into the tabs (from the page or the account picture)
 * it fades in on the tab, and leaving them it fades out there. A tab that moves or changes width
 * under it is followed the same soft way. Subtle travels a little quicker; only Off (and the
 * system's animations off) puts it there at once. Focus is final on the first frame and no key is
 * consumed.
 *
 * Draw phase only. One instance is shared by every bar ([TvBarSignals.highlight]), so a page that
 * composes its own bar (Downloads) takes the pill over where it stood.
 */
@Stable
internal class TabHighlight(private val now: () -> Long = SystemClock::uptimeMillis) {
    private var row: LayoutCoordinates? = null
    private val places = HashMap<Any, LayoutCoordinates>()

    /** The tab the remote is on, null when it is on none. */
    var on: Any? by mutableStateOf(null)
        private set

    /** The tab the pill stands on or travels to. */
    private var tab: Any? by mutableStateOf(null)

    /** Where the travel under way started, null when the pill simply stands on [tab]. */
    private var start: Rect? by mutableStateOf(null)

    /** Where [tab] was last placed. */
    private var target: Rect? by mutableStateOf(null)

    /** Milliseconds into the travel. */
    private var time: Float by mutableFloatStateOf(0f)

    /** How much of the pill shows, 0 to 1. */
    var alpha: Float by mutableFloatStateOf(0f)
        private set

    var moves: Int by mutableIntStateOf(0)
        private set

    var shown: Effects = Effects.Full

    /** The remote has been on a tab since it last left the tabs: the next one is travelled to. */
    private var live = false

    private var goneAt: Long? = null

    private val lead: Int get() = if (shown == Effects.Full) LEAD_MS else SUBTLE_LEAD_MS
    private val trail: Int get() = if (shown == Effects.Full) TRAIL_MS else SUBTLE_TRAIL_MS

    fun placeRow(coordinates: LayoutCoordinates) {
        row = coordinates
    }

    fun place(key: Any, coordinates: LayoutCoordinates) {
        places[key] = coordinates
        if (key != tab) return
        val to = bounds(key) ?: return
        val was = target
        if (to == was) return
        target = to
        val settled = start == null || time >= trail
        if (was != null && settled && alpha > 0f && shown != Effects.Off) {
            start = was
            time = 0f
            moves++
        }
    }

    fun focus(key: Any, focused: Boolean) {
        if (focused) {
            val from = rect()
            val travels = live && alpha > 0f && from != null && shown != Effects.Off
            // The same tab again (a bar composed anew) keeps what already shows.
            if (!travels && key != tab) alpha = 0f
            start = if (travels) from else null
            time = 0f
            tab = key
            target = bounds(key)
            on = key
            live = true
            if (shown == Effects.Off) alpha = 1f
            moves++
        } else if (on == key) {
            on = null
            moves++
        }
    }

    /** A bar is composed: a pill left long ago is forgotten, one just left is taken over. */
    fun came() {
        val left = goneAt ?: return
        goneAt = null
        if (now() - left > HANDOVER_MS) {
            alpha = 0f
            tab = null
            start = null
        }
    }

    fun gone() {
        goneAt = now()
        on = null
        live = false
        moves++
    }

    private fun bounds(key: Any?): Rect? {
        val row = row?.takeIf { it.isAttached } ?: return null
        val place = places[key]?.takeIf { it.isAttached } ?: return null
        return row.localBoundingBoxOf(place, clipBounds = false)
    }

    /** Where the pill is now, in the row's coordinates. */
    fun rect(): Rect? {
        target // Read so that a tab placed elsewhere redraws the pill.
        val to = bounds(tab) ?: return null
        val from = start ?: return to
        return travel(from, to, time, lead, trail)
    }

    /** The pill in the coordinates of [node], inside the row; null while the ink on it stays light. */
    fun inkIn(node: LayoutCoordinates?): Rect? {
        if (alpha <= INK_AT) return null
        val row = row?.takeIf { it.isAttached } ?: return null
        val own = node?.takeIf { it.isAttached } ?: return null
        val place = row.localBoundingBoxOf(own, clipBounds = false)
        return rect()?.translate(-place.left, -place.top)
    }

    /** Runs the travel and the fade started by the last of [moves]. */
    suspend fun run(): Unit = coroutineScope {
        // Read here, after every focus change of the frame: tab to tab has a tab, leaving has none.
        val here = on != null
        if (!here) live = false
        val end = if (here) 1f else 0f
        if (shown == Effects.Off) {
            start = null
            alpha = end
            return@coroutineScope
        }
        if (start != null && time < trail) {
            launch {
                val left = tween<Float>((trail - time).toInt(), easing = LinearEasing)
                animate(time, trail.toFloat(), animationSpec = left) { value, _ -> time = value }
            }
        }
        if (alpha != end) {
            val fade = tween<Float>((abs(end - alpha) * Motion.FocusInMs).toInt(), easing = LinearEasing)
            animate(alpha, end, animationSpec = fade) { value, _ -> alpha = value }
        }
    }

    companion object {
        const val LEAD_MS = 100
        const val TRAIL_MS = 230
        const val SUBTLE_LEAD_MS = 90
        const val SUBTLE_TRAIL_MS = 180

        /** Past this the pill is light enough that the ink on it is the dark one. */
        const val INK_AT = 0.5f

        /** A bar composed within this of the last one going takes its pill over. */
        const val HANDOVER_MS = 500L

        /** Gentler than [Motion.Standard], which is nearly there by the first slow frame. */
        private val EaseOut = CubicBezierEasing(0.25f, 0.46f, 0.45f, 0.94f)

        /** The pill [ms] after leaving [from] for [to]: the edge ahead takes [lead] ms, the one behind [trail]. */
        fun travel(from: Rect, to: Rect, ms: Float, lead: Int = LEAD_MS, trail: Int = TRAIL_MS): Rect {
            val ahead = EaseOut.transform((ms / lead).coerceIn(0f, 1f))
            val behind = EaseOut.transform((ms / trail).coerceIn(0f, 1f))
            val rightward = to.center.x >= from.center.x
            val left = from.left + (to.left - from.left) * if (rightward) behind else ahead
            val right = from.right + (to.right - from.right) * if (rightward) ahead else behind
            return Rect(left, to.top, right, to.bottom)
        }
    }
}

/** On the row the tabs stand in: draws [highlight] behind them and drives it. */
@Composable
internal fun Modifier.tabHighlight(highlight: TabHighlight, color: Color): Modifier {
    highlight.shown = rememberMotion()
    DisposableEffect(highlight) {
        highlight.came()
        onDispose { highlight.gone() }
    }
    LaunchedEffect(highlight, highlight.moves, highlight.shown) { highlight.run() }
    // No focus listener on the row: it hears each tab on its own, "lost" between two of them.
    return onGloballyPositioned(highlight::placeRow)
        .drawBehind {
            val alpha = highlight.alpha
            if (alpha <= 0f) return@drawBehind
            val rect = highlight.rect() ?: return@drawBehind
            drawRoundRect(color, rect.topLeft, Size(rect.width, rect.height), CornerRadius(rect.height / 2), alpha = alpha)
        }
}

/**
 * On a tab's glyph or name: what the pill covers of it is drawn in [ink], the rest as it is, so it
 * reads on every frame of a travel. Draw phase only.
 */
@Composable
internal fun Modifier.tabInk(highlight: TabHighlight, ink: Color): Modifier {
    val node = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val paint = remember(ink) { Paint().apply { colorFilter = ColorFilter.tint(ink) } }
    val path = remember { Path() }
    return onGloballyPositioned { node[0] = it }
        .drawWithContent {
            val pill = highlight.inkIn(node[0])
            val bounds = size.toRect()
            if (pill == null || !pill.overlaps(bounds)) {
                drawContent()
                return@drawWithContent
            }
            path.rewind()
            path.addRoundRect(RoundRect(pill, CornerRadius(pill.height / 2)))
            clipPath(path, ClipOp.Difference) { this@drawWithContent.drawContent() }
            clipPath(path) {
                drawIntoCanvas { canvas ->
                    canvas.saveLayer(Rect(Offset.Zero, size), paint)
                    this@drawWithContent.drawContent()
                    canvas.restore()
                }
            }
        }
}
