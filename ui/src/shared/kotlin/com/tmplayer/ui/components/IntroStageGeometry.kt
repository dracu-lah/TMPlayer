package com.tmplayer.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.vector.PathParser
import com.tmplayer.ui.components.AppLogo.Figures
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.TileHue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The intro's stage (UR-10, plan "Intro stage spec") as numbers: one fixed picture that morphs
 * between the four pages. Everything is a pure function of the stage position (0 to 3) and the
 * settled page's idle clock, in a 200 by 200 unit box (1 unit = 1 dp on a phone), so the drawing
 * ([IntroStage]), the tests and the design mock (`design/ui-refresh-2026-12-15/intro-stage.js`, the
 * reference implementation) agree frame by frame.
 *
 * Page 1 is the app's own mark ([AppLogo.Figures]); pages 2 to 4 are a chat bubble, a wide screen
 * and a shield in the tile hues, each with a white part on an inner shade. Colours are Oklab triples
 * mixed in OkLCh ([lerpTileColor], D29). Nothing here allocates per frame: [Frame] holds every
 * scratch value and is reused.
 */
object IntroStageGeometry {

    const val PAGES = 4
    const val BOX = 200f
    const val POINTS = 120

    /** The mark is drawn 152 units wide at 24, 24, so [k] maps its 1024 tile into the box. */
    private const val MARK_AT = 24f
    private const val MARK_SIDE = 152f
    private const val K = MARK_SIDE / Figures.SIDE
    private fun mx(v: Float) = MARK_AT + v * K

    /** Where the mark's playhead rests, as drawn: 2/3 along its run. */
    val RESTING: Float = (Figures.PLAYHEAD_X - Figures.RUN_START) / (Figures.RUN_END - Figures.RUN_START)

    // ---- idle loops (rows 8 to 11) ----
    val PERIOD_MS = longArrayOf(5400, 3600, 8400, 3200)
    val PHASE0_MS = longArrayOf(0, 1050, 1400, 600)

    /** The idle starts this long after a page settles (row 12). */
    const val IDLE_DELAY_MS = 300L

    /** The idle stops at the end of a cycle this long after the last touch (D28, WCAG 2.2.2). */
    const val IDLE_FOR_MS = 20_000L

    // ---- the morph's windows (row 4), shares of the swipe, each eased FastOutSlowIn ----
    const val BODY_FROM = 0.10f
    const val BODY_TO = 0.75f
    const val PANEL_FROM = 0.18f
    const val PANEL_TO = 0.85f
    const val PART_FROM = 0.28f
    const val PART_TO = 0.95f
    const val OUT_FROM = 0f
    const val OUT_TO = 0.45f
    const val IN_FROM = 0.50f
    const val IN_TO = 1f
    const val TILT_DEG = 7f

