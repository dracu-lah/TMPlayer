package com.tmplayer.ui.components

import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.rememberMotion
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.tmplayer.ui.theme.Corner
import com.tmplayer.ui.theme.Floating
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Tags tests find [SlideUpPage] and its scrim by. */
const val SLIDE_UP_PAGE_TAG = "slide-up-page"
const val SLIDE_UP_SCRIM_TAG = "slide-up-scrim"

/** Default thresholds and figures for [SlideUpPage]. */
object SlideUpDefaults {
    /** Maximum alpha of the black scrim drawn behind an open sheet. */
    const val ScrimAlpha = 0.5f

    /** Fraction of the sheet's height past which releasing a downward drag closes the page. */
    const val CloseDragFraction = 0.30f

    /** Downward fling speed past which releasing a pull closes the page even above [CloseDragFraction]. */
    val CloseFlingVelocity = 800.dp

    /** Maximum top corner radius reached while pulling the sheet downward. */
    val MaxCornerRadius = 24.dp

    /** Pull fraction at which the top corners reach the full [MaxCornerRadius]. */
    internal const val FullCornerAtFraction = 0.10f
}

private const val ONE_FRAME_NANOS = 16_000_000L

/** The longest step a page's close takes in one frame: two frames of a 60 Hz screen. */
private const val SLOW_FRAME_NANOS = 34_000_000L

/** How much further a throw would carry a pull: its speed over this long (seconds). */
private const val THROW_S = 0.1f

/**
 * A page that grows out of what was pressed and goes back into it ("Deeper", docs/agents/motion.md):
 * the page is laid out whole once and only seen through a window that runs from the card's bounds
 * to the full page. Everything follows one share, 0 closed and 1 open.
 */
object Deeper {
    private const val PAGE_BY = 0.35f
    private const val PAGE_KEPT_TO = 0.08f
    private const val WORDS_FROM = 0.55f
    private const val WORDS_OVER = 0.35f

    /**
     * The page's alpha at [share]. With no card to grow from ([windowed] false) it only fades. A
     * page going into its card ([leaving]) stays whole until it is as good as the card: faded as
     * it opens, it vanished while still a few cards wide.
     */
    fun alpha(share: Float, windowed: Boolean, leaving: Boolean = false): Float {
        val by = if (!windowed) 1f else if (leaving) PAGE_KEPT_TO else PAGE_BY
        return (share / by).coerceIn(0f, 1f)
    }

    /** The alpha of the words, which follow at half way. */
    fun words(share: Float, windowed: Boolean): Float =
        if (windowed) ((share - WORDS_FROM) / WORDS_OVER).coerceIn(0f, 1f) else 1f

    /** The window at [share] between [card] and the whole [page], in the page's own pixels. */
    fun window(card: Rect, page: Size, share: Float): Rect = lerp(card, Rect(Offset.Zero, page), share.coerceIn(0f, 1f))

    /** Where an opening stands one frame in (value, speed), so the first frame drawn is already on its way. */
    fun firstFrame(spec: FiniteAnimationSpec<Float>): Pair<Float, Float> {
        val move = spec.vectorize(Float.VectorConverter)
        val zero = AnimationVector1D(0f)
        val one = AnimationVector1D(1f)
        return move.getValueFromNanos(ONE_FRAME_NANOS, zero, one, zero).value to
            move.getVelocityFromNanos(ONE_FRAME_NANOS, zero, one, zero).value
    }
}

/**
 * [frames] with no step longer than [SLOW_FRAME_NANOS]: a move waits for a slow frame. By the clock
 * one frame of 100 ms just after Back is most of the way into the card, and the page goes in two.
 */
private class SteadyFrames(private val frames: MonotonicFrameClock) : MonotonicFrameClock {
    private var last = 0L
    private var held = 0L

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R = frames.withFrameNanos { now ->
        if (last != 0L) held += (now - last - SLOW_FRAME_NANOS).coerceAtLeast(0L)
        last = now
        onFrame(now - held)
    }
}

