package com.tmplayer.ui.browse

import androidx.compose.runtime.State
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.unit.Density
import androidx.compose.ui.layout.layout
import com.tmplayer.ui.theme.DOT_SEPARATOR
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import com.tmplayer.ui.theme.Tone
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import androidx.compose.animation.core.Animatable
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.core.view.WindowCompat
import com.tmplayer.data.FeaturedPick
import com.tmplayer.data.HomeFeatured
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SeriesShelf
import com.tmplayer.ui.components.EdgeBackdrop
import com.tmplayer.ui.components.SkeletonBox
import com.tmplayer.ui.components.rememberShimmer
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.components.MarkBox
import com.tmplayer.ui.online.rememberFeaturedMetaState
import com.tmplayer.ui.components.warmUpOnIntent
import com.tmplayer.ui.theme.LocalDarkTheme
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Scrims
import com.tmplayer.ui.theme.rememberMotionAllowed
import com.tmplayer.ui.theme.rememberReducedMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * How an upright carousel meets the row under it (the empty band the user saw, 2026-12-30).
 * [Today] is the band as it was; [Tight] only brings the row up; [Fade] also runs the picture on
 * behind the row's heading; [Glow] instead goes on with a soft tint of the picture's own colour.
 * A wide carousel (a phone on its side, a tablet lying down) and a television's are [Today] always.
 */
internal enum class HomeGap { Today, Tight, Fade, Glow }

/** The version in use, one constant while the user chooses. Set only here and by the picture test. */
internal var homeGap = HomeGap.Fade

/** How much of the room under the dots the row below takes back: 44 dp down to 24 dp to its heading's letters. */
private val HERO_GAP_TRIM = 20.dp

/** How far [HomeGap.Fade]'s picture runs on below the carousel, behind the next heading. */
private val HERO_RUN_ON = 80.dp

/** Where [HomeGap.Glow]'s tint starts above the carousel's foot, peaks below it, and dies out. */
private val GLOW_ABOVE = 150.dp
private val GLOW_PEAK = 16.dp
private val GLOW_BELOW = 150.dp

/**
 * The phone's featured carousel at the top of Home: the newest five different titles in the starred
 * chats ([HomeFeatured]), one full-bleed page each, scrolled continuously in either direction. Each
 * slide carries its backdrop, its name (logo where TMDB has one, else [MarkBox.Hero]), a line of
 * facts, two lines of the overview ([FeaturedInfo]), and a compact Play or Resume pill ([HeroPill]):
 * a tap plays or resumes, and a long press opens the title's info and quick-actions sheet ([onHold]).
 * Under the pages, clickable dots ([CarouselDots]) mark and jump to any slide.
 *
 * On its side (a frame wider than [WIDE_RATIO] times its height: a phone held sideways, a tablet
 * lying down) it takes the television's and the desktop's arrangement instead: the picture stands
 * at the end and melts into the page towards the start ([EdgeBackdrop]), the words and the compact
 * Play pill sit at the start on about half the width, and the dots stand at the end, level with Play.
 *
 * It is [height] tall from its first frame, whatever has arrived: while [picks] is null (the
 * starred chats are still being asked) the same frame holds a shimmering stand-in, so nothing on
 * Home moves when the pages land. The pictures run up under the status bar ([under]).
 *
 * The pages move on by themselves every [Motion.HeroAdvanceMs] on every device while nobody is
 * touching them, Home is [active] (on screen, with no sheet or dialog over it), motion is on, and
 * TalkBack is off. On a weak device ([Motion.lowEnd]) they stand still: plain dots, no clock running.
 * Only the page up and its neighbours are composed, so only they fetch pictures.
 */