    // ---- the Get started gloss (row 15) ----
    const val GLOSS_FIRST_MS = 1600L
    const val GLOSS_PERIOD_MS = 5600L
    const val GLOSS_PASS_MS = 1100L
    const val GLOSS_BAND = 0.45f
    private val GlossEasing: Easing = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)

    private val InOut: Easing = FastOutSlowInEasing

    // ---- colours (Oklab) ----
    private val WHITE = lab(0xFFFFFFFF)
    private val LOGO_PLATE = lab(Figures.PLATE)
    private val LOGO_SCREEN = lab(Figures.SCREEN)
    private val LOGO_TRACK = lab(Figures.TRACK)
    private val LOGO_FILL = lab(Figures.PROGRESS)
    private val LOGO_INK = lab(Figures.INK)

    /** Pages 2 to 4: Green, Violet, Indigo (D36), and each one's inner shade (Oklab towards black by 0.40). */
    private val HUES = arrayOf(LOGO_PLATE, lab(TileHue.Green.fill), lab(TileHue.Violet.fill), lab(TileHue.Indigo.fill))
    private const val SHADE = 0.40f
    private val SHADES = arrayOf(LOGO_SCREEN, shade(HUES[1]), shade(HUES[2]), shade(HUES[3]))

    /** The body colour of each page, for tests and the reduced motion picture. */
    val bodyColours: List<Color> get() = HUES.map { labToColor(it[0], it[1], it[2]) }

    /** Every colour the stage mixes, for the colour tests. */
    val stageColours: List<Color>
        get() = (HUES.toList() + SHADES.toList() + listOf(WHITE, LOGO_TRACK, LOGO_FILL, LOGO_INK))
            .map { labToColor(it[0], it[1], it[2]) }

    // ---- the four silhouettes, each starting at the top centre, clockwise ----

    /** The mark's plate clipped to [TILE_CORNER], as `AppMark` draws it (D34). */
    internal val TILE_PATH: String = run {
        val e = mx(Figures.PLATE_INSET)
        val far = BOX - e
        val r = TILE_CORNER * MARK_SIDE
        val c = MARK_AT + r
        // Where the clip's arc meets the plate's straight edge.
        val meet = c - sqrt(r * r - (c - e) * (c - e))
        val back = BOX - meet
        "M100 $e H$back A$r $r 0 0 1 $far $meet V$back A$r $r 0 0 1 $back $far H$meet " +
            "A$r $r 0 0 1 $e $back V$meet A$r $r 0 0 1 $meet $e Z"
    }
    private const val BUBBLE_PATH =
        "M100 38 H144 A30 30 0 0 1 174 68 V116 A30 30 0 0 1 144 146 H80 C68 146 56 156 38 168 C30 160 26 148 26 128 V68 A30 30 0 0 1 56 38 Z"
    private const val SCREEN_PATH = "M100 50 H160 A24 24 0 0 1 184 74 V126 A24 24 0 0 1 160 150 H40 A24 24 0 0 1 16 126 V74 A24 24 0 0 1 40 50 Z"
    private const val SHIELD_PATH = "M100 28 H140 Q164 28 164 52 V96 C164 134 138 160 100 176 C62 160 36 134 36 96 V52 Q36 28 60 28 Z"

    /** Each silhouette sampled once by arc length to [POINTS] points, x and y interleaved. */
    val silhouettes: Array<FloatArray> by lazy {
        arrayOf(sample(TILE_PATH), sample(BUBBLE_PATH), sample(SCREEN_PATH), sample(SHIELD_PATH))
    }

    private fun sample(data: String): FloatArray {
        val path = PathParser().parsePathString(data).toPath()
        val measure = PathMeasure()
        measure.setPath(path, false)
        val length = measure.length
        val out = FloatArray(2 * POINTS)
        for (i in 0 until POINTS) {
            val at = measure.getPosition(i * length / POINTS)
            out[2 * i] = at.x
            out[2 * i + 1] = at.y
        }
        return out
    }

    // ---- idle (rows 8 to 11) ----

    /** [page]'s loop at [cycleMs] (any value, taken modulo its period) into [out]. */
    fun idle(page: Int, cycleMs: Long, out: IdleParams): IdleParams {
        val n = page.coerceIn(0, PAGES - 1)
        val period = PERIOD_MS[n]
        val t = (((cycleMs % period) + period) % period).toFloat()
        out.reset()
        when (n) {
            0 -> {
                val p = RESTING
                when {
                    t < 1667f -> out.p = p + (1f - p) * (t / 1667f)
                    t < 1867f -> { out.p = 1f; out.ka = 1f - Motion.Accelerate.transform((t - 1667f) / 200f) }
                    t < 2067f -> { out.p = 0f; out.ka = Motion.Decelerate.transform((t - 1867f) / 200f) }
                    else -> out.p = p * min(1f, (t - 2067f) / 3333f)
                }
            }
            1 -> when {
                t < 3000f -> { out.pp = t / 3000f; out.pb = chunk(t) }
                t < 3200f -> { out.pp = 1f; out.pb = 1f; out.ka = 1f - Motion.Accelerate.transform((t - 3000f) / 200f) }
                t < 3400f -> { out.pp = 0f; out.pb = 0f; out.ka = Motion.Decelerate.transform((t - 3200f) / 200f) }
                else -> { out.pp = 0f; out.pb = 0f }
            }
            2 -> {
                val beat = floor(t / 2800f)
                val state = beat.toInt() % 3
                val u = t - 2800f * beat
                out.w1 = SUB_W1[state]
                out.w2 = SUB_W2[state]
                out.b1 = CHIP_B1[state]
                out.b2 = CHIP_B2[state]
                if (u < 180f) out.la = Motion.Decelerate.transform(u / 180f)
                if (u > 2680f) out.la = 1f - Motion.Accelerate.transform((u - 2680f) / 120f)
                if (u < 150f) out.sy = Motion.Decelerate.transform(u / 150f)
                if (u > 2650f) out.sy = 1f - Motion.Accelerate.transform((u - 2650f) / 150f)
            }
            else -> when {
                t < 1200f -> out.k = InOut.transform(t / 1200f)
                t < 1500f -> { out.k = 1f; out.pulse = 1f + 0.08f * sin(PI.toFloat() * Motion.Standard.transform((t - 1200f) / 300f)) }
                t < 2400f -> out.k = 1f
                t < 2600f -> { out.k = 1f; out.ka = 1f - Motion.Accelerate.transform((t - 2400f) / 200f) }
                t < 2800f -> { out.k = 0f; out.ka = Motion.Decelerate.transform((t - 2600f) / 200f) }
                else -> out.k = 0f
            }
        }
        return out
    }

    /** Page 2's buffer: +0.25 every 400 ms, each step 200 ms Decelerate, full at 1800 ms. */
    private fun chunk(u: Float): Float {
        val step = floor(u / 400f).toInt()
        val done = min(4, step)
        val part = if (step < 4) Motion.Decelerate.transform(stageClamp((u - 400f * step) / 200f)) else 0f
        return min(1f, 0.25f * done + 0.25f * part)
    }

    private val SUB_W1 = floatArrayOf(104f, 120f, 84f)
    private val SUB_W2 = floatArrayOf(64f, 84f, 108f)
    private val CHIP_B1 = floatArrayOf(16f, 11f, 14f)
    private val CHIP_B2 = floatArrayOf(10f, 16f, 7f)

    /** [page]'s base pose's parameters: its loop at its own start ([PHASE0_MS]). */
    fun base(page: Int, out: IdleParams): IdleParams = idle(page, PHASE0_MS[page.coerceIn(0, PAGES - 1)], out)

    /**
     * Row 12: the settled [page]'s idle clock at [now] (all on one clock, in ms), or -1 for its base
     * pose. It starts [IDLE_DELAY_MS] after [settledAt] and rests on the base pose at the end of the
     * cycle that runs past [IDLE_FOR_MS] after [lastTouch].
     */
    fun idleClock(page: Int, now: Long, settledAt: Long, lastTouch: Long): Long {
        val n = page.coerceIn(0, PAGES - 1)
        val run = now - settledAt - IDLE_DELAY_MS
        if (run <= 0) return -1
        val period = PERIOD_MS[n]
        val stopAfter = max(0L, lastTouch + IDLE_FOR_MS - settledAt - IDLE_DELAY_MS)
        val cycles = ceil(stopAfter.toDouble() / period).toLong()
        if (run >= cycles * period) return -1
        return PHASE0_MS[n] + run
    }

    /**
     * Row 15: the gloss band's left edge at gloss time [ms], in band widths (-1 just off the pill's
     * start, 2.22 just off its end), or NaN when no pass is running. No pass starts after [stopAt].
     */
    fun glossAt(ms: Long, stopAt: Long): Float {
        if (ms < GLOSS_FIRST_MS) return Float.NaN
        val since = ms - GLOSS_FIRST_MS
        val pass = since / GLOSS_PERIOD_MS
        val start = GLOSS_FIRST_MS + pass * GLOSS_PERIOD_MS
        if (start > stopAt) return Float.NaN
        val u = since - pass * GLOSS_PERIOD_MS
        if (u >= GLOSS_PASS_MS) return Float.NaN
        return -1f + 3.22f * GlossEasing.transform(u.toFloat() / GLOSS_PASS_MS)
    }

    // ---- poses (row 3) ----

    /**
     * [page]'s pose for the loop values [q] into [out]. With [rtl], page 3's chip and page 4's link
     * run from the end (row 22); the media bars of pages 1 and 2 stay left to right.
     */
    fun pose(page: Int, q: IdleParams, rtl: Boolean, out: StagePose): StagePose {
        val n = page.coerceIn(0, PAGES - 1)
        val hue = HUES[n]
        val dark = SHADES[n]
        silhouettes[n].copyInto(out.body)
        hue.copyInto(out.bodyCol)
        out.chip.set(134f, 72f, 28f, 18f, 6f, 0f, WHITE)
        out.chip.sy = 1f
        out.chip.b1 = 16f
        out.chip.b2 = 10f
        dark.copyInto(out.chip.bcol)
        out.discA.set(60f, 98f, 15f, 0f, WHITE)
        out.discB.set(140f, 98f, 15f, 0f, WHITE)
        dark.copyInto(out.discB.gcol)
        when (n) {
            0 -> {
                val h = Figures.BAR_HEIGHT * K
                val x = mx(Figures.RUN_START) + (Figures.RUN_END - Figures.RUN_START) * K * q.p
                val barX = mx(Figures.BAR_START)
                val barY = mx(Figures.BAR_TOP)
                out.panel.set(
                    mx(Figures.SCREEN_LEFT), mx(Figures.SCREEN_TOP),
                    (Figures.SCREEN_RIGHT - Figures.SCREEN_LEFT) * K, (Figures.SCREEN_BOTTOM - Figures.SCREEN_TOP) * K,
                    Figures.SCREEN_RADIUS * K, 1f, LOGO_SCREEN,
                )
                out.play.set(
                    mx(Figures.PLAY_LEFT), mx((Figures.PLAY_TOP + Figures.PLAY_BOTTOM) / 2f),
                    (Figures.PLAY_TIP - Figures.PLAY_LEFT) * K, (Figures.PLAY_BOTTOM - Figures.PLAY_TOP) * K,
                    Figures.PLAY_JOIN * K, 1f, LOGO_INK,
                )
                out.track.set(barX, barY, (Figures.BAR_END - Figures.BAR_START) * K, h, h / 2f, 1f, LOGO_TRACK)
                out.buf.set(barX, barY, h, h, h / 2f, 0f, WHITE, 0.5f)
                out.fill.set(barX, barY, max(h, x + h - barX), h, h / 2f, q.ka, LOGO_FILL)
                out.knob.set(x, mx(Figures.PLAYHEAD_Y), Figures.PLAYHEAD_RADIUS * K, q.ka, LOGO_INK)
            }
            1 -> {
                val xp = 42f + 116f * q.pp
                out.panel.set(42f, 52f, 116f, 62f, 14f, 1f, dark)
                out.play.set(90.92f, 83f, 24f, 24f, 1.44f, 1f, WHITE)
                out.track.set(42f, 124f, 116f, 8f, 4f, 1f, dark)
                out.buf.set(42f, 124f, max(8f, 116f * q.pb), 8f, 4f, q.ka, WHITE, 0.5f)
                out.fill.set(42f, 124f, max(8f, xp - 42f), 8f, 4f, q.ka, WHITE)
                out.knob.set(xp, 128f, 7f, q.ka, WHITE)
            }
            2 -> {
                out.panel.set(28f, 62f, 144f, 76f, 12f, 1f, dark)
                out.play.set(93.44f, 90f, 18f, 18f, 1.08f, 0f, WHITE)
                out.track.set(52f, 108f, 96f, 10f, 5f, 0f, dark)
                out.fill.set(100f - q.w1 / 2f, 106f, q.w1, 10f, 5f, q.la, WHITE)
                out.buf.set(100f - q.w2 / 2f, 121f, q.w2, 10f, 5f, q.la, WHITE, 1f)
                out.knob.set(148f, 111f, 5f, 0f, WHITE)
                out.chip.set(130f, 72f, 30f, 20f, 6f, 1f, WHITE)
                out.chip.sy = q.sy
                out.chip.b1 = q.b1
                out.chip.b2 = q.b2
            }
            else -> {
                val xk = 80f + 40f * q.k
                out.panel.set(64f, 94f, 72f, 8f, 4f, 0f, dark)
                out.play.set(55.96f, 98f, 12f, 12f, 0.72f, 1f, dark)
                out.track.set(60f, 94f, 80f, 8f, 4f, 1f, dark)
                out.buf.set(60f, 94f, 8f, 8f, 4f, 0f, WHITE, 0.5f)
                out.fill.set(60f, 94f, xk - 60f, 8f, 4f, q.ka, WHITE)
                out.knob.set(xk, 98f, 6f, q.ka, WHITE)
                out.discA.a = 1f
                out.discB.a = 1f
                out.discB.s = q.pulse
                if (rtl) {
                    // The link runs from the end: your videos at the end, you at the start.
                    out.fill.x = BOX - out.fill.x - out.fill.w
                    out.knob.cx = BOX - out.knob.cx
                    out.play.x0 = BOX - out.discA.cx - (out.discA.cx - out.play.x0)
                }
            }
        }
        if (rtl) {
            out.chip.x = BOX - out.chip.x - out.chip.w
            out.discA.cx = BOX - out.discA.cx
            out.discB.cx = BOX - out.discB.cx
        }
        return out
    }

    // ---- the morph (row 4) ----

    /**
     * [a] and [b] mixed at share [f] of the swipe into [out]: the body leads, the panel follows, the
     * small parts land last; a part that leaves fades in the first 45 %, one that arrives grows from
     * 0.6 in the last half. [sign] is +1 forward, -1 back (and mirrored in RTL) for the tilt.
     */
    fun mix(a: StagePose, b: StagePose, f: Float, sign: Float, out: StagePose): StagePose {
        val tb = InOut.transform(window(f, BODY_FROM, BODY_TO))
        val tp = InOut.transform(window(f, PANEL_FROM, PANEL_TO))
        val ti = InOut.transform(window(f, PART_FROM, PART_TO))
        for (i in 0 until 2 * POINTS) out.body[i] = stageLerp(a.body[i], b.body[i], tb)
        lerpLab(a.bodyCol, b.bodyCol, tb, out.bodyCol)
        out.panel.mix(a.panel, b.panel, tp, f)
        out.track.mix(a.track, b.track, ti, f)
        out.buf.mix(a.buf, b.buf, ti, f)
        out.fill.mix(a.fill, b.fill, ti, f)
        out.chip.mix(a.chip, b.chip, ti, f)
        out.knob.mix(a.knob, b.knob, ti, f)
        out.discA.mix(a.discA, b.discA, ti, f)
        out.discB.mix(a.discB, b.discB, ti, f)
        out.play.mix(a.play, b.play, ti, f)
        out.tilt = sign * TILT_DEG * sin(PI.toFloat() * tb)
        return out
    }

    /** An element's opacity across a morph: leaving over [OUT_FROM]..[OUT_TO], arriving over [IN_FROM]..[IN_TO]. */
    internal fun fade(a: Float, b: Float, f: Float): Float {
        val t = if (a > b) InOut.transform(window(f, OUT_FROM, OUT_TO)) else InOut.transform(window(f, IN_FROM, IN_TO))
        return stageLerp(a, b, t)
    }

    /** A part that appears or goes grows from (or shrinks to) 0.6 with its opacity. */
    internal fun pop(a: Float, b: Float, alpha: Float): Float {
        val top = max(a, b)
        return if (min(a, b) == 0f && top > 0f) 0.6f + 0.4f * (alpha / top) else 1f
    }

    internal fun window(f: Float, from: Float, to: Float): Float = stageClamp((f - from) / (to - from))

    /** A whole frame: reusable scratch for [build], one per drawing. */
    class Frame {
        val out = StagePose()
        private val a = StagePose()
        private val b = StagePose()
        private val qBase = IdleParams()
        private val qIdle = IdleParams()

        /**
         * The frame at stage [position] (clamped to 0..3; NaN reads as 0). The [settled] page runs
         * its loop at [idleMs] (-1: its base pose), weighted 1 at rest and 0 from a quarter swipe away.
         */
        fun build(position: Float, settled: Int, idleMs: Long, sign: Float, rtl: Boolean): StagePose {
            val p = clampPosition(position)
            val i = min(PAGES - 2, floor(p).toInt())
            val f = p - i
            when {
                f < 1e-4f -> still(at(i, p, settled, idleMs, rtl, out))
                f > 1f - 1e-4f -> still(at(i + 1, p, settled, idleMs, rtl, out))
                else -> mix(at(i, p, settled, idleMs, rtl, a), at(i + 1, p, settled, idleMs, rtl, b), f, sign, out)
            }
            return out
        }

        private fun at(n: Int, p: Float, settled: Int, idleMs: Long, rtl: Boolean, dst: StagePose): StagePose {
            base(n, qBase)
            val w = if (n == settled && idleMs >= 0) max(0f, 1f - 4f * abs(p - n)) else 0f
            if (w > 0f) qBase.mixWith(idle(n, idleMs, qIdle), w)
            return pose(n, qBase, rtl, dst)
        }

        private fun still(pose: StagePose) {
            pose.tilt = 0f
            pose.resetPops()
        }
    }

    /** A stage position held to 0..3; NaN reads as the first page. */
    fun clampPosition(position: Float): Float = if (position.isNaN()) 0f else position.coerceIn(0f, (PAGES - 1).toFloat())

    // ---- colour (D29) ----

    /**
     * [a] to [b] at [t] in OkLCh: L and C linear; the hue takes the shorter arc unless a whole degree
     * strictly inside it lies in the pink band (above 330 or below 20), then the other arc; an end with
     * C under 0.02 takes the other end's hue. Compose's own `stageLerp(Color)` is Oklab, which goes grey half
     * way between far apart hues.
     */
    fun lerpTileColor(a: Color, b: Color, t: Float): Color {
        val x = FloatArray(3)
        val y = FloatArray(3)
        toLab(a, x)
        toLab(b, y)
        val o = FloatArray(3)
        lerpLab(x, y, t, o)
        return labToColor(o[0], o[1], o[2])
    }

    /** [lerpTileColor] on Oklab triples, writing [out]; allocation free. */
    fun lerpLab(a: FloatArray, b: FloatArray, t: Float, out: FloatArray) {
        val c1 = hypot(a[1], a[2])
        val c2 = hypot(b[1], b[2])
        var h1 = atan2(a[2], a[1]) * DEG
        var h2 = atan2(b[2], b[1]) * DEG
        if (c1 < NEUTRAL_C) h1 = h2
        if (c2 < NEUTRAL_C) h2 = h1
        var d = h2 - h1
        if (d > 180f) d -= 360f
        if (d <= -180f) d += 360f
        if (d != 0f && !arcAvoidsPink(h1, d)) d = if (d > 0f) d - 360f else d + 360f
        val c = stageLerp(c1, c2, t)
        val h = (h1 + d * t) / DEG
        out[0] = stageLerp(a[0], b[0], t)
        out[1] = c * cos(h)
        out[2] = c * sin(h)
    }

    /** The hue (degrees, 0 to 360) and chroma of an Oklab triple, for the colour tests. */
    internal fun hueOf(lab: FloatArray): Float = ((atan2(lab[2], lab[1]) * DEG) % 360f + 360f) % 360f
    internal fun chromaOf(lab: FloatArray): Float = hypot(lab[1], lab[2])

    internal fun inPink(deg: Float): Boolean {
        val h = ((deg % 360f) + 360f) % 360f
        return h > PINK_FROM || h < PINK_TO
    }

    private fun arcAvoidsPink(h1: Float, d: Float): Boolean {
        val step = sign(d)
        var k = 1
        while (k < abs(d)) {
            if (inPink(h1 + step * k)) return false
            k++
        }
        return true
    }

    private const val NEUTRAL_C = 0.02f
    private const val PINK_FROM = 330f
    private const val PINK_TO = 20f
    private val DEG = (180.0 / PI).toFloat()

    internal fun lab(argb: Long): FloatArray = lab(Color(argb))

    internal fun lab(color: Color): FloatArray = FloatArray(3).also { toLab(color, it) }

    private fun shade(c: FloatArray): FloatArray = floatArrayOf(c[0] * (1f - SHADE), c[1] * (1f - SHADE), c[2] * (1f - SHADE))

    /** sRGB [color] to Oklab in [out]. */
    fun toLab(color: Color, out: FloatArray) {
        val r = linear(color.red)
        val g = linear(color.green)
        val b = linear(color.blue)
        val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
        val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
        val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
        out[0] = 0.2104542553f * l + 0.793617785f * m - 0.0040720468f * s
        out[1] = 1.9779984951f * l - 2.428592205f * m + 0.4505937099f * s
        out[2] = 0.0259040371f * l + 0.7827717662f * m - 0.808675766f * s
    }

    /** An Oklab triple back to an sRGB colour, clipped to the gamut; allocation free. */
    fun labToColor(lightness: Float, a: Float, b: Float, alpha: Float = 1f): Color {
        val l = cube(lightness + 0.3963377774f * a + 0.2158037573f * b)
        val m = cube(lightness - 0.1055613458f * a - 0.0638541728f * b)
        val s = cube(lightness - 0.0894841775f * a - 1.291485548f * b)
        val r = 4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s
        val g = -1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s
        val bl = -0.0041960863f * l - 0.7034186147f * m + 1.707614701f * s
        return Color(stageClamp(gamma(r)), stageClamp(gamma(g)), stageClamp(gamma(bl)), alpha.coerceIn(0f, 1f))
    }

    private fun cube(x: Float) = x * x * x
    private fun linear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
    private fun gamma(c: Float): Float = if (c <= 0.0031308f) 12.92f * c else 1.055f * c.coerceAtLeast(0f).pow(1f / 2.4f) - 0.055f
}

