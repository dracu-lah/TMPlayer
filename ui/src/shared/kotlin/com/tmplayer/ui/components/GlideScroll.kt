package com.tmplayer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotion

/*
 * The television's motion on lists and pages (docs/agents/tv-lists.md, Television): one recipe each,
 * used by the screens, never written again in one of them.
 */

/** The screen's one [GlideGate], so a slow device gives gliding up once and not row by row. */
val LocalGlideGate = compositionLocalOf<GlideGate?> { null }

/**
 * One screen visit: every list and row in [content] shares a gate, and a new [key] starts afresh. A
 * [StepList] outside any visit is one itself, for the rows inside it.
 */
@Composable
fun GlideVisit(key: Any? = Unit, content: @Composable () -> Unit) {
    val gate = remember(key) { GlideGate() }
    CompositionLocalProvider(LocalGlideGate provides gate, content = content)
}

/** Whether rows and pages slide here: a television at Full, with the system's animations on. */
@Composable
fun rememberSlides(): Boolean = rememberMotion() == Effects.Full && Motion.television

/**
 * How far past its frame a gliding row is laid out on each side, so the card leaving is still drawn
 * and the one arriving is already composed: one card, and nothing where rows do not glide. Add it to
 * the row's content padding and to its [EdgeStep] margins, so every tile stands where it stood.
 */
@Composable
fun rememberGlideRoom(): Dp = if (rememberSlides()) Glide.RowMax else 0.dp

/** Lays the content out [by] wider on the left and on the right, keeping this node's own size. */
fun Modifier.overhang(by: Dp): Modifier = if (by <= 0.dp) {
    this
} else {
    layout { measurable, constraints ->
        if (!constraints.hasBoundedWidth) {
            val placeable = measurable.measure(constraints)
            return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        val extra = by.roundToPx()
        val width = constraints.maxWidth + extra * 2
        val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
    }
}

/**
 * "Jump first, glide after" for a scrolling row ([horizontal]) or list: put it on the scrolling
 * component's own modifier. The list moves at once, as it always did (focus and layout are final on
 * the first frame); this hears by how much and slides its layer over that distance, held to one card
 * sideways and 48 dp up and down. Only a layer property changes while it runs, and no frame is asked
 * for at rest. A held key glides on every other step at most. A list is clipped to its frame, so a
 * glide never draws over the heading above it. Nothing is consumed: no key and no scroll is lost.
 */
@Composable
fun Modifier.glideJumps(horizontal: Boolean): Modifier {
    if (!rememberSlides()) return this
    val state = rememberGlide(LocalGlideGate.current ?: remember { GlideGate() })
    val density = LocalDensity.current
    val max = with(density) { (if (horizontal) Glide.RowMax else Glide.PageMax).toPx() }
    val keys = remember { HeldArrow() }
    // A lazy list says how far it stepped ([StepList]); a plain scrolling row is heard scrolling.
    val stepped = LocalStepped.current
    val glide = remember(state, horizontal, max) {
        { distance: Float ->
            if (distance != 0f && keys.glides) {
                val whole = if (horizontal) Glide.RowMs else Glide.PageMs
                state.step(distance, max, if (keys.held) Glide.HeldMs else whole)
            }
        }
    }
    // One per axis: a plain row of season tabs inside an up and down list never takes the list's.
    DisposableEffect(stepped, glide, horizontal) {
        stepped?.listeners?.set(horizontal, glide)
        onDispose { if (stepped?.listeners?.get(horizontal) === glide) stepped.listeners.remove(horizontal) }
    }
    val connection = remember(glide, horizontal) {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // In screen pixels, so it is right either way round: the content moved by this much.
                glide(-(if (horizontal) consumed.x else consumed.y))
                return Offset.Zero
            }
        }
    }
    return onPreviewKeyEvent { event ->
        if (event.key == Key.DirectionUp || event.key == Key.DirectionDown || event.key == Key.DirectionLeft || event.key == Key.DirectionRight) {
            if (event.type == KeyEventType.KeyDown) keys.heard(platformKeyRepeats(event))
        }
        false
    }
        .nestedScroll(connection)
        .then(if (horizontal) Modifier else Modifier.clipToBounds())
        .graphicsLayer { if (horizontal) translationX = state.offset else translationY = state.offset }
}

