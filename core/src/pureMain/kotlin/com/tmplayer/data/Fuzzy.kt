package com.tmplayer.data

import com.tmplayer.platform.stripCombiningMarks


/**
 * Forgiving text matching for the two search boxes.
 *
 * Both are typed into badly: a remote's on-screen keyboard makes every letter a journey, and a
 * phone's keyboard autocorrects a series name into an English word. A plain `contains` answers
 * "nothing found" to both.
 *
 * So: accents are folded away, punctuation stops counting, a query is a set of words rather than a
 * string, and a candidate is a match when enough of those words land. One wrong word among right
 * ones is forgiven, and a word that is nearly right still scores.
 *
 * Pure and free of Android, so the whole of it is exercised by plain JVM tests.
 */
object Fuzzy {

    /**
     * Steps of the wider matching: vowel signs left out, words written together or apart, and two
     * typos in a long word. False gives the answers of before these three.
     */
    const val WIDE = true

    /** [WIDE], changeable by tests alone. */
    internal var wide = WIDE

    /**
     * Lower case, folded ([NameFold]), and nothing but words and single spaces. A word is letters,
     * digits and the vowel signs of the Indian scripts.
     *
     * The folding is what lets "Pokemon" find "Pok\u00E9mon".
     */
    fun normalize(text: String): String {
        val folded = NameFold.fold(text)
        val builder = StringBuilder(folded.length)
        for (character in folded) {
            when {
                // With the wider matching off, signs count for nothing, as before they were kept.
                !wide && NameFold.isIndian(character) && NameFold.isMark(character) -> Unit
                character.isLetterOrDigit() || NameFold.isMark(character) -> builder.append(character.lowercaseChar())
                else -> builder.append(' ')
            }
        }
        return builder.toString().trim().replace(SPACES, " ")
    }

    /**
     * The words of [text] as they were typed, only split and lower cased, never folded: the
     * Indian words Telegram is asked keep the vowel signs of their names.
     */
    fun typedWords(text: String): List<String> {
        val builder = StringBuilder(text.length)
        for (c in text) {
            builder.append(if (c.isLetterOrDigit() || NameFold.isMark(c) || c == '\u200C' || c == '\u200D') c else ' ')
        }
        return builder.toString().lowercase().split(' ').filter { word -> word.any { it.isLetterOrDigit() } }
    }

    fun tokens(text: String): List<String> =
        normalize(text).split(' ').filter { it.isNotEmpty() }

    /**
     * [tokens] with every way of writing an episode turned into one: "1x01", "S1E1", "s01 e01" and
     * "season 1 episode 1" all read "s01e01", so a query typed one way finds a file named another.
     * Season and episode numbers past 99 and 999 are left as written (a year, a resolution).
     */
    fun matchTokens(text: String): List<String> = episodeForm(tokens(text))

    /** [words] (already [normalize]d) with the episode codes in one form; see [matchTokens]. */
    internal fun episodeForm(words: List<String>): List<String> {
        if (words.isEmpty()) return words
        val out = ArrayList<String>(words.size)
        var i = 0
        while (i < words.size) {
            val word = words[i]
            val next = words.getOrNull(i + 1)
            val afterNext = words.getOrNull(i + 2)
            val afterThat = words.getOrNull(i + 3)
            // "season 1 episode 2", "s01 e02": two or four words that are one code.
            if (word == "season" && next != null && afterNext == "episode" && afterThat != null) {
                val code = code(next, afterThat)
                if (code != null) { out += code; i += 4; continue }
            }
            if (next != null && SEASON_ONLY.matches(word) && EPISODE_ONLY.matches(next)) {
                val code = code(word.drop(1), next.drop(1))
                if (code != null) { out += code; i += 2; continue }
            }
            out += oneCode(word) ?: word
            i++
        }
        return out
    }

    /** "1x01" or "s1e1" as "s01e01"; null for any other word. */
    private fun oneCode(word: String): String? {
        CROSS.matchEntire(word)?.let { return code(it.groupValues[1], it.groupValues[2]) }
        SEASON_EPISODE.matchEntire(word)?.let { return code(it.groupValues[1], it.groupValues[2]) }
        return null
    }

    private fun code(season: String, episode: String): String? {
        val s = season.toIntOrNull()?.takeIf { it in 0..99 && season.length <= 2 } ?: return null
        val e = episode.toIntOrNull()?.takeIf { it in 0..999 && episode.length <= 3 } ?: return null
        return "s" + s.toString().padStart(2, '0') + "e" + e.toString().padStart(2, '0')
    }

    /**
     * The words Telegram is asked beside the query as typed: [typedWords], with the accents off
     * every word of another script, since release names are mostly written without them.
     */
    fun serverWords(text: String): List<String> =
        typedWords(text).map { if (it.any(NameFold::isIndian)) it else stripCombiningMarks(it) }

