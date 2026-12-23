package com.tmplayer.data

/**
 * A Telegram folder's name often starts with the emoji its owner picked for it. A tile shows that
 * emoji as its mark and the rest as the name.
 */
object FolderNames {

    /** The longest emoji taken: a family is eleven UTF-16 units; past this it is a name of emoji. */
    private const val MARK_MAX = 16

    /**
     * The leading emoji of [title], or null, and the name under it: the rest, or the whole title
     * where nothing but the emoji is there. The title is outside data: any text is taken.
     */
    fun split(title: String): Pair<String?, String> {
        var end = emojiEnd(title, 0)
        if (end == 0) return null to title
        // Joined ones: a family, a profession.
        while (end < title.length - 1 && title[end] == '\u200D') {
            val next = emojiEnd(title, end + 1)
            if (next == end + 1) break
            end = next
        }
        if (end > MARK_MAX) return null to title
        val rest = title.substring(end).trim()
        return title.substring(0, end) to rest.ifEmpty { title }
    }

    /** The end of one emoji starting at [from] with its marks, or [from] when there is none. */
    private fun emojiEnd(s: String, from: Int): Int {
        if (from >= s.length) return from
        val c = s[from]
        var i = when {
            c in '\uD83C'..'\uD83E' && from + 1 < s.length && s[from + 1].isLowSurrogate() ->
                // A flag is two regional indicators.
                if (isRegional(s, from) && isRegional(s, from + 2)) from + 4 else from + 2
            c in '\u2600'..'\u27BF' || c in '\u2B00'..'\u2BFF' -> from + 1
            else -> return from
        }
        while (i < s.length) {
            i += when {
                s[i] == '\uFE0F' || s[i] == '\u20E3' -> 1
                // A skin tone.
                s[i] == '\uD83C' && i + 1 < s.length && s[i + 1] in '\uDFFB'..'\uDFFF' -> 2
                else -> return i
            }
        }
        return i
    }

    private fun isRegional(s: String, at: Int): Boolean =
        at + 1 < s.length && s[at] == '\uD83C' && s[at + 1] in '\uDDE6'..'\uDDFF'
}