internal fun stageClamp(x: Float): Float = if (x.isNaN()) 0f else x.coerceIn(0f, 1f)
internal fun stageLerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/** The idle loops' numbers (rows 8 to 11); each page reads its own, the rest stay at rest. */
class IdleParams {
    /** Page 1: the playhead along the mark's run, and the fill and playhead's opacity. */
    var p = 0f
    var ka = 1f

    /** Page 2: the playhead and the buffer. */
    var pp = 0f
    var pb = 0f

    /** Page 3: the two subtitle lines' widths, the chip's two bars, the lines' opacity, the chip's flip. */
    var w1 = 104f
    var w2 = 64f
    var b1 = 16f
    var b2 = 10f
    var la = 1f
    var sy = 1f

    /** Page 4: the link's knob and the end disc's pulse. */
    var k = 0f
    var pulse = 1f

    fun reset() {
        p = 0f; ka = 1f; pp = 0f; pb = 0f
        w1 = 104f; w2 = 64f; b1 = 16f; b2 = 10f; la = 1f; sy = 1f
        k = 0f; pulse = 1f
    }

    /** This (the base) moved towards [o] by [w]. */
    fun mixWith(o: IdleParams, w: Float) {
        p = stageLerp(p, o.p, w); ka = stageLerp(ka, o.ka, w); pp = stageLerp(pp, o.pp, w); pb = stageLerp(pb, o.pb, w)
        w1 = stageLerp(w1, o.w1, w); w2 = stageLerp(w2, o.w2, w); b1 = stageLerp(b1, o.b1, w); b2 = stageLerp(b2, o.b2, w)
        la = stageLerp(la, o.la, w); sy = stageLerp(sy, o.sy, w); k = stageLerp(k, o.k, w); pulse = stageLerp(pulse, o.pulse, w)
    }
}