    /** A typed query, read once. */
    internal class Prepared(raw: String) {
        /** Its words, episode codes in one form. */
        val words: List<String>

        /** Its words as written, for the strict match ([starts]). */
        val plain: List<String> = tokens(raw)

        init {
            words = episodeForm(plain)
        }

        val joined: String = words.joinToString(" ")
        val runs: List<Run> = runsOf(words)
        val plainRuns: List<Run> = runsOf(plain)

        /** [count] neighbouring words from [first], written together. */
        class Run(val first: Int, val count: Int, val text: String)

        private fun runsOf(words: List<String>): List<Run> {
            val out = ArrayList<Run>()
            for (first in words.indices) {
                for (count in 2..minOf(MAX_JOINED, words.size - first)) {
                    val text = words.subList(first, first + count).joinToString("")
                    if (text.length >= MIN_JOINED) out += Run(first, count, text)
                }
            }
            return out
        }
    }

    /**
     * [text] as [score] and [starts] read it: [normalize]d, and where the episode codes read
     * otherwise ([matchTokens]) that form too, after a line break.
     */
    internal fun fold(text: String): String {
        val words = tokens(text)
        val plain = words.joinToString(" ")
        val episodes = episodeForm(words)
        return if (episodes == words) plain else plain + "\n" + episodes.joinToString(" ")
    }

    /**
     * How well [candidate] answers [query], or zero when it does not.
     *
     * The scale is deliberately coarse: an exact word beats a prefix beats a substring beats a
     * near miss. Fine-grained scoring would only shuffle results that are all equally right.
     * Episode codes count as one whatever their form ([matchTokens]).
     */
    fun score(candidate: String, query: String): Int {
        val prepared = Prepared(query)
        if (prepared.words.isEmpty()) return 1
        return score(fold(candidate), prepared)
    }

    /** [score] of a [fold]ed candidate. */
    internal fun score(folded: String, query: Prepared): Int {
        val words = query.words
        if (words.isEmpty()) return 1
        val from = folded.indexOf('\n') + 1
        val to = folded.length
        if (from >= to) return 0

        val best = IntArray(words.size) { wordScore(folded, from, to, words[it]) }
        // Words written together on one side and apart on the other: a third look, for what the
        // plain one did not find.
        if (wide && best.any { it == 0 }) {
            for (i in words.indices) {
                if (best[i] == 0 && words[i].length >= MIN_JOINED && joinedInName(folded, from, to, words[i])) best[i] = SUBSTRING
            }
            for (run in query.runs) {
                val span = run.first until run.first + run.count
                if (span.none { best[it] == 0 } || !startsWord(folded, from, to, run.text)) continue
                for (i in span) if (best[i] == 0) best[i] = SUBSTRING
            }
        }

        // Half the words, rounded up. Typing five words and getting one wrong should still find
        // the thing; typing five and getting four wrong is a different search.
        val required = (words.size + 1) / 2
        if (best.count { it > 0 } < required) return 0

        var total = best.sum()
        // The whole query as one run of characters, which is what an exact search feels like.
        // Worth a large bonus so a true match sorts above everything that merely shares words.
        if (folded.indexOf(query.joined, from) >= 0) total += WHOLE_QUERY_BONUS
        return total
    }

    /**
     * The strict match: every word of the query starts a word of the [fold]ed text, in any order,
     * with vowel signs left out or words written together allowed, typos never.
     */
    internal fun starts(folded: String, query: Prepared): Boolean {
        val words = query.plain
        if (words.isEmpty()) return false
        val end = folded.indexOf('\n')
        val to = if (end < 0) folded.length else end
        if (to == 0) return false
        val found = BooleanArray(words.size) { i ->
            val word = words[i]
            startsWord(folded, 0, to, word) || bare(folded, 0, to, word, atStart = true) ||
                (wide && word.length >= MIN_JOINED && joinedInName(folded, 0, to, word))
        }
        if (wide) {
            for (run in query.plainRuns) {
                val span = run.first until run.first + run.count
                if (span.any { !found[it] } && startsWord(folded, 0, to, run.text)) for (i in span) found[i] = true
            }
        }
        return found.all { it }
    }

    /** The typed [query], read once for as many [score]s as there are names. */
    internal fun prepare(query: String): Prepared = Prepared(query)

    /** [items] that answer [query], best first and otherwise in the order they arrived. */
    fun <T> rank(items: List<T>, query: String, key: (T) -> String): List<T> {
        if (query.isBlank()) return items
        val prepared = prepare(query)
        return ranked(items) { if (prepared.words.isEmpty()) 1 else score(fold(key(it)), prepared) }
    }