/**
 * Draws what follows through the window of a [Deeper] page. [card] is the pressed part in this
 * node's own pixels, or null for the whole page. A clip in the draw phase over a layer of its own:
 * a step records one layer again, not the page, and no touch outside the window is lost.
 */
fun Modifier.deeperWindow(share: () -> Float, card: () -> Rect?): Modifier =
    drawWithCache {
        val path = Path()
        onDrawWithContent {
            val at = share()
            val from = card()
            if (from == null || at >= 1f) {
                drawContent()
            } else {
                val corner = CornerRadius(Corner.Medium.toPx() * (1f - at.coerceAtLeast(0f)))
                path.rewind()
                path.addRoundRect(RoundRect(Deeper.window(from, size, at), corner))
                clipPath(path) { this@onDrawWithContent.drawContent() }
            }
        }
    }.graphicsLayer { }

/**
 * Scope available to content inside [SlideUpPage] (and through [LocalSlideUpScope] to deeper
 * children), exposing graphics-layer lambdas so art over-stretch and the trailing words run
 * without recomposition.
 */
@Stable
interface SlideUpScope {
    /** Page openness in `0f..1f` (`1f` when fully open). */
    val progress: () -> Float

    /** How far the words have followed: their own lag behind a rising sheet, else their alpha. */
    val trailingProgress: () -> Float

    /** Downward pull fraction (`dragOffsetPx / heightPx`, in `0f..1f`); read inside `graphicsLayer`. */
    val dragFraction: () -> Float

    /** Closes the page the way it came, invoking `onDismiss` once complete. */
    val requestClose: () -> Unit

    /**
     * The words follow the page: on a touch screen at Full they trail the art up the screen by
     * [Motion.ArtLeadMs], elsewhere they fade in after the window is half way open.
     */
    fun Modifier.slideUpTrailing(): Modifier
}

/** Current [SlideUpScope] when inside a [SlideUpPage], or null outside one. */
val LocalSlideUpScope = compositionLocalOf<SlideUpScope?> { null }

/**
 * Applies [SlideUpScope.slideUpTrailing] when inside a [SlideUpPage], or leaves this modifier
 * unchanged outside one, so shared detail content can opt in without plumbing the scope down.
 */
@Composable
fun Modifier.slideUpTrailing(): Modifier {
    val scope = LocalSlideUpScope.current ?: return this
    return with(scope) { this@slideUpTrailing.slideUpTrailing() }
}

/**
 * Binds an inner detail or show page's scroll-at-top predicate to an enclosing [SlideUpPage], so
 * touching a sticky overlay (such as [CollapsingTopBar]) mid-list never pulls the sheet down.
 */
@Composable
internal fun BindSlideUpAtTop(atTop: () -> Boolean) {
    val scope = LocalSlideUpScope.current as? SlideUpScopeImpl ?: return
    val current by rememberUpdatedState(atTop)
    DisposableEffect(scope) {
        val check: () -> Boolean = { current() }
        scope.innerAtTop = check
        onDispose {
            if (scope.innerAtTop === check) scope.innerAtTop = null
        }
    }
}

/**
 * State holder for [SlideUpPage]: tracks the one share the page opens and closes by, the downward
 * drag, predictive back progress and closing, so an enclosing host (`Dialog`, back handler, close
 * button) can call [requestClose] or drive [backProgress].
 */
