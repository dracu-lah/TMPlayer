package com.tmplayer.data

/** Where a frame's time goes, as FrameMetrics splits it; [key] names it in the JSON and the table. */
enum class FrameStage(val key: String) {
    /** Waiting for the main thread to get to the frame. */
    Delay("delay"),
    Input("input"),
    /** Animations, and with them Compose's recomposition. */
    Animation("anim"),
    Layout("layout"),
    Draw("draw"),
    Sync("sync"),
    Command("command"),
    Swap("swap"),
    Gpu("gpu"),
}

/** What a screen came to beyond its frame times. A 0 means none, or not measured here. */
data class ScreenExtras(
    /** Time past the frames' deadlines for every second of motion: the figure screens are ranked by. */
    val hitchMsPerS: Double = 0.0,
    val motionMs: Long = 0,
    /** Vsyncs that went by while a frame was late. */
    val missed: Long = 0,
    /** The longest wait from one frame to the next while the screen was moving. */
    val longestGapMs: Double = 0.0,
    /** Frames over [ScreenTally.FROZEN_MS]. */
    val frozen: Int = 0,
    /** Each stage's average over the slow frames, for the stages the device reports. */
    val slowStagesMs: Map<FrameStage, Double> = emptyMap(),
    /** Average time past the deadline of the slow frames that missed it (Android 12). */
    val overrunMs: Double = 0.0,
    val visits: Int = 0,
    /** Median time from the screen naming itself to its first frame, and to its content. */
    val openMs: Double = 0.0,
    val readyMs: Double = 0.0,
    val gcCount: Long = 0,
    val gcMs: Long = 0,
    val threads: Int = 0,
    /** The worst `PowerManager` thermal status seen (Android 10), -1 when unknown. */
    val thermal: Int = -1,
    val hz: Double = 0.0,
    val batteryC: Double = 0.0,
    val rebuffers: Int = 0,
    val rebufferMs: Long = 0,
    val droppedFrames: Long = 0,
) {
    /** The stage that takes most of a slow frame; null with no slow frame. */
    val worstStage: FrameStage? get() = slowStagesMs.entries.filter { it.value > 0.0 }.maxByOrNull { it.value }?.key
}

/**
 * The running sums of one screen's frames, over every frame and not only the latest
 * [FrameStats.MAX_FRAMES] kept for the percentiles. Silly numbers are left out, never thrown on.
 */
class ScreenTally {
    private var hitchMs = 0.0
    private var motionMs = 0.0
    private var missed = 0L
    private var longestGapMs = 0.0
    private var frozen = 0
    private var lastVsyncMs = Double.NaN

    /** Motion is counted up to here, so windows drawing together do not count a vsync twice. */
    private var coveredMs = Double.NaN

    /** The longest and the latest frame of each recent vsync, one per window drawing together. */
    private class Worst(val ms: Double, val lateMs: Double)
    private val vsyncs = LinkedHashMap<Double, Worst>()
    private var frames = 0L

    /** Frames past their deadline, and past it by over half a budget. */
    var over = 0L
        private set
    var slow = 0L
        private set
    val jankPct: Double get() = if (frames == 0L) 0.0 else over * 100.0 / frames
    private val stageMs = DoubleArray(FrameStage.entries.size)
    private val stageFrames = IntArray(FrameStage.entries.size)
    private var overrunMs = 0.0
    private var overruns = 0
    private val opens = ArrayDeque<Double>()
    private val readies = ArrayDeque<Double>()

