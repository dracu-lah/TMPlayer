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
    /** Time over the frame budget for every second of motion: the figure screens are ranked by. */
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
    private var lastDurationMs = 0.0
    private val stageMs = DoubleArray(FrameStage.entries.size)
    private val stageFrames = IntArray(FrameStage.entries.size)
    private var overrunMs = 0.0
    private var overruns = 0
    private val opens = ArrayDeque<Double>()
    private val readies = ArrayDeque<Double>()

    /** A frame of [durationMs] whose vsync was at [vsyncMs], against [budgetMs]. */
    fun frame(durationMs: Double, vsyncMs: Double, budgetMs: Double) {
        if (!sane(durationMs) || !sane(budgetMs) || budgetMs == 0.0) return
        if (durationMs > budgetMs) {
            hitchMs += durationMs - budgetMs
            missed += (kotlin.math.ceil(durationMs / budgetMs) - 1).toLong()
        }
        if (durationMs > FROZEN_MS) frozen++
        val gap = vsyncMs - lastVsyncMs
        // Still moving when little of the gap was idle: a late frame pushes the next one back.
        if (sane(gap) && gap > 0.0 && gap - lastDurationMs <= IDLE_GAP_MS) {
            motionMs += gap
            longestGapMs = maxOf(longestGapMs, gap)
        } else {
            motionMs += maxOf(durationMs, budgetMs)
        }
        lastVsyncMs = vsyncMs
        lastDurationMs = durationMs
    }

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
    }
}
