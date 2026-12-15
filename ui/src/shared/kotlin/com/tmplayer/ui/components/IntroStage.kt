package com.tmplayer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import com.tmplayer.ui.components.IntroStageGeometry.BOX
import com.tmplayer.ui.components.IntroStageGeometry.POINTS
import com.tmplayer.ui.theme.Motion
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The intro's clocks (UR-10 rows 5, 7, 12 and 15): the stage's own position, which follows the
 * pager through a critically damped spring, and one motion clock for the idle loops, the entrance
 * and the Get started gloss. The clock moves a frame at a time only while something runs and is
 * read in the draw phase only, so an intro left alone redraws nothing (the loops rest 20 s after
 * the last touch, D28) and nothing recomposes per frame.
 *
 * With [allowed] false (Reduce motion, animations off, a low-end device) nothing runs: the stage
 * snaps with the pager and shows base poses, and there is no gloss and no entrance.
 */
@Stable
class IntroMotion internal constructor(val allowed: Boolean, private val entrance: Boolean, start: Int) {

    /** The stage's position in pages, following the pager. */
    internal val stage = Animatable(start.toFloat())

    /** The motion clock in ms, advanced by the frame loop. */
    private var clock by mutableLongStateOf(0L)

    /** The page the pager last settled on, whose loop runs. */
    internal var settledPage by mutableIntStateOf(start)
        private set

    private var settledAt = 0L
    private var lastTouch = 0L
    private var glossMs = 0L
    private var glossStop = IntroStageGeometry.IDLE_FOR_MS
    private var pendingSettle = -1
    private var pendingTouch = false

    /** Bumped by a touch or a settle, to wake a resting frame loop. */
    internal var wake by mutableIntStateOf(0)
        private set

    /** Get started is held down: the gloss waits (row 15). */
    var pressed = false

    /** Any touch or key on the screen: the 20 s count starts again, and a resting loop restarts from its base pose. */
    fun touch() {
        pendingTouch = true
        wake++
    }

    internal fun settle(page: Int) {
        pendingSettle = page
        wake++
    }

    /** One frame [dtMs] long; whether anything still needs frames. */
    internal fun step(dtMs: Long): Boolean {
        clock += dtMs
        if (pendingSettle >= 0) {
            settledPage = pendingSettle
            settledAt = clock
            pendingSettle = -1
        }
        if (pendingTouch) {
            pendingTouch = false
            if (idleMs() < 0 && clock - settledAt > IntroStageGeometry.IDLE_DELAY_MS) settledAt = clock
            lastTouch = clock
            glossStop = glossMs + IntroStageGeometry.IDLE_FOR_MS
        }
        if (!pressed) glossMs += dtMs
        if (!allowed) return false
        return clock - settledAt <= IntroStageGeometry.IDLE_DELAY_MS || idleMs() >= 0 || glossRunning() || entering() < 1f
    }

    /** The settled page's loop time, or -1 for its base pose. Reads the clock: call it in the draw phase. */
    fun idleMs(): Long =
        if (!allowed) -1 else IntroStageGeometry.idleClock(settledPage, clock, settledAt, lastTouch)

    /** The gloss band's left edge in band widths, or NaN when none is running. Reads the clock. */
    fun gloss(): Float = if (!allowed) Float.NaN else IntroStageGeometry.glossAt(glossMs, glossStop)

    private fun glossRunning(): Boolean {
        if (!gloss().isNaN()) return true
        val first = IntroStageGeometry.GLOSS_FIRST_MS
        val period = IntroStageGeometry.GLOSS_PERIOD_MS
        val next = if (glossMs < first) first else first + ((glossMs - first) / period + 1) * period
        return next <= glossStop
    }

    /** The cold open's fade and growth, 0 to 1 over 200 ms Decelerate (row 7). Reads the clock. */
    fun entering(): Float =
        if (!allowed || !entrance) 1f else Motion.Decelerate.transform(stageClamp(clock / ENTER_MS))

    private companion object {
        const val ENTER_MS = 200f
    }
}

/**
 * The [IntroMotion] for [pager]: the stage follows the pager position through spring(1, 200)
 * (about 70 ms behind a finger, a tap's turn landing in about 330 ms, D30), and the clock runs while
 * [active] (the screen is resumed). [entrance] plays the cold open's fade in.
 */
@Composable
fun rememberIntroMotion(pager: PagerState, allowed: Boolean, active: Boolean, entrance: Boolean = true): IntroMotion {
    val motion = remember(allowed) { IntroMotion(allowed, entrance, pager.currentPage) }
    LaunchedEffect(motion, pager) {
        snapshotFlow { pager.currentPage + pager.currentPageOffsetFraction }.collectLatest { target ->
            if (motion.allowed) motion.stage.animateTo(target, Follow) else motion.stage.snapTo(target)
        }
    }
    LaunchedEffect(motion, pager) {
        snapshotFlow { pager.settledPage }.collect { motion.settle(it) }
    }
    LaunchedEffect(motion, active) {
        if (!motion.allowed || !active) return@LaunchedEffect
        var last = -1L
        while (true) {
            val moving = withFrameMillis { now ->
                val dt = if (last < 0) 0L else (now - last).coerceIn(0L, MAX_FRAME_MS)
                last = now
                motion.step(dt)
            }
            if (!moving) {
                val seen = motion.wake
                snapshotFlow { motion.wake }.first { it != seen }
                last = -1L
            }
        }
    }
    return motion
}

