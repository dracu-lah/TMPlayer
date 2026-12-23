package com.tmplayer.ui.components

import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import androidx.compose.runtime.State
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.tmplayer.data.Effects
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import com.tmplayer.ui.theme.LocalFocusStyle
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.rememberMotion
import com.tmplayer.ui.theme.rememberMotionAllowed
import com.tmplayer.ui.theme.rememberReducedMotion

/**
 * The small answers a touch screen gives back: a button that sinks under the finger, an icon that
 * turns into the next one rather than blinking, a star that pops as it fills. Only a scale and an
 * alpha move, so nothing reflows, and with the system's animations off (or the app's Reduce
 * motion) nothing scales: colours still cross-fade, since a fade is not motion.
 */
object Micro {
    /** How far an icon-only button sinks under a finger. */
    const val PressScale = Motion.IconPressScale

    /** How far a wide pill (Play, Resume) sinks: less, since a wide thing moves further at its ends. */
    const val PillPressScale = Motion.ButtonPressScale

    /** How far the star grows as it fills, before it settles back. */
    const val PopScale = 1.25f

    /** How far the star shrinks as it empties. */
    const val UnpopScale = 0.85f

    /** [Motion.release], the spring a pressed button comes back up on. */
    fun <T> release() = Motion.release<T>()

    /** The scale for a press, [pressed] or not, under [reduced] or not. */
    fun pressTarget(pressed: Boolean, reduced: Boolean, depth: Float = PressScale): Float = if (pressed && !reduced) depth else 1f

    /** Between one block of a page rising in and the next, so they arrive in reading order. */
    const val StaggerMs = 40

    /** The most blocks that wait their turn: anything later arrives with the last of them. */
    const val StaggerMax = 6

    /** How far a block rises as it fades in. */
    val Rise = 12.dp

    /** How long [index] waits before rising in. */
    fun staggerDelay(index: Int): Long = (index.coerceIn(0, StaggerMax) * StaggerMs).toLong()

    /**
     * The viewer's "Vibrate on tap" (TouchPrefs.haptics), set by the app from the stored choice.
     * The system's own touch feedback switch is honoured on top of it by the platform.
     */
    @Volatile
    var haptics: Boolean = true
}

/**
 * A light tick for a toggle under the finger (the star, Watched, Watch later), on when [Micro.haptics]
 * is: the answer a switch gives the hand as well as the eye. Call the result with true for
 * something turned on and false for something turned off. Nothing on a television or a desktop.
 */
@Composable
fun rememberToggleTick(): (Boolean) -> Unit {
    val play = rememberHaptics()
    return remember(play) { { on: Boolean -> play(if (on) Haptic.ToggleOn else Haptic.ToggleOff) } }
}

/**
 * A light tick for a step the hand crosses: a pull past the point where letting go refreshes, a
 * choice taken in a list. Off with [Micro.haptics], and off away from a touch screen.
 */
@Composable
fun rememberStepTick(): () -> Unit {
    val play = rememberHaptics()
    return remember(play) { { play(Haptic.Tick) } }
}

/**
 * A block of a page arriving: it fades in as it rises [Micro.Rise] into place, [index] steps of
 * [Micro.StaggerMs] after the first, so a page opening reads top to bottom (title, facts, Play,
 * the buttons) rather than landing at once. Once per composition, so a block that stays does not
 * rise again; nothing at all with less motion asked for, or where [enabled] is false (a television,
 * where focus is already on its way to the first button).
 */
@Composable
fun Modifier.riseIn(index: Int = 0, enabled: Boolean = true): Modifier {
    val tv = !isTouch() || LocalFocusStyle.current.tv || Motion.television
    val still = !rememberMotionAllowed() || tv || LocalSlideUpScope.current != null || !enabled
    val progress = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(still) {
        if (still) {
            progress.snapTo(1f)
            return@LaunchedEffect
        }
        delay(Micro.staggerDelay(index))
        progress.animateTo(1f, tween(Motion.Normal, easing = Motion.Standard))
    }
    if (still) return this
    val rise = with(LocalDensity.current) { Micro.Rise.toPx() }
    return graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * rise
    }
}

