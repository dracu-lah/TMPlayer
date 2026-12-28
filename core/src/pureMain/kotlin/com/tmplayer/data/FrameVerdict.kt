package com.tmplayer.data

/**
 * Whether this device draws slowly, told from its frames (Fast mode, the measured half). Pure: the
 * platform's frame watch hands each frame to [Meter.frame] and keeps [encode] at most once a
 * window.
 *
 * A window is so many counted frames of one screen. The verdict is [Verdict.Slow] when three of
 * the last four windows were slow and they came from two starts or more, and it is then kept for
 * good: only the viewer ends it. Four windows without that are [Verdict.Fine], until the version
 * changes. Nothing is allocated for a frame.
 */
object FrameVerdict {
    /** Frames count only this long after a touch or a key: at rest the clocks sink and frames look late. */
    const val INPUT_MS = 1_000L
    const val PHONE_WINDOW = 300
    const val TV_WINDOW = 60

    /** A phone's or a computer's window is slow with this share of late frames or more. */
    const val PHONE_LATE_PERCENT = 12

    /** A television's window is slow with a 90th percentile over this. Its late share says nothing. */
    const val TV_P90_MS = 50.0

    const val LAST_WINDOWS = 4
    const val SLOW_WINDOWS = 3
    const val SLOW_STARTS = 2

    /** How many screens keep figures for the logs. */
    const val SCREENS = 8

    private const val MAX_STORED = 4_096
    private const val MAX_NAME = 32
    private const val MAX_COUNT = 1_000_000

    enum class Verdict { Measuring, Fine, Slow }

    /** Whether a frame may count at all: everything but [Counting] is left out. */
    enum class Phase { Counting, Start, FirstVisit, FreshInstall, PowerSaver, Hot, Video, SplitScreen, Remote }

    /** One finished window: slow or not, and the start of the app it was measured in. */
    data class Window(val slow: Boolean, val start: Long)

    /** What one screen's windows came to, for the logs. */
    data class Screen(val name: String, val frames: Int, val late: Int, val p90Ms: Int, val windows: Int) {
        val latePercent: Int get() = if (frames <= 0) 0 else ((late * 100L + frames / 2) / frames).toInt()
    }

    /**
     * What is kept between starts. [version] and [fast] say what the figures were measured on.
     */
    data class Figures(
        val version: String = "",
        val fast: Boolean = false,
        val verdict: Verdict = Verdict.Measuring,
        val windows: List<Window> = emptyList(),
        val screens: List<Screen> = emptyList(),
    ) {
        /**
         * These figures for [version] measured with Fast mode [fast]: the same ones when nothing
         * changed, else an empty sheet. A slow verdict stays across both.
         */
        fun measuring(version: String, fast: Boolean): Figures = when {
            version == this.version && fast == this.fast -> this
            else -> Figures(version, fast, if (verdict == Verdict.Slow) Verdict.Slow else Verdict.Measuring)
        }

        /** The figures after [screen]'s window of [frames] frames, [late] of them late. */
        fun with(screen: String, frames: Int, late: Int, p90Ms: Int, slow: Boolean, start: Long): Figures {
            val name = cleanName(screen) ?: return this
            val kept = (windows + Window(slow, start)).takeLast(LAST_WINDOWS)
            val was = screens.firstOrNull { it.name == name }
            val now = if (was == null) {
                Screen(name, frames, late, p90Ms, 1)
            } else {
                Screen(
                    name,
                    (was.frames + frames).coerceAtMost(MAX_COUNT),
                    (was.late + late).coerceAtMost(MAX_COUNT),
                    // The mean of the windows' percentiles: the frames themselves are gone.
                    ((was.p90Ms.toLong() * was.windows + p90Ms) / (was.windows + 1)).toInt(),
                    (was.windows + 1).coerceAtMost(MAX_COUNT),
                )
            }
            val all = (listOf(now) + screens.filter { it.name != name }).take(SCREENS)
            val slowOnes = kept.filter { it.slow }
            val next = when {
                // Measured with Fast mode on, frames cannot say what the device does without it.
                verdict != Verdict.Measuring || fast -> verdict
                slowOnes.size >= SLOW_WINDOWS && slowOnes.map { it.start }.distinct().size >= SLOW_STARTS -> Verdict.Slow
                // Slow enough but from one start only: the next start decides.
                kept.size >= LAST_WINDOWS && slowOnes.size < SLOW_WINDOWS -> Verdict.Fine
                else -> Verdict.Measuring
            }
            return copy(verdict = next, windows = kept, screens = all)
        }

        /** Whether the frame watch has anything left to learn. */
        // With Fast mode on there is never a verdict: its windows are for the logs, and then it is enough.
        val done: Boolean get() = screens.isNotEmpty() && (fast || verdict != Verdict.Measuring) && windows.size >= LAST_WINDOWS
    }

