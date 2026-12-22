package com.tmplayer.data

/** What one screen's frames came to, from [FrameStats.summarize]. Times are milliseconds. */
data class FrameSummary(
    val frames: Int,
    /** Frames over one vsync budget; from the profiler, past their deadline. */
    val over: Int,
    /** Frames over 1.5 vsync budgets; from the profiler, past their deadline by over half of one. */
    val slow: Int,
    val jankPct: Double,
    val p50: Double,
    val p90: Double,
    val p99: Double,
    val worst: Double,
    /** Frames drawn per 5 seconds on the screen; near 0 when the screen is idle and draws nothing. */
    val framesPer5s: Double,
    val activeMs: Long,
    /** Older frames were let go (see [FrameStats.MAX_FRAMES]): the percentiles cover the latest ones. */
    val capped: Boolean = false,
    /** Process CPU over the time on the screen; 100 is one core. */
    val cpuPct: Double = 0.0,
    /** Peak of the memory samples taken on the screen, in MB; 0 when none was taken. */
    val heapMb: Long = 0,
    val nativeMb: Long = 0,
    val pssMb: Long = 0,
    val extras: ScreenExtras = ScreenExtras(),
)

/** The profiler's arithmetic, apart from Android so a test can hold it to garbage input. */
object FrameStats {

    /** Frames kept per screen: over five minutes of steady drawing at 60 Hz. */
    const val MAX_FRAMES = 20_000

    /** Adds [value], letting the oldest go so that at most [cap] stay. */
    fun keep(frames: ArrayDeque<Double>, value: Double, cap: Int = MAX_FRAMES) {
        frames.addLast(value)
        while (frames.size > cap.coerceAtLeast(0)) frames.removeFirst()
    }

    /** CPU time over wall time as a percentage; 0.0 for no time or a clock that ran backwards. */
    fun cpuPct(cpuMs: Long, activeMs: Long): Double =
        if (activeMs <= 0L || cpuMs <= 0L) 0.0 else cpuMs * 100.0 / activeMs

    /** The vsync budget in ms for a refresh rate; a missing or silly rate counts as 60 Hz. */
    fun budgetMs(refreshHz: Float): Double =
        if (refreshHz.isNaN() || refreshHz < 24f || refreshHz > 500f) 1000.0 / 60.0 else 1000.0 / refreshHz

    /**
     * How long a frame may take: its own [deadlineMs], never under one vsync budget. A frame that
     * names no deadline (0 or less) is allowed two budgets, for the frame drawn ahead.
     */
    fun allowedMs(deadlineMs: Double, budgetMs: Double): Double =
        if (deadlineMs > 0.0) maxOf(deadlineMs, budgetMs) else budgetMs * 2

    /** Nearest-rank percentile of an ascending list; [p] is clamped to 0..100. 0.0 for an empty list. */
    fun percentile(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val q = if (p.isNaN()) 0.0 else p.coerceIn(0.0, 100.0)
        val rank = kotlin.math.ceil(q / 100.0 * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }

    /**
     * Summary of [durationsMs] (one per frame) against [budgetMs], over [activeMs] on the screen.
     * NaN, infinite and negative times, and a zero or silly budget, are dropped or defaulted, never thrown on.
     * [drawn] is how many frames there were in all when [durationsMs] holds only the latest of them.
     */
    fun summarize(durationsMs: List<Double>, budgetMs: Double, activeMs: Long, drawn: Long = 0): FrameSummary {
        val b = if (budgetMs.isNaN() || budgetMs <= 0.0 || budgetMs.isInfinite()) budgetMs(60f) else budgetMs
        val ok = durationsMs.filter { !it.isNaN() && !it.isInfinite() && it >= 0.0 }.sorted()
        val active = activeMs.coerceAtLeast(0L)
        val over = ok.count { it > b }
        val slow = ok.count { it > b * 1.5 }
        return FrameSummary(
            frames = ok.size,
            over = over,
            slow = slow,
            jankPct = if (ok.isEmpty()) 0.0 else slow * 100.0 / ok.size,
            p50 = percentile(ok, 50.0),
            p90 = percentile(ok, 90.0),
            p99 = percentile(ok, 99.0),
            worst = ok.lastOrNull() ?: 0.0,
            framesPer5s = if (active == 0L) 0.0 else (ok.size + (drawn - durationsMs.size).coerceAtLeast(0L)) * 5000.0 / active,
            activeMs = active,
            capped = drawn > durationsMs.size,
        )
    }

    private fun r(x: Double): String = (kotlin.math.round(x * 100.0) / 100.0).toString()

    private fun esc(s: String): String = buildString {
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c < ' ' -> append(' ')
            else -> append(c)
        }
    }

    /** One JSON object: `{"device":..., "hz":..., "about":{...}, "screens":{"home":{...}}}`. */
    fun toJson(
        device: String,
        refreshHz: Float,
        screens: Map<String, FrameSummary>,
        about: Map<String, String> = emptyMap(),
    ): String = buildString {
        append("{\"device\":\"").append(esc(device)).append("\",\"hz\":").append(r(refreshHz.toDouble()))
        append(",\"about\":{")
        append(about.entries.joinToString(",") { "\"${esc(it.key)}\":\"${esc(it.value)}\"" })
        append("},\"screens\":{")
        var first = true
        for ((name, s) in screens) {
            if (!first) append(',')
            first = false
            append('"').append(esc(name)).append("\":{")
            append("\"frames\":").append(s.frames)
            append(",\"over\":").append(s.over)
            append(",\"slow\":").append(s.slow)
            append(",\"jankPct\":").append(r(s.jankPct))
            append(",\"p50\":").append(r(s.p50))
            append(",\"p90\":").append(r(s.p90))
            append(",\"p99\":").append(r(s.p99))
            append(",\"worst\":").append(r(s.worst))
            append(",\"framesPer5s\":").append(r(s.framesPer5s))
            append(",\"activeMs\":").append(s.activeMs)
            append(",\"capped\":").append(s.capped)
            append(",\"cpuPct\":").append(r(s.cpuPct))
            append(",\"heapMb\":").append(s.heapMb)
            append(",\"nativeMb\":").append(s.nativeMb)
            append(",\"pssMb\":").append(s.pssMb)
            appendExtras(s.extras)
            append('}')
        }
        append("}}")
    }

    private fun StringBuilder.appendExtras(e: ScreenExtras) {
        fun put(key: String, value: Any) = append(",\"").append(key).append("\":").append(value)
        put("hitchMsPerS", r(e.hitchMsPerS))
        put("motionMs", e.motionMs)
        put("missed", e.missed)
        put("longestGapMs", r(e.longestGapMs))
        put("frozen", e.frozen)
        for (stage in FrameStage.entries) put(stage.key + "Ms", r(e.slowStagesMs[stage] ?: 0.0))
        put("worstStage", "\"" + (e.worstStage?.key ?: "") + "\"")
        put("overrunMs", r(e.overrunMs))
        put("visits", e.visits)
        put("openMs", r(e.openMs))
        put("readyMs", r(e.readyMs))
        put("gcCount", e.gcCount)
        put("gcMs", e.gcMs)
        put("threads", e.threads)
        put("thermal", e.thermal)
        put("hz", r(e.hz))
        put("batteryC", r(e.batteryC))
        put("rebuffers", e.rebuffers)
        put("rebufferMs", e.rebufferMs)
        put("droppedFrames", e.droppedFrames)
    }
}
