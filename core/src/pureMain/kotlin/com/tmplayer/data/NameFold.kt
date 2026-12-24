package com.tmplayer.data

import com.tmplayer.platform.stripCombiningMarks

/**
 * A name as search compares it, letter by letter, so the same word typed or written another way
 * is one word: full width letters, any script's digits, ß and æ, the Arabic and Persian forms of
 * one letter, katakana, invisible joiners, and accents.
 *
 * The Indian scripts keep their vowel signs and the virama, which say which word it is: only the
 * nukta goes, two part signs are taken apart and a Malayalam chillu letter is written as its
 * consonant and virama. No platform call is made for them. Lower casing is left to the caller.
 */
object NameFold {

    /** Folding twice is folding once. Plain ASCII comes back as it is. */
    fun fold(text: String): String {
        if (text.all { it.code < 0x80 }) return text
        val out = StringBuilder(text.length)
        val other = StringBuilder()
        fun flush() {
            if (other.isEmpty()) return
            val run = other.toString()
            for (c in if (run.all { it.code < 0x80 }) run else stripCombiningMarks(run)) letter(c, out)
            other.clear()
        }
        for (c in text) {
            if (ignored(c)) continue
            if (isIndian(c)) {
                flush()
                indian(c, out)
            } else {
                other.append(c)
            }
        }
        flush()
        return out.toString()
    }

    /** Devanagari to Sinhala: the blocks whose marks are part of the word. */
    internal fun isIndian(c: Char): Boolean = c in '\u0900'..'\u0DFF'

    internal fun isMark(c: Char): Boolean = when (c.category) {
        CharCategory.NON_SPACING_MARK, CharCategory.COMBINING_SPACING_MARK, CharCategory.ENCLOSING_MARK -> true
        else -> false
    }

    /** Characters that only say how neighbours are drawn or where a line may break. */
    private fun ignored(c: Char): Boolean =
        c in '\u200B'..'\u200F' || c == '\u2060' || c == '\uFEFF' || c == '\u00AD' || c == '\u034F' || c in '\uFE00'..'\uFE0F'

    private fun indian(c: Char, out: StringBuilder) {
        when (c) {
            // The nukta, in each script that has one.
            '\u093C', '\u09BC', '\u0A3C', '\u0ABC', '\u0B3C', '\u0C3C', '\u0CBC' -> Unit
            // Letters written with their nukta already on.
            '\u0929' -> out.append('\u0928')
            '\u0931' -> out.append('\u0930')
            '\u0934' -> out.append('\u0933')
            '\u0958' -> out.append('\u0915')
            '\u0959' -> out.append('\u0916')
            '\u095A' -> out.append('\u0917')
            '\u095B' -> out.append('\u091C')
            '\u095C' -> out.append('\u0921')
            '\u095D' -> out.append('\u0922')
            '\u095E' -> out.append('\u092B')
            '\u095F' -> out.append('\u092F')
            '\u09DC' -> out.append('\u09A1')
            '\u09DD' -> out.append('\u09A2')
            '\u09DF' -> out.append('\u09AF')
            '\u0A33' -> out.append('\u0A32')
            '\u0A36' -> out.append('\u0A38')
            '\u0A59' -> out.append('\u0A16')
            '\u0A5A' -> out.append('\u0A17')
            '\u0A5B' -> out.append('\u0A1C')
            '\u0A5E' -> out.append('\u0A2B')
            '\u0B5C' -> out.append('\u0B21')
            '\u0B5D' -> out.append('\u0B22')
            // Signs and letters made of two parts.
            '\u09CB' -> out.append("\u09C7\u09BE")
            '\u09CC' -> out.append("\u09C7\u09D7")
            '\u0B48' -> out.append("\u0B47\u0B56")
            '\u0B4B' -> out.append("\u0B47\u0B3E")
            '\u0B4C' -> out.append("\u0B47\u0B57")
            '\u0B94' -> out.append("\u0B92\u0BD7")
            '\u0BCA' -> out.append("\u0BC6\u0BBE")
            '\u0BCB' -> out.append("\u0BC7\u0BBE")
            '\u0BCC' -> out.append("\u0BC6\u0BD7")
            '\u0C48' -> out.append("\u0C46\u0C56")
            '\u0CC0' -> out.append("\u0CBF\u0CD5")
            '\u0CC7' -> out.append("\u0CC6\u0CD5")
            '\u0CC8' -> out.append("\u0CC6\u0CD6")
            '\u0CCA' -> out.append("\u0CC6\u0CC2")
            '\u0CCB' -> out.append("\u0CC6\u0CC2\u0CD5")
            '\u0D4A' -> out.append("\u0D46\u0D3E")
            '\u0D4B' -> out.append("\u0D47\u0D3E")
            // Malayalam au, written as one sign, in two parts, or as its length mark alone: one.
            '\u0D4C', '\u0D57' -> {
                while (out.isNotEmpty() && out.last() == '\u0D46') out.deleteAt(out.lastIndex)
                out.append('\u0D57')
            }
            // A chillu already brings its virama, so one typed after it is not a second.
            '\u0D4D' -> if (out.isEmpty() || out.last() != '\u0D4D') out.append(c)
            '\u0DDA' -> out.append("\u0DD9\u0DCA")
            '\u0DDC' -> out.append("\u0DD9\u0DCF")
            '\u0DDD' -> out.append("\u0DD9\u0DCF\u0DCA")
            '\u0DDE' -> out.append("\u0DD9\u0DDF")
            // The Malayalam chillu letters: the consonant and the virama, as older text has them.
            '\u0D7A' -> out.append("\u0D23\u0D4D")
            '\u0D7B' -> out.append("\u0D28\u0D4D")
            '\u0D7C' -> out.append("\u0D30\u0D4D")
            '\u0D7D' -> out.append("\u0D32\u0D4D")
            '\u0D7E' -> out.append("\u0D33\u0D4D")
            '\u0D7F' -> out.append("\u0D15\u0D4D")
            else -> digit(c, out)
        }
    }

    private fun digit(c: Char, out: StringBuilder) {
        if (c.category == CharCategory.DECIMAL_DIGIT_NUMBER) out.append('0' + c.digitToInt()) else out.append(c)
    }

    private fun letter(c: Char, out: StringBuilder) {
        when (c) {
            '\u0640' -> Unit // The Arabic stretch mark.
            '\u0643' -> out.append('\u06A9') // Kaf.
            '\u064A', '\u0649' -> out.append('\u06CC') // Yeh.
            '\u0629' -> out.append('\u0647') // Teh marbuta.
            '\u0671' -> out.append('\u0627') // Alef wasla.
            in 'Ａ'..'Ｚ', in 'ａ'..'ｚ' -> out.append(c - 0xFEE0)
            in '\u30A1'..'\u30F6', '\u30FD', '\u30FE' -> out.append(c - 0x60) // Katakana as hiragana.
            else -> when (c.lowercaseChar()) {
                'ß' -> out.append("ss")
                'æ' -> out.append("ae")
                'œ' -> out.append("oe")
                'ø' -> out.append('o')
                'ł' -> out.append('l')
                'đ', 'ð' -> out.append('d')
                'þ' -> out.append("th")
                'ħ' -> out.append('h')
                'ı' -> out.append('i')
                else -> digit(c, out)
            }
        }
    }
}