@Composable
internal fun FeaturedCarousel(
    picks: List<FeaturedPick>?,
    height: Dp,
    under: Dp,
    start: Dp,
    end: Dp,
    watch: SeriesWatch,
    chatTitle: (Long) -> String,
    active: Boolean,
    onPlay: (MediaItem, String) -> Unit,
    onDetails: (FeaturedPick) -> Unit,
    onHold: (FeaturedPick) -> Unit = onDetails,
    modifier: Modifier = Modifier,
    /**
     * How far the carousel's foot (with the list's row gap) still is from the list's top, in px:
     * what is drawn below it fades with that, so nothing vanishes at once when the list lets the
     * carousel go. Read in the draw phase only.
     */
    held: (() -> Float)? = null,
) {
    val gap = homeGap
    val runOn = if (gap == HomeGap.Fade) HERO_RUN_ON else 0.dp
    val trim = if (gap == HomeGap.Today) 0.dp else HERO_GAP_TRIM
    val below = when (gap) {
        HomeGap.Fade -> runOn + trim
        HomeGap.Glow -> GLOW_BELOW + trim
        else -> 0.dp
    }
    // 1 until the list is about to let the carousel go.
    fun Density.heldShare(): Float =
        if (held == null || below <= 0.dp) 1f else (held() / below.toPx()).coerceIn(0f, 1f)
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            // Upright, the content is [runOn] taller than [height] and the list is told it is [trim] shorter.
            .layout { measurable, constraints ->
                val own = height.roundToPx()
                val upright = constraints.maxWidth <= own * WIDE_RATIO
                val total = own + if (upright) runOn.roundToPx() else 0
                val placeable = measurable.measure(constraints.copy(minHeight = total, maxHeight = total))
                layout(placeable.width, own - if (upright) trim.roundToPx() else 0) { placeable.place(0, 0) }
            }
            .graphicsLayer {
                alpha = if (runOn > 0.dp && size.width <= height.toPx() * WIDE_RATIO) heldShare() else 1f
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            },
    ) {
        // The same test as the picture's own ([EdgeBackdrop]), so the words move to the start
        // exactly when the picture moves to the end.
        val wide = maxWidth > height * WIDE_RATIO
        val tail = if (wide) 0.dp else runOn
        // A tablet lying down has room for a third line of the overview; a phone on its side not.
        val overviewLines = if (wide && height >= TALL_WIDE) 3 else 2
        if (picks.isNullOrEmpty()) {
            Box(Modifier.fillMaxSize().padding(bottom = tail)) { FeaturedSkeleton(start, end, wide) }
            return@BoxWithConstraints
        }
        val count = picks.size
        val latest by rememberUpdatedState(picks)
        // The page up, by key, so a carousel that refills stays on the page being looked at.
        var currentKey by remember { mutableStateOf(picks.first().key) }
        val initialActual = picks.indexOfFirst { it.key == currentKey }.coerceAtLeast(0)
        val pager = rememberPagerState(initialPage = loopStartPage(count, initialActual)) { loopPageCount(count) }
        val currentActual = actualSlideIndex(pager.currentPage, count)
        LaunchedEffect(pager) {
            snapshotFlow { pager.settledPage }.collect { page ->
                val list = latest
                if (list.isNotEmpty()) {
                    list.getOrNull(actualSlideIndex(page, list.size))?.let { currentKey = it.key }
                }
            }
        }
        LaunchedEffect(picks) {
            val size = picks.size
            val wanted = picks.indexOfFirst { it.key == currentKey }.coerceAtLeast(0)
            if (size <= 1) {
                if (pager.currentPage != 0) pager.scrollToPage(0)
            } else {
                val nearMiddle = pager.currentPage in (size * 10)..(size * (LOOP_CYCLES - 10))
                if (!nearMiddle || actualSlideIndex(pager.currentPage, size) != wanted) {
                    pager.scrollToPage(loopStartPage(size, wanted))
                }
            }
        }
        // Every page's title logo looked up, fetched and decoded ahead, from the page up on, so a
        // turn shows the next page's logo at once.
        com.tmplayer.ui.online.PrefetchTitleLogos(remember(picks) { picks.map { it.item to it.isShow } }, currentActual)
        val pictures = rememberHeroPictures(picks)
        val keysOfPages = remember(picks) { picks.map { it.key } }
        val up = picks[currentActual.coerceIn(0, count - 1)]
        val upSource = rememberHeroSource(up, chatTitle(up.item.chatId), rememberFeaturedMetaState(up).value)
        val tint = rememberHeroPageTint(upSource, com.tmplayer.ui.components.edgeDrawnWidth)
        val glow = if (gap == HomeGap.Glow && !wide) rememberHeroPageGlow(upSource, com.tmplayer.ui.components.edgeDrawnWidth) else null
        val motion = rememberHeroTurnMotion()
        // A turn that cuts (Subtle, or a weak device) fades the new page in instead of sliding.
        val arriving = remember { Animatable(1f) }

        val still = rememberReducedMotion() || Motion.reduced
        val talkBack = rememberTouchExploration()
        val auto = count > 1 && !still && !talkBack && !Motion.lowEnd
        // The page the carousel turns to next by itself, its picture decoded ahead.
        val nextPick = picks.firstOrNull { it.key == pictures.next(keysOfPages, up.key) }
        if (auto && nextPick != null) {
            androidx.compose.runtime.key(nextPick.key) {
                PrepareHeroPicture(nextPick, chatTitle(nextPick.item.chatId), rememberFeaturedMetaState(nextPick).value, com.tmplayer.ui.components.edgeDrawnWidth, pictures)
            }
        }
        var held by remember { mutableStateOf(false) }
        val dragged by pager.interactionSource.collectIsDraggedAsState()
        val paused = held || dragged || !active
        val moving = rememberMotionAllowed()
        // A turn slides on the hero's spring; with motion off it lands at once.
        val turn: FiniteAnimationSpec<Float> = if (moving) Motion.HeroTurn else snap()
        // The dwell's clock ticks two pixels of the dot's fill at a time ([HeroDwell]), not per frame:
        // between two ticks nothing changes, so Home draws no frame at all (a per-frame animation kept
        // the GPU at full load).
        val progress = remember { mutableFloatStateOf(0f) }
        var progressPage by remember { mutableIntStateOf(-1) }
        val dwell = remember { HeroDwell() }
        val settled = pager.settledPage
        val stepMs = rememberHeroDwellStepMs()
        val scope = rememberCoroutineScope()
        val cut = !motion.moves || Motion.lowEnd
        LaunchedEffect(settled, paused, auto, count, stepMs, pictures, cut) {
            // A new page starts its time from empty, as does a turn interrupted after the dwell finished;
            // a pause during the dwell keeps it where it stopped.
            if (progressPage != settled || progress.floatValue >= 1f) {
                progress.floatValue = 0f
                progressPage = settled
                dwell.reset()
            }
            if (!auto || paused) {
                dwell.hold(progress, stepMs)
                return@LaunchedEffect
            }
            dwell.run(progress, stepMs)
            // Not until the next picture is in; a page whose picture did not come is passed over.
            val from = actualSlideIndex(settled, count)
            val wanted = snapshotFlow { pictures.next(keysOfPages, keysOfPages[from])?.takeIf(pictures::isReady) }.filterNotNull().first()
            val steps = (keysOfPages.indexOf(wanted) - from).mod(count)
            try {
                val next = if (settled + steps < pager.pageCount) settled + steps else loopStartPage(count, actualSlideIndex(settled + steps, count))
                // Sliding past a passed over page would show its empty frame: that cuts too.
                if (cut || steps > 1) {
                    // Outside this effect, which starts again the moment the page has changed.
                    scope.launch {
                        arriving.snapTo(if (motion.pictureMs > 0) CUT_FADE_FROM else 1f)
                        if (motion.pictureMs > 0) arriving.animateTo(1f, Motion.settle(motion.pictureMs))
                    }
                    pager.scrollToPage(next)
                } else {
                    pager.animateScrollToPage(next, animationSpec = turn)
                }
            } catch (e: CancellationException) {
                if (pager.settledPage == settled) {
                    progress.floatValue = 0f
                }
                throw e
            }
        }
        // The page up's pill fills with its time; empty on the incoming one until the turn settles,
        // held where it is while the carousel is paused (it carries on from there), whole only
        // where the pages never turn by themselves.
        val dotProgress: (() -> Float)? = if (auto) {
            { if (pager.currentPage == pager.settledPage && progressPage == pager.settledPage) progress.floatValue else 0f }
        } else {
            null
        }
        val pickDot: (Int) -> Unit = { wanted ->
            val step = shortestLoopStep(actualSlideIndex(pager.currentPage, count), wanted, count)
            if (step != 0) {
                val target = (pager.currentPage + step).coerceIn(0, pager.pageCount - 1)
                scope.launch {
                    if (moving) pager.animateScrollToPage(target, animationSpec = turn) else pager.scrollToPage(target)
                }
            }
        }
        val fling = PagerDefaults.flingBehavior(pager, snapAnimationSpec = turn)
        val uprightBottomPad = 4.dp + if (count > 1) DOTS_ROOM else 0.dp
        val uprightControlsRoom = uprightBottomPad + HERO_COMPACT_HEIGHT
        Box(
            Modifier
                .fillMaxSize()
                .heroTintGround(tint, Tone.background)
                .then(if (glow != null) Modifier.heroGlow(glow, Tone.background) { heldShare() } else Modifier)
                // Every sideways drag that starts anywhere on the carousel, Play included, stays
                // with it rather than turning the outer Home and Chats pager.
                .nestedScroll(KeepSideways)
                // Watched without consuming anything, so the pager and the buttons get every touch.
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        held = true
                        try {
                            do {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                            } while (event.changes.any { it.pressed })
                        } finally {
                            held = false
                        }
                    }
                },
        ) {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    alpha = arriving.value
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                },
                flingBehavior = fling,
                // The page up and its neighbours, and no further: only they fetch pictures.
                beyondViewportPageCount = 1,
                key = { page ->
                    val list = latest
                    if (list.isEmpty()) page else "${list[actualSlideIndex(page, list.size)].key}#$page"
                },
            ) { page ->
                val list = latest
                val pick = list.getOrNull(actualSlideIndex(page, list.size)) ?: return@HorizontalPager
                FeaturedPage(
                    pick = pick,
                    height = height,
                    under = under,
                    start = start,
                    end = end,
                    chatTitle = chatTitle,
                    watch = watch,
                    footRoom = if (wide) WIDE_CONTROLS_ROOM else uprightControlsRoom,
                    bottomPad = if (wide) WIDE_FOOT else uprightBottomPad,
                    wide = wide,
                    runOn = tail,
                    overviewLines = overviewLines,
                    isCurrent = page == pager.currentPage,
                    offset = { (page - pager.currentPage) - pager.currentPageOffsetFraction },
                    moving = moving,
                    onPlay = onPlay,
                    onDetails = onDetails,
                    onHold = onHold,
                )
            }
            if (wide) {
                CarouselDots(
                    count = count,
                    current = currentActual,
                    onPick = pickDot,
                    focusable = false,
                    progress = dotProgress,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = end, bottom = WIDE_FOOT + (HERO_COMPACT_HEIGHT - DOTS_ROOM) / 2),
                )
            } else {
                CarouselDots(
                    count = count,
                    current = currentActual,
                    onPick = pickDot,
                    focusable = false,
                    progress = dotProgress,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 4.dp + tail),
                )
            }
        }
    }
}

