package com.tmplayer.player

/**
 * Right to left subtitle lines that would be laid out left to right, with the full stop and the
 * brackets on the wrong side. Only a cue that reads right to left is touched ([readsRightToLeft]), one
 * pass over the text, and nothing is allocated for a cue with no right to left letter.
 *
 * Two answers, because the renderers differ:
 * - A browser takes a line's direction from its first letter, so only a line that opens with a
 *   Latin word needs help: [mark], a right to left mark (U+200F). A line that already carries a
 *   direction mark is the file's own say and is left alone.
 * - Media3's SubtitleView (1.11, BidiUtils.wrapText) puts a left to right mark before every right
 *   to left line, so no mark in the text can win. There each line is embedded right to left
 *   ([embeddings], U+202B and U+202C), which holds inside whatever paragraph it lands in.
 *
 * Both change nothing the second time.
 */
object CueDirection {

    const val MARK = '\u200F'
    const val EMBED = '\u202B'
    const val POP = '\u202C'

    private val NONE = IntArray(0)

    /**
     * Where [MARK] belongs in [cue], ascending; empty for a cue that needs none. [markup] is for
     * WebVTT text, whose `<i>` and `<v Name>` tags are not words.
     */
    fun marks(cue: CharSequence, markup: Boolean = false): IntArray {
        if (!readsRightToLeft(cue, markup)) return NONE
        val found = ArrayList<Int>()
        var start = 0
        while (start <= cue.length) {
            var end = start
            while (end < cue.length && cue[end] != '\n') end++
            line(cue, start, end, markup, found)
            start = end + 1
        }
        return found.toIntArray()
    }

    /** [cue] with [marks] put in. */
    fun mark(cue: String, markup: Boolean = false): String {
        val at = marks(cue, markup)
        if (at.isEmpty()) return cue
        val out = StringBuilder(cue.length + at.size)
        var from = 0
        for (position in at) {
            out.append(cue, from, position).append(MARK)
            from = position
        }
        return out.append(cue, from, cue.length).toString()
    }

    /**
     * The start and end of every line of [cue] to embed right to left, as pairs, ascending; empty
     * for a cue that needs none. A line in Latin letters only, one that already has embeddings or
     * isolates, and one the file marked left to right stay as they are.
     */
    fun embeddings(cue: CharSequence): IntArray {
        if (!readsRightToLeft(cue, markup = false)) return NONE
        val found = ArrayList<Int>()
        var start = 0
        while (start <= cue.length) {
            var end = start
            while (end < cue.length && cue[end] != '\n') end++
            val stop = if (end > start && cue[end - 1] == '\r') end - 1 else end
            if (wantsEmbedding(cue, start, stop)) {
                found += start
                found += stop
            }
            start = end + 1
        }
        return found.toIntArray()
    }

    private fun wantsEmbedding(cue: CharSequence, start: Int, end: Int): Boolean {
        var right = false
        var left = false
        var drawn = false
        for (index in start until end) {
            val ch = cue[index]
            if (ch == '\u200E' || ch in '\u202A'..'\u202E' || ch in '\u2066'..'\u2069') return false
            if (!ch.isWhitespace()) drawn = true
            if (ch.isLetter()) if (rightToLeft(ch)) right = true else left = true
        }
        return drawn && (right || !left)
    }

    /**
     * Mostly right to left letters, or, for a short line like "Netflix قال.", a last letter that is
     * right to left with no more Latin words than right to left ones.
     */
    private fun readsRightToLeft(cue: CharSequence, markup: Boolean): Boolean {
        var right = 0
        var left = 0
        var rightWords = 0
        var leftWords = 0
        var lastIsRight = false
        var inWord = false
        visible(cue, 0, cue.length, markup) { ch ->
            if (ch.isWhitespace()) {
                inWord = false
            } else if (ch.isLetter()) {
                lastIsRight = rightToLeft(ch)
                if (lastIsRight) right++ else left++
                // A word is of its first letter's direction.
                if (!inWord) if (lastIsRight) rightWords++ else leftWords++
                inWord = true
            }
        }
        return right > left || (lastIsRight && rightWords >= leftWords)
    }

    private fun line(cue: CharSequence, start: Int, end: Int, markup: Boolean, found: MutableList<Int>) {
        var firstStrongIsLatin: Boolean? = null
        var last = ' '
        // The last character before the closing punctuation.
        var word = ' '
        var marked = false
        visible(cue, start, end, markup) { ch ->
            if (isDirectionMark(ch)) marked = true
            if (firstStrongIsLatin == null && ch.isLetter()) firstStrongIsLatin = !rightToLeft(ch)
            if (!ch.isWhitespace()) {
                last = ch
                if (ch.isLetterOrDigit()) word = ch else if (!isPunctuation(ch)) word = ' '
            }
        }
        if (marked || (markup && entityMark(cue, start, end))) return
        if (firstStrongIsLatin == true) found += start
        if (isPunctuation(last) && (word in '0'..'9' || (word.isLetter() && !rightToLeft(word)))) found += end
    }

    /** Each character of [from] until [until] that is drawn: with [markup], not the tags. */
    private inline fun visible(cue: CharSequence, from: Int, until: Int, markup: Boolean, on: (Char) -> Unit) {
        var tag = false
        for (index in from until until) {
            val ch = cue[index]
            when {
                markup && ch == '<' -> tag = true
                tag -> if (ch == '>') tag = false
                else -> on(ch)
            }
        }
    }

    private fun entityMark(cue: CharSequence, start: Int, end: Int): Boolean {
        val text = cue.substring(start, end)
        return "&rlm;" in text || "&lrm;" in text
    }

    /** Hebrew, Arabic, Syriac, Thaana, N'Ko and their presentation forms. */
    private fun rightToLeft(ch: Char): Boolean =
        ch in '\u0590'..'\u08FF' || ch in '\uFB1D'..'\uFDFF' || ch in '\uFE70'..'\uFEFC'

    private fun isDirectionMark(ch: Char): Boolean =
        ch == '\u200E' || ch == '\u200F' || ch == '\u061C' || ch in '\u202A'..'\u202E' || ch in '\u2066'..'\u2069'

    private fun isPunctuation(ch: Char): Boolean =
        !ch.isLetterOrDigit() && !ch.isWhitespace() && !ch.isSurrogate() && !isDirectionMark(ch)
}
