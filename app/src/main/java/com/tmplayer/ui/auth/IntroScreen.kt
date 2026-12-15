package com.tmplayer.ui.auth

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import com.tmplayer.ui.theme.focusRing
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tmplayer.data.DeviceCountry
import com.tmplayer.data.ThemeChoice
import com.tmplayer.i18n.Messages
import com.tmplayer.ui.browse.CarouselDots
import com.tmplayer.ui.components.BRAND_NAME
import com.tmplayer.ui.components.Haptic
import com.tmplayer.ui.components.IntroMotion
import com.tmplayer.ui.components.IntroStage
import com.tmplayer.ui.components.IntroStageGeometry
import com.tmplayer.ui.components.PressIconButton
import com.tmplayer.ui.components.ThemeToggleIcon
import com.tmplayer.ui.components.TmButton
import com.tmplayer.ui.components.rememberHaptics
import com.tmplayer.ui.components.rememberIntroMotion
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.nav.BackHandler
import com.tmplayer.ui.theme.LocalDarkTheme
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.Tone
import com.tmplayer.ui.theme.rememberMotionAllowed
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.time.TimeSource
import androidx.compose.material3.MaterialTheme as M3

/**
 * The intro before the first sign in on a phone, a tablet and an iPhone (UR-10, plan "Intro stage
 * spec"): one fixed picture ([IntroStage]) above four pages of words, the dots, Get started and
 * [footer] (the sign in's own foot: the line Telegram's terms ask for). Only the words are in the
 * pager; the picture morphs as it moves. The top row holds only the theme toggle (D37).
 *
 * The country lookup starts as it opens (UR-09), so the number pane after Get started opens filled.
 * Back walks the pages back and, on the first, leaves to the system. [onThemeChoice] stores the
 * theme the toggle asks for; the page shows it with a circular reveal from the toggle.
 */
@Composable
fun IntroScreen(
    onGetStarted: () -> Unit,
    onThemeChoice: (ThemeChoice) -> Unit,
    modifier: Modifier = Modifier,
    footer: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    StartCountryPrefetch { DeviceCountry.code(context) }
    val pager = rememberPagerState { IntroStageGeometry.PAGES }
    val allowed = rememberMotionAllowed()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val motion = rememberIntroMotion(pager, allowed, active = lifecycle.isAtLeast(Lifecycle.State.RESUMED))
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val dark = LocalDarkTheme.current

    // A tick when a new page settles: never during a drag, never at open (row 17).
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.drop(1).collect { haptics(Haptic.Tick) } }

    fun turn(by: Int): Boolean {
        val to = pager.currentPage + by
        if (to !in 0 until IntroStageGeometry.PAGES) return false
        motion.touch()
        scope.launch { pager.animateScrollToPage(to, animationSpec = Motion.HeroTurn) }
        return true
    }
    BackHandler(enabled = pager.currentPage > 0) { turn(-1) }

    val pagerFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { pagerFocus.requestFocus() } }

    val reveal = rememberThemeReveal(dark, allowed)
    Box(
        modifier
            .fillMaxSize()
            .testTag(INTRO_TAG)
            .onGloballyPositioned { reveal.root = it }
            .then(reveal.modifier)
            .background(Tone.background)
            .pointerInput(motion) {
                awaitEachGesture {
                    val down = awaitPointerEvent(PointerEventPass.Initial)
                    if (down.changes.any { it.pressed }) motion.touch()
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.any { it.pressed })
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                motion.touch()
                val forward = if (rtl) Key.DirectionLeft else Key.DirectionRight
                val back = if (rtl) Key.DirectionRight else Key.DirectionLeft
                when (event.key) {
                    forward -> turn(1)
                    back -> turn(-1)
                    else -> false
                }
            },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
            val tablet = min(maxWidth, maxHeight) >= TABLET
            val parts = IntroParts(pager, motion, allowed, pagerFocus, onGetStarted, dark)
            val toggle: @Composable () -> Unit = {
                ThemeToggle(dark, allowed) {
                    haptics(Haptic.Tap)
                    motion.touch()
                    scope.launch {
                        // The snapshot must be taken before the theme turns; a slow one is given up on.
                        withTimeoutOrNull(CAPTURE_WAIT_MS) { reveal.capture() }
                        onThemeChoice(if (dark) ThemeChoice.Light else ThemeChoice.Dark)
                    }
                }
            }
            if (maxHeight < LANDSCAPE_BELOW || (tablet && maxWidth > maxHeight)) {
                LandscapeIntro(parts, stageMax = if (tablet) TABLET_LANDSCAPE_STAGE else STAGE, toggle, reveal, footer)
            } else {
                PortraitIntro(parts, tablet, toggle, reveal, footer)
            }
        }
    }
}