/**
 * [HomeGap.Glow]: [tint] rising out of nothing at the carousel's foot and dying out below it,
 * drawn past its bounds so the rows stand over it. One flat gradient, no layer of its own.
 */
private fun Modifier.heroGlow(tint: State<Color>, ground: Color, share: Density.() -> Float): Modifier = drawWithCache {
    val top = size.height - GLOW_ABOVE.toPx()
    val foot = size.height + GLOW_BELOW.toPx()
    val peak = (GLOW_ABOVE + GLOW_PEAK) / (GLOW_ABOVE + GLOW_BELOW)
    var of = Color.Unspecified
    var brush: Brush? = null
    onDrawBehind {
        val now = tint.value
        if (now == ground) return@onDrawBehind
        if (now != of) {
            of = now
            brush = Brush.verticalGradient(*glowStops(now, peak), startY = top, endY = foot)
        }
        brush?.let { drawRect(it, Offset(0f, top), Size(size.width, foot - top), alpha = share()) }
    }
}

/** Smoothstep up to [colour] at [peak] and down again, sampled so the eye finds no kink. */
private fun glowStops(colour: Color, peak: Float): Array<Pair<Float, Color>> {
    fun ease(t: Float) = t * t * (3f - 2f * t)
    val up = (0..8).map { val t = it / 8f; t * peak to colour.copy(alpha = ease(t)) }
    val down = (1..10).map { val t = it / 10f; (peak + (1f - peak) * t) to colour.copy(alpha = ease(1f - t)) }
    return (up + down).toTypedArray()
}