/** A rounded rectangle of the stage: place, size, corner, opacity ([a] times [op]), pop scale and Oklab colour. */
class StageRect {
    var x = 0f; var y = 0f; var w = 0f; var h = 0f; var r = 0f
    var a = 0f; var op = 1f; var pop = 1f
    val col = FloatArray(3)

    /** Page 3's chip only: its flip and its two bars (and their colour). */
    var sy = 1f; var b1 = 16f; var b2 = 10f
    val bcol = FloatArray(3)

    internal fun set(x: Float, y: Float, w: Float, h: Float, r: Float, a: Float, col: FloatArray, op: Float = 1f) {
        this.x = x; this.y = y; this.w = w; this.h = h; this.r = r; this.a = a; this.op = op; pop = 1f
        col.copyInto(this.col)
    }

    internal fun mix(s: StageRect, e: StageRect, t: Float, f: Float) {
        x = stageLerp(s.x, e.x, t); y = stageLerp(s.y, e.y, t); w = stageLerp(s.w, e.w, t); h = stageLerp(s.h, e.h, t); r = stageLerp(s.r, e.r, t)
        op = stageLerp(s.op, e.op, t); sy = stageLerp(s.sy, e.sy, t); b1 = stageLerp(s.b1, e.b1, t); b2 = stageLerp(s.b2, e.b2, t)
        IntroStageGeometry.lerpLab(s.col, e.col, t, col)
        IntroStageGeometry.lerpLab(s.bcol, e.bcol, t, bcol)
        a = IntroStageGeometry.fade(s.a, e.a, f)
        pop = IntroStageGeometry.pop(s.a, e.a, a)
    }
}