/** What both layouts share. */
private class IntroParts(
    val pager: PagerState,
    val motion: IntroMotion,
    val allowed: Boolean,
    val pagerFocus: FocusRequester,
    val onGetStarted: () -> Unit,
    val dark: Boolean,
)

@Composable
private fun PortraitIntro(parts: IntroParts, tablet: Boolean, toggle: @Composable () -> Unit, reveal: ThemeRevealState, footer: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        TopRow(toggle, reveal)
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .then(if (tablet) Modifier.widthIn(max = TABLET_COLUMN) else Modifier)
                .fillMaxWidth(),
        ) {
            val words = rememberWordsHeight(maxWidth)
            // The stage takes what the words, the dots and the gaps leave, 112 to 200 dp (240 on a
            // tablet); under 112 the words get all of it (row 19).
            val room = maxHeight - words - DOTS_BLOCK - STAGE_GAP - 16.dp
            val stage = if (room < STAGE_MIN) 0.dp else room.coerceIn(STAGE_MIN, if (tablet) TABLET_STAGE else STAGE)
            val stageArea = if (stage > 0.dp) stage + STAGE_GAP else 0.dp
            val pagerHeight = min(words, maxHeight - stageArea - DOTS_BLOCK).coerceAtLeast(0.dp)
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().height(stageArea + pagerHeight)) {
                    // The pager spans the stage too, so a drag on the picture turns the page; the
                    // picture above it has no input of its own and stays put.
                    WordsPager(parts, Modifier.fillMaxSize(), top = stageArea)
                    if (stage > 0.dp) IntroStage(parts.motion, Modifier.align(Alignment.TopCenter).size(stage).testTag(STAGE_TAG))
                }
                Dots(parts, Modifier.padding(top = 24.dp))
            }
        }
        GetStarted(parts, Modifier.padding(top = 24.dp))
        footer()
    }
}

/** Under 480 dp of height (row 20), and a tablet held sideways (row 21): the picture beside the rest. */
@Composable
private fun LandscapeIntro(parts: IntroParts, stageMax: Dp, toggle: @Composable () -> Unit, reveal: ThemeRevealState, footer: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopRow(toggle, reveal)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val stage = min(stageMax, maxHeight - 64.dp)
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(0.4f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    if (stage >= STAGE_MIN / 2) IntroStage(parts.motion, Modifier.size(stage).testTag(STAGE_TAG))
                }
                BoxWithConstraints(Modifier.weight(0.6f).fillMaxHeight()) {
                    val words = rememberWordsHeight(maxWidth)
                    val pagerHeight = min(words, maxHeight - 8.dp - 24.dp - 4.dp - 8.dp - 52.dp - 48.dp).coerceAtLeast(48.dp)
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        WordsPager(parts, Modifier.fillMaxWidth().height(pagerHeight), top = 0.dp)
                        Dots(parts, Modifier.padding(top = 8.dp, bottom = 4.dp))
                        GetStarted(parts, Modifier.padding(top = 8.dp))
                        footer()
                    }
                }
            }
        }
    }
}

