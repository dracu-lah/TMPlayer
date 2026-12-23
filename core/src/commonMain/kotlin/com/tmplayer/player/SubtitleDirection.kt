package com.tmplayer.player

import com.tmplayer.online.SubtitleText
import java.io.File
import java.util.Locale

/**
 * A side-loaded SubRip or WebVTT file for libmpv and libVLC, which lay a line out by itself: one
 * that opens with a Latin word came out left to right. Its right to left lines are embedded
 * ([CueDirection.embeddings], as the built-in engine does) in a UTF-8 copy the player reads instead.
 *
 * SubStation files are left alone: they are written against a left to right layout, often with the
 * punctuation moved by hand to suit it.
 */
object SubtitleDirection {

    const val MAX_BYTES = SubtitleText.MAX_BYTES

    private val FORMATS = setOf("srt", "vtt")
    private val TAGS = Regex("<[^<>]*>|\\{\\\\[^{}]*\\}")
    private val ENTITIES = Regex("&[a-zA-Z#0-9]{1,8};")
    private val LINES = Regex("\r\n|\r|\n")

    /**
     * The file to give the player: [source] itself, or an embedded copy of it under [folder], which
     * is only asked for when a copy is needed. The copy keeps the name, which players show as the
     * track's, and the same source is written to the same place, so a growing file can be reloaded.
     * Never throws: whatever cannot be read or written plays as it is.
     */
    fun forPlayer(source: File, folder: () -> File): File = runCatching {
        if (source.extension.lowercase(Locale.ROOT) !in FORMATS) return source
        if (!source.isFile || source.length() > MAX_BYTES) return source
        val text = SubtitleText.decode(source.readBytes(), languageOf(source.name))
        val embedded = embed(text)
        if (embedded === text) return source
        val own = File(folder(), Integer.toHexString(source.absolutePath.hashCode()))
        own.mkdirs()
        File(own, source.name).apply { writeText(embedded) }
    }.getOrDefault(source)

    /** `name.ar.srt` names its code page; any other name takes the viewer's. */
    private fun languageOf(name: String): String {
        val tag = name.substringBeforeLast('.').substringAfterLast('.', "")
        return tag.takeIf { SubtitleText.codePageFor(it) != SubtitleText.codePageFor(null) } ?: Locale.getDefault().language
    }

    /** [text] with each cue's right to left lines embedded; the same string when none needs it. */
    fun embed(text: String): String {
        // Each line and where it ends, line break excluded.
        val starts = ArrayList<Int>()
        val ends = ArrayList<Int>()
        var from = 0
        for (match in LINES.findAll(text)) {
            starts += from
            ends += match.range.first
            from = match.range.last + 1
        }
        starts += from
        ends += text.length

        fun line(i: Int) = text.substring(starts[i], ends[i])
        fun timing(i: Int) = i < starts.size && "-->" in line(i)
        /** Whether line [i] is still the text of the cue above it. */
        fun inCue(i: Int): Boolean {
            if (i >= starts.size || ends[i] == starts[i] || timing(i)) return false
            // The next cue's number, where no blank line sets it off.
            return !(timing(i + 1) && line(i).trim().toLongOrNull() != null)
        }

        val wrap = ArrayList<Int>()
        var i = 0
        while (i < starts.size) {
            if (!timing(i)) {
                i++
                continue
            }
            val first = ++i
            val drawn = ArrayList<String>()
            while (inCue(i)) drawn += line(i++).replace(TAGS, "").replace("&lrm;", "\u200E").replace(ENTITIES, " ")
            if (drawn.isEmpty()) continue
            val ranges = CueDirection.embeddings(drawn.joinToString("\n"))
            var at = 0
            var next = 0
            for ((offset, visible) in drawn.withIndex()) {
                if (next < ranges.size && ranges[next] == at) {
                    wrap += first + offset
                    next += 2
                }
                at += visible.length + 1
            }
        }
        if (wrap.isEmpty()) return text
        val out = StringBuilder(text.length + wrap.size * 2)
        var copied = 0
        for (index in wrap) {
            out.append(text, copied, starts[index]).append(CueDirection.EMBED)
                .append(text, starts[index], ends[index]).append(CueDirection.POP)
            copied = ends[index]
        }
        return out.append(text, copied, text.length).toString()
    }
}
