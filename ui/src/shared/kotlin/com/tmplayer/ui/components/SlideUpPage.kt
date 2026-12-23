package com.tmplayer.ui.components

import com.tmplayer.data.Effects
import com.tmplayer.ui.theme.rememberMotion
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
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
import com.tmplayer.ui.theme.rememberMotionAllowed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Tags tests find [SlideUpPage] and its scrim by. */
/** How far a television's page rises as it opens. */
private val TvRise = 24.dp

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

private const val ONE_FRAME_MS = 16L
private const val ONE_FRAME_NANOS = ONE_FRAME_MS * 1_000_000L

private val VectorizedEnter = Motion.PageEnter.vectorize(Float.VectorConverter)
private val EnterFirstFrameValue: Float = VectorizedEnter.getValueFromNanos(
    playTimeNanos = ONE_FRAME_NANOS,
    initialValue = AnimationVector1D(0f),
    targetValue = AnimationVector1D(1f),
    initialVelocity = AnimationVector1D(0f),
).value
private val EnterFirstFrameVelocity: Float = VectorizedEnter.getVelocityFromNanos(
    playTimeNanos = ONE_FRAME_NANOS,
    initialValue = AnimationVector1D(0f),
    targetValue = AnimationVector1D(1f),
    initialVelocity = AnimationVector1D(0f),
).value

private val VectorizedFade = tween<Float>(Motion.Normal, easing = Motion.Standard).vectorize(Float.VectorConverter)
private val FadeFirstFrameValue: Float = VectorizedFade.getValueFromNanos(
    playTimeNanos = ONE_FRAME_NANOS,
    initialValue = AnimationVector1D(0f),
    targetValue = AnimationVector1D(1f),
    initialVelocity = AnimationVector1D(0f),
).value

/**
 * Scope available to content inside [SlideUpPage] (and through [LocalSlideUpScope] to deeper
 * children), exposing graphics-layer lambdas so art over-stretch and trailing text offsets run
 * without recomposition.
 */
@Stable
interface SlideUpScope {
    /** Sheet entrance/exit openness in `0f..1f` (`1f` when fully open). */
    val progress: () -> Float

    /** Trailing content entrance progress in `0f..1f`, lagging [progress] by [Motion.ArtLeadMs]. */
    val trailingProgress: () -> Float

    /** Downward pull fraction (`dragOffsetPx / heightPx`, in `0f..1f`); read inside `graphicsLayer`. */
    val dragFraction: () -> Float

    /** Additional downward offset in px for trailing text and controls during entrance (`0f` at rest). */
    val trailingOffsetPx: () -> Float

    /** Requests an animated close on [Motion.PageExit], invoking `onDismiss` once complete. */
    val requestClose: () -> Unit