@Composable
private fun TopRow(toggle: @Composable () -> Unit, reveal: ThemeRevealState) {
    Box(
        Modifier.fillMaxWidth().height(56.dp).padding(end = 8.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(Modifier.onGloballyPositioned { reveal.toggle = it }) { toggle() }
    }
}

/** Row 16: the glyph shows the theme a press gives (a sun on dark), named for it, pressing to 0.92. */
@Composable
private fun ThemeToggle(dark: Boolean, allowed: Boolean, onClick: () -> Unit) {
    val s = LocalStrings.current
    val morph = remember { Animatable(if (dark) 0f else 1f) }
    LaunchedEffect(dark, allowed) {
        val target = if (dark) 0f else 1f
        if (allowed) morph.animateTo(target, tween(Motion.Slow, easing = Motion.Standard)) else morph.snapTo(target)
    }
    val label = if (dark) s.onboardingIntroThemeLight else s.onboardingIntroThemeDark
    PressIconButton(onClick = onClick, modifier = Modifier.size(48.dp).semantics { contentDescription = label }) {
        ThemeToggleIcon(morph = { morph.value }, color = M3.colorScheme.primary)
    }
}

/**
 * Only the words move with the finger, 1:1, fading by their distance from the middle (row 13). Each
 * page scrolls on its own when large text does not fit, with a 24 dp fade while more is below.
 */
@Composable
private fun WordsPager(parts: IntroParts, modifier: Modifier, top: Dp) {
    val s = LocalStrings.current
    val pager = parts.pager
    val fling = PagerDefaults.flingBehavior(
        pager,
        pagerSnapDistance = PagerSnapDistance.atMost(1),
        snapAnimationSpec = Motion.HeroTurn,
        snapPositionalThreshold = 0.5f,
    )
    val pageLabel = s.homeFeaturedPage(pager.currentPage + 1, IntroStageGeometry.PAGES)
    var focused by remember { mutableStateOf(false) }
    val keys = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    HorizontalPager(
        state = pager,
        modifier = modifier
            .semantics { stateDescription = pageLabel }
            // The arrows turn the pages from here, so a keyboard or a remote sees where it is. The
            // pager takes focus as the screen opens, so the ring waits for a key: never on touch.
            .focusRing(focused && keys, M3.shapes.large, filled = false)
            .onFocusChanged { focused = it.isFocused }
            .focusRequester(parts.pagerFocus)
            .focusable()
            .testTag(PAGER_TAG),
        flingBehavior = fling,
        beyondViewportPageCount = 1,
        verticalAlignment = Alignment.Top,
    ) { page ->
        Column(Modifier.fillMaxSize()) {
            if (top > 0.dp) Spacer(Modifier.height(top))
            Words(
                page,
                s,
                Modifier
                    .weight(1f)
                    .graphicsLayer { alpha = wordsAlpha(pager.getOffsetDistanceInPages(page)) },
            )
        }
    }
}

/** A page's words at [distance] pages from the middle: gone by 0.6 of a page (row 13). */
internal fun wordsAlpha(distance: Float): Float =
    if (distance.isNaN()) 0f else (1f - kotlin.math.abs(distance) / 0.6f).coerceIn(0f, 1f)

@Composable
private fun Words(page: Int, s: Messages, modifier: Modifier) {
    val scroll = rememberScrollState()
    val title = introTitleStyle()
    val twoLines = rememberTwoLines()
    val strong = SpanStyle(fontWeight = FontWeight.SemiBold, color = Tone.text)
    Column(
        modifier
            .fillMaxWidth()
            .moreBelowFade(scroll)
            .verticalScroll(scroll)
            .padding(horizontal = WORDS_SIDE),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().heightIn(min = twoLines), contentAlignment = Alignment.BottomCenter) {
            Text(
                introTitle(page, s),
                style = title,
                color = Tone.text,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            introBody(introBodyText(page, s), strong),
            style = M3.typography.bodyLarge,
            color = Tone.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = BODY_MAX),
        )
    }
}

private fun introTitle(page: Int, s: Messages): String = when (page) {
    0 -> BRAND_NAME
    1 -> s.onboardingIntro2Title
    2 -> s.onboardingIntro3Title
    else -> s.onboardingIntro4Title
}

private fun introBodyText(page: Int, s: Messages): String = when (page) {
    0 -> s.onboardingIntro1Body
    1 -> s.onboardingIntro2Body
    2 -> s.onboardingIntro3Body
    else -> s.onboardingIntro4Body
}

/**
 * [text] with its key words, marked `**like this**` in the catalog, set in [strong]. A translation
 * with an unpaired mark reads plain, marks dropped, rather than half bold.
 */
internal fun introBody(text: String, strong: SpanStyle): AnnotatedString {
    val parts = text.split(BOLD_MARK)
    if (parts.size % 2 == 0) return AnnotatedString(text.replace(BOLD_MARK, ""))
    return buildAnnotatedString {
        parts.forEachIndexed { i, part -> if (i % 2 == 1) withStyle(strong) { append(part) } else append(part) }
    }
}

private const val BOLD_MARK = "**"

/** Headline small at the mock's heading weight (intro.html draws the titles as h1). */
@Composable
private fun introTitleStyle() = M3.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)

/** The title's two reserved lines at the font scale in force. */
@Composable
private fun rememberTwoLines(): Dp {
    val measurer = rememberTextMeasurer()
    val style = introTitleStyle()
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(measurer, style, density) {
        with(density) { measurer.measure("A\nA", style).size.height.toDp() }
    }
}

