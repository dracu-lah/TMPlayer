package com.tmplayer.desktop.player

/**
 * mpv's own warnings and errors (GitHub #77). mediamp only printed them to stdout, which the app's
 * log does not keep, and they alone say why a video would not start: mpv empties its track list
 * before the error reaches the app, so a codec with no decoder is known from its line and no other.
 *
 * The text is outside data and may name a file or a link, so what is kept has those taken out.
 * Lines arrive on mpv's log thread; everything here is synchronized.
 */
internal class MpvLogLines {

    private val kept = HashSet<String>()

    /** The first picture codec no decoder would start for, since [reset]. */
    @get:Synchronized
    var videoCodec: String? = null
        private set

    /** The same for the sound. */
    @get:Synchronized
    var audioCodec: String? = null
        private set

    /** The line to log for this message, or null: too quiet, empty, said before, or over the limit. */
    @Synchronized
    fun accept(level: Int, prefix: String, text: String): String? {
        if (level !in 1..WARN) return null
        val said = oneLine(text.take(MAX_READ)).trim()
        if (said.isEmpty()) return null
        val from = prefix.takeIf { it.length <= MAX_PREFIX && PREFIX.matches(it) } ?: "?"
        val codec = if (from == "vd" || from == "ad") NO_DECODER.matchEntire(said)?.groupValues?.get(1) else null
        if (codec != null) {
            if (from == "vd") videoCodec = videoCodec ?: codec else audioCodec = audioCodec ?: codec
        }
        val line = "[$from] ${if (codec != null) said else anonymous(said).take(MAX_TEXT)}"
        return line.takeIf { kept.size < MAX_LINES && kept.add(it) }
    }

    /** Whether [line], as [accept] gave it, was said about this video: the playback matrix's. */
    @Synchronized
    fun said(line: String): Boolean = line in kept

    /** A new video: nothing said about the last one counts. */
    @Synchronized
    fun reset() {
        kept.clear()
        videoCodec = null
        audioCodec = null
    }

    private fun oneLine(text: String): String = buildString(text.length) {
        for (c in text) append(if (c.isISOControl()) ' ' else c)
    }

    /** No link, path, file name or quoted name: everything after a link or path goes with it. */
    private fun anonymous(text: String): String {
        val cut = PATH.replace(LINK.replace(text, "[link]"), "[path]")
        if (FILE.containsMatchIn(cut)) return "(a line naming a file, left out)"
        return QUOTED.replace(cut, "$1[text]$1")
    }

    companion object {
        /** The one the player reads: mediamp has a single log handler for the whole process. */
        val app = MpvLogLines()

        /** mpv's `MPV_LOG_LEVEL_WARN`; a lower number is more severe. */
        private const val WARN = 30

        private const val MAX_LINES = 20
        private const val MAX_TEXT = 300
        private const val MAX_READ = 2_000
        private const val MAX_PREFIX = 32

        private val PREFIX = Regex("""[A-Za-z0-9_/.\-]+""")
        private val NO_DECODER = Regex("""Failed to initialize a decoder for codec '([A-Za-z0-9_]{1,32})'\.?""")
        private val LINK = Regex("""(\b[A-Za-z][A-Za-z0-9+.\-]{0,15}://|\bt\.me/|\btg:|\bwww\.).*""")
        private val PATH = Regex("""(\b[A-Za-z]:|(?<![A-Za-z0-9_]))[/\\]+(?=[^\s/\\]).*""")
        private val FILE = Regex(
            """\.(mkv|mp4|m4v|avi|webm|mov|wmv|flv|ts|m2ts|mpg|mpeg|vob|ogv|3gp|mp3|m4a|aac|flac|ogg|opus|wav|srt|ass|ssa|vtt|sub|idx|sup|zip|rar|7z|ttf|otf|jpg|jpeg|png)\b""",
            RegexOption.IGNORE_CASE,
        )

        /** From a quote that opens a word to the last one that closes a word, or to the end; "isn't" stays. */
        private val QUOTED = Regex("""(?<![A-Za-z0-9])(['"])(?:.*\1(?![A-Za-z0-9])|.*)""")
    }
}

/**
 * What the error sheet says about the format for mpv error [code]: the codec that would not start,
 * when mpv named one for a file it could play nothing of, else what its track list gave.
 */
internal fun failedFrom(code: Int?, lines: MpvLogLines, listed: MpvFormats.Failure): MpvFormats.Failure {
    if (code != MpvErrors.NOTHING_TO_PLAY) return listed
    val video = lines.videoCodec
    val audio = lines.audioCodec
    return if (video == null && audio == null) listed else MpvFormats.ofCodecs(video, audio)
}