/** A disc of the stage (the playhead, page 4's two ends); [s] is its own pulse, [gcol] the glyph's colour on it. */
class StageDisc {
    var cx = 0f; var cy = 0f; var r = 0f; var a = 0f; var s = 1f; var pop = 1f
    val col = FloatArray(3)
    val gcol = FloatArray(3)

    internal fun set(cx: Float, cy: Float, r: Float, a: Float, col: FloatArray) {
        this.cx = cx; this.cy = cy; this.r = r; this.a = a; s = 1f; pop = 1f
        col.copyInto(this.col)
    }

    internal fun mix(st: StageDisc, e: StageDisc, t: Float, f: Float) {
        cx = stageLerp(st.cx, e.cx, t); cy = stageLerp(st.cy, e.cy, t); r = stageLerp(st.r, e.r, t); s = stageLerp(st.s, e.s, t)
        IntroStageGeometry.lerpLab(st.col, e.col, t, col)
        IntroStageGeometry.lerpLab(st.gcol, e.gcol, t, gcol)
        a = IntroStageGeometry.fade(st.a, e.a, f)
        pop = IntroStageGeometry.pop(st.a, e.a, a)
    }
}

/** The play triangle: its left edge, centre line, width, height and round join radius. */
class StagePlay {
    var x0 = 0f; var yc = 0f; var w = 0f; var h = 0f; var rr = 0f; var a = 0f; var pop = 1f
    val col = FloatArray(3)

