package com.tmplayer.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tmplayer.data.Effects

/**
 * How long things take to move, and how they ease, as one set of figures every screen reads. The
 * rules behind them (what may move, for how long, and when nothing moves) are in
 * docs/agents/motion.md, the single copy; this object is their code.
 *
 * Before these existed each screen picked its own (`tween(140)` here, a spring default there), and
 * two things that should move together did not. Motion here moves pictures (a scale, a
 * cross-fade, a parallax) rather than repainting colours.
 *
 * Three durations, 100, 200 and 300 ms, and nothing longer (UX polish run, 2026-12-06: "no motion
 * over 300 ms"): [standard] holds every tween to [MaxMs]. The curve is Material 3's standard
 * easing, and the springs ([Springs]) are the figures of Material 3's standard motion scheme
 * (`MotionScheme.standard()`), the subtle one: no bounce anywhere.
 *
 * Whether anything moves at all is one answer, [allowed] (in a composition [rememberMotionAllowed]):
 * the viewer's setting at Off ([reduced]), the system's animations ([rememberReducedMotion], which on
 * Android is the animator duration scale). A weak GPU ([lowEnd], LowEndProbe in :app) does not decide it.
 * Where it is false, shimmer stands still, nothing scales or slides, and fades land at once.
 */
object Motion {

    // The one motion system (MS-1): names from the block "motion-roles" in docs/agents/motion.md,
    // the same in the player's Views (ViewMotion.kt) and the web's CSS variables. MotionRolesTest
    // and motionTokens.test.ts hold all three to that block. The names further down are the old
    // ones; they go once every screen has moved over.

    /** The four lengths in milliseconds. A part takes a [Role], not one of these. */
    const val Quick = 100
    const val Short = 160
    const val Medium = 220
    const val Long = 300

    /** The one curve: a critically damped spring within 2 %, so it never overshoots. */
    val Settle: Easing = CubicBezierEasing(0.24f, 0.18f, 0.16f, 0.95f)

    /**
     * What a move is for, with its length in and out, and on a television. [large] is a part of the
     * screen or more: at [Effects.Subtle] it fades in [Short], a small one in [Quick].
     */
    enum class Role(val inMs: Int, val outMs: Int, val tvInMs: Int, val tvOutMs: Int, val large: Boolean = false) {
        Press(Quick, Short, Quick, Short),
        Focus(Quick, Quick, Quick, Quick),
        Highlight(Medium, Medium, Medium, Medium),
        Small(Short, Quick, Short, Quick),
        Part(Medium, Short, Short, Short, large = true),
        Beside(Medium, Medium, Short, Short, large = true),
        Deeper(Long, Medium, Short, Short, large = true),
        Room(Medium, Short, Short, Quick),
        Step(0, 0, Short, Short),
        LetGo(Medium, Medium, 0, 0),
        Fade(Quick, Quick, Quick, Quick),
        FadeLarge(Short, Short, Short, Short, large = true),
    }

    /** Where a thing that grows or sinks starts or ends. */
    const val FocusGrow = 1.04f
    const val HoverScale = 1.03f
    const val SmallFrom = 0.9f
    const val DialogFrom = 0.96f

    /** What shows time or work, not a change: linear or with a length of its own, never a [Role]. */
    object Loops {
        const val ShimmerSweepMs = 1_600
        const val ShimmerPulseMs = 1_200
        const val ProgressStepMs = 400

