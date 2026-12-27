package com.tmplayer.data

/**
 * A name as the patterns can read it, whatever wrote it. Plain ASCII is returned as it is after one
 * scan. Otherwise: accents composed (a name made on a Mac keeps them apart), every space a plain
 * one, direction marks out, heavy and full width brackets, colons and signs made plain.
 */
internal object NameText {
    fun plain(text: String): String {
        if (text.all { it.code < 0x80 }) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c.code < 0x80 -> out.append(c)
                // A letter and its accent written apart.
                c.code in 0x0300..0x036F && out.isNotEmpty() -> {
                    val one = composed(out.last(), c)
                    if (one != null) out.deleteAt(out.length - 1).append(one) else out.append(c)
                }
                c.code in 0x2066..0x2069 || c.code == 0x061C || c.code == 0x200E || c.code == 0x200F || c.code in 0x202A..0x202E -> Unit
                c.code == 0x00A0 || c.code == 0x3000 || c.code == 0x202F || c.code in 0x2000..0x200A -> out.append(' ')
                c == '【' || c == '〔' -> out.append('[')
                c == '】' || c == '〕' -> out.append(']')
                c == '《' || c == '〈' || c == '「' || c == '『' || c == '》' || c == '〉' || c == '」' || c == '』' -> out.append(' ')
                // Full width ASCII: "（２０２０）：".
                c.code in 0xFF01..0xFF5E -> out.append((c.code - 0xFEE0).toChar())
                else -> out.append(c)
            }
            i++
        }
        return out.toString()
    }

    /** [text] with every script's digits as 0 to 9: the same length, so positions carry over. */
    fun asciiDigits(text: String): String {
        var out: CharArray? = null
        for (i in text.indices) {
            val c = text[i]
            if (c.code < 0x80) continue
            val value = digitValue(c)
            if (value < 0) continue
            val chars = out ?: text.toCharArray().also { out = it }
            chars[i] = '0' + value
        }
        return out?.concatToString() ?: text
    }

    /** Arabic, Persian, Devanagari, Bengali, the other Indian scripts, Thai and full width digits. */
    private fun digitValue(c: Char): Int {
        val code = c.code
        for (zero in DIGIT_ZEROS) if (code >= zero && code <= zero + 9) return code - zero
        return -1
    }

    private val DIGIT_ZEROS = intArrayOf(0x0660, 0x06F0, 0x0966, 0x09E6, 0x0A66, 0x0AE6, 0x0B66, 0x0BE6, 0x0C66, 0x0CE6, 0x0D66, 0x0E50, 0xFF10)

    /** The accented letter [base] and [mark] make, for the Latin letters names are written in. */
    private fun composed(base: Char, mark: Char): Char? {
        val marked = MARKS[mark] ?: return null
        val at = marked.first.indexOf(base)
        return if (at < 0) null else marked.second[at]
    }

    private val MARKS: Map<Char, Pair<String, String>> = mapOf(
        '̀' to ("aeiouAEIOU" to "àèìòùÀÈÌÒÙ"),
        '́' to ("aeiouycnszrlAEIOUYCNSZRL" to "áéíóúýćńśźŕĺÁÉÍÓÚÝĆŃŚŹŔĹ"),
        '̂' to ("aeiouAEIOU" to "âêîôûÂÊÎÔÛ"),
        '̃' to ("aonAON" to "ãõñÃÕÑ"),
        '̈' to ("aeiouyAEIOU" to "äëïöüÿÄËÏÖÜ"),
        '̧' to ("csCS" to "çşÇŞ"),
        '̌' to ("cdenrstzCDENRSTZ" to "čďěňřšťžČĎĚŇŘŠŤŽ"),
        '̆' to ("agAG" to "ăğĂĞ"),
        '̊' to ("auAU" to "åůÅŮ"),
        '̇' to ("zeIZE" to "żėİŻĖ"),
    )
}
