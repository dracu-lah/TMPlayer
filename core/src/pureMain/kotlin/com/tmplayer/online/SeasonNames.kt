package com.tmplayer.online

/**
 * Which season of a show a file that names no season belongs to: season N when the file's title is,
 * word for word, the provider's name of season N ("Clannad after story" for TMDB's season 2,
 * "Clannad: After Story"). No likeness score and no "starts with": a wrong season is worse than
 * none, so anything doubtful answers null.
 */
object SeasonNames {

    /** The longest name read, in letters; a title past it names no season. */
    const val MAX_NAME = 200

    /** The highest season number taken. */
    const val MAX_SEASON = 200

    /** The season of [seasons] (number to name) that [title] names, or null. [showNames] are the show's own names. */
    fun seasonOf(title: String, showNames: List<String>, seasons: Map<Int, String>): Int? {
        if (title.length > MAX_NAME) return null
        val wanted = MetaMatch.normalise(title)
        if (wanted.isEmpty()) return null
        val shows = showNames.map { MetaMatch.normalise(it.take(MAX_NAME)) }.filter { it.isNotEmpty() }
        // The show's own name: season 1 is often called the same.
        if (wanted in shows) return null
        val named = seasons.entries.filter { (_, raw) ->
            val name = MetaMatch.normalise(raw.take(MAX_NAME))
            name.isNotEmpty() && !plain(name, shows) && (wanted == name || shows.any { wanted == "$it $name" })
        }
        return named.singleOrNull()?.key?.takeIf { it in 1..MAX_SEASON }
    }

    /**
     * A normalised season name that only counts ("Season 2", "Part II", "Book Two", "2nd Season",
     * "第2季", "Staffel 2", a bare number or year), with or without the show's name before it: it
     * says which season only to whoever already knows, and a file of that name is not proof.
     */
    private fun plain(name: String, shows: List<String>): Boolean {
        val own = shows.firstOrNull { name.startsWith("$it ") }
        val words = (if (own == null) name else name.removePrefix("$own ")).split(' ').filter { it.isNotEmpty() }
        if (words.all(::counts)) return true
        // One word and a number is a season in a language not listed here.
        return words.any { it.any(Char::isDigit) } && words.count { word -> word.none(Char::isDigit) } <= 1
    }

    private fun counts(word: String): Boolean =
        word in FILLER || ORDINAL.matches(word) || ROMAN.matches(word) || CJK.matches(word)

    private val ORDINAL = Regex("""\d+(st|nd|rd|th|e|er|eme|º|ª)?""")
    private val ROMAN = Regex("""x{0,3}(ix|iv|v?i{0,3})""")
    private val CJK = Regex("""(第.{1,4}[季期部章]|最终季|最終季|シーズン.*|시즌.*)""")

    /** Words that count seasons, in the interface languages, read the way a name is. */
    private val FILLER: Set<String> = listOf(
        "season seasons series part cour book chapter volume vol saison staffel temporada stagione sezon sezona série seria serie parte partie teil " +
            "musim mùa phần сезон часть частина الموسم موسم الجزء فصل قسمت सीज़न सीजन भाग সিজন സീസൺ 시즌 シーズン 季 期 " +
            "one two three four five six seven eight nine ten first second third fourth fifth sixth seventh eighth ninth tenth " +
            "the a an final last new special specials",
    ).flatMap { it.split(' ') }.flatMap { MetaMatch.normalise(it).split(' ') }.filter { it.isNotEmpty() }.toSet()
}