        /** Drawn art's own curves: something arriving in it, leaving, swelling, a light passing, a line drawing. */
        val ArtIn: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
        val ArtOut: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)
        val ArtPulse: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
        val ArtGloss: Easing = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)
        val ArtDraw: Easing = CubicBezierEasing(0.55f, 0f, 0.25f, 1f)

        /** [ms] with a length and a curve of its own: drawn art, a ring that stands and goes, a bar that counts time. */
        fun <T> own(ms: Int, easing: Easing = LinearEasing, delayMs: Int = 0): TweenSpec<T> = tween(ms, delayMs, easing)

        /** An empty page's drawn disc settling: soft, no bounce. */
        fun <T> artArrive(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = 260f)
    }

    /** The stiffness of the critically damped spring that takes [ms] to arrive. */
    fun stiffness(ms: Int): Float = (6640f / ms).let { it * it }

    /**
     * How long [role] takes at [shown], 0 for at once. Subtle only fades: a list step does not
     * move, and the television's tab fill still glides.
     */
    fun length(role: Role, shown: Effects, entering: Boolean, tv: Boolean = television): Int {
        val full = if (tv) {
            if (entering) role.tvInMs else role.tvOutMs
        } else {
            if (entering) role.inMs else role.outMs
        }
        return when (shown) {
            Effects.Off -> 0
            Effects.Full -> full
            Effects.Subtle -> when {
                full == 0 || role == Role.Step -> 0
                role == Role.Highlight && tv -> Short
                role.large -> Short
                else -> Quick
            }
        }
    }

    /** [role] arriving, on [Settle]. A move that can be caught or thrown takes [caught]. */
    fun <T> enter(role: Role, shown: Effects, tv: Boolean = television): FiniteAnimationSpec<T> =
        settle(length(role, shown, entering = true, tv = tv))

    /** [role] leaving, on [Settle]. */
    fun <T> leave(role: Role, shown: Effects, tv: Boolean = television): FiniteAnimationSpec<T> =
        settle(length(role, shown, entering = false, tv = tv))

    /**
     * For a share from 0 to 1 that can be turned round or thrown: the spring, which keeps its
     * speed. A television gets the tween, so its frames are counted.
     */
    fun caught(role: Role, shown: Effects, entering: Boolean, tv: Boolean = television): FiniteAnimationSpec<Float> {
        val ms = length(role, shown, entering, tv)
        return if (ms == 0 || tv) settle(ms) else spring(1f, stiffness(ms), 0.002f)
    }

    /**
     * After a finger: [share] goes on to [target] at the finger's [velocity] (shares a second).
     * Where nothing may travel to [target] it is there at once.
     */
    suspend fun letGo(share: Animatable<Float, AnimationVector1D>, target: Float, velocity: Float, shown: Effects) {
        val ms = length(Role.LetGo, shown, entering = true)
        if (ms == 0) share.snapTo(target) else share.animateTo(target, spring(1f, stiffness(ms), 0.002f), velocity)
    }

    /** Whether [role] is only a fade here: a weak television. The press and focus stay. */
    fun cheap(role: Role, tv: Boolean = television, weak: Boolean = lowEnd): Boolean =
        tv && weak && (role == Role.Small || role == Role.Part || role == Role.Beside || role == Role.Deeper)

    private fun <T> settle(ms: Int): FiniteAnimationSpec<T> = if (ms == 0) snap() else tween(ms, easing = Settle)

    /** A focus or a press settling: quick enough that a D-pad sweep never waits on it. */
    const val Fast = Quick

    /** A picture arriving, a panel opening, a rail widening, an item entering. */
    const val Normal = 200

    /** Something large changing place: a hero's backdrop, a page. The longest motion there is. */
    const val Slow = Long

    /** The ceiling on every tween ([standard] holds to it): the user's "no motion over 300 ms". */
    const val MaxMs = Slow

    /** Material's standard curve: off the mark briskly and a long, soft arrival. */
    val Standard: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Material's emphasised decelerate curve, for something arriving on screen (an item's enter). */
    val Decelerate: Easing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    /** Material's emphasised accelerate curve, for something leaving. */
    val Accelerate: Easing = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

    /**
     * How much a tile grows when the remote or the keyboard lands on it, on the television and
     * the desktop. More than the 1.02 a phone app would use, because the tiles here are smaller
     * in dp and the sofa is further away. [Tv.FocusClearance] is sized to leave room for it on a
     * 208 dp tile. The television reads [FocusStyle.TvScale] through [focusScale] (the property).
     */
    const val FocusScale = 1.05f

    /** A television's Home tile with no outline (a channel, a folder): growth is half of what marks it. */
    const val TileGrow = 1.08f

    /** How far a tile sinks under a finger. */
    const val PressScale = 0.97f

    /** How far a button (a pill) sinks under a press, a phone's and a television's alike. */
    const val ButtonPressScale = 0.98f

    /** How far a round icon button sinks: deeper, since 2 % of 40 dp cannot be seen. */
    const val IconPressScale = 0.92f

    /** How small an icon is as it turns into the next one (Play and Resume, Watch later, Watched). */
    const val IconSwapScale = 0.6f

    /** A pressed button coming back up: critically damped, no bounce (owner, 2026-12-08, MI5). */
    fun <T> release(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)

    /** A switch's knob crossing its track. */
    val ThumbSlide: SpringSpec<Float> = Springs.fastSpatial()

    /**
     * The highlight of a tab bar or a rail going to the place just picked: at [Effects.Full] it glides
     * with no bounce, else it is there at once.
     */
    fun <T> barSlide(shown: Effects): FiniteAnimationSpec<T> = if (shown == Effects.Full) Springs.defaultSpatial() else snap()

    /** A progress bar moving on to its next figure: evenly, so steps do not jump; at once at [Effects.Off]. */
    fun <T> progress(shown: Effects): FiniteAnimationSpec<T> =
        if (shown == Effects.Off) snap() else tween(Normal, easing = LinearEasing)

    /**
     * What a small control may do: the setting, or [Effects.Off] where the system's animations are
     * off, which wins. [Effects.Full] moves things (press, slide, draw), [Effects.Subtle] only
     * fades them, [Effects.Off] snaps.
     */
    fun shown(level: Effects, systemStill: Boolean): Effects = if (systemStill) Effects.Off else level

    /** A fill, an ink or an alpha changing state: [Fast] on [Standard], at once at [Effects.Off]. */
    fun <T> fade(shown: Effects): FiniteAnimationSpec<T> = if (shown == Effects.Off) snap() else tween(Fast, easing = Standard)

    /** A television's focus growth: in a touch slower than out, so the tile left behind never lags. */
    const val FocusInMs = 120

    const val FocusOutMs = 80

    /** A tile growing under focus or letting go: a soft tween, no bounce, at once at [Effects.Off]. */
    fun <T> focus(focused: Boolean, shown: Effects): FiniteAnimationSpec<T> =
        if (shown == Effects.Off) snap() else tween(if (focused) FocusInMs else FocusOutMs, easing = Standard)

    /** The step between two items of a staggered entrance. */
    const val StaggerStepMs = 25

    /**
     * Only the first this many items of a list stagger; the rest arrive with the last of them. Four
     * steps of [StaggerStepMs] and a [Normal] fade make [MaxMs], so a whole entrance is never longer
     * than one slow motion.
     */
    const val StaggerMax = 5

    /** How long a hero holds one item before it moves on to the next: phone, television, desktop and web. */
    const val HeroAdvanceMs = 7_000L

    /** The first advance waits longer, so a viewer who has just arrived can read the first item. */
    const val HeroFirstAdvanceMs = 12_000L

    /** How far the art layer travels against the page on a hero turn; the words move 1:1. */
    const val Parallax = 0.4f

    /**
     * The Home carousel's tint gliding from one picture's colour to the next: the one motion over
     * [MaxMs], a colour wash that moves nothing and is meant to be slow.
     */
    const val HeroTintMs = 400

    /** How long the words trail the art on a page's entry. */
    const val ArtLeadMs = 50

    /** A page rising into place: most of the travel in about 200 ms, at rest by about 450 ms, no overshoot. */
    val PageEnter: SpringSpec<Float> = Springs.slowSpatial()

    /** A page leaving: quicker than it came, on the accelerate curve. */
    val PageExit: TweenSpec<Float> = tween(Normal, easing = Accelerate)

    /** The carousel's page change (the auto turn and a released fling): a real slide, not a cut. */
    val HeroTurn: SpringSpec<Float> = Springs.slowSpatial()

    /** A small pill sliding: the nav pill, the carousel's dot pill. */
    val PillSlide: SpringSpec<Float> = Springs.fastSpatial()

    /**
     * The "Animations and effects" setting ([Effects]), set by the app from its settings. Snapshot
     * state, so a screen already open reads the setting again when it changes.
     */
    var level: Effects by mutableStateOf(Effects.Full)

    /**
     * [level] is [Effects.Off]: every tween made by [standard] (pictures fading in, panels opening)
     * lands at once, and the loading shimmer stands still. Focus scaling stays on the older call
     * sites, since it is how a remote shows where it is; the press
     * ([com.tmplayer.ui.components.pressScale]) reads [allowed] and keeps only the ripple.
     * Setting it is Off or Full, for tests and fixtures.
     */
    var reduced: Boolean
        get() = level == Effects.Off
        set(value) {
            level = if (value) Effects.Off else Effects.Full
        }

    /**
     * Set by the app on a television: the picture effects that cost a TV stick's GPU or a second
     * download each (the poster's small blurred copy, the carousel's slow push-in) stay off there.
     * The TV sticks and boxes lagged and stopped loading pictures under them in 1.28.0.
     */
    @Volatile
    var television: Boolean = false

    /**
     * Set by the Android app from LowEndProbe (Android's low RAM flag, or under 2 GiB on a phone
     * and 1.5 GiB on a television): the weak-GPU budget. Heavy effects (blur, large zooms, second
     * downloads) stay off there. It does not stop motion: that is only [reduced] or the system's
     * animations off (see [allowed]). The desktop sets it where the processor draws the window.
     */
    var lowEnd: Boolean by mutableStateOf(false)

    /**
     * The one answer for the costly effects: the slide between tabs, the picture fade-in and the
     * moving shimmer. [Effects.Subtle] leaves them out on a [lowEnd] device. The hero turns by
     * itself unless [reduced]. The system's animations off are asked where each one is drawn
     * ([rememberMotionAllowed]).
     */
    val heavy: Boolean get() = heavyAllowed(level, lowEnd)

    /** [heavy], pure, so a test holds every combination. */
    fun heavyAllowed(level: Effects, lowEnd: Boolean): Boolean = when (level) {
        Effects.Full -> true
        Effects.Subtle -> !lowEnd
        Effects.Off -> false
    }

    /**
     * The one answer to "may this move?": on unless the setting is Off or the system's animations
     * are off. A weak GPU ([lowEnd]) does not decide it: it only drops heavy effects.
     * Pure, so a test holds every combination.
     */
    fun allowed(appReduced: Boolean, systemReduced: Boolean): Boolean =
        !appReduced && !systemReduced

    /**
     * Whether an animator duration scale read from the system lets things move: only a real,
     * positive number. Zero is Android's "Animation off"; a negative, NaN or infinite value is a
     * setting written by something else, and is read as off rather than trusted.
     */
    fun scaleAllowsMotion(scale: Float): Boolean = scale.isFinite() && scale > 0f

    /** [durationMillis] held between 0 and [MaxMs], or 0 where motion is not [allowed]. */
    fun duration(durationMillis: Int, allowed: Boolean = !reduced): Int =
        if (!allowed) 0 else durationMillis.coerceIn(0, MaxMs)

    /**
     * How long item [index] of a staggered entrance waits: [StaggerStepMs] per place up to
     * [StaggerMax], so the sixth item and every one after it start with the fifth. 0 for a
     * negative index, and 0 for all where motion is not [allowed].
     */
    fun staggerDelay(index: Int, allowed: Boolean = true): Int =
        if (!allowed) 0 else index.coerceIn(0, StaggerMax - 1) * StaggerStepMs

    /** A tween of [durationMillis] (at most [MaxMs]) on [Standard], or none at all under [reduced]. */
    fun <T> standard(durationMillis: Int = Normal): TweenSpec<T> =
        tween(duration(durationMillis), easing = Standard)

    /**
     * The springs of Material 3's standard motion scheme, written out: `MotionScheme` and
     * `MaterialTheme.motionScheme` are internal in the Android material3 1.4 this app is held to
     * (minSdk 23), public in the desktop's and iPhone's 1.5, and the figures are the same
     * (StandardMotionTokens; MotionRulesTest holds them to the desktop's scheme). Spatial springs
     * move a thing (a position, a size, a scale) and are a touch under critically damped; effects
     * springs change how it looks (alpha, colour) and never overshoot. In a composition, read
     * them through [spatial] and [effects], which also honour [rememberMotionAllowed].
     */
    object Springs {
        const val SpatialDamping = 0.9f
        const val EffectsDamping = 1f
        const val FastSpatialStiffness = 1400f
        const val DefaultSpatialStiffness = 700f
        const val SlowSpatialStiffness = 300f
        const val FastEffectsStiffness = 3800f
        const val DefaultEffectsStiffness = 1600f
        const val SlowEffectsStiffness = 800f

        fun <T> fastSpatial(): SpringSpec<T> = spring(SpatialDamping, FastSpatialStiffness)
        fun <T> defaultSpatial(): SpringSpec<T> = spring(SpatialDamping, DefaultSpatialStiffness)
        fun <T> slowSpatial(): SpringSpec<T> = spring(SpatialDamping, SlowSpatialStiffness)
        fun <T> fastEffects(): SpringSpec<T> = spring(EffectsDamping, FastEffectsStiffness)
        fun <T> defaultEffects(): SpringSpec<T> = spring(EffectsDamping, DefaultEffectsStiffness)
        fun <T> slowEffects(): SpringSpec<T> = spring(EffectsDamping, SlowEffectsStiffness)
    }
}

