package com.tmplayer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tmplayer.data.DeviceForm
import com.tmplayer.data.Effects
import com.tmplayer.data.PerfLog
import com.tmplayer.ui.theme.LocalDarkTheme
import com.tmplayer.ui.theme.LocalPureBlack
import com.tmplayer.ui.theme.LocalScreenDensity
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TmMaterialTheme
import com.tmplayer.ui.theme.TmSchemes
import com.tmplayer.ui.theme.rememberMotion
import kotlinx.coroutines.delay

/**
 * The wait at start, the same on every platform (SL-1): the logo's own card in the middle of the
 * window, its slider the progress. It stands where the system splash had it, so the hand-over is
 * one picture, and it follows the real [steps] of the start. [label] is what a screen reader says
 * for it; no number is read out.
 *
 * The ground is the splash's own where the host has one ([LocalStartArt]), else the app's near-black
 * or near-white.
 *
 * [at] is for tests that draw a still frame: the slider there, at once, with no wait. [below] is room
 * under the mark for the help once the wait has gone on; if it does not fit, mark and help move up
 * together, once.
 */
@Composable
fun BrandLoader(
    label: String,
    modifier: Modifier = Modifier,
    at: Float? = null,
    steps: StartSteps = StartSteps(),
    below: @Composable ColumnScope.() -> Unit = {},
) {
    val value = remember { mutableFloatStateOf(at ?: 0f) }
    var waited by remember { mutableStateOf(at != null) }
    if (at == null) {
        LaunchedEffect(Unit) {
            delay(WAIT_MS)
            waited = true
        }
        if (waited) Chase(steps, { value.floatValue }, { value.floatValue = it })
    }
    LoaderPage(label, modifier, { value.floatValue }, { 1f }, markShown = waited, wordShown = false, below = below)
}

/**
 * [BrandLoader] over the window while [label] is not null, gone once it is: the sign in pane or the
 * home screen is already drawn underneath. Put it last in a `Box` that fills the window, or give it
 * a `zIndex`, so it is drawn above its siblings.
 *
 * On the start of the process it is drawn from the first frame even with a null [label], and then
 * fills and thins away over what is under it, which takes keys and touches meanwhile. Nothing waits
 * for that. A later wait with nothing to draw shows the same mark after a moment and only fades.
 */
@Composable
fun BrandLoaderHandOff(
    label: String?,
    modifier: Modifier = Modifier,
    steps: StartSteps = StartSteps(),
    below: @Composable ColumnScope.() -> Unit = {},
) {
    DisposableEffect(Unit) {
        StartLoader.hosts++
        onDispose { StartLoader.hosts-- }
    }
    if (StartLoader.up) {
        StartCover(label, modifier, steps, below)
        return
    }
    val showing = label != null
    // The last label shown, so the fading loader keeps its words rather than going blank. A plain
    // holder: it is only read in the composition that wrote it.
    val held = remember { arrayOf(label) }
    if (label != null) held[0] = label
    val alpha = remember { Animatable(if (showing) 1f else 0f) }
    val motion = rememberMotion()
    LaunchedEffect(showing) {
        if (showing) alpha.snapTo(1f) else alpha.animateTo(0f, Motion.leave(Motion.Role.FadeLarge, motion))
    }
    val shown = held[0] ?: return
    if (!showing && alpha.value == 0f) return
    BrandLoader(
        label = shown,
        modifier = modifier.graphicsLayer { this.alpha = alpha.value },
        steps = steps,
        below = below,
    )
}

/**
 * The start's fill for a host with no [BrandLoaderHandOff] composed (the profile picker, the PIN
 * pad, the crash question), when the system splash hands over to it. Purely a picture: no focus, no
 * touches, nothing a screen reader hears.
 */
@Composable
fun StartFillOver(modifier: Modifier = Modifier) {
    if (StartLoader.up && StartLoader.run > 0 && StartLoader.hosts == 0) {
        StartCover(null, modifier, StartSteps(), {})
    }
}

@Composable
private fun StartCover(
    label: String?,
    modifier: Modifier,
    steps: StartSteps,
    below: @Composable ColumnScope.() -> Unit,
) {
    val motion = rememberMotion()
    val run = StartLoader.run
    LaunchedEffect(Unit) {
        withFrameNanos { }
        PerfLog.sinceStart("first frame")
    }
    if (label != null) {
        StartLoader.alpha = 1f
        Chase(steps, { StartLoader.value }, { StartLoader.value = it })
    } else {
        LaunchedEffect(run) {
            // Effects off is a cut, as everywhere.
            if (motion == Effects.Off) {
                StartLoader.finish()
                return@LaunchedEffect
            }
            // The clock starts after the content's own first frame, the heavy one, is drawn.
            withFrameNanos { }
            val start = withFrameNanos { it }
            val from = StartLoader.value
            var now = start
            while (true) {
                val ms = (now - start) / 1_000_000f
                if (ms >= StartFill.TOTAL_MS) break
                val frame = StartFill.at(ms, from)
                StartLoader.value = frame.slider
                StartLoader.alpha = frame.alpha
                now = withFrameNanos { it }
            }
            StartLoader.finish()
        }
    }
    LoaderPage(
        label,
        modifier,
        progress = { StartLoader.value },
        alpha = { StartLoader.alpha },
        markShown = true,
        wordShown = StartLoader.word,
        below = if (label != null) below else ({}),
    )
}