    /** Lags this layer behind the art by [Motion.ArtLeadMs] on entrance; still on TV or reduced motion. */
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
 * State holder for [SlideUpPage]: tracks entrance, trailing lag, downward drag, predictive back
 * progress and closing, so an enclosing host (`Dialog`, back handler, close button) can call
 * [requestClose] or drive [backProgress].
 */
@Stable
class SlideUpPageState internal constructor(
    animatedSlide: Boolean,
    animatedFade: Boolean,
    private val scope: CoroutineScope,
    private val onDismissState: State<() -> Unit>,
) {
    internal var animatedSlide: Boolean = animatedSlide
        private set
    internal var animatedFade: Boolean = animatedFade
        private set

    private val openAnim = Animatable(
        when {
            animatedSlide -> EnterFirstFrameValue
            animatedFade -> FadeFirstFrameValue
            else -> 1f
        },
    )
    private val trailingAnim = Animatable(if (animatedSlide) 0f else 1f)

    private var dragPx by mutableFloatStateOf(0f)
    private var internalBack by mutableFloatStateOf(0f)
    private var closingState by mutableStateOf(false)
    private var frozenCloseCornerFraction: Float? = null
    private var ignoreExternalBack = false
    private var lastExternalBack = 0f
    private var settleJob: Job? = null

    /** Measured pixel height of the sheet container, updated during layout. */
    var sheetHeightPx: Int by mutableIntStateOf(0)
        private set

    /** True once [requestClose] or a drag release past threshold has started dismissing the page. */
    val isClosing: Boolean
        get() = closingState

    /** Current sheet openness in `0f..1f` (`1f` when settled open). */
    val openProgress: Float
        get() = openAnim.value

    /** Current trailing content progress in `0f..1f`. */
    val trailingProgress: Float
        get() = trailingAnim.value

    /** Current downward drag offset in px (`>= 0f`). */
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

    internal fun syncMode(slide: Boolean, fade: Boolean) {
        val wasAnimated = animatedSlide || animatedFade
        animatedSlide = slide
        animatedFade = fade
        if (!closingState && !slide && !fade && wasAnimated) {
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
        if (heightPx <= 0f) return dragPx.coerceAtLeast(0f)
        val back = effectiveBack(externalBack)
        return if (animatedSlide) {
            val openness = (openAnim.value * (1f - back)).coerceIn(0f, 1f)
            (heightPx * (1f - openness) + dragPx).coerceIn(0f, heightPx)
        } else {
            // Reduced motion and TV never slide on open or close; touch drag still follows the finger.
            dragPx.coerceIn(0f, heightPx)
        }
    }

    internal fun currentVisibleOpenness(
        heightPx: Float = sheetHeightPx.toFloat(),
        externalBack: Float = lastExternalBack,
    ): Float {
        val back = effectiveBack(externalBack)
        return if (animatedSlide) {
            if (heightPx > 0f) {
                (1f - currentTranslationY(heightPx, externalBack) / heightPx).coerceIn(0f, 1f)
            } else {
                (openAnim.value * (1f - back)).coerceIn(0f, 1f)
            }
        } else {
            val dragRemaining = if (heightPx > 0f) (1f - dragPx / heightPx).coerceIn(0f, 1f) else 1f
            (openAnim.value * (1f - back) * dragRemaining).coerceIn(0f, 1f)
        }
    }

    internal fun currentScrimAlpha(heightPx: Float, externalBack: Float): Float =
        SlideUpDefaults.ScrimAlpha * currentVisibleOpenness(heightPx, externalBack)

    internal fun currentSheetAlpha(externalBack: Float): Float =
        if (animatedSlide) {
            1f
        } else {
            (openAnim.value * (1f - effectiveBack(externalBack))).coerceIn(0f, 1f)
        }

    internal fun currentCornerFraction(heightPx: Float, externalBack: Float): Float {
        frozenCloseCornerFraction?.let { return it }
        val pull = maxOf(
            if (heightPx > 0f) (dragPx / heightPx).coerceIn(0f, 1f) else 0f,
            if (animatedSlide) effectiveBack(externalBack) else 0f,
        )
        if (pull <= 0f) return 0f
        return (pull / SlideUpDefaults.FullCornerAtFraction).coerceIn(0f, 1f)
    }

    internal fun currentTrailingOffsetPx(): Float {
        if (!animatedSlide || closingState) return 0f
        val h = sheetHeightPx
        if (h <= 0) return 0f
        val lead = (openAnim.value - trailingAnim.value).coerceAtLeast(0f)
        return h.toFloat() * lead
    }

    internal suspend fun runEntrance() {
        if (closingState) return
        if (!animatedSlide && !animatedFade) {
            openAnim.snapTo(1f)
            trailingAnim.snapTo(1f)
            return
        }
        if (!animatedSlide) {
            trailingAnim.snapTo(1f)
            openAnim.animateTo(1f, tween(Motion.Normal, easing = Motion.Standard))
            return
        }
        coroutineScope {
            launch {
                openAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = Motion.PageEnter,
                    initialVelocity = EnterFirstFrameVelocity,
                )
            }
            launch {
                val remainingLeadMs = (Motion.ArtLeadMs.toLong() - ONE_FRAME_MS).coerceAtLeast(0L)
                if (remainingLeadMs > 0L) delay(remainingLeadMs)
                if (!closingState) {
                    trailingAnim.animateTo(1f, Motion.PageEnter)
                }
            }
        }
    }

    /** Consumes downward or upward sheet drag delta in px, returning how many px the sheet took. */
    internal fun onDragDelta(deltaY: Float): Float {
        if (closingState || deltaY == 0f || !deltaY.isFinite()) return 0f
        settleJob?.cancel()
        settleJob = null
        val maxDrag = if (sheetHeightPx > 0) sheetHeightPx.toFloat() else Float.MAX_VALUE
        val previous = dragPx
        val updated = (previous + deltaY).coerceIn(0f, maxDrag)
        dragPx = updated
        return updated - previous
    }

    internal fun settleDrag(velocityPxPerSec: Float, closeFlingVelocityPx: Float) {
        if (closingState) return
        val current = dragPx
        if (current <= 0f) return
        val h = sheetHeightPx.toFloat()
        val vel = if (velocityPxPerSec.isFinite()) velocityPxPerSec else 0f
        val fastUpward = vel <= -closeFlingVelocityPx
        val pastDistance = h > 0f && current >= h * SlideUpDefaults.CloseDragFraction
        val fastDownward = vel >= closeFlingVelocityPx
        if (!fastUpward && (pastDistance || fastDownward)) {
            requestClose()
        } else if (!animatedSlide && !animatedFade) {
            dragPx = 0f
        } else {
            settleJob?.cancel()
            settleJob = scope.launch {
                animate(
                    initialValue = current,
                    targetValue = 0f,
                    initialVelocity = vel,
                    animationSpec = Motion.PageEnter,
                ) { value, _ ->
                    dragPx = value.coerceAtLeast(0f)
                }
                dragPx = 0f
            }
        }
    }

    /** Animates the page closed on [Motion.PageExit] (or dismisses at once when motion is off). */
    fun requestClose() {
        if (closingState) return
        closingState = true
        settleJob?.cancel()
        settleJob = null
        if (!animatedSlide && !animatedFade) {
            dragPx = 0f
            internalBack = 0f
            onDismissState.value.invoke()
            return
        }
        val h = sheetHeightPx.toFloat()
        val startOpenness = if (animatedSlide) {
            val currentCorner = currentCornerFraction(h, lastExternalBack)
            if (currentCorner > 0f) frozenCloseCornerFraction = currentCorner
            if (h > 0f) {
                (1f - currentTranslationY(h, lastExternalBack) / h).coerceIn(0f, 1f)
            } else {
                (openAnim.value * (1f - effectiveBack(lastExternalBack))).coerceIn(0f, 1f)
            }
        } else {
            currentVisibleOpenness(h, lastExternalBack)
        }
        ignoreExternalBack = true
        internalBack = 0f
        dragPx = 0f
        scope.launch {
            trailingAnim.stop()
            openAnim.snapTo(startOpenness)
            if (startOpenness > 0f) {
                openAnim.animateTo(0f, Motion.PageExit)
            }
            onDismissState.value.invoke()
        }
    }
}

private fun sanitizeProgress(value: Float): Float =
    if (value.isFinite()) value.coerceIn(0f, 1f) else 0f

/** Remembers a [SlideUpPageState] bound to [onDismiss] and the current motion and device rules. */
@Composable
fun rememberSlideUpPageState(onDismiss: () -> Unit): SlideUpPageState {
    val motionAllowed = rememberMotionAllowed()
    val tv = !isTouch() || LocalFocusStyle.current.tv || Motion.television
    val slideEnabled = motionAllowed && !tv
    val fadeEnabled = motionAllowed
    val dismissState = rememberUpdatedState(onDismiss)
    val scope = rememberCoroutineScope()
    return remember {
        SlideUpPageState(
            animatedSlide = slideEnabled,
            animatedFade = fadeEnabled,
            scope = scope,
            onDismissState = dismissState,
        )
    }.also {
        it.syncMode(slide = slideEnabled, fade = fadeEnabled)
    }
}

/**
 * Full-page sheet that enters from 100 per cent height on [Motion.PageEnter] starting on the first
 * frame, dims the screen behind it up to [SlideUpDefaults.ScrimAlpha], lets the art lead trailing
 * content by [Motion.ArtLeadMs], and exits on [Motion.PageExit].
 *
 * When [dragEnabled] is true on a touch screen, pulling down once the inner list is [atTop] drags
 * the sheet 1:1 with the finger, rounds the top corners smoothly up to [Corner.ExtraLarge], and
 * either closes past [SlideUpDefaults.CloseDragFraction] (or a downward fling) or springs back on
 * [Motion.PageEnter]. With Reduce motion or on a television there is no vertical slide, and
 * televisions never drag to close.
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
    val motionAllowed = rememberMotionAllowed()
    val tv = !isTouch() || LocalFocusStyle.current.tv || Motion.television
    state.syncMode(slide = motionAllowed && !tv, fade = motionAllowed)
    state.noteExternalBack(backProgress)

    val canDrag = dragEnabled && !tv
    val rises = tv && rememberMotion() == Effects.Full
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
                .graphicsLayer {
                    val h = if (size.height > 0f) size.height else state.sheetHeightPx.toFloat()
                    translationY = state.currentTranslationY(h, backProgress)
                    alpha = state.currentSheetAlpha(backProgress)
                    if (rises) {
                        // Already open for focus on frame 1; only the layer comes up the last 24 dp.
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                        if (!state.isClosing) translationY += TvRise.toPx() * (1f - state.openProgress)
                    }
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
    override val trailingOffsetPx: () -> Float = { state.currentTrailingOffsetPx() }
    override val requestClose: () -> Unit = { state.requestClose() }

    override fun Modifier.slideUpTrailing(): Modifier =
        graphicsLayer {
            translationY = state.currentTrailingOffsetPx()
        }
}
