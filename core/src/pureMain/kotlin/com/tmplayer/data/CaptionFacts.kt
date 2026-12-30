package com.tmplayer.data

/**
 * A caption read past its first line: which line names the video, and what the other lines say of
 * it. A label ("File name:", "Título:", "片名:") is never part of a title, and a line that is only
 * hashtags or a channel's handle names nothing.
 */
internal object CaptionFacts {

    class Read(
        /** The line, or a title label's value, that names the video. Null where no line does. */
        val titleLine: String?,
        /** Whether [titleLine] is what a title label gave. */
        val labelled: Boolean,
        /** The year a year label gives. */
        val year: Int?,
        /** The other lines, for a season, an episode or a year of their own. */
        val rest: List<String>,
    )

    const val LINES = 8

    private val TITLE_KEYS = NameWords.words("key.title").keys + setOf("file name", "filename", "name", "title", "movie name", "video name", "titulo", "título original", "titulo original", "original title")
    private val YEAR_KEYS = NameWords.words("key.year").keys + setOf("year", "release year")

    /** Labels of facts about the file, which a detail page shows from the file itself. */
    private val FACT_KEYS = setOf(
        "file", "size", "file size", "quality", "resolution", "codec", "video", "audio", "format", "language",
        "duration", "runtime", "length", "type", "source", "genre", "subtitle", "subtitles", "uploaded by",
    )

    private const val MAX_KEY = 30

    fun of(caption: String): Read {
        var labelled: String? = null
        var plain: String? = null
        var year: Int? = null
        val rest = ArrayList<String>()
        var seen = 0
        for (raw in caption.lineSequence()) {
            var line = raw.trim()
            if (line.isEmpty()) continue
            if (++seen > LINES) break
            line = NameText.plain(line.take(MediaName.MAX_NAME_CHARS))
            var start = 0
            while (start < line.length && !line[start].isLetterOrDigit() && !line[start].isSurrogate() && line[start] !in "[(#@") start++
            val colon = line.indexOf(':', start)
            if (colon - start in 1..MAX_KEY) {
                // "🎬 Título:": the sign in front is no part of the label.
                val key = line.substring(start, colon).trimStart { !it.isLetter() }.trim().lowercase()
                val value = line.substring(colon + 1).trim()
                if (key in TITLE_KEYS) {
                    if (labelled == null && value.isNotEmpty()) labelled = value
                    continue
                }
                if (key in YEAR_KEYS) {
                    if (year == null) year = NameText.asciiDigits(value.take(4)).toIntOrNull()?.takeIf { it in 1900..2099 }
                    continue
                }
                if (key in FACT_KEYS) continue
            }
            val words = line.split(' ').filter { it.isNotEmpty() }
            if (words.all { it.startsWith('#') || it.startsWith('@') || "t.me/" in it }) continue
            if (plain == null) plain = line else rest += line
        }
        // A title label says it outright; the first line then stands among the rest.
        val title = labelled
        if (title != null) {
            plain?.let { rest.add(0, it) }
            return Read(title, true, year, rest)
        }
        return Read(plain, false, year, rest)
    }
}