/** Row 5: critically damped, stiffness 200. */
private val Follow = spring<Float>(dampingRatio = 1f, stiffness = 200f)

/** A paused screen or a slow frame moves the clock this much at most, so nothing jumps. */
private const val MAX_FRAME_MS = 100L

/**
 * The intro's stage: one picture that morphs between the pages as the pager moves (UR-10). Purely
 * decorative: the words beside it say everything, so it has no semantics. Under reduced motion it
 * shows the nearest page's base pose and crossfades 200 ms when that changes (row 18).
 */
@Composable
fun IntroStage(motion: IntroMotion, modifier: Modifier = Modifier) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    if (!motion.allowed) {
        StillStage(motion, rtl, modifier)
        return
    }
    StageCanvas(
        position = { motion.stage.value },
        settled = { motion.settledPage },
        idleMs = { motion.idleMs() },
        rtl = rtl,
        modifier = modifier.graphicsLayer {
            val k = motion.entering()
            alpha = k
            scaleX = 0.92f + 0.08f * k
            scaleY = scaleX
        },
    )
}

@Composable
private fun StillStage(motion: IntroMotion, rtl: Boolean, modifier: Modifier) {
    val nearest by remember(motion) {
        derivedStateOf { IntroStageGeometry.clampPosition(motion.stage.value).roundToInt() }
    }
    var shown by remember(motion) { mutableIntStateOf(nearest) }
    var previous by remember(motion) { mutableIntStateOf(nearest) }
    var fading by remember(motion) { mutableStateOf(false) }
    val fade = remember(motion) { Animatable(1f) }
    LaunchedEffect(nearest) {
        if (nearest == shown) return@LaunchedEffect
        previous = shown
        shown = nearest
        fading = true
        fade.snapTo(0f)
        fade.animateTo(1f, tween(Motion.Normal, easing = Motion.Standard))
        fading = false
    }
    Box(modifier) {
        if (fading) {
            StageCanvas(
                position = { previous.toFloat() }, settled = { previous }, idleMs = { -1L }, rtl = rtl,
                modifier = Modifier.matchParentSize().graphicsLayer { alpha = 1f - fade.value },
            )
        }
        StageCanvas(
            position = { shown.toFloat() }, settled = { shown }, idleMs = { -1L }, rtl = rtl,
            modifier = Modifier.matchParentSize().graphicsLayer { alpha = fade.value },
        )
    }
}

/**
 * One stage frame for [position], drawn in the draw phase from reused scratch: a frame of motion
 * rewinds one path and makes no new objects (row 23), apart from a new stroke width for the play
 * triangle while a morph changes it.
 */
@Composable
internal fun StageCanvas(position: () -> Float, settled: () -> Int, idleMs: () -> Long, rtl: Boolean, modifier: Modifier) {
    Spacer(
        modifier
            .clearAndSetSemantics { }
            .drawWithCache {
                val frame = IntroStageGeometry.Frame()
                val ink = StageInk()
                onDrawBehind {
                    val at = position()
                    val page = settled()
                    val sign = (if (at >= page) 1f else -1f) * (if (rtl) -1f else 1f)
                    drawStage(frame.build(at, page, idleMs(), sign, rtl), ink, rtl)
                }
            },
    )
}

/** The paths and the play triangle's stroke, kept between frames. */
private class StageInk {
    val body = Path()
    val play = Path()
    val shoulders = Path()
    var stroke = Stroke(width = 0f, join = StrokeJoin.Round)

    fun strokeOf(width: Float): Stroke {
        if (stroke.width != width) stroke = Stroke(width = width, join = StrokeJoin.Round)
        return stroke
    }
}

private fun DrawScope.drawStage(p: StagePose, ink: StageInk, rtl: Boolean) {
    val k = size.minDimension / BOX
    withTransform({
        translate((size.width - BOX * k) / 2f, (size.height - BOX * k) / 2f)
        scale(k, k, pivot = Offset.Zero)
        rotate(p.tilt, pivot = Offset(BOX / 2f, BOX / 2f))
    }) {
        outline(p.body, ink.body)
        drawPath(ink.body, colour(p.bodyCol))
        rect(p.panel)
        rect(p.track)
        rect(p.buf)
        rect(p.fill)
        disc(p.discA, p.discA.r * p.discA.pop * p.discA.s)
        person(p.discB, ink.shoulders)
        disc(p.knob, p.knob.r * p.knob.pop)
        play(p.play, ink)
        chip(p.chip, rtl)
    }
}

