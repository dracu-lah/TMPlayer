package com.tmplayer.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.tmplayer.data.StorageChart
import com.tmplayer.data.StorageChart.Part
import com.tmplayer.ui.i18n.LocalStrings
import com.tmplayer.ui.theme.LocalDarkTheme
import com.tmplayer.ui.theme.Motion
import com.tmplayer.ui.theme.SettingsHues
import com.tmplayer.ui.theme.Tone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * What the device holds, as a ring: the phone, the television and the desktop draw the same one,
 * small beside "TMPlayer uses" at the top of the Downloads page and large in Storage use
 * ([StorageUsage]).
 *
 * TMPlayer's own parts take their hue from the settings palette ([storagePartColor]); the device's
 * other apps and its free space are quiet greys, so what TMPlayer can give back stands out. The
 * large ring shows [appOnly] parts and dims the parts in [dim] to 30 per cent (the unticked ones).
 *
 * Motion (motion.md): the slices sweep in once, when the ring first has figures, 300 ms each on
 * the decelerate curve and 30 ms apart; a later change moves the slice angles 300 ms on the
 * standard curve and never sweeps again; a tick fades a slice in [Motion.Fast]. Nothing bounces.
 * Where motion is not allowed (Reduce motion, system animations off, a low-end device, the
 * television) the ring is simply there and every change lands at once.
 */
@Composable
internal fun StorageRing(
    figures: StorageChart.Figures,
    measured: Boolean,
    size: Dp,
    modifier: Modifier = Modifier,
    appOnly: Boolean = false,
    dim: Set<Part> = emptySet(),
    style: RingStyle = RingStyle.Small,
) {
    val s = LocalStrings.current
    // The big donut answers to the television too (no sweep there); the small Downloads ring keeps its old rule.
    val big = style.width != null
    val storageMotion = rememberStorageMotion()
    val lessMotion = rememberLessMotion()
    val allowed = if (big) storageMotion else !lessMotion
    val target = remember(figures, appOnly) {
        if (appOnly) StorageChart.appSlices(figures) else StorageChart.slices(figures)
    }
    val total = SWEEP_MS + STAGGER_MS * (target.size - 1).coerceAtLeast(0)
    // Swept in once, the first time there is something to draw, and never again on a refresh:
    // figures moving under a ring that redraws itself from nothing would read as a reload.
    val clock = remember { Animatable(0f) }
    var entered by remember { mutableStateOf(false) }
    // The slices as they were before the last change, and what they were heading for, so a change
    // that lands mid-move starts from where the eye already is.
    var from by remember { mutableStateOf(target) }
    var heading by remember { mutableStateOf(target) }
    val morph = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (target.isEmpty()) {
            from = target
            heading = target
            return@LaunchedEffect
        }
        if (!entered) {
            from = target
            heading = target
            entered = true
            if (allowed) clock.animateTo(total.toFloat(), tween(total, easing = LinearEasing)) else clock.snapTo(total.toFloat())
            return@LaunchedEffect
        }
        from = lerpSlices(from, heading, morph.value)
        heading = target
        if (allowed) {
            morph.snapTo(0f)
            morph.animateTo(1f, tween(Motion.Slow, easing = Motion.Standard))
        } else {
            morph.snapTo(1f)
        }
    }
    val colours = Part.entries.associateWith { storagePartColor(it) }
    val alphas = Part.entries.associateWith {
        animateFloatAsState(
            if (it in dim) DIMMED else 1f,
            if (allowed) tween(Motion.Fast, easing = Motion.Standard) else snap(),
            label = "slice",
        )
    }
    val track = Tone.surfaceHigh
    // A dimmed slice is blended into the page, not drawn see-through: its fill and its rounded stroke overlap.
    val ground = Tone.background
    val description = s.downloadsChartCentreDescription(
        size = s.formatter.bytes(figures.app),
        total = s.formatter.bytes(figures.whole),
    )
    Canvas(modifier.size(size).semantics { contentDescription = description }) {
        val outer = this.size.minDimension / 2f
        val ringInner = style.width?.let { outer - it.toPx().coerceIn(0f, outer) } ?: (outer * SMALL_HOLE)
        if (target.isEmpty() || !measured) {
            drawSegment(0f, 360f, ringInner, outer, 0f, 0f, track)
            return@Canvas
        }
        val ms = if (entered) clock.value else 0f
        val gap = style.gap.toPx()
        val corner = style.corner.toPx()
        val progress = target.indices.map { i -> Motion.Decelerate.transform(((ms - STAGGER_MS * i) / SWEEP_MS).coerceIn(0f, 1f)) }
        // The track is under the sweep and fades out as the last slice lands, so the ring is never
        // a blank space, not even on the first frame.
        val rest = 1f - (progress.minOrNull() ?: 1f)
        if (rest > 0f) drawSegment(0f, 360f, ringInner, outer, 0f, 0f, track.copy(alpha = track.alpha * rest))
        val slices = lerpSlices(from, heading, morph.value)
        for ((i, slice) in slices.withIndex()) {
            val p = progress.getOrElse(i) { 1f }
            drawSegment(
                startDeg = slice.startDeg,
                sweepDeg = slice.sweepDeg * p,
                rIn = ringInner,
                rOut = outer,
                gapPx = if (slices.size > 1) gap else 0f,
                cornerPx = corner,
                colour = lerp(ground, colours.getValue(slice.part), alphas.getValue(slice.part).value),
            )
        }
    }
}