/**
 * Hoists the standalone desktop [detailTrailing] progress outside a `LazyColumn` so items that
 * scroll off screen and come back do not replay their entrance. Null inside a [SlideUpPage] or
 * when motion is off.
 */
@Composable
fun rememberDetailTrailingProgress(): androidx.compose.runtime.State<Float>? {
    val tv = !isTouch() || LocalFocusStyle.current.tv || Motion.television
    val motionAllowed = rememberMotionAllowed()
    if (LocalSlideUpScope.current != null || !motionAllowed || tv) return null
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(Motion.ArtLeadMs.toLong())
        progress.animateTo(1f, tween(Motion.Normal, easing = Motion.Standard))
    }
    return progress.asState()
}

/**
 * Lags a title page's foreground text and actions behind its art by [Motion.ArtLeadMs] on entry:
 * inside a [SlideUpPage] ([LocalSlideUpScope]) it reads the sheet's own trailing offset with zero
 * recomposition; on a standalone desktop panel it waits [Motion.ArtLeadMs] and rises [Micro.Rise]
 * once over [Motion.Normal]. Still on a television or where motion is not allowed.
 */
@Composable
fun Modifier.detailTrailing(hoistedProgress: androidx.compose.runtime.State<Float>? = null): Modifier {
    val tv = !isTouch() || LocalFocusStyle.current.tv || Motion.television
    val motionAllowed = rememberMotionAllowed()
    val slideScope = LocalSlideUpScope.current
    if (slideScope != null) {
        return if (!motionAllowed || tv) this else with(slideScope) { this@detailTrailing.slideUpTrailing() }
    }
    val still = !motionAllowed || tv
    if (still) return this
    val progressState = hoistedProgress ?: run {
        val progress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            delay(Motion.ArtLeadMs.toLong())
            progress.animateTo(1f, tween(Motion.Normal, easing = Motion.Standard))
        }
        progress.asState()
    }
    val rise = with(LocalDensity.current) { Micro.Rise.toPx() }
    return graphicsLayer {
        val p = progressState.value
        alpha = p
        translationY = (1f - p) * rise
    }
}

/** True when the system or the app asks for less motion. */
@Composable
fun rememberLessMotion(): Boolean = rememberReducedMotion() || Motion.reduced

/**
 * How large a pressed control stands now, as a factor of its own size: [depth] while [interactions]
 * holds a press, else 1. Down over [Motion.Fast], back on [Micro.release], and a press and release in
 * one frame still goes all the way down and comes back. On a television the depth is [Motion.PressScale]
 * for everything, and it also comes back after [TV_HELD_MS], since a held OK may open a menu that keeps
 * the key up. Only [Effects.Full] sinks: at Subtle and Off it is always 1 (the ripple or the focus fill
 * answers). Multiply it into a tile's own focus scale, or use
 * [pressScale]; read it in `graphicsLayer` only. It never touches the click.
 */
@Composable
fun rememberPressSink(interactions: InteractionSource, depth: Float = Micro.PressScale): State<Float> {
    val tv = LocalFocusStyle.current.tv || Motion.television
    val full = rememberMotion() == Effects.Full
    val to = if (tv) Motion.PressScale else depth
    val scale = remember(interactions) { Animatable(1f) }
    LaunchedEffect(interactions, to, full, tv) {
        if (!full) {
            scale.snapTo(1f)
            return@LaunchedEffect
        }
        var down: Job? = null
        var after: Job? = null
        suspend fun comeBack() {
            down?.join()
            scale.animateTo(1f, Micro.release())
        }
        interactions.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    after?.cancel()
                    down = launch { scale.animateTo(to, tween(Motion.Fast, easing = Motion.Standard)) }
                    if (tv) {
                        after = launch {
                            down?.join()
                            delay(TV_HELD_MS)
                            comeBack()
                        }
                    }
                }
                is PressInteraction.Release, is PressInteraction.Cancel -> {
                    after?.cancel()
                    after = launch { comeBack() }
                }
            }
        }
    }
    return scale.asState()
}