private const val LOOP_CYCLES = 400

/** Where a cut page fades in from: never from nothing, which would flash an empty frame. */
private const val CUT_FADE_FROM = 0.4f

internal fun loopPageCount(count: Int): Int = if (count > 1) count * LOOP_CYCLES else count.coerceAtLeast(1)

internal fun loopStartPage(count: Int, index: Int): Int =
    if (count > 1) (LOOP_CYCLES / 2) * count + index.mod(count) else 0

internal fun actualSlideIndex(virtualPage: Int, count: Int): Int =
    if (count <= 1) 0 else virtualPage.mod(count)

internal fun shortestLoopStep(fromActual: Int, toActual: Int, count: Int): Int {
    if (count <= 1) return 0
    val forward = (toActual - fromActual).mod(count)
    val backward = forward - count
    return if (forward <= -backward) forward else backward
}

/**
 * How far a page's art sits from where its page does, in px: [Motion.Parallax] of the page's travel
 * ([offset] in pages, 0 for the page up, 1 one page to the next), against it, so the art trails the
 * words. Mirrored in a right to left layout. 0 where motion is off.
 */
internal fun heroArtShift(offset: Float, widthPx: Float, rtl: Boolean, moving: Boolean): Float {
    if (!moving || !offset.isFinite()) return 0f
    val shift = -Motion.Parallax * offset.coerceIn(-1f, 1f) * widthPx
    return if (rtl) -shift else shift
}