/** How a ring is cut: the width of its band and of the gaps and corners between and on its slices. */
internal class RingStyle(val width: Dp?, val gap: Dp, val corner: Dp) {
    companion object {
        /** The small ring on the Downloads page: its hole is 58 per cent of the width, so the band keeps slices visible. */
        val Small = RingStyle(width = null, gap = Dp(1.5f), corner = Dp(2f))

        /** The large donut of Storage use: a 28 dp band, 2 dp gaps, 4 dp corners (UR-D0 final specs). */
        val Large = RingStyle(width = Dp(28f), gap = Dp(2f), corner = Dp(4f))
    }
}

private fun lerpSlices(from: List<StorageChart.Slice>, to: List<StorageChart.Slice>, t: Float): List<StorageChart.Slice> {
    if (t >= 1f || from.isEmpty()) return to
    return to.map { slice ->
        val before = from.firstOrNull { it.part == slice.part }
        slice.copy(
            startDeg = lerpFloat(before?.startDeg ?: slice.startDeg, slice.startDeg, t),
            sweepDeg = lerpFloat(before?.sweepDeg ?: 0f, slice.sweepDeg, t),
        )
    }
}

private fun lerpFloat(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * The colour of [part]: TMPlayer's five parts take their hue from the settings palette
 * ([SettingsHues.Storage], the same in light and dark, D5), so the Downloads page's small ring and
 * Storage use's donut never disagree; the device's other apps and its free space are greys.
 */
@Composable
fun storagePartColor(part: Part): Color {
    val cs = MaterialTheme.colorScheme
    val ground = Tone.surface
    val dark = LocalDarkTheme.current
    return when (part) {
        Part.Downloads -> SettingsHues.Storage.Downloads.fill
        Part.Unfinished -> SettingsHues.Storage.Unfinished.fill
        Part.Recent -> SettingsHues.Storage.RecentlyPlayed.fill
        Part.Unmatched -> SettingsHues.Storage.Unmatched.fill
        Part.Pictures -> SettingsHues.Storage.Pictures.fill
        Part.OtherApps -> if (dark) lerp(cs.outline, ground, 0.55f) else cs.outlineVariant
        Part.Free -> cs.surfaceContainerHighest
    }
}

/** The name of [part], as the review lists it and a screen reader says it. */
@Composable
fun storagePartName(part: Part): String {
    val s = LocalStrings.current
    return when (part) {
        Part.Downloads -> s.downloadsPartDownloads
        Part.Unfinished -> s.downloadsPartUnfinished
        Part.Recent -> s.downloadsPartRecent
        Part.Unmatched -> s.downloadsPartUnmatched
        Part.Pictures -> s.downloadsPartPictures
        Part.OtherApps -> s.downloadsPartOtherApps
        Part.Free -> s.downloadsPartFree
    }
}

/**
 * One slice: an annular sector with softly rounded corners and a gap either side.
 *
 * Built inset by [cornerPx] and then stroked [cornerPx] wide with round joins in its own colour,
 * which brings it back out to its true edges with every corner rounded, on Android and Skia
 * alike. A slice too narrow for its corners gives them up rather than vanishing.
 */
private fun DrawScope.drawSegment(
    startDeg: Float,
    sweepDeg: Float,
    rIn: Float,
    rOut: Float,
    gapPx: Float,
    cornerPx: Float,
    colour: Color,
) {
    if (sweepDeg <= 0f || rOut <= rIn) return
    val centre = Offset(size.width / 2f, size.height / 2f)
    if (sweepDeg >= 359.99f && gapPx == 0f) {
        val mid = (rIn + rOut) / 2f
        drawCircle(colour, radius = mid, center = centre, style = Stroke(width = rOut - rIn))
        return
    }
    val sweepRad = sweepDeg * PI.toFloat() / 180f
    var c = min(cornerPx, (rOut - rIn) * 0.3f)
    fun span(r: Float, corner: Float): Float = sweepRad - 2f * (gapPx / 2f + corner) / r
    if (span(rIn + c, c) <= 0f) c = 0f
    val ri = rIn + c
    val ro = rOut - c
    val innerSpan = span(ri, c).coerceAtLeast(0f)
    val outerSpan = span(ro, c)
    if (outerSpan <= 0f) return
    val startRad = startDeg * PI.toFloat() / 180f
    val o0 = startRad + (sweepRad - outerSpan) / 2f
    val i1 = startRad + sweepRad - (sweepRad - innerSpan) / 2f
    fun at(r: Float, a: Float) = Offset(centre.x + r * sin(a), centre.y - r * cos(a))
    // Compose measures arcs from three o'clock; the chart measures from twelve.
    fun composeDeg(a: Float) = a * 180f / PI.toFloat() - 90f
    val path = Path().apply {
        val first = at(ro, o0)
        moveTo(first.x, first.y)
        arcTo(Rect(centre, ro), composeDeg(o0), outerSpan * 180f / PI.toFloat(), false)
        val back = at(ri, i1)
        lineTo(back.x, back.y)
        arcTo(Rect(centre, ri), composeDeg(i1), -innerSpan * 180f / PI.toFloat(), false)
        close()
    }
    drawPath(path, colour)
    if (c > 0f) drawPath(path, colour, style = Stroke(width = 2f * c, join = StrokeJoin.Round))
}

/** How long one slice takes to sweep in, and how long after the one before it the next starts. */
private const val SWEEP_MS = Motion.Slow
private const val STAGGER_MS = 30

/** How much of the small ring's width is hole. */
private const val SMALL_HOLE = 0.58f

/** The alpha of a slice whose part is not ticked. */
private const val DIMMED = 0.3f