/** How long a television's press stays down with no release before it comes back by itself. */
private const val TV_HELD_MS = 600L

/**
 * The one press feel of the native apps (MI5), matching the web's: a button, chip or card sinks to
 * [depth] ([Micro.PressScale] for a round icon button, [Micro.PillPressScale] for a pill) and comes
 * back without a bounce ([rememberPressSink]). A television takes [Motion.PressScale] whatever the
 * depth (1.29.12), from the focused size. Only a scale in the graphics layer, so nothing reflows. Put it
 * before the clip, fill and ring it is to carry with it. Nothing sinks below [Effects.Full]; the part
 * still says where it stood ([origin]).
 */
@Composable
fun Modifier.pressScale(interactions: InteractionSource, depth: Float = Micro.PressScale): Modifier {
    val sink = rememberPressSink(interactions, depth)
    val placed = origin(interactions)
    if (rememberMotion() != Effects.Full) return placed
    return placed.graphicsLayer {
        scaleX = sink.value
        scaleY = sink.value
    }
}

/** [pressScale] on a television alone: a list row, which a finger or a pointer answers with its ripple. */
@Composable
fun Modifier.tvPressScale(interactions: InteractionSource): Modifier =
    if (LocalFocusStyle.current.tv || Motion.television) pressScale(interactions) else this

/**
 * An icon that changes in place: the old one shrinks and fades as the new one grows in, for a
 * toggle such as rows or tiles. Its colour cross-fades too. Subtle only fades; Off snaps.
 */
@Composable
fun SwapIcon(icon: ImageVector, tint: Color, size: Dp = 24.dp, modifier: Modifier = Modifier) {
    val motion = rememberMotion()
    val ink by animateColorAsState(tint, Motion.fade(motion), label = "swapIconTint")
    AnimatedContent(
        targetState = icon,
        modifier = modifier,
        transitionSpec = {
            val into = fadeIn(Motion.fade(motion))
            val out = fadeOut(Motion.fade(motion))
            if (motion == Effects.Full) {
                (into + scaleIn(Motion.standard(Motion.Normal), initialScale = Motion.IconSwapScale)) togetherWith
                    (out + scaleOut(Motion.standard(Motion.Fast), targetScale = Motion.IconSwapScale))
            } else {
                into togetherWith out
            }
        },
        label = "swapIcon",
    ) { shown ->
        Icon(shown, contentDescription = null, tint = ink, modifier = Modifier.size(size))
    }
}

/**
 * The favourite star: filling, it pops up to [Micro.PopScale] and settles on a spring as its
 * colour turns to [on]; emptying, it dips to [Micro.UnpopScale] and back as it fades to [off].
 * The first draw does not pop: only a change does.
 */
@Composable
fun StarIcon(
    starred: Boolean,
    filled: ImageVector,
    outline: ImageVector,
    on: Color,
    off: Color,
    size: Dp = 24.dp,
    modifier: Modifier = Modifier,
) {
    val motion = rememberMotion()
    val scale = remember { Animatable(1f) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(starred) {
        if (first[0]) {
            first[0] = false
            return@LaunchedEffect
        }
        if (motion != Effects.Full) return@LaunchedEffect
        scale.snapTo(1f)
        scale.animateTo(if (starred) Micro.PopScale else Micro.UnpopScale, tween(Motion.Fast / 2 + 30))
        scale.animateTo(1f, Micro.release())
    }
    val ink by animateColorAsState(if (starred) on else off, Motion.fade(motion), label = "starTint")
    Icon(
        if (starred) filled else outline,
        contentDescription = null,
        tint = ink,
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
    )
}

/**
 * The small word under an icon in a floating bar: [MaterialTheme]'s smallest label scaled down
 * to 10 sp, set tight and a little heavier so it still reads at that size.
 */
@Composable
fun captionStyle(): TextStyle = MaterialTheme.typography.labelSmall.copy(
    fontSize = 10.sp,
    lineHeight = 12.sp,
    fontWeight = FontWeight.Medium,
    letterSpacing = 0.1.sp,
)