/** A page's words are whole until 70 per cent of the way to the next page, then fade out over the last 30 per cent, and fade in the same way on arrival. */
internal fun heroWordsAlpha(offset: Float, moving: Boolean): Float {
    if (!moving || !offset.isFinite()) return 1f
    return ((1f - abs(offset)) / HERO_WORDS_FADE).coerceIn(0f, 1f)
}

private const val HERO_WORDS_FADE = 0.3f

/** A little inside the 30 dp a horizontal pager lets drawing through past its top and foot. */
private val PAGER_SPILL: Dp = 28.dp

/** The row of dots under Play: a 6 dp mark with room above and below. */
private val DOTS_ROOM: Dp = 22.dp

/** Under Play on its side, where the dots stand beside it rather than under it. */
private val WIDE_FOOT: Dp = 14.dp

/**
 * A little more room than the rows below keep ([start]), only for the hero's own words and
 * buttons on its side: now that the picture reads full width behind them, the same inset as the
 * rows felt crowded against it (user, 2026-11-01).
 */
private val HERO_START_EXTRA: Dp = 10.dp

/** What Play takes at the foot on its side, which a page keeps its name clear of. */
private val WIDE_CONTROLS_ROOM: Dp = WIDE_FOOT + HERO_COMPACT_HEIGHT

/**
 * One page: the picture under its fades, the name and facts, and the compact Play or Resume pill,
 * centred upright and at the start on its side ([wide]).
 */