@Stable
class SlideUpPageState internal constructor(
    shown: Effects,
    tv: Boolean,
    private val origin: Origin?,
    private val scope: CoroutineScope,
    private val onDismissState: State<() -> Unit>,
) {
    private var shown by mutableStateOf(shown)
    private var tv = tv

    /** The pressed part's bounds in its window: as pressed while opening, as they are now once closing. */
    private var card by mutableStateOf(origin?.pressed)

    /** Where the page stands in its own window. */
    internal var pagePlace by mutableStateOf(Offset.Zero)

    private val openAnim: Animatable<Float, AnimationVector1D>
    private var entranceVelocity = 0f

    /** The words' own lag behind the art while a sheet rises; `1f` anywhere else. */
    private val trailingAnim: Animatable<Float, AnimationVector1D>

    /** The corners a pulled sheet keeps on its way out. */
    private var frozenCorner: Float? = null

    init {
        if (shown == Effects.Off) {
            openAnim = Animatable(1f)
        } else {
            val spec = if (slides) Motion.PageEnter else Motion.caught(Motion.Role.Deeper, shown, entering = true, tv = tv)
            val (value, velocity) = Deeper.firstFrame(spec)
            openAnim = Animatable(value)
            entranceVelocity = velocity
        }
        trailingAnim = Animatable(if (slides) 0f else 1f)
    }

    private var dragPx by mutableFloatStateOf(0f)
    private var internalBack by mutableFloatStateOf(0f)
    private var closingState by mutableStateOf(false)

    /** Set from a close until the page is open again, a caught one included: see [Deeper.alpha]. */
    private var leaving by mutableStateOf(false)

    /** A finger holds a page that was closing. */
    private var held = false

    /** How far a predictive back had faded a page that does not slide, when it was let go. */
    private var backFade by mutableFloatStateOf(0f)
    private var ignoreExternalBack = false
    private var lastExternalBack = 0f
    private var moveJob: Job? = null

    /** Measured pixel height of the sheet container, updated during layout. */
    var sheetHeightPx: Int by mutableIntStateOf(0)
        private set

    /** True once [requestClose] or a drag release past threshold has started dismissing the page. */
    val isClosing: Boolean
        get() = closingState

    /** Current sheet openness in `0f..1f` (`1f` when settled open). */
    val openProgress: Float
        get() = openAnim.value.coerceIn(0f, 1f)

    /** Current progress of the trailing words: see [SlideUpScope.trailingProgress]. */
    val trailingProgress: Float
        get() = if (slides) trailingAnim.value.coerceIn(0f, 1f) else Deeper.words(openProgress, windowCard() != null)

    /** Current drag offset in px. */
    val dragOffsetPx: Float
        get() = dragPx

    /** Current downward drag fraction (`dragOffsetPx / sheetHeightPx`, in `0f..1f`). */
    val dragFraction: Float
        get() {
            val h = sheetHeightPx
            return if (h > 0) (dragPx / h.toFloat()).coerceIn(0f, 1f) else 0f
        }

    /** Optional predictive-back progress (`0f..1f`) driven directly on the state. */
    var backProgress: Float
        get() = internalBack
        set(value) {
            internalBack = sanitizeProgress(value)
        }

    /** Whether the page is a sheet, up from the bottom edge and back down it: a touch screen at Full. */
    internal val slides: Boolean
        get() = shown == Effects.Full && !tv

    /** The card the window grows from, in the page's own pixels, or null where it slides or only fades. */
    internal fun windowCard(): Rect? {
        if (!tv || shown != Effects.Full || Motion.cheap(Motion.Role.Deeper, tv)) return null
        return card?.translate(-pagePlace.x, -pagePlace.y)
    }

    internal fun syncMode(shown: Effects, tv: Boolean) {
        this.tv = tv
        if (shown == this.shown) return
        this.shown = shown
        if (!closingState && shown == Effects.Off) {
            scope.launch {
                openAnim.snapTo(1f)
                trailingAnim.snapTo(1f)
            }
        }
    }

    internal fun noteExternalBack(externalBack: Float) {
        val clean = sanitizeProgress(externalBack)
        if (ignoreExternalBack && clean == 0f) {
            ignoreExternalBack = false
        }
        lastExternalBack = clean
    }

    internal fun effectiveBack(externalBack: Float = lastExternalBack): Float {
        val ext = if (ignoreExternalBack) 0f else sanitizeProgress(externalBack)
        return maxOf(ext, internalBack)
    }

    internal fun onHeightChanged(heightPx: Int) {
        val safe = heightPx.coerceAtLeast(0)
        sheetHeightPx = safe
        if (safe > 0 && dragPx > safe.toFloat()) {
            dragPx = dragPx.coerceIn(0f, safe.toFloat())
        } else if (safe == 0 && dragPx != 0f) {
            dragPx = 0f
        }
    }

    /** Exact vertical translation in px applied to the sheet for [heightPx] and [externalBack]. */
    fun currentTranslationY(
        heightPx: Float = sheetHeightPx.toFloat(),
        externalBack: Float = lastExternalBack,
    ): Float {
        if (heightPx <= 0f) return dragPx
        if (!slides) return dragPx.coerceIn(-heightPx, heightPx)
        val openness = (openAnim.value * (1f - effectiveBack(externalBack))).coerceIn(0f, 1f)
        return (heightPx * (1f - openness) + dragPx).coerceIn(0f, heightPx)
    }

    private fun backAlpha(externalBack: Float): Float =
        if (slides) 1f else (1f - effectiveBack(externalBack)) * (1f - backFade)

    internal fun currentScrimAlpha(heightPx: Float, externalBack: Float): Float {
        val down = if (heightPx > 0f) (currentTranslationY(heightPx, externalBack) / heightPx).coerceIn(0f, 1f) else 0f
        // A sheet's place says how open it is; a window's share does.
        val open = if (slides) 1f else openProgress
        return SlideUpDefaults.ScrimAlpha * open * (1f - down) * backAlpha(externalBack)
    }

    internal fun currentSheetAlpha(externalBack: Float): Float =
        if (slides) 1f else Deeper.alpha(openAnim.value, windowCard() != null, leaving) * backAlpha(externalBack)

    internal fun currentCornerFraction(heightPx: Float, externalBack: Float): Float {
        frozenCorner?.let { return it }
        val pull = maxOf(
            if (heightPx > 0f) (dragPx / heightPx).coerceIn(0f, 1f) else 0f,
            if (slides) effectiveBack(externalBack) else 0f,
        )
        if (pull <= 0f) return 0f
        return (pull / SlideUpDefaults.FullCornerAtFraction).coerceIn(0f, 1f)
    }

    /** How far below its place the words of a rising sheet are. */
    internal fun trailingOffsetPx(): Float {
        if (!slides || closingState) return 0f
        return sheetHeightPx * (openAnim.value - trailingAnim.value).coerceAtLeast(0f)
    }

    internal suspend fun runEntrance() {
        if (closingState) return
        if (shown == Effects.Off) {
            openAnim.snapTo(1f)
            trailingAnim.snapTo(1f)
            return
        }
        if (!slides) {
            trailingAnim.snapTo(1f)
            openAnim.animateTo(1f, Motion.caught(Motion.Role.Deeper, shown, entering = true, tv = tv), initialVelocity = entranceVelocity)
            return
        }
        coroutineScope {
            launch { openAnim.animateTo(1f, Motion.PageEnter, initialVelocity = entranceVelocity) }
            launch {
                delay((Motion.ArtLeadMs - ONE_FRAME_NANOS / 1_000_000L).coerceAtLeast(0L))
                if (!closingState) trailingAnim.animateTo(1f, Motion.PageEnter)
            }
        }
    }

    /** Consumes downward or upward sheet drag delta in px, returning how many px the sheet took. */
    internal fun onDragDelta(deltaY: Float): Float {
        if (closingState || deltaY == 0f || !deltaY.isFinite()) return 0f
        if (dragPx > 0f) moveJob?.cancel()
        val maxDrag = if (sheetHeightPx > 0) sheetHeightPx.toFloat() else Float.MAX_VALUE
        val previous = dragPx
        val updated = (previous + deltaY).coerceIn(0f, maxDrag)
        dragPx = updated
        return updated - previous
    }

    /** A pull let go: far enough or thrown down it closes, thrown up or short of that it springs back. */
    internal fun settleDrag(velocityPxPerSec: Float, closeFlingVelocityPx: Float) {
        if (closingState) return
        val current = dragPx
        if (current <= 0f) return
        val h = sheetHeightPx.toFloat()
        val vel = if (velocityPxPerSec.isFinite()) velocityPxPerSec else 0f
        val pastDistance = h > 0f && current >= h * SlideUpDefaults.CloseDragFraction
        if (vel > -closeFlingVelocityPx && (pastDistance || vel >= closeFlingVelocityPx)) {
            requestClose(vel)
        } else if (shown == Effects.Off) {
            dragPx = 0f
        } else {
            moveJob?.cancel()
            val spec = if (slides) Motion.PageEnter else Motion.caught(Motion.Role.LetGo, shown, entering = true, tv = tv)
            moveJob = scope.launch {
                Animatable(1f).animateTo(0f, spec, initialVelocity = vel / current) {
                    dragPx = (current * value).coerceAtLeast(0f)
                }
                dragPx = 0f
            }
        }
    }

    /** A finger catches a page on its way out: it stands still under it. */
    internal fun catchClosing(): Boolean {
        if (!closingState) return false
        moveJob?.cancel()
        closingState = false
        held = true
        return true
    }

    /** The caught page follows the finger one to one. */
    internal fun dragHeld(deltaY: Float) {
        if (held && deltaY.isFinite()) dragPx += deltaY
    }

    /** Let go of a caught page: thrown or pushed back up it opens again, else it goes on closing. */
    internal fun releaseHeld(movedPx: Float, velocityPxPerSec: Float, slopPx: Float) {
        if (!held) return
        held = false
        val vel = if (velocityPxPerSec.isFinite()) velocityPxPerSec else 0f
        if (movedPx + vel * THROW_S >= -slopPx) {
            requestClose(vel)
            return
        }
        card = origin?.now()
        backFade = 0f
        frozenCorner = null
        val from = dragPx
        val start = openProgress
        val spec = if (slides) Motion.PageEnter else Motion.caught(Motion.Role.Deeper, shown, entering = true, tv = tv)
        moveJob = scope.launch {
            if (start < 1f) {
                openAnim.animateTo(1f, spec) { dragPx = from * ((1f - value) / (1f - start)).coerceIn(0f, 1f) }
            } else if (from != 0f) {
                Animatable(1f).animateTo(0f, spec) { dragPx = from * value }
            }
            dragPx = 0f
            leaving = false
        }
    }

    /**
     * Closes the page the way it came: a sheet down the bottom edge, a television's window into the
     * card as it stands now, else a fade (and at once when motion is off). [velocityPxPerSec] is the
     * speed of the finger that threw it.
     */
    fun requestClose(velocityPxPerSec: Float = 0f) {
        if (closingState) return
        closingState = true
        leaving = true
        held = false
        moveJob?.cancel()
        moveJob = null
        card = origin?.now()
        if (shown == Effects.Off) {
            dragPx = 0f
            internalBack = 0f
            onDismissState.value.invoke()
            return
        }
        if (slides) {
            closeSheet()
            return
        }
        val h = sheetHeightPx.toFloat()
        // Whatever a predictive back had moved or faded is where the close starts from.
        val back = effectiveBack(lastExternalBack)
        backFade = 1f - (1f - backFade) * (1f - back)
        ignoreExternalBack = true
        internalBack = 0f
        val from = dragPx
        // Into a card the pull is given back on the way; with none the page goes on where it was thrown.
        val to = when {
            windowCard() != null -> 0f
            from > 0f -> (from + velocityPxPerSec.coerceAtLeast(0f) * THROW_S).coerceAtMost(maxOf(from, h))
            else -> from
        }
        val start = openProgress
        val thrown = velocityPxPerSec > 0f && h > 0f
        val role = if (thrown) Motion.Role.LetGo else Motion.Role.Deeper
        val spec = Motion.caught(role, shown, entering = false, tv = tv)
        moveJob = scope.launch(steadyClock()) {
            if (start > 0f) {
                openAnim.animateTo(0f, spec, initialVelocity = if (thrown) -velocityPxPerSec / h else openAnim.velocity) {
                    dragPx = to + (from - to) * (value / start).coerceAtLeast(0f)
                }
            }
            onDismissState.value.invoke()
        }
    }

    /** From wherever a finger or a predictive back left it, down and out on [Motion.PageExit]. */
    private fun closeSheet() {
        val h = sheetHeightPx.toFloat()
        val corner = currentCornerFraction(h, lastExternalBack)
        if (corner > 0f) frozenCorner = corner
        val start = if (h > 0f) {
            (1f - currentTranslationY(h, lastExternalBack) / h).coerceIn(0f, 1f)
        } else {
            (openProgress * (1f - effectiveBack(lastExternalBack))).coerceIn(0f, 1f)
        }
        ignoreExternalBack = true
        internalBack = 0f
        dragPx = 0f
        moveJob = scope.launch(steadyClock()) {
            trailingAnim.snapTo(1f)
            openAnim.snapTo(start)
            if (start > 0f) openAnim.animateTo(0f, Motion.PageExit)
            onDismissState.value.invoke()
        }
    }

    private fun steadyClock() = scope.coroutineContext[MonotonicFrameClock]?.let(::SteadyFrames) ?: EmptyCoroutineContext
}

