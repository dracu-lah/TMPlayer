package com.tmplayer.dev

import com.tmplayer.data.FrameSummary
import com.tmplayer.data.ScreenExtras
import com.tmplayer.ui.browse.BrowseTab
import com.tmplayer.ui.settings.SettingsPage

/**
 * The metrics screen's table and the text it shares. Screen names and numbers only: a name that is not
 * one of the app's own screen tags is written as `other`, so no chat or video title can get out.
 */
object MetricsText {

    private val TAGS = Regex("launch|player|media|detail|series|search|downloads|about|addchats|lists|settings(\\.[a-z]+)?|browse\\.[A-Za-z]+")

    fun safeName(name: String): String = if (TAGS.matches(name)) name else "other"

    /** Every screen the app names, so the ones not measured yet can be seen. */
    val KNOWN: List<String> =
        listOf("launch") + BrowseTab.entries.map { "browse." + it.name } +
            listOf("search", "media", "detail", "series", "player", "downloads", "lists", "addchats", "about", "settings") +
            SettingsPage.entries.map { "settings." + it.name.lowercase() }

    /** Most hitch time first, the slowest 99th percentile breaking a tie. */
    fun worstFirst(screens: Map<String, FrameSummary>): List<Pair<String, FrameSummary>> =
        screens.map { safeName(it.key) to it.value }
            .sortedWith(compareByDescending<Pair<String, FrameSummary>> { it.second.extras.hitchMsPerS }.thenByDescending { it.second.p99 })

    /** Whether to believe the numbers, in a line or two. */
    fun header(about: Map<String, String>): String {
        val build = about["build"].orEmpty()
        val compiled = about["compiled"].orEmpty()
        val verdict = when {
            build == "debug" -> "Debug build: far slower than what users get."
            compiled != "yes" -> "Not known to be compiled: a fresh install starts about twice as slow."
            else -> "Compiled, not a debug build: numbers can be trusted."
        }
        return "$verdict\nbuild $build, compiled $compiled\nprofiler: ${about["profiler"].orEmpty()}"
    }

    fun coverage(visited: Set<String>): String {
        val (seen, unseen) = KNOWN.partition { it in visited }
        return "Visited ${seen.size} of ${KNOWN.size}: ${seen.joinToString(", ").ifEmpty { "none" }}\n" +
            "Not yet: ${unseen.joinToString(", ").ifEmpty { "none" }}"
    }

    fun table(screens: Map<String, FrameSummary>): String {
        if (screens.isEmpty()) return "Nothing recorded yet. Use the app, then come back."
        val rows = worstFirst(screens)
        val times = listOf(
            "%-22s %7s %7s %6s %6s %6s %6s %7s %7s %5s %5s %6s %5s".format(
                "screen", "hitch/s", "frames", "jank%", "p50", "p90", "p99", "worst", "idle/5s", "cpu%", "heap", "native", "pss",
            ),
        ) + rows.map { (name, s) ->
            "%-22s %7.1f %7s %6.1f %6.1f %6.1f %6.1f %7.1f %7.1f %5.0f %5s %6s %5s".format(
                name, s.extras.hitchMsPerS, s.frames.toString() + if (s.capped) "+" else "", s.jankPct, s.p50, s.p90, s.p99,
                s.worst, s.framesPer5s, s.cpuPct, num(s.heapMb), num(s.nativeMb), num(s.pssMb),
            )
        }
        val causes = listOf(
            "%-22s %6s %6s %6s %-14s %7s %6s %6s %6s".format(
                "screen", "missed", "gap", "frozen", "slow frames in", "overrun", "visits", "open", "ready",
            ),
        ) + rows.map { (name, s) ->
            val e = s.extras
            "%-22s %6d %6.0f %6d %-14s %7s %6d %6s %6s".format(
                name, e.missed, e.longestGapMs, e.frozen, cause(e), num(e.overrunMs), e.visits, num(e.openMs), num(e.readyMs),
            )
        }
        val device = listOf(
            "%-22s %5s %6s %7s %7s %4s %5s %-20s".format("screen", "gc", "gc ms", "threads", "thermal", "Hz", "batt", "player"),
        ) + rows.map { (name, s) ->
            val e = s.extras
            "%-22s %5d %6d %7s %7s %4s %5s %-20s".format(
                name, e.gcCount, e.gcMs, num(e.threads.toLong()), if (e.thermal < 0) "-" else e.thermal.toString(),
                num(e.hz), num(e.batteryC), if (name == "player") player(e) else "",
            )
        }
        val note = if (rows.any { it.second.capped }) "\n+ capped: only the latest frames of that screen are kept." else ""
        return listOf(times, causes, device).joinToString("\n\n") { it.joinToString("\n") } + note
    }

    /** One block per screen, readable in a chat message on a phone. */
    fun share(
        device: String,
        refreshHz: Float,
        overlayOn: Boolean,
        screens: Map<String, FrameSummary>,
        about: Map<String, String> = emptyMap(),
    ): String = buildString {
        append("TMPlayer metrics\n").append(device).append(", ").append("%.0f".format(refreshHz)).append(" Hz")
        append(", overlay ").append(if (overlayOn) "on" else "off").append('\n')
        append(header(about)).append('\n')
        append("Times in ms, memory is the peak in MB, idle is frames per 5 s, hitch is ms per second of motion.\n")
        if (screens.isEmpty()) append("\nNothing recorded yet.\n")
        for ((name, s) in worstFirst(screens)) {
            val e = s.extras
            append('\n').append(name).append(" (").append(s.activeMs / 1000).append(" s, ").append(e.visits).append(" visits)\n")
            append("  hitch %.1f, missed %d, gap %.0f, frozen %d\n".format(e.hitchMsPerS, e.missed, e.longestGapMs, e.frozen))
            append("  frames ").append(s.frames).append(if (s.capped) " (capped)" else "")
            append(", jank %.1f%%, idle %.1f\n".format(s.jankPct, s.framesPer5s))
            append("  p50 %.1f, p90 %.1f, p99 %.1f, worst %.1f\n".format(s.p50, s.p90, s.p99, s.worst))
            append("  slow frames in ").append(cause(e)).append(", overrun ").append(num(e.overrunMs)).append('\n')
            append("  open ").append(num(e.openMs)).append(", ready ").append(num(e.readyMs)).append('\n')
            append("  cpu %.0f%%, heap ".format(s.cpuPct)).append(num(s.heapMb))
            append(", native ").append(num(s.nativeMb)).append(", pss ").append(num(s.pssMb)).append('\n')
            append("  gc %d (%d ms), threads %s".format(e.gcCount, e.gcMs, num(e.threads.toLong())))
            append(", thermal ").append(if (e.thermal < 0) "-" else e.thermal.toString())
            append(", ").append(num(e.hz)).append(" Hz, battery ").append(num(e.batteryC)).append(" C\n")
            if (name == "player") append("  ").append(player(e)).append('\n')
        }
        append('\n').append(coverage(screens.keys)).append('\n')
    }

    private fun cause(e: ScreenExtras): String =
        e.worstStage?.let { "%s %.0f".format(it.key, e.slowStagesMs[it]) } ?: "-"

    private fun player(e: ScreenExtras): String =
        "rebuffers %d (%d ms), dropped %d".format(e.rebuffers, e.rebufferMs, e.droppedFrames)

    private fun num(value: Long): String = if (value > 0) value.toString() else "-"

    private fun num(value: Double): String = if (value > 0) "%.0f".format(value) else "-"
}
