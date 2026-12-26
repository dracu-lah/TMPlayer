package com.tmplayer.data

import kotlin.concurrent.Volatile

/**
 * "Word number" and "number word" in every language of [NameWords]: "Staffel 2 Folge 5",
 * "2 сезон 5 серия", "الموسم الثاني الحلقة 5", "第二季第5集", "시즌 2 5화". The parser asks it
 * after the written codes ("S02E05"), and Search can ask the same, so the two never differ.
 *
 * A number is always required: a season word with none is a title. Each number belongs to the word
 * that claims it first. Words are looked up one by one, never by pattern, and edges are "no letter,
 * mark or digit here" on every platform.
 */
internal object NumberedWords {

    /** What the name says: each number with where its words start and end, -1 where there is none. */
    class Found {
        var season: Int? = null
        var seasonTo: Int? = null
        var seasonAt = -1
        var seasonEnd = -1
        var episode: Int? = null
        var last: Int? = null
        var episodeAt = -1
        var episodeEnd = -1
        var part: Int? = null
        var partAt = -1
        /** A count of a season's episodes ("全24集"): a pack, never an episode. */
        var totalAt = -1
    }

    private val SEASON = NameWords.words("season")
    private val EPISODE = NameWords.words("episode")
    private val PART = NameWords.words("part")
    private val WEAK = NameWords.words("weakseason")

    private val FIRST_WORDS: Set<String> = NameWords.ROWS.flatMapTo(HashSet()) { row -> row.words.split('|').map { it.substringBefore(' ') } }

    /** The first three letters of every Latin word that opens a table entry: one bit each. */
    private val LATIN_STARTS: BooleanArray = BooleanArray(27 * 27 * 27).also { bits ->
        for (word in FIRST_WORDS) {
            val bit = startOf(word, 0)
            if (bit >= 0) bits[bit] = true
        }
    }

    /** The letters at [at] as one number, a word of two having no third; -1 where they are not Latin. */
    private fun startOf(text: String, at: Int): Int {
        fun letter(i: Int) = if (i >= text.length) -1 else (text[i].code or 32) - 'a'.code
        val a = letter(at)
        val b = letter(at + 1)
        if (a !in 0..25 || b !in 0..25) return -1
        val c = letter(at + 2)
        return (a * 27 + b) * 27 + if (c in 0..25) c else 26
    }

    /**
     * Whether any word of [text] can be in a table, asked before the text is cut into words: most
     * names are plain Latin ones with none, and a weak TV stick reads thousands of them. A letter
     * past ASCII is let through.
     */
    private fun mayHoldWord(text: String): Boolean {
        var inWord = false
        for (i in text.indices) {
            val c = text[i]
            val letter = c in 'a'..'z' || c in 'A'..'Z'
            if (!letter && c.code >= 0x80 && c.isLetter()) return true
            if (letter && !inWord) {
                val bit = startOf(text, i)
                if (bit >= 0 && LATIN_STARTS[bit]) return true
            }
            inWord = letter
        }
        return false
    }

    /** A name is asked about more than once while it is read: its words are cut up once. */
    private class Cut(val text: String, val tokens: List<Token>)

    @Volatile private var lastCut: Cut? = null

    private fun tokensOf(text: String): List<Token> {
        lastCut?.takeIf { it.text == text }?.let { return it.tokens }
        return tokens(text).also { lastCut = Cut(text, it) }
    }

    /** Arabic writes a season or an episode out: "the second season". */
    private val ORDINALS = listOf(
        "الأول|الاول|الأولى|الاولى", "الثاني|الثانية", "الثالث|الثالثة", "الرابع|الرابعة", "الخامس|الخامسة",
        "السادس|السادسة", "السابع|السابعة", "الثامن|الثامنة", "التاسع|التاسعة", "العاشر|العاشرة",
    ).withIndex().flatMap { (i, words) -> words.split('|').map { it to i + 1 } }.toMap()

    private val ORDINAL_SUFFIXES = setOf("ª", "º", "st", "nd", "rd", "th", "er", "e", "ème", "й", "ий", "ой", "я")

    private const val MAX_PHRASE = 3

    private class Token(val start: Int, val end: Int, val number: Boolean, val word: Boolean, val text: String)

