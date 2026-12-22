package com.tmplayer.i18n

/**
 * A catalog as the apps read it: a header `tmflat1<TAB>count`, then one `key<TAB>text` line per
 * message, with backslash, tab, newline and return written as `\\`, `\t`, `\n` and `\r`. The
 * build writes these from the JSON (`generateFlatCatalogs` in core/build.gradle.kts), which stays
 * the source and the web player's file. Read in one pass, so the first frame does not wait for a
 * JSON tree. Anything that is not exactly this reads as null, and the JSON is used instead.
 */
internal object FlatCatalog {
    private const val HEADER = "tmflat1\t"

    fun read(source: String): Map<String, String>? {
        if (!source.startsWith(HEADER) || !source.endsWith('\n')) return null
        var end = source.indexOf('\n')
        val count = source.substring(HEADER.length, end).toIntOrNull() ?: return null
        // A line is at least three characters, so a larger count is a lie and sizes nothing.
        if (count < 0 || count > source.length / 3) return null
        val out = HashMap<String, String>(count * 2)
        var start = end + 1
        while (start < source.length) {
            end = source.indexOf('\n', start)
            val tab = source.indexOf('\t', start)
            if (tab <= start || tab > end) return null
            val text = unescape(source, tab + 1, end) ?: return null
            if (out.put(source.substring(start, tab), text) != null) return null
            start = end + 1
        }
        return if (out.size == count) out else null
    }

    private fun unescape(source: String, from: Int, to: Int): String? {
        var plain = from
        while (plain < to && source[plain] != '\\' && source[plain] != '\t') plain++
        if (plain == to) return source.substring(from, to)
        val out = StringBuilder(to - from)
        var i = from
        while (i < to) {
            val c = source[i++]
            if (c == '\t') return null
            if (c != '\\') {
                out.append(c)
                continue
            }
            if (i == to) return null
            out.append(
                when (source[i++]) {
                    '\\' -> '\\'
                    't' -> '\t'
                    'n' -> '\n'
                    'r' -> '\r'
                    else -> return null
                },
            )
        }
        return out.toString()
    }

    /** The same format the build writes, for the tests. */
    fun write(texts: Map<String, String>): String = buildString {
        append(HEADER).append(texts.size).append('\n')
        for ((key, text) in texts) {
            append(key).append('\t')
            append(text.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r"))
            append('\n')
        }
    }
}