@Composable
private fun FeaturedPage(
    pick: FeaturedPick,
    height: Dp,
    under: Dp,
    start: Dp,
    end: Dp,
    chatTitle: (Long) -> String,
    watch: SeriesWatch,
    footRoom: Dp,
    bottomPad: Dp,
    wide: Boolean,
    /** The room under the page its picture alone runs on into ([HomeGap.Fade]). */
    runOn: Dp,
    overviewLines: Int,
    isCurrent: Boolean,
    offset: () -> Float,
    moving: Boolean,
    onPlay: (MediaItem, String) -> Unit,
    onDetails: (FeaturedPick) -> Unit,
    onHold: (FeaturedPick) -> Unit,
) {
    val s = LocalStrings.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val item = pick.item
    // A video being watched says how long is left; read here, so it is the point the page was drawn at.
    val leftSec = remember(pick, watch) { watch.leftSec(pick) }
    val series = pick.series
    val chat = chatTitle(item.chatId)
    // A show's backdrop rather than one episode's still: the page stands for the whole show.
    val metaState = rememberFeaturedMetaState(pick)
    val meta = metaState.value
    val source = rememberHeroSource(pick, chat, meta)
    val cover = source.cover
    val title = remember(pick) { series?.title?.ifBlank { null } ?: pick.loneEpisode?.title ?: SeriesShelf.tileTitle(item) }
    val facts = remember(pick, chat, s) { featuredFacts(pick, title, chat, s) }
    // The words stand on the foot, growing upward: in a short frame or at a large font they met the app's name and
    // the clock (landscape, 393 dp high) or ran under Play (320 dp wide at twice the font). So the overview gives up
    // its lines first, then the title takes one, until what is left fits under the status bar (phone audit, 2026-11-25).
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    val room = height - under - (BRAND_ROOM_ABOVE + (32f * (fontScale - 1f).coerceAtLeast(0f)).dp) - footRoom - TEXT_GAP
    fun need(titleLines: Int, overview: Int) = ((32f * titleLines + 20f + 28f + 20f * overview) * fontScale + 24f).dp
    val shownOverview = (overviewLines downTo 0).firstOrNull { need(2, it) <= room } ?: 0
    val titleLines = if (need(2, shownOverview) <= room) 2 else 1
    // Not even the facts line fit: the title and the buttons stand alone rather than run into the app's name.
    val showInfo = need(1, 0) - (28f * fontScale).dp <= room

    Box(
        Modifier
            .fillMaxSize()
            // Ahead of the click: what runs on behind the next heading opens nothing.
            .padding(bottom = runOn)
            // The body of the page opens the title's page (Play inside it still plays); a hold opens the quick actions.
            // Touch only: on a television the page is not a focus stop, Play is (tv-keys.md).
            .then(
                if (com.tmplayer.ui.components.isTouch()) {
                    // no-press: the whole hero picture: it pages under the finger
                    Modifier.combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = s.detailOpenDetails,
                        onClick = { onDetails(pick) },
                        onLongClick = { onHold(pick) },
                    )
                } else {
                    Modifier
                },
            )
            // Keep an adjacent off-screen page's parallax-shifted backdrop inside its own page
            // horizontally while letting a wide frame's EDGE_OVERHANG run below the foot.
            .drawWithContent {
                clipRect(
                    left = 0f,
                    top = 0f,
                    right = size.width,
                    bottom = size.height * (1f + com.tmplayer.ui.components.EDGE_OVERHANG),
                ) {
                    this@drawWithContent.drawContent()
                }
            }
            .then(
                if (isCurrent) {
                    Modifier.semantics { contentDescription = listOf(title, facts).filter { it.isNotBlank() }.joinToString(". ") }
                } else {
                    // Neighbour pages composed ahead stay out of TalkBack and semantics lookups until on screen.
                    Modifier.clearAndSetSemantics { }
                },
            ),
    ) {
        // Upright the picture spans the width and melts into the page at its foot; on its side
        // it stands at the end as on a television, and the words sit on the page.
        // The art moves against the page by [Motion.Parallax]; read in the layer, so a frame of a drag recomposes nothing.
        EdgeBackdrop(
            source,
            Modifier
                .fillMaxSize()
                .layout { measurable, constraints ->
                    val tall = constraints.maxHeight + runOn.roundToPx()
                    val placeable = measurable.measure(constraints.copy(minHeight = tall, maxHeight = tall))
                    layout(placeable.width, constraints.maxHeight) { placeable.place(0, 0) }
                }
                .graphicsLayer { translationX = heroArtShift(offset(), size.width, rtl, moving) },
            // The pager draws no further than this past its edge: a picture running further was cut
            // there in a straight line over the first row (a phone on its side, 2026-12-30).
            overhang = minOf(com.tmplayer.ui.components.EDGE_OVERHANG, PAGER_SPILL / height),
            runOn = runOn,
            onPictured = HomeFirstPaint::markReady,
        )
        HeroStatusShade(under)
        // Close over the dots: the title's logo where TMDB has one (the name in type until then
        // and otherwise), the facts line, two lines of the overview, and the compact Play pill,
        // centred upright and at the start on its side.
        if (wide) {
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(WIDE_WORDS_SHARE)
                    .graphicsLayer { alpha = heroWordsAlpha(offset(), moving) }
                    .padding(start = start + HERO_START_EXTRA, bottom = bottomPad),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                com.tmplayer.ui.online.TitleArt(
                    meta,
                    maxWidth = LOGO_MAX_WIDTH,
                    maxHeight = WIDE_LOGO_MAX_HEIGHT,
                    settled = metaState.settled,
                    name = title,
                    markBox = MarkBox.Hero,
                    maxLines = titleLines,
                )
                if (showInfo) FeaturedInfo(pick, meta, Modifier.fillMaxWidth(), overviewLines = shownOverview, leftSec = leftSec, scoreOnFacts = true)
                FeaturedPlayButton(pick, watch, chatTitle, onPlay, onHold, isCurrent, Modifier.padding(top = 2.dp))
            }
            return@Box
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer { alpha = heroWordsAlpha(offset(), moving) }
                .padding(start = start, end = end, bottom = bottomPad),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            com.tmplayer.ui.online.TitleArt(
                meta,
                maxWidth = LOGO_MAX_WIDTH,
                maxHeight = LOGO_MAX_HEIGHT,
                alignment = Alignment.BottomCenter,
                settled = metaState.settled,
                name = title,
                markBox = MarkBox.Hero,
                maxLines = titleLines,
            )
            if (showInfo) FeaturedInfo(pick, meta, Modifier.fillMaxWidth(), overviewLines = minOf(2, shownOverview), textAlign = TextAlign.Center, leftSec = leftSec, scoreOnFacts = true)
            FeaturedPlayButton(pick, watch, chatTitle, onPlay, onHold, isCurrent, Modifier.padding(top = 2.dp))
        }
    }
}

/**
 * Compact Play or Resume pill inside each carousel page: tap plays or resumes, long press opens
 * the title's info and quick-actions popup ([onHold]).
 */