/**
 * [Motion.allowed] for this composition: the setting and the system's animations. Reads snapshot state, so a change in any of them reaches a screen already open.
 */
@Composable
fun rememberMotionAllowed(): Boolean =
    Motion.allowed(appReduced = Motion.reduced, systemReduced = rememberReducedMotion())

/** [Motion.shown] for this composition: what a button, switch, tick or chip may do. */
@Composable
fun rememberMotion(): Effects = Motion.shown(Motion.level, rememberReducedMotion())

/** A progress bar's figure on [Motion.progress]: the first one is drawn as it is, and it rests once there. */
@Composable
fun rememberEvenProgress(fraction: Float): State<Float> =
    animateFloatAsState(fraction, Motion.progress(rememberMotion()), label = "progress")

/**
 * How large a focused tile stands now: [to] while [focused], else 1, on [Motion.focus] at Full and
 * at once at Subtle. Nothing grows with the setting or the system's animations off; the ring alone
 * says where the remote is.
 * Read the value inside `graphicsLayer`, so a step costs no recomposition.
 */
@Composable
fun rememberFocusScale(focused: Boolean, to: Float, label: String = "focusScale"): State<Float> {
    val shown = rememberMotion()
    val move: FiniteAnimationSpec<Float> = if (shown == Effects.Full) Motion.focus(focused, shown) else snap()
    return animateFloatAsState(if (focused && shown != Effects.Off) to else 1f, move, label = label)
}

/**
 * Material 3's standard spatial spring ([Motion.Springs]), [fast] for a small thing such as a press
 * or a focus, or a snap where motion is not allowed.
 */
@Composable
fun <T> Motion.spatial(fast: Boolean = false): FiniteAnimationSpec<T> =
    if (!rememberMotionAllowed()) {
        snap()
    } else if (fast) {
        Motion.Springs.fastSpatial()
    } else {
        Motion.Springs.defaultSpatial()
    }

/** Material 3's standard effects spring (alpha, colour), [fast] or default, or a snap where motion is not allowed. */
@Composable
fun <T> Motion.effects(fast: Boolean = false): FiniteAnimationSpec<T> =
    if (!rememberMotionAllowed()) {
        snap()
    } else if (fast) {
        Motion.Springs.fastEffects()
    } else {
        Motion.Springs.defaultEffects()
    }