    internal fun set(x0: Float, yc: Float, w: Float, h: Float, rr: Float, a: Float, col: FloatArray) {
        this.x0 = x0; this.yc = yc; this.w = w; this.h = h; this.rr = rr; this.a = a; pop = 1f
        col.copyInto(this.col)
    }

    internal fun mix(s: StagePlay, e: StagePlay, t: Float, f: Float) {
        x0 = stageLerp(s.x0, e.x0, t); yc = stageLerp(s.yc, e.yc, t); w = stageLerp(s.w, e.w, t); h = stageLerp(s.h, e.h, t); rr = stageLerp(s.rr, e.rr, t)
        IntroStageGeometry.lerpLab(s.col, e.col, t, col)
        a = IntroStageGeometry.fade(s.a, e.a, f)
        pop = IntroStageGeometry.pop(s.a, e.a, a)
    }
}

/** One frame of the stage: the body outline and colour, every part, and the tilt in degrees. */
class StagePose {
    val body = FloatArray(2 * IntroStageGeometry.POINTS)
    val bodyCol = FloatArray(3)
    val panel = StageRect()
    val track = StageRect()
    val buf = StageRect()
    val fill = StageRect()
    val chip = StageRect()
    val knob = StageDisc()
    val discA = StageDisc()
    val discB = StageDisc()
    val play = StagePlay()
    var tilt = 0f

    internal fun resetPops() {
        panel.pop = 1f; track.pop = 1f; buf.pop = 1f; fill.pop = 1f; chip.pop = 1f
        knob.pop = 1f; discA.pop = 1f; discB.pop = 1f; play.pop = 1f
    }
}
