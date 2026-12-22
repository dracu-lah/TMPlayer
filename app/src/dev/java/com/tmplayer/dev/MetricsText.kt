package com.tmplayer.dev

import com.tmplayer.data.FrameSummary

/**
 * The metrics screen's table and the text it shares. Screen names and numbers only: a name that is not
 * one of the app's own screen tags is written as `other`, so no chat or video title can get out.
 */
object MetricsText {

    private val TAGS = Regex("launch|player|media|detail|series|search|downloads|about|addchats|lists|settings(\\.[a-z]+)?|browse\\.[A-Za-z]+")

    fun safeName(name: String): String = if (TAGS.matches(name)) name else "other"

    /** Jankiest screen first, the slowest 99th percentile breaking a tie. */
    fun worstFirst(screens: Map<String, FrameSummary>): List<Pair<String, FrameSummary>> =
        screens.map { safeName(it.key) to it.value }
            .sortedWith(compareByDescending<Pair<String, FrameSummary>> { it.second.jankPct }.thenByDescending { it.second.p99 })

    fun table(screens: Map<String, FrameSummary>): String {
        if (screens.isEmpty()) return "Nothing recorded yet. Use the app, then come back."
        val rows = worstFirst(screens)
        val head = "%-22s %7s %6s %6s %6s %6s %7s %7s %5s %5s %6s %5s".format(
            "screen", "frames", "jank%", "p50", "p90", "p99", "worst", "idle/5s", "cpu%", "heap", "native", "pss",
        )
        val lines = rows.map { (name, s) ->
            "%-22s %7s %6.1f %6.1f %6.1f %6.1f %7.1f %7.1f %5.0f %5s %6s %5s".format(
                name, s.frames.toString() + if (s.capped) "+" else "", s.jankPct, s.p50, s.p90, s.p99, s.worst,
                s.framesPer5s, s.cpuPct, mb(s.heapMb), mb(s.nativeMb), mb(s.pssMb),
            )
        }
        val note = if (rows.any { it.second.capped }) "\n+ capped: only the latest frames of that screen are kept." else ""
        return (listOf(head) + lines).joinToString("\n") + note
    }

    /** One block per screen, readable in a chat message on a phone. */
    fun share(device: String, refreshHz: Float, overlayOn: Boolean, screens: Map<String, FrameSummary>): String = buildString {
        append("TMPlayer metrics\n").append(device).append(", ").append("%.0f".format(refreshHz)).append(" Hz")
        append(", overlay ").append(if (overlayOn) "on" else "off").append('\n')
        append("Times in ms, memory is the peak in MB, idle is frames per 5 s.\n")
        if (screens.isEmpty()) append("\nNothing recorded yet.\n")
        for ((name, s) in worstFirst(screens)) {
            append('\n').append(name).append(" (").append(s.activeMs / 1000).append(" s)\n")
            append("  frames ").append(s.frames).append(if (s.capped) " (capped)" else "")
            append(", jank %.1f%%, idle %.1f\n".format(s.jankPct, s.framesPer5s))
            append("  p50 %.1f, p90 %.1f, p99 %.1f, worst %.1f\n".format(s.p50, s.p90, s.p99, s.worst))
            append("  cpu %.0f%%, heap ".format(s.cpuPct)).append(mb(s.heapMb))
            append(", native ").append(mb(s.nativeMb)).append(", pss ").append(mb(s.pssMb)).append('\n')
        }
    }

    private fun mb(value: Long): String = if (value > 0) value.toString() else "-"
}
