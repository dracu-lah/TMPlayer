package com.tmplayer.data

/** What one screen's frames came to, from [FrameStats.summarize]. Times are milliseconds. */
data class FrameSummary(
    val frames: Int,
    /** Frames over one vsync budget. */
    val over: Int,
    /** Frames over 1.5 vsync budgets: a dropped frame the eye can catch. */
    val slow: Int,
    val jankPct: Double,
    val p50: Double,
    val p90: Double,
    val p99: Double,
    val worst: Double,
    /** Frames drawn per 5 seconds on the screen; near 0 when the screen is idle and draws nothing. */
    val framesPer5s: Double,
    val activeMs: Long,
)

/** The profiler's arithmetic, apart from Android so a test can hold it to garbage input. */
object FrameStats {

    /** The vsync budget in ms for a refresh rate; a missing or silly rate counts as 60 Hz. */
    fun budgetMs(refreshHz: Float): Double =
        if (refreshHz.isNaN() || refreshHz < 24f || refreshHz > 500f) 1000.0 / 60.0 else 1000.0 / refreshHz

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
     */
    fun summarize(durationsMs: List<Double>, budgetMs: Double, activeMs: Long): FrameSummary {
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
            framesPer5s = if (active == 0L) 0.0 else ok.size * 5000.0 / active,
            activeMs = active,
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

    /** One JSON object: `{"device":..., "hz":..., "screens":{"home":{...}}}`. */
    fun toJson(device: String, refreshHz: Float, screens: Map<String, FrameSummary>): String = buildString {
        append("{\"device\":\"").append(esc(device)).append("\",\"hz\":").append(r(refreshHz.toDouble())).append(",\"screens\":{")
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
            append('}')
        }
        append("}}")
    }
}
