package com.tmplayer.data

/**
 * The two lines Send logs says about Fast mode, the same text on every platform. In English like
 * the rest of a log, and naming only our own screens, never a chat or a video.
 */
object FastModeLines {
    /** Whether Fast mode is on, what chose it, and what it was decided from. */
    fun mode(on: Boolean, chosen: String, reason: String, facts: List<String>, animations: String): String =
        "Fast mode: ${if (on) "on" else "off"}, chosen=$chosen, reason=$reason, " +
            "facts=${facts.filter { it.isNotBlank() }.joinToString("/").ifEmpty { "unknown" }}, animations=$animations"

    /** The screens' late frames, worst first, or why there are none. */
    fun frames(figures: FrameVerdict.Figures, whyNone: String = "first day, no scrolling"): String {
        val screens = figures.screens
            .sortedWith(compareByDescending<FrameVerdict.Screen> { it.latePercent }.thenByDescending { it.p90Ms }.thenBy { it.name })
            .take(FrameVerdict.SCREENS)
        if (screens.isEmpty()) return "Late frames while moving: not measured ($whyNone)"
        val listed = screens.withIndex().joinToString(", ") { (at, s) ->
            "${s.name} ${s.latePercent}% p90 ${s.p90Ms}ms (${s.windows}${if (at == 0) " windows" else ""})"
        }
        return "Late frames while moving: $listed; version ${figures.version.ifEmpty { "unknown" }}, fast=${if (figures.fast) "on" else "off"}"
    }
}