    /**
     * [rank] of videos by [MediaItem.searchText], each folded once for all the words ever typed,
     * or by the title the viewer gave one, whichever answers better.
     */
    internal fun rankVideos(items: List<MediaItem>, query: String): List<MediaItem> {
        if (query.isBlank()) return items
        val prepared = prepare(query)
        val corrections = VideoCorrections.current
        return ranked(items) { item ->
            if (prepared.words.isEmpty()) return@ranked 1
            val own = corrections[item.id]?.title?.let { score(fold(it), prepared) } ?: 0
            maxOf(own, score(item.searchFolded, prepared))
        }
    }

    private inline fun <T> ranked(items: List<T>, score: (T) -> Int): List<T> = items
        .map { it to score(it) }
        .filter { it.second > 0 }
        .sortedByDescending { it.second }
        .map { it.first }

    private fun startsWord(text: String, from: Int, to: Int, word: String): Boolean {
        var at = text.indexOf(word, from)
        while (at >= 0 && at + word.length <= to) {
            if (at == from || text[at - 1] == ' ') return true
            at = text.indexOf(word, at + 1)
        }
        return false
    }

    /** The best one typed [word] does against any word of [text] between [from] and [to]. */
    private fun wordScore(text: String, from: Int, to: Int, word: String): Int {
        // A typed word has no space, so every place it is found lies within one word.
        var best = 0
        var at = text.indexOf(word, from)
        while (at >= 0 && at + word.length <= to && best < EXACT) {
            val start = at == from || text[at - 1] == ' '
            val end = at + word.length == to || text[at + word.length] == ' '
            val here = if (!start) SUBSTRING else if (end) EXACT else PREFIX
            if (here > best) best = here
            at = text.indexOf(word, at + 1)
        }
        if (best > 0) return best
        if (bare(text, from, to, word, atStart = false)) return TYPO
        // Typos only for words long enough that one wrong letter is a typo rather than a different
        // word: at three characters "the" and "she" are one edit apart and mean nothing alike.
        // Nor for numbers and episode codes: "s01e02" one letter from "s01e01" is the next episode.
        if (word.length < MIN_TYPO_LENGTH || word.any { it.isDigit() }) return 0
        var two = false
        // Typed without signs, a typo is measured against the name without its own.
        val signless = word.any(NameFold::isIndian) && word.none(NameFold::isMark)
        var start = from
        while (start < to) {
            var end = text.indexOf(' ', start)
            if (end < 0 || end > to) end = to
            if (signless && nearlyEqual(text.substring(start, end).filterNot(NameFold::isMark), word)) {
                if (end - start >= MIN_TYPO_LENGTH) return TYPO
            }
            val length = end - start
            if (length >= MIN_TYPO_LENGTH && length - word.length in -2..2) {
                if (length - word.length in -1..1) {
                    val candidate = text.substring(start, end)
                    if (nearlyEqual(candidate, word)) return TYPO
                }
                if (wide && !two && length >= MIN_TWO_TYPOS && word.length >= MIN_TWO_TYPOS && text[start] == word[0]) {
                    two = twoEdits(text, start, end, word)
                }
            }
            start = end + 1
        }
        return if (two) TWO_TYPOS else 0
    }

    /**
     * Whether [word] agrees with a word of [text] once the vowel signs of both are left out. Signs
     * typed ask for [MIN_BARE] letters besides them: two letters and another sign is another word.
     * Typed without signs, any length is found.
     * Only the Indian scripts keep their signs, so no other word is looked at twice.
     */
    private fun bare(text: String, from: Int, to: Int, word: String, atStart: Boolean): Boolean {
        if (word.none(NameFold::isIndian)) return false
        val letters = word.filterNot(NameFold::isMark)
        if (letters.isEmpty()) return false
        if (letters.length < MIN_BARE && letters.length < word.length) return false
        for (start in from until to) {
            if (NameFold.isMark(text[start]) || (atStart && !opensWord(text, from, start))) continue
            var at = start
            var i = 0
            while (at < to && i < letters.length) {
                if (text[at] == letters[i]) i++ else if (!NameFold.isMark(text[at])) break
                at++
            }
            if (i == letters.length) return true
        }
        return false
    }

    private fun opensWord(text: String, from: Int, at: Int): Boolean = at == from || text[at - 1] == ' '