/** The tallest page's words at [width]: a title of at least two lines, 12 dp, the body. */
@Composable
private fun rememberWordsHeight(width: Dp): Dp {
    val s = LocalStrings.current
    val measurer = rememberTextMeasurer()
    val title = introTitleStyle()
    val body = M3.typography.bodyLarge
    val density = androidx.compose.ui.platform.LocalDensity.current
    val twoLines = rememberTwoLines()
    return remember(measurer, title, body, density, width, s, twoLines) {
        with(density) {
            val text = (width - WORDS_SIDE * 2).coerceAtLeast(1.dp).roundToPx()
            val bodyWidth = min(width - WORDS_SIDE * 2, BODY_MAX).coerceAtLeast(1.dp).roundToPx()
            (0 until IntroStageGeometry.PAGES).maxOf { page ->
                val t = measurer.measure(introTitle(page, s), title, constraints = Constraints(maxWidth = text)).size.height.toDp()
                val b = measurer.measure(introBody(introBodyText(page, s), SpanStyle()), body, constraints = Constraints(maxWidth = bodyWidth))
                    .size.height.toDp()
                max(t.value, twoLines.value).dp + 12.dp + b
            }
        }
    }
}

/** A 24 dp fade at the foot while more words are below (row 19). */
private fun Modifier.moreBelowFade(scroll: ScrollState): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            if (!scroll.canScrollForward) return@drawWithContent
            val fade = 24.dp.toPx()
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - fade, endY = size.height),
                blendMode = BlendMode.DstIn,
            )
        }

/** Row 14: the dots follow the pager; with motion off the pill jumps at half way. */
@Composable
private fun Dots(parts: IntroParts, modifier: Modifier) {
    val pager = parts.pager
    CarouselDots(
        count = IntroStageGeometry.PAGES,
        current = pager.currentPage,
        modifier = modifier,
        offAlpha = DOTS_OFF_ALPHA,
        stretch = if (parts.allowed) {
            { pager.currentPage + pager.currentPageOffsetFraction }
        } else {
            { pager.currentPage.toFloat() }
        },
    )
}

/** Row 15: 52 dp, up to 360 wide, pressing to 0.97, with the slow gloss and no buzz. */
@Composable
private fun GetStarted(parts: IntroParts, modifier: Modifier) {
    val s = LocalStrings.current
    Box(modifier.fillMaxWidth().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
        TmButton(
            onClick = {
                parts.motion.touch()
                parts.onGetStarted()
            },
            haptic = null,
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth()
                .height(52.dp)
                .introGloss(parts.motion, parts.dark)
                .testTag(START_TAG),
        ) {
            Text(s.onboardingIntroStart)
        }
    }
}

/**
 * The gloss: a band 45 % of the pill wide, white at its centre (0.16 dark, 0.12 light), crossing from
 * just off the start to just off the end; it waits while the pill is held.
 */
private fun Modifier.introGloss(motion: IntroMotion, dark: Boolean): Modifier =
    pointerInput(motion) {
        awaitEachGesture {
            awaitPointerEvent(PointerEventPass.Initial)
            motion.pressed = true
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
            } while (event.changes.any { it.pressed })
            motion.pressed = false
        }
    }.drawWithCache {
        val band = size.width * IntroStageGeometry.GLOSS_BAND
        val peak = Color.White.copy(alpha = if (dark) 0.16f else 0.12f)
        val clear = Color.White.copy(alpha = 0f)
        // CSS's linear-gradient(100deg) across the band: its line runs 10 degrees below the horizontal.
        val dx = sin(GLOSS_ANGLE)
        val dy = -kotlin.math.cos(GLOSS_ANGLE)
        val half = (band * dx + size.height * kotlin.math.abs(dy)) / 2f
        val mid = Offset(band / 2f, size.height / 2f)
        val brush = Brush.linearGradient(
            0f to Color.Transparent,
            0.2f to clear,
            0.5f to peak,
            0.8f to clear,
            1f to Color.Transparent,
            start = Offset(mid.x - dx * half, mid.y - dy * half),
            end = Offset(mid.x + dx * half, mid.y + dy * half),
        )
        val pill = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(size.height / 2f))) }
        onDrawWithContent {
            drawContent()
            if (motion.pressed) return@onDrawWithContent
            val at = motion.gloss()
            if (at.isNaN()) return@onDrawWithContent
            clipPath(pill) {
                translate(left = at * band) { drawRect(brush, size = Size(band, size.height)) }
            }
        }
    }

private val GLOSS_ANGLE = (100.0 * kotlin.math.PI / 180.0).toFloat()

/**
 * The page as it looked before the theme toggle, held over the new theme while a circle from the
 * toggle uncovers it (450 ms FastOutSlowIn; a 200 ms crossfade with motion off). Process wide, so a
 * reveal survives the activity being recreated for another reason (the activity itself handles the
 * night mode change, see [com.tmplayer.data.AppNightMode]) and carries on from where it was.
 */