/** Takes the slider on towards what [steps] allow; asks for no more frames once it rests there. */
@Composable
private fun Chase(steps: StartSteps, value: () -> Float, set: (Float) -> Unit) {
    val floor = StartFill.floor(steps)
    val motion = rememberMotion()
    val run = StartLoader.run
    LaunchedEffect(floor, run) {
        if (motion == Effects.Off) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (StartFill.goal(floor) - value() >= StartFill.REST) {
            val now = withFrameNanos { it }
            set(StartFill.chase(value(), floor, (now - last) / 1_000_000f))
            last = now
        }
    }
}

/** The ground, the card in the middle of the window, the splash's word at its foot and the help. */
@Composable
private fun LoaderPage(
    label: String?,
    modifier: Modifier,
    progress: () -> Float,
    alpha: () -> Float,
    markShown: Boolean,
    wordShown: Boolean,
    below: @Composable ColumnScope.() -> Unit,
) {
    val form = deviceForm()
    val size = LoaderSizes.of(form)
    val art = LocalStartArt.current
    val ground = art?.ground ?: loaderGround()
    val screen = LocalScreenDensity.current ?: LocalDensity.current
    art?.whileUp?.invoke()

    BoxWithConstraints(
        modifier.fillMaxSize().drawBehind { drawRect(ground, alpha = alpha()) },
        contentAlignment = Alignment.Center,
    ) {
        if (!markShown) return@BoxWithConstraints
        // How far the help reaches past the room under the mark, taken back by moving both up.
        var helpHeight by remember { mutableIntStateOf(0) }
        val safe = if (form == DeviceForm.Tv) maxHeight * TV_SAFE else 0.dp
        val card = with(screen) { CARD.toPx() }
        val density = LocalDensity.current
        val top = with(density) { maxHeight / 2 + (card / 2).toDp() + size.gap }
        val room = maxHeight - top - safe
        val most = (top - size.gap - safe - with(density) { card.toDp() }).coerceAtLeast(0.dp)
        val missing = with(density) { helpHeight.toDp() - room }.coerceIn(0.dp, most)
        val motion = rememberMotion()
        val lift by animateDpAsState(missing, Motion.leave(Motion.Role.Part, motion), label = "startLift")
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    this.alpha = alpha()
                    translationY = -lift.toPx()
                },
        ) {
            CompositionLocalProvider(LocalDensity provides screen) {
                val mark = Modifier.align(Alignment.Center)
                LogoMark(
                    CARD,
                    // One node: what the screen reader says, and that something is under way.
                    if (label == null) {
                        mark.clearAndSetSemantics { }
                    } else {
                        mark.clearAndSetSemantics {
                            contentDescription = label
                            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                        }
                    },
                    accent = SLIDER,
                    progress = progress,
                )
                val word = art?.word
                if (wordShown && word != null && helpHeight == 0) {
                    Image(
                        word(),
                        contentDescription = null,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = WORD_BOTTOM).size(200.dp, 80.dp),
                    )
                }
            }
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = top, start = size.side, end = size.side)
                    .heightIn(max = room + lift)
                    .verticalScroll(rememberScrollState()),
            ) {
                Column(
                    Modifier.onSizeChanged { helpHeight = it.height },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // Content on the splash's dark ground is always drawn in the dark scheme.
                    if (art != null) TmMaterialTheme(dark = true) { below() } else below()
                }
            }
        }
    }
}

/** The loader's ground: the window's own colour for this theme, whatever the wallpaper says. */
@Composable
private fun loaderGround(): Color = TmSchemes.of(LocalDarkTheme.current, LocalPureBlack.current).background

/** The figures for each kind of device: the room between the card and the help, and the sides. */
private class LoaderSizes(val gap: Dp, val side: Dp) {
    companion object {
        private val Phone = LoaderSizes(24.dp, 16.dp)
        private val Tv = LoaderSizes(30.dp, 72.dp)
        private val Desktop = LoaderSizes(30.dp, 48.dp)

        fun of(form: DeviceForm): LoaderSizes = when (form) {
            DeviceForm.Phone -> Phone
            DeviceForm.Tv -> Tv
            DeviceForm.Desktop -> Desktop
        }
    }
}

/** The card's side and the word's place, in screen dp: the splash's own (splash_icon.xml). */
private val CARD = 128.dp
private val WORD_BOTTOM = 60.dp

/** The slider is the logo's blue, never the viewer's accent. */
private val SLIDER = Color(0xFF2AABEE)

private const val TV_SAFE = 0.05f

/** A later wait shows the ground alone this long: a quick one is over before the mark would show. */
private const val WAIT_MS = 500L