@Composable
private fun FeaturedPlayButton(
    pick: FeaturedPick,
    watch: SeriesWatch,
    chatTitle: (Long) -> String,
    onPlay: (MediaItem, String) -> Unit,
    onHold: (FeaturedPick) -> Unit,
    isCurrent: Boolean,
    modifier: Modifier = Modifier,
) {
    val s = LocalStrings.current
    val item = pick.item
    val series = pick.series

    // What Play starts: a show where the viewer is in it (the episode under way, else the next),
    // a film or a video as itself, the copy to play chosen on the way (SettingsStore.copyToPlay).
    val showProgress = remember(series, watch) { series?.let { watch.progress(it) } }
    val episode = series?.let { showProgress?.next ?: it.episodes.firstOrNull() }
    val playItem = if (series != null && episode != null && showProgress != null) watch.pick(episode, showProgress) else item
    val playLabel = if (series != null && episode != null && showProgress != null) {
        seriesPlayLabel(episode.code, watch.pointOf(episode), showProgress.watched > 0, withTimeLeft = false)
    } else if (pick.loneEpisodeCode != null) {
        // A lone episode on its show's page: Resume or Play names the episode, as a show's page does.
        seriesPlayLabel(pick.loneEpisodeCode.orEmpty(), watch.point(item), anyWatched = false, withTimeLeft = false)
    } else if ((watch.point(item)?.positionMs ?: 0L) > 0L) {
        s.commonResume
    } else {
        s.commonPlay
    }

    HeroPill(
        label = playLabel,
        onClick = { onPlay(playItem, chatTitle(playItem.chatId)) },
        compact = true,
        onLongClick = { onHold(pick) },
        onLongClickLabel = s.detailOpenDetails,
        modifier = modifier
            .warmUpOnIntent(playItem)
            .then(if (isCurrent) Modifier.testTag(HERO_PLAY_TAG) else Modifier),
    )
}

/**
 * A page's facts: the year (when the name does not already carry it), "Season 2" for a show or
 * "6 versions" for a film posted several times, the quality, and the chat it came from.
 */
internal fun featuredFacts(pick: FeaturedPick, title: String, chat: String, s: com.tmplayer.i18n.Messages): String {
    val item = pick.item
    val series = pick.series
    val name = SeriesShelf.episodeOf(item)
    val year = (item.titleYear ?: name.year)?.takeIf { series == null && it.toString() !in title }?.toString()
    val copies = if (series == null) com.tmplayer.data.VideoCopies.versionCount(item) else 1
    val which = when {
        series != null -> series.seasons.maxOfOrNull { it.number }?.takeIf { it > 0 }?.let { s.seriesSeason(it) }
        copies > 1 -> s.detailVersions(copies)
        else -> null
    }
    return listOfNotNull(year, which, com.tmplayer.data.QualityRead.of(item), chat.ifBlank { null }).joinToString(SEPARATOR)
}

/** The carousel's frame while the starred chats are still being asked: the same size, shimmering. */
@Composable
private fun FeaturedSkeleton(start: Dp, end: Dp, wide: Boolean) {
    val shimmer = rememberShimmer()
    Box(Modifier.fillMaxSize()) {
        SkeletonBox(shimmer, Modifier.fillMaxSize(), RectangleShape)
        Box(Modifier.fillMaxSize().background(Scrims.bottomLong(SKELETON_FADE)))
        // On its side the stand-ins take the start, where the name and Play will be.
        if (wide) {
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(WIDE_WORDS_SHARE)
                    .padding(start = start + HERO_START_EXTRA, bottom = WIDE_FOOT),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SkeletonBox(shimmer, Modifier.fillMaxWidth(0.7f).height(30.dp), RoundedCornerShape(8.dp))
                SkeletonBox(shimmer, Modifier.fillMaxWidth(0.5f).height(14.dp), RoundedCornerShape(7.dp))
                SkeletonBox(shimmer, Modifier.padding(top = 4.dp).size(width = 148.dp, height = HERO_COMPACT_HEIGHT), CircleShape)
            }
            return@Box
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = start, end = end, bottom = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SkeletonBox(shimmer, Modifier.fillMaxWidth(0.6f).height(30.dp), RoundedCornerShape(8.dp))
            SkeletonBox(shimmer, Modifier.padding(top = 4.dp).size(width = 148.dp, height = HERO_COMPACT_HEIGHT), CircleShape)
        }
    }
}

/**
 * How tall the carousel is in a window [width] wide and [height] tall (below the status bar):
 * width x 1.33, as a tall page's backdrop is, at most [VIEWPORT_SHARE] of the height so the first
 * row shows under it, and never so short that the name and Play have no room.
 *
 * On its side the words stand beside the picture rather than over it, so the carousel needs less
 * of the height: [WIDE_VIEWPORT_SHARE] of it, never under [WIDE_MIN_HEIGHT], so Continue watching
 * shows under it on a phone held sideways.
 */