internal object ThemeReveal {
    var old by mutableStateOf<ImageBitmap?>(null)
    var centre = Offset.Zero
    var fromDark = false
    var crossfade = false
    var startedAt: TimeSource.Monotonic.ValueTimeMark? = null
    var progress by mutableFloatStateOf(0f)

    fun clear() {
        old = null
        startedAt = null
        progress = 0f
    }
}

private class ThemeRevealState(private val layer: androidx.compose.ui.graphics.layer.GraphicsLayer, private val dark: () -> Boolean, private val allowed: () -> Boolean) {
    var root: LayoutCoordinates? = null
    var toggle: LayoutCoordinates? = null
    private val circle = Path()

    /** Snapshots the page as it is now; the theme change that follows is revealed over it. */
    suspend fun capture() {
        ThemeReveal.clear()
        val picture = runCatching { layer.toImageBitmap() }.getOrNull() ?: return
        val r = root
        val t = toggle
        ThemeReveal.centre = if (r != null && t != null && r.isAttached && t.isAttached) {
            r.localPositionOf(t, Offset(t.size.width / 2f, t.size.height / 2f))
        } else {
            Offset.Zero
        }
        ThemeReveal.fromDark = dark()
        ThemeReveal.crossfade = !allowed()
        ThemeReveal.old = picture
    }

    val modifier: Modifier = Modifier.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
        val old = ThemeReveal.old ?: return@drawWithContent
        if (old.width != size.width.toInt() || old.height != size.height.toInt()) return@drawWithContent
        val p = ThemeReveal.progress
        if (ThemeReveal.crossfade) {
            drawImage(old, alpha = 1f - Motion.Standard.transform(p))
            return@drawWithContent
        }
        val c = ThemeReveal.centre
        val far = hypot(max(c.x, size.width - c.x), max(c.y, size.height - c.y))
        circle.rewind()
        circle.addOval(Rect(c, far * FastOutSlowInEasing.transform(p)))
        clipPath(circle, ClipOp.Difference) { drawImage(old) }
    }
}

@Composable
private fun rememberThemeReveal(dark: Boolean, allowed: Boolean): ThemeRevealState {
    val layer = rememberGraphicsLayer()
    val darkNow by androidx.compose.runtime.rememberUpdatedState(dark)
    val allowedNow by androidx.compose.runtime.rememberUpdatedState(allowed)
    val state = remember(layer) { ThemeRevealState(layer, { darkNow }, { allowedNow }) }
    val old = ThemeReveal.old
    LaunchedEffect(dark, old) {
        if (old == null) return@LaunchedEffect
        if (dark == ThemeReveal.fromDark) {
            // The new theme never came (the write failed): let the page show itself again.
            delay(REVEAL_GIVE_UP_MS)
            if (ThemeReveal.old === old) ThemeReveal.clear()
            return@LaunchedEffect
        }
        val start = ThemeReveal.startedAt ?: TimeSource.Monotonic.markNow().also { ThemeReveal.startedAt = it }
        val length = if (ThemeReveal.crossfade) Motion.Normal else REVEAL_MS
        while (true) {
            withFrameMillis { }
            val p = (start.elapsedNow().inWholeMilliseconds.toFloat() / length).coerceIn(0f, 1f)
            ThemeReveal.progress = p
            if (p >= 1f) break
        }
        ThemeReveal.clear()
    }
    return state
}

private const val REVEAL_MS = 450
private const val REVEAL_GIVE_UP_MS = 1000L
private const val CAPTURE_WAIT_MS = 300L

private val STAGE = 200.dp
private val STAGE_MIN = 112.dp
private val TABLET_STAGE = 240.dp
private val TABLET_LANDSCAPE_STAGE = 280.dp
private val TABLET_COLUMN = 480.dp
private val TABLET = 600.dp
private val LANDSCAPE_BELOW = 480.dp
private val STAGE_GAP = 40.dp

/** The dots' 24 dp gap under the words and their 24 dp row. */
private val DOTS_BLOCK = 48.dp
private val WORDS_SIDE = 32.dp
private val BODY_MAX = 320.dp

/** D26: 0.5 reads 3.28:1 on the light page, 4.94:1 on the dark. */
private const val DOTS_OFF_ALPHA = 0.5f

const val INTRO_TAG = "intro"
const val STAGE_TAG = "introStage"
const val PAGER_TAG = "introPager"
const val START_TAG = "introStart"