    /**
     * The open windows, one a screen, filled frame by frame.
     *
     * @param start a number that differs between two starts of the app (its start time).
     */
    class Meter(private val television: Boolean, private val start: Long, figures: Figures) {
        var figures: Figures = figures
            private set

        private val size = if (television) TV_WINDOW else PHONE_WINDOW

        private class Open(size: Int) {
            val ms = FloatArray(size)
            var count = 0
            var late = 0
        }

        private val open = HashMap<String, Open>()

        /**
         * A frame of [ms] on [screen], [late] by the frame's own deadline, [sinceInputMs] after the
         * last touch or key. True when it closed a window: time to store [figures].
         */
        fun frame(screen: String, ms: Double, late: Boolean, sinceInputMs: Long, phase: Phase): Boolean {
            if (phase != Phase.Counting || sinceInputMs < 0 || sinceInputMs > INPUT_MS) return false
            if (!(ms >= 0.0 && ms <= 60_000.0)) return false
            val window = open[screen] ?: run {
                if (open.size >= SCREENS) return false
                Open(size).also { open[screen] = it }
            }
            window.ms[window.count++] = ms.toFloat()
            if (late) window.late++
            if (window.count < size) return false
            window.ms.sort()
            val p90 = window.ms[(size * 9 + 9) / 10 - 1].toDouble()
            val slow = if (television) p90 > TV_P90_MS else window.late * 100 >= size * PHONE_LATE_PERCENT
            figures = figures.with(screen, size, window.late, (p90 + 0.5).toInt(), slow, start)
            window.count = 0
            window.late = 0
            return true
        }
    }

    /** [figures] as one short line of text. */
    fun encode(figures: Figures): String = buildString {
        append("1;").append(cleanName(figures.version).orEmpty()).append(';')
        append(if (figures.fast) 1 else 0).append(';').append(figures.verdict.name).append(';')
        append(figures.windows.joinToString(",") { "${if (it.slow) 1 else 0}@${it.start}" }).append(';')
        append(figures.screens.joinToString(",") { "${it.name}:${it.frames}:${it.late}:${it.p90Ms}:${it.windows}" })
    }

    /** What [text] holds. Anything unreadable is left out; nothing readable is an empty sheet. */
    fun decode(text: String?): Figures {
        if (text == null || text.length > MAX_STORED) return Figures()
        val parts = text.split(';')
        if (parts.size != 6 || parts[0] != "1") return Figures()
        val windows = parts[4].split(',').mapNotNull { entry ->
            val at = entry.split('@')
            if (at.size != 2 || at[0] !in listOf("0", "1")) return@mapNotNull null
            Window(at[0] == "1", at[1].toLongOrNull() ?: return@mapNotNull null)
        }.takeLast(LAST_WINDOWS)
        val screens = parts[5].split(',').mapNotNull { entry ->
            val at = entry.split(':')
            if (at.size != 5) return@mapNotNull null
            val name = cleanName(at[0]) ?: return@mapNotNull null
            val numbers = at.drop(1).map { it.toIntOrNull()?.takeIf { n -> n in 0..MAX_COUNT } ?: return@mapNotNull null }
            val (frames, late, p90, count) = numbers
            if (frames == 0 || late > frames || count == 0) return@mapNotNull null
            Screen(name, frames, late, p90, count)
        }.distinctBy { it.name }.take(SCREENS)
        val verdict = Verdict.entries.firstOrNull { it.name == parts[3] } ?: Verdict.Measuring
        return Figures(cleanName(parts[1]).orEmpty(), parts[2] == "1", verdict, windows, screens)
    }

    /** A screen's or a version's name with nothing in it that the text above or a log could trip on. */
    private fun cleanName(name: String): String? =
        name.filter { it.isLetterOrDigit() || it in "._-" }.take(MAX_NAME).ifEmpty { null }
}
