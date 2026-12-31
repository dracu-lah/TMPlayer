package com.tmplayer.i18n

/**
 * The catalogs as the apps read them. The keys are written once, `i18n/keys.flat`: a header
 * `tmkeys1<TAB>count<TAB>hash`, then one key per line. Each language's `i18n/<tag>.flat` is a
 * header `tmflat2<TAB>count<TAB>hash`, then one line per key in that order: its text, with
 * backslash, tab, newline and return written as `\\`, `\t`, `\n` and `\r`, or a single raw tab
 * where the language has no text for it. Count and hash must match the keys', so a text is never
 * read against another list. The build writes these from the JSON (`generateFlatCatalogs` in
 * core/build.gradle.kts), which stays the source and the web player's file. Read in one pass, so
 * the first frame does not wait for a JSON tree. Anything that is not exactly this reads as null,
 * and the JSON is used instead.
 */
internal object FlatCatalog {
    private const val KEYS_HEADER = "tmkeys1\t"
    private const val HEADER = "tmflat2\t"
    private const val MISSING = '\t'

    /** The key list every language's lines follow. [stamp] is its header's `count<TAB>hash`. */
    class Keys(val stamp: String, val names: List<String>)

    fun readKeys(source: String): Keys? {
        if (!source.startsWith(KEYS_HEADER) || !source.endsWith('\n')) return null
        var end = source.indexOf('\n')
        val stamp = source.substring(KEYS_HEADER.length, end)
        val count = stamp.substringBefore('\t').toIntOrNull() ?: return null
        // A line is at least two characters, so a larger count is a lie and sizes nothing.
        if (count < 0 || count > source.length / 2) return null
        val names = ArrayList<String>(count)
        var start = end + 1
        while (start < source.length) {
            end = source.indexOf('\n', start)
            val name = source.substring(start, end)
            if (name.isEmpty() || '\t' in name) return null
            names.add(name)
            start = end + 1
        }
        return if (names.size == count) Keys(stamp, names) else null
    }

    fun read(keys: Keys, source: String): Map<String, String>? {
        if (!source.startsWith(HEADER) || !source.endsWith('\n')) return null
        var end = source.indexOf('\n')
        if (source.substring(HEADER.length, end) != keys.stamp) return null
        val out = HashMap<String, String>(keys.names.size * 2)
        var start = end + 1
        for (key in keys.names) {
            if (start >= source.length) return null
            end = source.indexOf('\n', start)
            if (end != start + 1 || source[start] != MISSING) {
                val text = unescape(source, start, end) ?: return null
                if (out.put(key, text) != null) return null
            }
            start = end + 1
        }
        return if (start == source.length) out else null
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
    fun writeKeys(keys: Collection<String>): String = buildString {
        append(KEYS_HEADER).append(stamp(keys)).append('\n')
        for (key in keys) append(key).append('\n')
    }

    /** [texts] laid out against [keys], for the tests. */
    fun write(keys: Collection<String>, texts: Map<String, String>): String = buildString {
        append(HEADER).append(stamp(keys)).append('\n')
        for (key in keys) {
            val text = texts[key]
            if (text == null) {
                append(MISSING)
            } else {
                append(text.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r"))
            }
            append('\n')
        }
    }

    private fun stamp(keys: Collection<String>): String =
        "${keys.size}\t${keys.joinToString("\n").hashCode().toUInt().toString(16)}"
}