    private fun isWordChar(c: Char): Boolean {
        if (c.isLetter() || c == '‌' || c == '‍') return true
        if (c.code < 0x0300) return false
        val category = c.category
        return category == CharCategory.NON_SPACING_MARK || category == CharCategory.COMBINING_SPACING_MARK ||
            category == CharCategory.ENCLOSING_MARK
    }

    private fun tokens(text: String): List<Token> {
        val out = ArrayList<Token>(24)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            var j = i + 1
            when {
                c.isWhitespace() -> Unit
                c in '0'..'9' -> {
                    while (j < text.length && text[j] in '0'..'9') j++
                    out += Token(i, j, number = true, word = false, text = text.substring(i, j))
                }
                c == 'ª' || c == 'º' -> out += Token(i, j, number = false, word = true, text = c.toString())
                isWordChar(c) -> {
                    while (j < text.length && isWordChar(text[j]) && text[j] != 'ª' && text[j] != 'º') j++
                    // Turkish capital dotted I lower cases to an i and a dot of its own.
                    out += Token(i, j, number = false, word = true, text = text.substring(i, j).lowercase().replace("i̇", "i"))
                }
                else -> out += Token(i, j, number = false, word = false, text = c.toString())
            }
            i = j
        }
        return out
    }

    /** The phrase of up to [MAX_PHRASE] words at [from] that [table] holds: its length in tokens and its place. */
    private fun phrase(tokens: List<Token>, from: Int, table: Map<String, String>): Pair<Int, String>? {
        // Most words open no entry of any table, and are joined to nothing.
        if (!tokens[from].word || tokens[from].text !in FIRST_WORDS) return null
        var joined = tokens[from].text
        var best: Pair<Int, String>? = table[joined]?.let { 1 to it }
        var n = 1
        while (n < MAX_PHRASE && from + n < tokens.size && tokens[from + n].word) {
            joined = joined + " " + tokens[from + n].text
            n++
            table[joined]?.let { best = n to it }
        }
        return best
    }

    /** A number of a season or an episode, never a year and never the "720" of "720p". */
    private fun usable(text: String, token: Token, glued: Boolean = false): Boolean {
        if (!token.number || token.text.length > 4) return false
        if (token.end < text.length && text[token.end] in "pPiIkKxX") return false
        // "ح5" is its word and number; "x264" as a number before a word is neither.
        if (!glued && token.start > 0 && text[token.start - 1].isLetterOrDigit()) return false
        return !(token.text.length == 4 && token.text.toInt() in 1900..2099)
    }

    private const val SEPARATORS = ".:#№([_"

    /** The token of the number after the word ending at [at], or -1. */
    private fun numberAfter(text: String, tokens: List<Token>, at: Int): Int {
        var i = at
        var skipped = 0
        while (i < tokens.size && skipped <= 2) {
            val t = tokens[i]
            if (t.number) return if (usable(text, t, glued = true)) i else -1
            if (t.word && t.text in ORDINALS) return i
            if (!(t.text.length == 1 && t.text[0] in SEPARATORS) && t.text != "no" && t.text != "nr" && t.text != "نمبر") return -1
            i++
            skipped++
        }
        return -1
    }

    /** The token of the number before the word at [at], or -1. */
    private fun numberBefore(text: String, tokens: List<Token>, at: Int): Int {
        var i = at - 1
        var skipped = 0
        while (i >= 0 && skipped <= 2) {
            val t = tokens[i]
            if (t.number) return if (usable(text, t)) i else -1
            val between = t.text in ORDINAL_SUFFIXES || t.text == "." || t.text == "-" || t.text == "°" || t.text == "'"
            if (!between) return -1
            i--
            skipped++
        }
        return -1
    }

    private fun value(token: Token): Int? = if (token.number) token.text.toIntOrNull() else ORDINALS[token.text]

    fun find(text: String): Found {
        val found = Found()
        if (hasCjk(text)) cjk(text, found)
        if (text.none { it in '0'..'9' || it in 'ء'..'ي' } || !mayHoldWord(text)) return found
        val tokens = tokensOf(text)
        val used = HashSet<Int>()
        var weakAt = -1
        var weak: Int? = null
        var weakEnd = -1
        for (i in tokens.indices) {
            // "8 серий" counts a season's episodes, it names none of them.
            if (tokens[i].text in COUNTS && i > 0 && tokens[i - 1].number && found.totalAt < 0) found.totalAt = tokens[i - 1].start
            val season = phrase(tokens, i, SEASON)
            val episode = if (season == null) phrase(tokens, i, EPISODE) else null
            val other = if (season == null && episode == null) phrase(tokens, i, WEAK) ?: phrase(tokens, i, PART) else null
            val hit = season ?: episode ?: other ?: continue
            val (length, place) = hit
            val before = if (place == "before") -1 else numberBefore(text, tokens, i).takeIf { it !in used } ?: -1
            val after = if (place == "after") -1 else numberAfter(text, tokens, i + length).takeIf { it !in used } ?: -1
            // "2 сезон 5 серия": the number after this word is the next word's.
            val takeBefore = before >= 0 && (
                after < 0 || (place == "both" && after + 1 < tokens.size && isNumbered(tokens, after + 1))
                )
            val at = if (takeBefore) before else after
            if (at < 0) continue
            var number = value(tokens[at]) ?: continue
            var last: Int? = null
            var from = at
            var to = at
            // "1-8 серии", "Temporadas 1-3".
            if (takeBefore && at >= 2 && tokens[at - 1].text in RANGE && tokens[at - 2].number) {
                val first = value(tokens[at - 2])
                if (first != null && first < number) {
                    last = number
                    number = first
                    from = at - 2
                }
            } else if (!takeBefore && at + 2 < tokens.size && tokens[at + 1].text in RANGE && usable(text, tokens[at + 2])) {
                val second = value(tokens[at + 2])
                if (second != null && second > number && !(at + 3 < tokens.size && isNumbered(tokens, at + 3))) {
                    last = second
                    to = at + 2
                }
            }
            used += at
            val start = minOf(tokens[i].start, tokens[from].start)
            val end = maxOf(tokens[i + length - 1].end, tokens[to].end)
            when {
                season != null -> if (found.season == null && number <= MAX_SEASON) {
                    found.season = number
                    found.seasonTo = last?.takeIf { it <= MAX_SEASON }
                    found.seasonAt = start
                    found.seasonEnd = end
                }
                episode != null -> if (found.episode == null) {
                    found.episode = number
                    found.last = last
                    found.episodeAt = start
                    found.episodeEnd = end
                } else if (found.last == null && number > found.episode!! &&
                    text.substring(found.episodeEnd, start).trim().let { it == "~" || it == "-" }
                ) {
                    found.last = number
                    found.episodeEnd = end
                }
                phrase(tokens, i, WEAK) != null && weak == null -> {
                    weak = number
                    weakAt = start
                    weakEnd = end
                }
                else -> if (found.part == null && number in 1..MAX_PARTS && phrase(tokens, i, PART) != null) {
                    found.part = number
                    found.partAt = start
                }
            }
        }
        // "Phần 2 Tập 5": a weak word is a season beside an episode, and a part otherwise.
        val weakValue = weak
        if (weakValue != null) {
            if (found.episode != null && found.season == null) {
                found.season = weakValue
                found.seasonAt = weakAt
                found.seasonEnd = weakEnd
            } else if (found.part == null && weakValue in 1..MAX_PARTS) {
                found.part = weakValue
                found.partAt = weakAt
            }
        }
        // "भाग १२": past the few pieces one video is cut into, a part word counts episodes.
        val counted = found.part == null && found.episode == null
        if (counted && found.season == null) longPart(text, tokens, found)
        return found
    }

    private fun longPart(text: String, tokens: List<Token>, found: Found) {
        for (i in tokens.indices) {
            // "Calle del 57", "Teil 12": a Latin part word is an ordinary word too often.
            if (!tokens[i].word || tokens[i].text[0].code < 0x0370) continue
            val (length, _) = phrase(tokens, i, PART) ?: continue
            val at = numberAfter(text, tokens, i + length)
            val number = if (at < 0) continue else value(tokens[at]) ?: continue
            if (number <= MAX_PARTS) continue
            found.episode = number
            found.episodeAt = tokens[i].start
            found.episodeEnd = tokens[at].end
            return
        }
    }

    private val COUNTS = setOf("серий", "серії з", "集全")

    private val RANGE = setOf("-", "~")

    private fun isNumbered(tokens: List<Token>, at: Int): Boolean =
        phrase(tokens, at, SEASON) != null || phrase(tokens, at, EPISODE) != null

    private const val MAX_SEASON = 99
    private const val MAX_PARTS = 9

    private val HARD = NameWords.words("hard")
    private val SOFT = NameWords.words("soft")
    private val LANG = NameWords.words("lang")

    /**
     * Where the title of [text] stops because of a word that says how the file is voiced,
     * subtitled or that it is whole, or null. A word that is also a plain one ("Latino", "VF")
     * needs a release tag after it ([tagged]); neither it nor a subtitle word cuts right before a year.
     * [keep] says the title would be left as no title.
     */
    fun tagCut(text: String, limit: Int, tagged: (Int) -> Boolean, keep: (Int) -> Boolean): Int? {
        if (!mayHoldWord(text)) return null
        val tokens = tokensOf(text)
        for (i in 1 until tokens.size) {
            val hard = phrase(tokens, i, HARD)
            val soft = if (hard == null) phrase(tokens, i, SOFT) else null
            val lang = if (hard == null && soft == null) phrase(tokens, i, LANG) else null
            val length = (hard ?: soft ?: lang)?.first ?: continue
            val at = tokens[i].start
            if (at >= limit) return null
            if (hard == null && yearNext(tokens, i + length)) continue
            if (lang != null && !tagged(tokens[i + length - 1].end)) continue
            if (keep(at)) continue
            return at
        }
        return null
    }

    private fun yearNext(tokens: List<Token>, from: Int): Boolean {
        var i = from
        while (i < tokens.size && !tokens[i].number && !tokens[i].word) i++
        val t = tokens.getOrNull(i) ?: return false
        return t.number && t.text.length == 4 && t.text.toInt() in 1900..2099
    }

    private fun hasCjk(text: String): Boolean = text.any {
        it in '぀'..'ヿ' || it in '㐀'..'鿿' || it in '가'..'힯'
    }

    private const val NUMERAL = """(\d{1,4}|[一二两三四五六七八九十百零]{1,5})"""
    private val CJK_SEASON = Regex("""第\s*$NUMERAL\s*[季期部]|(?:シーズン|시즌)\s*$NUMERAL""")
    private val CJK_EPISODE = Regex("""第\s*$NUMERAL\s*[集話话回]|$NUMERAL\s*[화회](?![가-힯])|(?:エピソード|에피소드)\s*$NUMERAL|#\s?(\d{1,4})""")
    private val CJK_TOTAL = Regex("""[全共]\s*$NUMERAL\s*[集話话]""")

    /** "(2021) 上": the first or the second half, standing alone at the end. */
    private val CJK_PART = Regex("""[)\]\s](前編|後編|上集|下集|上|下)\s*$""")

    private fun cjk(text: String, found: Found) {
        CJK_TOTAL.find(text)?.let { found.totalAt = it.range.first }
        CJK_PART.find(text)?.let { m ->
            found.part = if (m.groupValues[1].first() in "上前") 1 else 2
            found.partAt = m.range.first + 1
        }
        CJK_SEASON.find(text)?.let { m ->
            val n = numeral(m.groupValues.drop(1).first { it.isNotEmpty() })
            if (n != null && n <= MAX_SEASON) {
                found.season = n
                found.seasonAt = m.range.first
                found.seasonEnd = m.range.last + 1
            }
        }
        for (m in CJK_EPISODE.findAll(text)) {
            if (found.totalAt >= 0 && m.range.first >= found.totalAt && m.range.first < found.totalAt + 3) continue
            val n = numeral(m.groupValues.drop(1).first { it.isNotEmpty() }) ?: continue
            if (found.episode == null) {
                found.episode = n
                found.episodeAt = m.range.first
                found.episodeEnd = m.range.last + 1
            } else if (n > found.episode!! && text.substring(found.episodeEnd, m.range.first).trim().let { it == "~" || it == "-" }) {
                found.last = n
                found.episodeEnd = m.range.last + 1
            }
        }
    }

    /** "12", "十二", "二十三". */
    private fun numeral(text: String): Int? {
        text.toIntOrNull()?.let { return it }
        var total = 0
        var digit = 0
        for (c in text) {
            when (c) {
                '百' -> { total += maxOf(1, digit) * 100; digit = 0 }
                '十' -> { total += maxOf(1, digit) * 10; digit = 0 }
                '零' -> Unit
                '两' -> digit = 2
                else -> digit = "一二三四五六七八九".indexOf(c) + 1
            }
        }
        return (total + digit).takeIf { it > 0 }
    }
}