/** Quadratic curves through the midpoints of the sampled outline: a closed, smooth body. */
private fun outline(pts: FloatArray, path: Path) {
    path.rewind()
    path.moveTo((pts[0] + pts[2]) / 2f, (pts[1] + pts[3]) / 2f)
    for (i in 1..POINTS) {
        val c = i % POINTS
        val n = (i + 1) % POINTS
        path.quadraticTo(pts[2 * c], pts[2 * c + 1], (pts[2 * c] + pts[2 * n]) / 2f, (pts[2 * c + 1] + pts[2 * n + 1]) / 2f)
    }
    path.close()
}

private fun colour(lab: FloatArray, alpha: Float = 1f) = IntroStageGeometry.labToColor(lab[0], lab[1], lab[2], alpha)

private fun DrawScope.rect(r: StageRect) {
    val alpha = r.a * r.op
    if (alpha <= VISIBLE || r.w <= 0f || r.h <= 0f) return
    val corner = max(0f, min(r.r, min(r.w / 2f, r.h / 2f)))
    scale(r.pop, r.pop, pivot = Offset(r.x + r.w / 2f, r.y + r.h / 2f)) {
        drawRoundRect(colour(r.col), Offset(r.x, r.y), Size(r.w, r.h), CornerRadius(corner), alpha = stageClamp(alpha))
    }
}

private fun DrawScope.disc(d: StageDisc, radius: Float) {
    if (d.a <= VISIBLE || radius <= 0f) return
    drawCircle(colour(d.col), radius, Offset(d.cx, d.cy), alpha = stageClamp(d.a))
}

/** Page 4's end disc: you, a head and shoulders in the shade on a white disc. */
private fun DrawScope.person(d: StageDisc, shoulders: Path) {
    if (d.a <= VISIBLE) return
    val alpha = stageClamp(d.a)
    val glyph = colour(d.gcol)
    scale(d.pop * d.s, d.pop * d.s, pivot = Offset(d.cx, d.cy)) {
        drawCircle(colour(d.col), d.r, Offset(d.cx, d.cy), alpha = alpha)
        drawCircle(glyph, 4.2f, Offset(d.cx, d.cy - 4.5f), alpha = alpha)
        shoulders.rewind()
        shoulders.moveTo(d.cx - 8f, d.cy + 8.5f)
        shoulders.cubicTo(d.cx - 8f, d.cy + 2f, d.cx + 8f, d.cy + 2f, d.cx + 8f, d.cy + 8.5f)
        shoulders.close()
        drawPath(shoulders, glyph, alpha = alpha)
    }
}

/** A sharp triangle filled and stroked in its own colour with round joins: the mark's rounded play. */
private fun DrawScope.play(q: StagePlay, ink: StageInk) {
    if (q.a <= VISIBLE) return
    val w = q.w * q.pop
    val h = q.h * q.pop
    val x0 = q.x0 + (q.w - w) / 2f
    val path = ink.play
    path.rewind()
    path.moveTo(x0, q.yc - h / 2f)
    path.lineTo(x0 + w, q.yc)
    path.lineTo(x0, q.yc + h / 2f)
    path.close()
    val ink2 = colour(q.col)
    val alpha = stageClamp(q.a)
    drawPath(path, ink2, alpha = alpha)
    drawPath(path, ink2, alpha = alpha, style = ink.strokeOf(2f * q.rr * q.pop))
}

/** Page 3's language chip: a white tag with two shade bars, flipping on the subtitle's beat. */
private fun DrawScope.chip(c: StageRect, rtl: Boolean) {
    if (c.a <= VISIBLE || c.w <= 0f || c.h <= 0f) return
    val alpha = stageClamp(c.a)
    val cx = c.x + c.w / 2f
    val cy = c.y + c.h / 2f
    scale(c.pop, c.pop * c.sy, pivot = Offset(cx, cy)) {
        drawRoundRect(colour(c.col), Offset(c.x, c.y), Size(c.w, c.h), CornerRadius(min(c.r, min(c.w, c.h) / 2f)), alpha = alpha)
        val bars = colour(c.bcol)
        val inset = (c.w - CHIP_BARS) / 2f
        val start1 = if (rtl) c.x + c.w - inset - c.b1 else c.x + inset
        val start2 = if (rtl) c.x + c.w - inset - c.b2 else c.x + inset
        drawRoundRect(bars, Offset(start1, cy - 4.5f), Size(c.b1, 3f), CornerRadius(1.5f), alpha = alpha)
        drawRoundRect(bars, Offset(start2, cy + 1.5f), Size(c.b2, 3f), CornerRadius(1.5f), alpha = alpha)
    }
}

/** The room the chip's bars start in, as the mock lays them out. */
private const val CHIP_BARS = 16f

/** Below this an element is not drawn at all. */
private const val VISIBLE = 0.001f