    /**
     * Whether [word] is what up to [MAX_JOINED] neighbouring words of [text] spell together, or how
     * they begin. So that short words do not hit across a border ("then" in "The Night", "asin" in
     * "As In"), one of the parts has [MIN_PART] letters, and a last part that stops inside its word
     * has as many.
     */
    private fun joinedInName(text: String, from: Int, to: Int, word: String): Boolean {
        for (start in from until to) {
            if (text[start] != word[0] || !opensWord(text, from, start)) continue
            var at = start
            var i = 0
            var words = 1
            var part = 0
            var longest = 0
            while (at < to && i < word.length) {
                if (text[at] == ' ') {
                    if (words == MAX_JOINED) break
                    words++
                    part = 0
                } else if (text[at] == word[i]) {
                    i++
                    part++
                    longest = maxOf(longest, part)
                } else {
                    break
                }
                at++
            }
            val whole = at == to || text[at] == ' '
            if (i == word.length && words > 1 && longest >= MIN_PART && (whole || part >= MIN_PART)) return true
        }
        return false
    }

    /**
     * Whether two insertions, deletions, substitutions or swaps at most turn the word of [text]
     * from [start] to [end] into [word]. Never with a digit in it. Stops as soon as a third is
     * certain, and fills only the few cells beside the diagonal.
     */
    private fun twoEdits(text: String, start: Int, end: Int, word: String): Boolean {
        val length = end - start
        if (word.length > MAX_TWO_TYPOS || length > MAX_TWO_TYPOS) return false
        for (i in start until end) if (text[i].isDigit()) return false
        val over = 3
        var twoBack = IntArray(word.length + 1) { over }
        var back = IntArray(word.length + 1) { minOf(it, over) }
        var row = IntArray(word.length + 1)
        for (i in 1..length) {
            row.fill(over)
            row[0] = minOf(i, over)
            var least = row[0]
            val c = text[start + i - 1]
            for (j in maxOf(1, i - 2)..minOf(word.length, i + 2)) {
                var cost = minOf(back[j] + 1, row[j - 1] + 1, back[j - 1] + if (c == word[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && c == word[j - 2] && text[start + i - 2] == word[j - 1]) cost = minOf(cost, twoBack[j - 2] + 1)
                row[j] = minOf(cost, over)
                least = minOf(least, row[j])
            }
            if (least >= over) return false
            val spare = twoBack
            twoBack = back
            back = row
            row = spare
        }
        return back[word.length] < over
    }

    /**
     * Whether [a] and [b] are one typo apart.
     *
     * Two shapes count: one insertion, deletion or substitution, or a swapped pair of neighbouring
     * letters. The swap needs naming separately because it is two edits by the usual arithmetic
     * while being the commonest typing mistake there is ("freinds" for "friends").
     */
    internal fun nearlyEqual(a: String, b: String): Boolean =
        withinOneEdit(a, b) || oneTransposition(a, b)

    /** Same letters, with exactly one adjacent pair swapped. */
    private fun oneTransposition(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        val differing = a.indices.filter { a[it] != b[it] }
        if (differing.size != 2) return false
        val (first, second) = differing
        return second == first + 1 && a[first] == b[second] && a[second] == b[first]
    }

    /**
     * Whether one insertion, deletion or substitution turns [a] into [b].
     *
     * Anything two or more edits away is a different word, so the walk stops at the first mismatch
     * it cannot absorb rather than building a full edit-distance matrix.
     */
    internal fun withinOneEdit(a: String, b: String): Boolean {
        if (a == b) return true
        val (shorter, longer) = if (a.length <= b.length) a to b else b to a
        if (longer.length - shorter.length > 1) return false

        var shortIndex = 0
        var longIndex = 0
        var edited = false
        while (shortIndex < shorter.length && longIndex < longer.length) {
            if (shorter[shortIndex] == longer[longIndex]) {
                shortIndex++
                longIndex++
                continue
            }
            if (edited) return false
            edited = true
            // Same length means the differing character was substituted, so both sides move on.
            // Different lengths mean the longer one has a character the shorter does not.
            if (shorter.length == longer.length) shortIndex++
            longIndex++
        }
        return true
    }

    private val SPACES = Regex(" +")
    private val CROSS = Regex("""(\d{1,2})x(\d{1,3})""")
    private val SEASON_EPISODE = Regex("""s(\d{1,2})e(\d{1,3})""")
    private val SEASON_ONLY = Regex("""s\d{1,2}""")
    private val EPISODE_ONLY = Regex("""e\d{1,3}""")

    private const val EXACT = 4
    private const val PREFIX = 3
    private const val SUBSTRING = 2
    private const val TYPO = 2
    private const val TWO_TYPOS = 1
    private const val MIN_TYPO_LENGTH = 4
    private const val MIN_TWO_TYPOS = 8

    /** Two typos are not looked for in a longer word than any a person types. */
    private const val MAX_TWO_TYPOS = 64
    private const val MIN_BARE = 3
    private const val MIN_JOINED = 4
    private const val MAX_JOINED = 4
    private const val MIN_PART = 3
    private const val WHOLE_QUERY_BONUS = 8
}