private fun sanitizeProgress(value: Float): Float =
    if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

/**
 * Remembers a [SlideUpPageState] bound to [onDismiss] and the current motion and device rules. On a
 * television the page grows from the part pressed just before it ([Origin]).
 */
@Composable
fun rememberSlideUpPageState(onDismiss: () -> Unit): SlideUpPageState {
    val shown = rememberMotion()
    val tv = !isTouch() || LocalFocusStyle.current.tv || Motion.television
    val dismissState = rememberUpdatedState(onDismiss)
    val scope = rememberCoroutineScope()
    return remember {
        SlideUpPageState(
            shown = shown,
            tv = tv,
            // Taken on a touch screen too, so it is not left for the next page or menu.
            origin = Origin.take().takeIf { tv },
            scope = scope,
            onDismissState = dismissState,
        )
    }.also {
        it.syncMode(shown, tv)
    }
}

/**
 * A full page over the one it was opened from, laid out whole on the first frame so focus is final
 * at once, dimming what is behind up to [SlideUpDefaults.ScrimAlpha].
 *
 * On a touch screen it is a sheet: up from the bottom edge on [Motion.PageEnter], the words trailing
 * the art by [Motion.ArtLeadMs], and back down on [Motion.PageExit]. On a television it is "Deeper"
 * (docs/agents/motion.md): seen through a window that grows from the pressed card, the words
 * following at half way, and Back goes into the card as it stands now; with no card, on a weak
 * television and at Subtle everywhere it only fades. A page on its way out can be caught by a
 * finger.
 *
 * When [dragEnabled] is true on a touch screen, pulling down once the inner list is [atTop] drags
 * the page 1:1 with the finger, rounds the top corners up to [Corner.ExtraLarge], and on letting go
 * closes past [SlideUpDefaults.CloseDragFraction] (or a downward fling) or springs back.
 * Televisions never drag to close.
 */