    /**
     * A frame of [durationMs] whose vsync was at [vsyncMs], under a refresh of [budgetMs]. It is late
     * past [allowedMs]: the system draws two or three frames ahead, so a frame of 28 ms on a 60 Hz
     * screen is on time, and counting it against one budget called a smooth scroll two thirds late.
     */
    fun frame(durationMs: Double, vsyncMs: Double, budgetMs: Double, allowedMs: Double = budgetMs) {
        if (!sane(durationMs) || !sane(budgetMs) || budgetMs == 0.0) return
        val lateMs = maxOf(0.0, durationMs - if (sane(allowedMs)) maxOf(allowedMs, budgetMs) else budgetMs)
        frames++
        if (lateMs > 0.0) over++
        if (lateMs > budgetMs * 0.5) slow++
        // Without a vsync time there is nothing to share it with.
        val before = (if (sane(vsyncMs)) vsyncs[vsyncMs] else null) ?: Worst(0.0, 0.0)
        val worst = Worst(maxOf(before.ms, durationMs), maxOf(before.lateMs, lateMs))
        hitchMs += worst.lateMs - before.lateMs
        missed += lateVsyncs(worst.lateMs, budgetMs) - lateVsyncs(before.lateMs, budgetMs)
        if (worst.ms > FROZEN_MS && before.ms <= FROZEN_MS) frozen++
        if (!sane(vsyncMs)) {
            motionMs += maxOf(durationMs, budgetMs)
            return
        }
        vsyncs[vsyncMs] = worst
        while (vsyncs.size > VSYNCS) vsyncs.remove(vsyncs.keys.first())
        val end = vsyncMs + maxOf(durationMs, budgetMs)
        // Still moving when little of the gap was idle: a late frame pushes the next one back.
        if (vsyncMs - coveredMs <= IDLE_GAP_MS) {
            motionMs += maxOf(0.0, end - coveredMs)
            val gap = vsyncMs - lastVsyncMs
            if (gap > 0.0) longestGapMs = maxOf(longestGapMs, gap)
        } else {
            motionMs += end - vsyncMs
        }
        coveredMs = if (coveredMs.isNaN()) end else maxOf(coveredMs, end)
        lastVsyncMs = if (lastVsyncMs.isNaN()) vsyncMs else maxOf(lastVsyncMs, vsyncMs)
    }

    private fun lateVsyncs(lateMs: Double, budgetMs: Double): Long = kotlin.math.ceil(lateMs / budgetMs).toLong()

    /** A slow frame's [stage]. */
    fun stage(stage: FrameStage, ms: Double) {
        if (!sane(ms)) return
        stageMs[stage.ordinal] += ms
        stageFrames[stage.ordinal]++
    }

    fun overrun(ms: Double) {
        if (!sane(ms) || ms == 0.0) return
        overrunMs += ms
        overruns++
    }

    /** The screen was left: the next frame starts a new stretch of motion. */
    fun left() {
        lastVsyncMs = Double.NaN
        coveredMs = Double.NaN
        vsyncs.clear()
    }

    fun opened(ms: Double) = sample(opens, ms)

    fun ready(ms: Double) = sample(readies, ms)

    /** The sums as [ScreenExtras]; the caller fills in what only the device knows. */
    fun extras(): ScreenExtras = ScreenExtras(
        hitchMsPerS = if (motionMs <= 0.0) 0.0 else hitchMs * 1000.0 / motionMs,
        motionMs = motionMs.toLong(),
        missed = missed,
        longestGapMs = longestGapMs,
        frozen = frozen,
        slowStagesMs = FrameStage.entries.filter { stageFrames[it.ordinal] > 0 }
            .associateWith { stageMs[it.ordinal] / stageFrames[it.ordinal] },
        overrunMs = if (overruns == 0) 0.0 else overrunMs / overruns,
        openMs = FrameStats.percentile(opens.sorted(), 50.0),
        readyMs = FrameStats.percentile(readies.sorted(), 50.0),
    )

    private fun sample(into: ArrayDeque<Double>, ms: Double) {
        if (sane(ms)) FrameStats.keep(into, ms, SAMPLES)
    }

    private fun sane(x: Double) = !x.isNaN() && !x.isInfinite() && x >= 0.0

    companion object {
        const val FROZEN_MS = 700.0
        private const val IDLE_GAP_MS = 100.0
        private const val SAMPLES = 100
        private const val VSYNCS = 8
    }
}

/**
 * Tells the player's rebuffers from its other waits: opening a video (until its first picture) and
 * a seek are waits the viewer asked for.
 */
class PlayerWaits {
    private var opening = true
    private var seeking = false
    private var since: Long? = null

    /** A video is being opened, in a new player or the same one. */
    fun newItem() {
        opening = true
        seeking = false
        since = null
    }

    fun seek() {
        seeking = true
    }

    /** A frame is on the screen: after opening, and after every seek. */
    fun picture() {
        opening = false
        seeking = false
    }

    /** Buffering began; true when it counts as a rebuffer. */
    fun buffering(nowMs: Long): Boolean {
        if (opening || seeking || since != null) return false
        since = nowMs
        return true
    }

    /** Buffering ended, or the player was left: how long the rebuffer in hand took, 0 with none. */
    fun resumed(nowMs: Long): Long {
        val from = since
        since = null
        seeking = false
        return if (from == null) 0L else (nowMs - from).coerceAtLeast(0L)
    }
}