internal fun featuredHeight(width: Dp, height: Dp): Dp =
    if (width > height) {
        (height * WIDE_VIEWPORT_SHARE).coerceAtLeast(min(WIDE_MIN_HEIGHT, height * 0.9f))
    } else {
        (width * 1.33f).coerceAtMost(height * VIEWPORT_SHARE).coerceAtLeast(min(MIN_HEIGHT, height * 0.9f))
    }

/**
 * [featuredHeight] at a large font on a phone held upright, where the first row's name grew under
 * the bottom bar: the carousel gives up height until that row's card (the height [card]) and name
 * stand above the bar ([bar] high). Its overview lines go first by themselves, as the room shrinks.
 * Below [LARGE_FONT], on its side and from 600 dp wide it is [featuredHeight] unchanged.
 */
internal fun featuredHeight(width: Dp, height: Dp, fontScale: Float, card: Dp, bar: Dp): Dp {
    val usual = featuredHeight(width, height)
    if (width > height || width >= 600.dp || fontScale < LARGE_FONT) return usual
    // The row under it: the gap, the heading, its space, the card and two lines of name.
    val heading = (24f * fontScale).dp.coerceAtLeast(32.dp)
    val row = 24.dp + heading + 10.dp + card + 8.dp + (44f * fontScale).dp
    return (height - bar - row).coerceAtLeast(min(LARGE_FONT_HEIGHT, usual)).coerceAtMost(usual)
}

private const val LARGE_FONT = 1.15f

/** The least a carousel gives way to: the app's name, the title and Play still stand whole. */
private val LARGE_FONT_HEIGHT = 300.dp

internal const val HERO_STATUS_SHADE_TAG = "hero-status-shade"

/**
 * A soft dark over the picture behind a phone's clock and system icons, [under] high, the status
 * bar's own height, and faded out by its foot: they are white over the hero ([StatusIconsOverArt])
 * and were lost on a bright one.
 * Black in either theme, and next to nothing to see on a dark picture.
 */
@Composable
internal fun HeroStatusShade(under: Dp) {
    if (under <= 0.dp) return
    Box(
        Modifier
            .fillMaxWidth()
            .height(under)
            .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.5f), 0.65f to Color.Black.copy(alpha = 0.35f), 1f to Color.Transparent))
            .testTag(HERO_STATUS_SHADE_TAG),
    )
}

/**
 * Light status bar icons while the carousel's picture is under the status bar, whatever the
 * theme; the theme's own otherwise, and again when Home leaves.
 */
@Composable
internal fun StatusIconsOverArt(overArt: Boolean) {
    val dark = LocalDarkTheme.current
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(overArt, dark, window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark && !overArt
        onDispose { controller.isAppearanceLightStatusBars = !dark }
    }
}

/** Takes whatever sideways scroll and fling the carousel leaves over, so no pager outside it moves. */
private val KeepSideways = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = Offset(available.x, 0f)

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = Velocity(available.x, 0f)
}

/** The most of the window under the status bar the carousel takes. */
private const val VIEWPORT_SHARE = 0.7f

private val MIN_HEIGHT = 320.dp

/** The most of the window under the status bar the carousel takes on its side. */
private const val WIDE_VIEWPORT_SHARE = 0.64f

/** The least the carousel takes on its side: the name, the facts, the overview and Play. */
private val WIDE_MIN_HEIGHT = 220.dp

/** How much wider than tall the frame is before the words go to the start, as [EdgeBackdrop] decides. */
private const val WIDE_RATIO = 1.4f

/** The share of the width the words take on its side, over the start's fade. */
private const val WIDE_WORDS_SHARE = 0.48f

/** A frame on its side this tall (a tablet lying down) shows three lines of the overview. */
private val TALL_WIDE = 400.dp

private val SKELETON_FADE = 160.dp

/** Between a page's name and Play. */
private val TEXT_GAP = 10.dp

/** What the app's name takes above the words on Home: its 12 dp gap, 32 dp line and a breath. */
private val BRAND_ROOM_ABOVE = 52.dp

private const val SEPARATOR = DOT_SEPARATOR

/** The most a title logo takes over the phone's carousel: about two lines of the name. */
private val LOGO_MAX_WIDTH = 260.dp
private val LOGO_MAX_HEIGHT = 96.dp

/** A logo on its side, where the height is short: about one line and a half of the name. */
private val WIDE_LOGO_MAX_HEIGHT = 64.dp

internal const val HERO_PLAY_TAG = "hero-play-pill"