/**
 * Whether an arrow is being held, by the key event's own repeat count. Releases are not counted: an
 * arrow that leaves a row is let go over another one.
 */
class HeldArrow {
    private var repeats = 0

    val held: Boolean get() = repeats > 0

    /** A held key glides on every other step at most. */
    val glides: Boolean get() = repeats % 2 == 0

    fun heard(repeatCount: Int) {
        repeats = repeatCount.coerceAtLeast(0)
    }
}

/**
 * A page, a tab, a menu arriving: already in its place and focusable on the first frame, its layer
 * starts [dx] towards the end of the line and [dy] below and comes to rest, fading in. Runs when
 * [key] changes, and on the first composition only with [first]. Full slides and fades, Subtle only
 * fades, Off and the system's switch do nothing. Layer only: no layout, no off-screen buffer.
 */
fun Modifier.arrive(key: Any?, dx: Dp = 0.dp, dy: Dp = 0.dp, ms: Int = Motion.Medium, first: Boolean = false): Modifier = composed {
    val shown = rememberMotion()
    val progress = remember { Animatable(1f) }
    val seen = remember { arrayOf<Any?>(if (first) Unseen else key) }
    // Set during composition, so the first frame of the change already stands at its start.
    val fresh = seen[0] != key && shown != Effects.Off && !Motion.still
    LaunchedEffect(key) {
        if (seen[0] == key) return@LaunchedEffect
        seen[0] = key
        if (shown == Effects.Off) return@LaunchedEffect
        progress.snapTo(0f)
        // Subtle only fades, in the short length of a large thing.
        progress.animateTo(1f, Motion.settle(if (shown == Effects.Full) ms else minOf(ms, Motion.Short)))
    }
    val sign = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    graphicsLayer {
        // Read every time, or the layer that first drew the start would never hear the value move.
        val value = progress.value
        val at = if (fresh && seen[0] != key) 0f else value
        // A television spares the off-screen buffer; the desktop's renderer drops the fade with it.
        if (Motion.television) compositingStrategy = CompositingStrategy.ModulateAlpha
        alpha = ARRIVE_ALPHA + (1f - ARRIVE_ALPHA) * at
        if (shown == Effects.Full) {
            translationX = sign * dx.toPx() * (1f - at)
            translationY = dy.toPx() * (1f - at)
        }
    }
}

private object Unseen

/** True under a state box that showed its grey tiles first, so what takes their place may fade in. */
val LocalFromSkeleton = compositionLocalOf<BooleanArray?> { null }

/** The listing that took the place of its grey tiles fades in; one that was there at once does not move. */
@Composable
fun Modifier.fromSkeleton(): Modifier {
    val waited = LocalFromSkeleton.current
    if (Motion.television || waited == null) return this
    val first = remember { waited[0] }
    // Spent: the same listing put back later (grid for list, a filter cleared) is simply there.
    LaunchedEffect(Unit) { waited[0] = false }
    return arrive(Unit, first = first)
}

/** An arriving layer is never wholly clear: what is focused is in sight on the first frame. */
private const val ARRIVE_ALPHA = 0.35f

/**
 * A shelf line joining, leaving or moving in a lazy list: the others glide to make room at Full, it
 * only fades at Subtle, and nothing at Off. For lines only: any `animateItem` spec gives the item a
 * graphics layer of its own, at rest too (foundation 1.12, `LazyLayoutItemAnimation`), so never
 * for cards or tiles.
 * A television has it on every line it is put on; a phone and a desktop only with [few], for a
 * page's handful of rows, so a scrolling listing carries nothing more.
 */
@Composable
fun LazyItemScope.joinMotion(few: Boolean = false): Modifier {
    val shown = rememberMotion()
    if (shown == Effects.Off || !(few || Motion.television)) return Modifier
    return Modifier.animateItem(
        fadeInSpec = Motion.enter(Motion.Role.Room, shown),
        placementSpec = if (shown == Effects.Full) Motion.enter<IntOffset>(Motion.Role.Room, shown) else null,
        fadeOutSpec = Motion.leave(Motion.Role.Room, shown),
    )
}