@Composable
fun SlideUpPage(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    state: SlideUpPageState = rememberSlideUpPageState(onDismiss),
    dragEnabled: Boolean = true,
    atTop: () -> Boolean = { true },
    backProgress: Float = 0f,
    content: @Composable SlideUpScope.() -> Unit,
) {
    val tv = !isTouch() || LocalFocusStyle.current.tv || Motion.television
    state.syncMode(rememberMotion(), tv)
    state.noteExternalBack(backProgress)

    val canDrag = dragEnabled && !tv
    val latestAtTop by rememberUpdatedState(atTop)
    val density = LocalDensity.current
    val closeFlingVelocityPx = with(density) { SlideUpDefaults.CloseFlingVelocity.toPx() }
    val touchSlopPx = androidx.compose.ui.platform.LocalViewConfiguration.current.touchSlop

    LaunchedEffect(state) {
        state.runEntrance()
    }

    // Track the primary pointer and finger velocity in the stationary outer frame: an inner
    // scrollable sits inside the moving sheet layer, and pull-to-close may only start when the
    // gesture began at the top of the inner list with no sustained inner scroll consumption.
    val velocityTracker = remember { VelocityTracker() }
    val dragGate = remember(state) { SlideUpDragGate() }
    val slideScope = remember(state) { SlideUpScopeImpl(state) }

    fun isCurrentlyAtTop(): Boolean =
        latestAtTop() && (slideScope.innerAtTop?.invoke() != false)

    fun canPullSheetDown(): Boolean =
        state.dragOffsetPx > 0f || (dragGate.startedAtTop && !dragGate.innerScrolled && isCurrentlyAtTop())

    fun resolveVerticalVelocity(reportedVelocityY: Float): Float {
        val tracked = velocityTracker.calculateVelocity().y
        velocityTracker.resetTracking()
        if (!tracked.isFinite()) return reportedVelocityY
        if (!reportedVelocityY.isFinite()) return tracked
        return if (kotlin.math.abs(tracked) > kotlin.math.abs(reportedVelocityY)) tracked else reportedVelocityY
    }

    val nestedScroll = remember(state, canDrag, closeFlingVelocityPx, touchSlopPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!canDrag || source != NestedScrollSource.UserInput) return Offset.Zero
                // Once the sheet is pulled down, keep 100% of vertical finger motion on the sheet
                // until it returns to 0, so neither the inner list nor EdgeEffect overscroll steals pixels.
                if (state.dragOffsetPx > 0f && available.y != 0f) {
                    return Offset(0f, state.onDragDelta(available.y))
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (!canDrag || source != NestedScrollSource.UserInput) return Offset.Zero
                if (state.dragOffsetPx == 0f) {
                    if (consumed.y < 0f) dragGate.upwardScrolledPx += -consumed.y
                    if (consumed.x != 0f) dragGate.horizontalScrolledPx += kotlin.math.abs(consumed.x)
                    if (dragGate.upwardScrolledPx > touchSlopPx || dragGate.horizontalScrolledPx > touchSlopPx) {
                        dragGate.innerScrolled = true
                    }
                }
                // Only pull the sheet when the touch started at the top without scrolling into the list.
                if (available.y > 0f && canPullSheetDown()) {
                    return Offset(0f, state.onDragDelta(available.y))
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!canDrag || state.dragOffsetPx <= 0f) return Velocity.Zero
                state.settleDrag(resolveVerticalVelocity(available.y), closeFlingVelocityPx)
                return Velocity(0f, available.y)
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (!canDrag || state.dragOffsetPx <= 0f) return Velocity.Zero
                state.settleDrag(resolveVerticalVelocity(available.y), closeFlingVelocityPx)
                return Velocity(0f, available.y)
            }
        }
    }

    val draggableState = rememberDraggableState { delta ->
        if (!canDrag) return@rememberDraggableState
        if (delta > 0f && canPullSheetDown()) {
            state.onDragDelta(delta)
        } else if (delta < 0f && state.dragOffsetPx > 0f) {
            state.onDragDelta(delta)
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .onSizeChanged { state.onHeightChanged(it.height) }
            // A page on its way out takes no input, but a finger can catch it and turn it round.
            .pointerInput(canDrag, state) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    if (!state.isClosing) return@awaitEachGesture
                    down.consume()
                    val caught = canDrag && state.catchClosing()
                    val tracker = VelocityTracker()
                    tracker.addPointerInputChange(down)
                    var moved = 0f
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            for (change in event.changes) {
                                if (change.id == down.id) {
                                    tracker.addPointerInputChange(change)
                                    val step = change.positionChange().y
                                    moved += step
                                    if (caught) state.dragHeld(step)
                                }
                                change.consume()
                            }
                        } while (event.changes.any { it.pressed })
                    } finally {
                        if (caught) state.releaseHeld(moved, tracker.calculateVelocity().y, viewConfiguration.touchSlop)
                    }
                }
            }
            .pointerInput(canDrag, state) {
                if (!canDrag) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val activeId = dragGate.activePointerId
                        if (activeId == null) {
                            val firstPressed = event.changes.firstOrNull { it.pressed } ?: continue
                            dragGate.activePointerId = firstPressed.id
                            dragGate.startedAtTop = isCurrentlyAtTop() || state.dragOffsetPx > 0f
                            dragGate.innerScrolled = false
                            dragGate.upwardScrolledPx = 0f
                            dragGate.horizontalScrolledPx = 0f
                            velocityTracker.resetTracking()
                            velocityTracker.addPointerInputChange(firstPressed)
                        } else {
                            val tracked = event.changes.firstOrNull { it.id == activeId }
                            if (tracked != null) {
                                velocityTracker.addPointerInputChange(tracked)
                                if (!tracked.pressed) {
                                    val nextPressed = event.changes.firstOrNull { it.pressed && it.id != activeId }
                                    dragGate.activePointerId = nextPressed?.id
                                    if (nextPressed != null) {
                                        velocityTracker.resetTracking()
                                        velocityTracker.addPointerInputChange(nextPressed)
                                    }
                                }
                            } else {
                                val nextPressed = event.changes.firstOrNull { it.pressed }
                                dragGate.activePointerId = nextPressed?.id
                                velocityTracker.resetTracking()
                                if (nextPressed != null) {
                                    velocityTracker.addPointerInputChange(nextPressed)
                                }
                            }
                        }
                    }
                }
            }
            .nestedScroll(nestedScroll)
            .draggable(
                state = draggableState,
                orientation = Orientation.Vertical,
                enabled = canDrag,
                onDragStopped = { velocity ->
                    state.settleDrag(resolveVerticalVelocity(velocity), closeFlingVelocityPx)
                },
            ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .testTag(SLIDE_UP_SCRIM_TAG)
                .graphicsLayer {
                    val h = if (size.height > 0f) size.height else state.sheetHeightPx.toFloat()
                    alpha = state.currentScrimAlpha(h, backProgress)
                }
                .background(Color.Black)
                .pointerInput(state) {
                    detectTapGestures { tap ->
                        if (tap.y < state.currentTranslationY()) {
                            state.requestClose()
                        }
                    }
                },
        )
        val maxSheetCorner = remember {
            RoundedCornerShape(
                topStart = SlideUpDefaults.MaxCornerRadius,
                topEnd = SlideUpDefaults.MaxCornerRadius,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .onPlaced { state.pagePlace = it.positionInWindow() }
                .graphicsLayer {
                    val h = if (size.height > 0f) size.height else state.sheetHeightPx.toFloat()
                    translationY = state.currentTranslationY(h, backProgress)
                    alpha = state.currentSheetAlpha(backProgress)
                    // A television never pays for an offscreen buffer the size of the screen.
                    if (tv) compositingStrategy = CompositingStrategy.ModulateAlpha
                    val cornerFraction = state.currentCornerFraction(h, backProgress)
                    when {
                        cornerFraction <= 0f -> {
                            shape = RectangleShape
                            clip = false
                        }
                        cornerFraction >= 1f -> {
                            shape = maxSheetCorner
                            clip = true
                        }
                        else -> {
                            val r = SlideUpDefaults.MaxCornerRadius * cornerFraction
                            shape = RoundedCornerShape(topStart = r, topEnd = r)
                            clip = true
                        }
                    }
                }
                .deeperWindow({ state.openProgress }, { state.windowCard() })
                .testTag(SLIDE_UP_PAGE_TAG)
                .semantics {
                    dismiss {
                        state.requestClose()
                        true
                    }
                },
        ) {
            CompositionLocalProvider(LocalSlideUpScope provides slideScope) {
                GlideVisit { slideScope.content() }
            }
        }
    }
}

private class SlideUpDragGate {
    var activePointerId: PointerId? = null
    var startedAtTop: Boolean = true
    var innerScrolled: Boolean = false
    var upwardScrolledPx: Float = 0f
    var horizontalScrolledPx: Float = 0f
}

private class SlideUpScopeImpl(
    private val state: SlideUpPageState,
) : SlideUpScope {
    var innerAtTop: (() -> Boolean)? = null
    override val progress: () -> Float = { state.openProgress }
    override val trailingProgress: () -> Float = { state.trailingProgress }
    override val dragFraction: () -> Float = { state.dragFraction }
    override val requestClose: () -> Unit = { state.requestClose() }

    override fun Modifier.slideUpTrailing(): Modifier =
        graphicsLayer {
            if (state.slides) translationY = state.trailingOffsetPx() else alpha = state.trailingProgress
        }
}
