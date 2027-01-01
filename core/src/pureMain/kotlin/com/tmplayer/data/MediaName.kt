package com.tmplayer.data


import com.tmplayer.online.MetaMatch
import com.tmplayer.platform.appendCodePointValue
import com.tmplayer.platform.charCountOf
import com.tmplayer.platform.codePointAtIndex
import com.tmplayer.platform.currentYear
import com.tmplayer.platform.isOtherSymbol
import com.tmplayer.platform.monotonicMillis
import kotlin.concurrent.Volatile

/** A video title and year recovered from a descriptive file name. */
data class ParsedName(
    val title: String,
    val year: Int?,
    /** Set when the name looks like an episode rather than a standalone video. */
    val season: Int? = null,
    val episode: Int? = null,
    /**
     * Which piece of a film cut into several files this one is: "CD2", "Part2", "pt.2" after the
     * title. Null for a whole file, and for "Part 2" written inside a title, which is a sequel.
     */
    val part: Int? = null,
    /** Set when the name says this is not the video itself but a trailer, a teaser or a sample. */
    val extra: ExtraKind? = null,
    /**
     * "2024-10-14" for a daily show or a match named by the day it aired ("Show 2024.10.14",
     * "Show 14-10-2024"): an episode by date, which [year] then dates too. Never a film.
     */
    val airDate: String? = null,
    /**
     * The last episode a file of several holds: 2 for "S01E01E02" and "S01E01-E02". Null for a
     * file of one episode, which is nearly every file.
     */
    val lastEpisode: Int? = null,
    /**
     * Which half of a split episode this file is: 1 for "S08 E06a", 2 for "S08 E06b" (a double
     * length episode a broadcaster cut in two). Null for an episode written with no letter.
     */
    val episodePart: Int? = null,
    /**
     * The last season a pack of several names: 3 for "S01-S03", "Seasons 1-3" and "S01 to S03".
     * [season] stays null for such a name, so the file never files as season one.
     */
    val seasonEnd: Int? = null,
    /** The first season of a span ([seasonEnd] set): 1 for "S01-S03". Null for a name that is no span. */
    val seasonFrom: Int? = null,
    /**
     * A second title the name carries in a closing bracket: "Udhiram The Blood Wood" in "O.M
     * Operation Mole (Udhiram The Blood Wood)". Searched online once, only when [title] finds
     * nothing. Null for a name with no such bracket.
     */
    val altTitle: String? = null,
    /**
     * The number the name counts through a whole series, 171, where the caption gave the season and
     * the episode that win over it. Skip times and anime guides count that way.
     */
    val absolute: Int? = null,
) {
    /**
     * [SeriesShelf.keyOf] of [title], worked out once: a parse is kept on its [MediaItem], and the
     * shelf groups, keys and folds by this for every file on every build of Home.
     */
    internal val titleKey: String
        get() = titleKeyRead ?: SeriesShelf.keyOf(title).also { titleKeyRead = it }

    @Volatile private var titleKeyRead: String? = null

    /** Episodic media rather than a standalone video. */
    val isSeries: Boolean get() = season != null || episode != null || airDate != null || seasonEnd != null

    /** A single episode, as opposed to a season pack that names no episode at all. */
    val isEpisode: Boolean get() = episode != null

    /**
     * A season, or a span of seasons, posted as one file: "Season 2 Complete", "S02 Combined",
     * "S01-S03". The name states a season and no episode, no air date and no trailer word, so the
     * show's page can list it as a pack ([SeriesShelf]) rather than leave it a loose tile.
     */
    val pack: Boolean get() = episode == null && airDate == null && extra == null && (season != null || seasonEnd != null)

    /** The first season a pack holds: its [season], or the start of its span. */
    val packSeason: Int? get() = season ?: seasonFrom

    /** What to send to a search box: the year disambiguates remakes, so keep it attached. */
    val query: String get() = if (year != null) "$title $year" else title

    /** "S01E02", or "E02" where the uploader never wrote a season down. */
    val episodeCode: String?
        get() {
            val number = episode ?: return null
            val tail = "E" + number.toString().padStart(2, '0')
            return season?.let { "S" + it.toString().padStart(2, '0') + tail } ?: tail
        }
}

/** What a short file posted beside a film can be, as its name says. */
enum class ExtraKind { Trailer, Teaser, Promo, Sample, Extra }

/**
 * Turns "Harbour Notes (2026) Malayalam (1080p WEB-Rip E-AC3).mkv" into
 * "Harbour Notes", 2026.
 *
 * Descriptive file names follow a loose convention: title first, then the year, then an unbounded
 * pile of technical markers. So the approach is to find where the technical markers begin and treat
 * everything before them as the title.
 *
 * Deliberately conservative: a wrong title produces a wrong label in the player, which is worse
 * than producing nothing, so anything ambiguous returns a bare title with no year.
 */
object MediaName {

    fun parse(fileName: String, maxYear: Int = thisYear() + 1): ParsedName {
        val (parsed, touched) = readName(fileName, maxYear, legacy = false)
        if (!touched || parsed.episode == null) return parsed
        return underOldTitle(parsed, readName(fileName, maxYear, legacy = true).first)
    }

    /**
     * A file already filed under a show keeps the title it was filed by. Watch later, Keep next, the
     * track and speed chosen, the skip marks and the library index are all kept by that title, on
     * this device and on others still on an older version, so a better title is only a second one
     * to ask a provider by. A file the old rules read as no episode has nothing kept under a show.
     */
    private fun underOldTitle(now: ParsedName, old: ParsedName): ParsedName {
        if (old.episode == null || old.title.isBlank() || SeriesShelf.keyOf(old.title) == SeriesShelf.keyOf(now.title)) return now
        // "171 - Show" was a show of one file for every episode: there is nothing to stay with.
        if (NUMBER_FIRST.containsMatchIn(old.title)) return now
        return now.copy(title = old.title, altTitle = now.title)
    }

    /** [parse] of one name, and whether a rule that is newer than the stored keys had a say. */
    private fun readName(fileName: String, maxYear: Int, legacy: Boolean): Pair<ParsedName, Boolean> {
        val read = read(stripExtension(fileName), maxYear, legacy = legacy)
        // Falling back to the whole name matters for a file that is nothing but a title.
        val parsed = read.parsed.copy(title = read.parsed.title.ifEmpty { read.whole })
        // A camera's or a screen recorder's date is when it was made, not an episode by date.
        val dated = !legacy && parsed.airDate != null && MediaText.isGenericName(fileName)
        return (if (dated) parsed.copy(airDate = null) else parsed) to read.touched
    }

    /**
     * The same, with the post's caption as a second source.
     *
     * Plenty of channels upload "harbour_notes_720p.mkv" and write "Harbour Notes S02E04" in the
     * caption, or name the file "13.mp4" and write the title on one line and "Season 3 Episode 13"
     * on the next ([CaptionFacts]). The file name still wins whenever it carries a season and an
     * episode of its own. A number with no season ("Show - 171") gives way to the caption's season
     * and episode of the same show, and is kept as [ParsedName.absolute]. A name with no season
     * whose title only adds words to the caption's takes the caption's title and season where the
     * episodes agree ([captionNamesEpisode]).
     *
     * The caption is read as text rather than as a file name, so a trailing "Mr." is not taken for
     * an extension. When it names an episode but no title, the title stays the file name's.
     */
    fun parse(fileName: String, caption: String?, maxYear: Int = thisYear() + 1): ParsedName {
        val first = caption?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
            ?: return parse(fileName, maxYear)
        val (parsed, touched) = readBoth(fileName, caption, first, maxYear, legacy = false)
        if (!touched || parsed.episode == null) return parsed
        return underOldTitle(parsed, readBoth(fileName, caption, first, maxYear, legacy = true).first)
    }

    /**
     * [name] with the season of a caption [line] that is a season's word and number alone
     * ("Temporada 2"): it names no title to compare, so the season is this video's.
     */
    internal fun withSeasonAlone(name: ParsedName, line: String): ParsedName {
        if (name.episode == null || name.season != null) return name
        val season = SEASON_ONLY.matchEntire(line.trim())?.groupValues?.get(1)?.toIntOrNull() ?: return name
        return if (season > 0) name.copy(season = season) else name
    }

    private fun readBoth(fileName: String, caption: String, first: String, maxYear: Int, legacy: Boolean): Pair<ParsedName, Boolean> {
        val facts = if (legacy) null else CaptionFacts.of(caption)
        val line = facts?.titleLine ?: first
        val lineRead = read(bounded(line), maxYear, legacy = legacy)
        var touched = line != first || lineRead.touched
        var said = lineRead.parsed
        // What the other lines say of this video: a line that names another title says nothing of it.
        for (other in facts?.rest.orEmpty()) {
            if (said.year != null && said.season != null && said.episode != null) break
            // Every number asked for has a digit beside it, and a line of it is short: a sentence is not read.
            if (other.length > MAX_FACT_LINE || other.none { it.isDigit() }) continue
            val more = read(bounded(other), maxYear).parsed
            if (more.title.isNotEmpty() && !sameTitle(said.title, more.title)) continue
            said = said.copy(
                season = said.season ?: more.season,
                episode = said.episode ?: more.episode,
                year = said.year ?: more.year,
            )
        }
        val labelled = facts?.year
        if (said.year == null && labelled != null) said = said.copy(year = labelled)
        // "52 356d77.mp4": a number and a hash. The hash says nothing; the caption names the video and the number is its episode.
        val hashEpisode = MediaText.hashEpisode(fileName)
        if (hashEpisode != null) return (if (said.isEpisode) said else said.copy(episode = hashEpisode, season = null)) to touched
        // A file with no name of its own goes by its caption's first line. Where that line is a label or
        // a hashtag and another one names the video, the name says nothing.
        // A real file name is never that line, even where the caption only repeats it.
        val realFile = ':' !in fileName && fileName.substringAfterLast('.', "").lowercase() in MediaText.VIDEO_EXTENSIONS
        // A sign in front of the first line leaves it the same line.
        val another = line != first && line.trimStart { !it.isLetterOrDigit() } != NameText.plain(first).trimStart { !it.isLetterOrDigit() }
        if (another && !realFile && first.startsWith(fileName.trim()) && said.title.isNotEmpty()) return said to touched
        val (fromName, nameTouched) = readName(fileName, maxYear, legacy)
        touched = touched || nameTouched
        val number = fromName.episode
        if (number != null) {
            // "4X09 - The Ferry.mkv" under "Show 4X09": a name that leads with the code names the episode,
            // not the show, so the caption that names both does. No older title is kept for it.
            if (!legacy && fromName.season != null && said.season == fromName.season && said.episode == number &&
                said.title.any { it.isLetter() } && leadsWithCode(fileName)
            ) {
                return fromName.copy(title = said.title, year = fromName.year ?: said.year) to false
            }
            val same = said.title.isEmpty() || sameTitle(fromName.title, said.title)
            // Counted through, a number is past the episode's own in any season after the first.
            val season = said.season
            val episode = said.episode
            if (!legacy && fromName.season == null && season != null && season > 1 && episode != null && number > episode && same) {
                return fromName.copy(season = season, episode = episode, absolute = number, year = fromName.year ?: said.year) to touched
            }
            val named = if (legacy) fromName else withSeasonAlone(fromName, line)
            if (named !== fromName) return named to touched
            // The video moves to the caption's show, so no older title is kept for it ([underOldTitle]).
            if (!legacy && captionNamesEpisode(fromName, said)) {
                return fromName.copy(title = said.title, season = season, year = fromName.year ?: said.year) to false
            }
            return borrowed(fromName, said) to touched
        }
        if (!said.isEpisode) return borrowed(titledByCaption(fromName, said), said) to touched
        val nameTitle = fromName.title.takeIf { fileName.isNotBlank() }.orEmpty()
        return said.copy(
            title = said.title.ifEmpty { nameTitle },
            year = said.year ?: fromName.year,
        ) to touched
    }

    private fun leadsWithCode(fileName: String): Boolean =
        CODE_FIRST.containsMatchIn(NameText.asciiDigits(spaced(stripDecoration(stripExtension(fileName))).trim()))

    /**
     * [name] with the caption's year when it has none, and the caption's season when it has an
     * episode and no season, provided the caption's first line reads to the same title (squashed, or
     * the name's title is the head of the caption's) and, for a season, to the same episode:
     * "Jawan.mkv" under "Jawan (2023) Hindi" is 2023, "Indias Got Latent Episode 9.mp4" under
     * "Indias.Got.Latent.S02E09" is S02E09. Another show's caption, or another episode's, lends nothing.
     */
    private fun borrowed(name: ParsedName, caption: ParsedName): ParsedName {
        if (!sameTitle(name.title, caption.title)) return name
        val year = name.year ?: caption.year
        val season = if (name.episode != null && name.season == null && caption.episode == name.episode) caption.season else name.season
        return if (year == name.year && season == name.season) name else name.copy(year = year, season = season)
    }

    /**
     * Whether [caption] surely names [name]'s episode under the show's shorter name: it gives a
     * season and the same episode number, the file name has no season, and the caption's title is
     * the first whole words of the name's ("Show after story - 07" under "Show S02E07"). Prose
     * ("Watch all of Show S02E07") is not the head of the name, and a caption that stands under many
     * videos agrees with one number only.
     */
    private fun captionNamesEpisode(name: ParsedName, caption: ParsedName): Boolean =
        name.season == null && caption.season != null && caption.episode == name.episode &&
            MetaMatch.squash(caption.title).length >= MIN_SAME_TITLE &&
            SeriesShelf.keyOf(name.title).startsWith(SeriesShelf.keyOf(caption.title) + " ")

    private fun sameTitle(name: String, caption: String): Boolean {
        val a = MetaMatch.squash(name)
        val b = MetaMatch.squash(caption)
        return a.length >= MIN_SAME_TITLE && (a == b || b.startsWith(a))
    }

    /**
     * [fromName] with the caption's title when the file name has none: a name that is only a handle
     * and a year ("@Chan_2006_HQ_HDRip_1080p.mkv") reads as the title "2006", while the caption
     * says "Unidentified (2006) HQ HDRip". The file name's title wins whenever it has a letter in it,
     * and the caption has to carry a year that is the name's own, so an advert on the first line of a
     * caption cannot rename a video.
     */
    private fun titledByCaption(fromName: ParsedName, fromCaption: ParsedName): ParsedName {
        if (fromName.title.any { it.isLetter() } || fromCaption.title.none { it.isLetter() }) return fromName
        val captionYear = fromCaption.year ?: return fromName
        val nameYear = fromName.year ?: fromName.title.trim().toIntOrNull()
        if (nameYear != null && nameYear != captionYear) return fromName
        return fromName.copy(title = fromCaption.title, year = fromName.year ?: captionYear)
    }

    /**
     * One key for the spellings a title goes by when it is romanised by ear (N3): "Aniyathipraavu",
     * "Aniyathi Pravu" and "Aniyathipravu" are one title, "Kathanayakan", "Kadhanayakan" and
     * "Katha Nayagan" are one, "Aarya 2" and "Arya 2" are one. It is a key for a [SeriesShelf]-style
     * grouping to match on, never a title to show.
     *
     * [SeriesShelf.keyOf] and [SeriesShelf.foldAccents] first, then, for a Latin title only: no
     * space between two words of letters (a number keeps its own), the h of an aspirated
     * consonant dropped (th, dh, kh, gh, bh, ph), the voiced and plain of a pair as one (g with k,
     * d with t, b with p) and each run of one letter as one letter (aa, oo, kk). Two different
     * titles stay apart: a number is a word of its own and never folded ("Aarya 2" is not
     * "Aarya"), and the letters that tell two names apart in the same language (l and r, m and n,
     * the vowels that differ) are left alone.
     *
     * The voiced and plain pair would make "Bad" and "Pad" one, so a title of fewer than
     * [MIN_FOLDED_LETTERS] letters as written is returned as [SeriesShelf.keyOf] reads it. A caller still
     * has to weigh the facts as it does for any name ([SameVideo]): the same year, a length that
     * agrees. A title in another script is left as its key, accents folded.
     */
    fun spellingKey(title: String): String {
        val spoken = SeriesShelf.foldAccents(SeriesShelf.keyOf(title))
        // "Castle of the Undersea" and "Castle of Undersea", "Pride and Prejudice" and "Pride & Prejudice"
        // (the "&" is no word of the key) are one title; a title that is only such words keeps them.
        val key = spoken.split(' ').filter { it !in SPELLING_DROPPED }.joinToString(" ").ifEmpty { spoken }
        // Only a plain Latin title is folded; any other script (or a letter past Latin) is left.
        if (key.any { it !in 'a'..'z' && it !in '0'..'9' && it != ' ' }) return key
        // A short title is as it is read: the fold would make "Bad" and "Pad", "Thor" and "Tor" one.
        if (key.count { it in 'a'..'z' } < MIN_FOLDED_LETTERS) return key
        val tokens = ArrayList<String>()
        val letters = StringBuilder()
        val numbers = StringBuilder()
        for (char in key) {
            if (char in '0'..'9') {
                if (letters.isNotEmpty()) tokens += foldedSpelling(letters).also { letters.setLength(0) }
                numbers.append(char)
            } else {
                if (numbers.isNotEmpty()) tokens += numbers.toString().also { numbers.setLength(0) }
                // A space between two words of letters is no part of the key; between a number and a word it ended the number.
                if (char != ' ') letters.append(char)
            }
        }
        if (letters.isNotEmpty()) tokens += foldedSpelling(letters)
        if (numbers.isNotEmpty()) tokens += numbers.toString()
        return tokens.joinToString(" ")
    }

    /** [letters] (a to z only) with its aspirates dropped, its voiced letters made plain and its runs collapsed. */
    private fun foldedSpelling(letters: CharSequence): String {
        val out = StringBuilder(letters.length)
        for (index in letters.indices) {
            val char = letters[index]
            // The h of "th", "dh", "kh", "gh", "bh", "ph" is breath, not a letter of its own.
            if (char == 'h' && index > 0 && letters[index - 1] in ASPIRATED) continue
            val plain = when (char) {
                'g' -> 'k'
                'd' -> 't'
                'b' -> 'p'
                else -> char
            }
            if (out.isNotEmpty() && out.last() == plain) continue
            out.append(plain)
        }
        return out.toString()
    }

    /** The consonants whose "h" [spellingKey] drops. */
    private const val ASPIRATED = "kgtdpb"

    /** Fewer letters than this and [spellingKey] folds nothing: "Bad" and "Pad" are two titles. */
    const val MIN_FOLDED_LETTERS = 5

    /**
     * The guests a file names after "Ft.": "Exclusive Episode 9 Ft. Huma Qureshi, Krushna Abhishek"
     * gives both. Read up to the first release tag or bracket, split at commas, "&", "and" and "|";
     * at most [MAX_GUESTS] of at most [MAX_GUEST_CHARS] characters. Empty for a name with no "Ft.".
     * Any text is safe; one over 300 characters is read to its first 300.
     */
    fun guests(fileName: String): List<String> {
        val text = spaced(stripExtension(fileName.take(300))).trim()
        val start = GUESTS_FROM.find(text) ?: return emptyList()
        val tail = text.substring(start.range.last + 1)
        val end = listOfNotNull(HARD_TAGS.find(tail)?.range?.first, tail.indexOfAny(charArrayOf('(', '[', '{')).takeIf { it >= 0 }).minOrNull() ?: tail.length
        return tail.substring(0, end).split(GUEST_SPLIT)
            .map { it.trim().trim('.', '-', ',', ' ') }
            .filter { name -> name.any { it.isLetter() } }
            .map { it.take(MAX_GUEST_CHARS) }
            .take(MAX_GUESTS)
    }

    /**
     * The lenient reading of [text], for a file whose chat has already established the show: a
     * bare "E05" or "E5" after the title, which [parse] turns down because, with nothing else to
     * go on, it is too easy to find inside a title. Null unless there is a title before it and an
     * episode number in it. [SeriesShelf] only accepts the answer when the title is a show the
     * chat's other files name.
     */
    fun looseEpisode(text: String, maxYear: Int = thisYear() + 1): ParsedName? {
        val strict = parse(text, maxYear)
        if (strict.isEpisode) return strict
        val normalised = spaced(stripDecoration(stripExtension(text))).trim()
        val match = BARE_EPISODE.find(normalised)?.takeIf { it.range.first > 0 } ?: return null
        val title = clean(read(normalised.substring(0, match.range.first), maxYear).parsed.title)
        if (title.isEmpty()) return null
        // \d also matches digits of other scripts, some of which no integer parser reads (a name with "𝟎𝟐").
        val episode = match.groupValues[1].toIntOrNull() ?: return null
        return ParsedName(title = title, year = strict.year, season = null, episode = episode)
    }

    /**
     * The episode's own name, where the uploader wrote one after the code:
     * "Harbour.Notes.S01E04.The.Lighthouse.1080p.mkv" gives "The Lighthouse", and
     * "Show, E5. Vlog" gives "Vlog". Null when [text] names no episode, or when nothing but release
     * tags, a year or a bracket follows the code.
     */
    fun episodeName(text: String): String? {
        val normalised = spaced(stripDecoration(stripExtension(text))).trim()
        val code = (PAIRED_EPISODE + EPISODE_ONLY + BARE_EPISODE)
            .mapNotNull { it.find(normalised) }
            .plus(listOfNotNull(DASHED_EPISODE.find(normalised)?.takeUnless { notAnEpisode(it, normalised) }))
            .minByOrNull { it.range.first }
            ?: return null
        // A file that holds two episodes, "S01E01-E02", names the second straight after the first.
        val rest = normalised.substring(code.range.last + 1).replace(EXTRA_EPISODE, "")
        val cut = listOfNotNull(
            TAGS.find(rest)?.range?.first,
            BARE_YEAR.find(rest)?.range?.first,
            rest.indexOfAny(charArrayOf('(', '[', '{')).takeIf { it >= 0 },
        ).minOrNull() ?: rest.length
        val name = clean(rest.substring(0, cut))
        return name.takeIf { it.count(Char::isLetter) >= 2 }
    }

    /**
     * The name a tile shows for a file called [fileName]: "Gladiator II (2024)" for
     * "Gladiator.II.2024.1080p.WEB-DL.x265.mkv", "Harbour Notes S01E03" for an episode, and for a
     * name that is no release name at all, the name with its extension and its dots and
     * underscores taken out ("Lecture 07 - Limits" from "Lecture_07_-_Limits.mp4").
     *
     * The title is only cut short where the name proves it is a release, with a year, an episode or
     * a resolution or codec marker. Without one, a language or a source word inside an ordinary
     * name ("Learn Tamil Fast") would be taken for the start of the technical block and cut the
     * title to one word, which is worse than leaving the name whole. Null when nothing readable is
     * left, so the caller keeps whatever it had.
     */
    fun tileTitle(fileName: String, caption: String? = null, maxYear: Int = thisYear() + 1): String? {
        if (fileName.isBlank()) return null
        val tidy = clean(spaced(stripDecoration(stripExtension(fileName))))
        val parsed = parse(fileName, caption, maxYear)
        val release = parsed.year != null || parsed.isEpisode || EpisodeCopies.markers(bounded(fileName)).isNotEmpty() ||
            endsInTags(tidy) || parsed.part != null || parsed.extra != null || SHORT_LANGUAGE.containsMatchIn(tidy) ||
            (HARD_TAGS.find(tidy)?.range?.first ?: 0) > 0 ||
            (CAST_BRACKET.find(tidy)?.range?.first ?: 0) > 0
        // A name that is nothing but its marker ("Episode 1") reads back as the whole name, which
        // says it already; adding the code to it would say it twice.
        val title = parsed.title.takeIf { release && it.isNotBlank() && !it.equals(tidy, ignoreCase = true) }
            ?: return tidy.ifEmpty { null }
        return when {
            parsed.isEpisode -> "$title ${parsed.episodeCode}"
            else -> title
        }
    }

    /**
     * Whether everything in [text] from its first release tag on is tags and separators, as in
     * "Marina Tamil Hd" or "Chinna Veedu | Full Movie": a name with a title and nothing but tags
     * after it, which is safe to cut where "Learn Tamil Fast" is not.
     */
    private fun endsInTags(text: String): Boolean {
        val start = firstTagIndex(text) ?: return false
        return text.substring(start).replace(TAGS, " ").all { it.isWhitespace() || it in TRIM_CHARS }
    }

    /** What [read] found, with the title left empty when nothing came before the first marker. */
    private class Read(val parsed: ParsedName, val whole: String, val touched: Boolean = false)

    /** [legacy] reads as before the newer rules: the word tables, the plain signs and scripts, the number in front. */
    private fun read(text: String, maxYear: Int, depth: Int = 0, legacy: Boolean = false): Read {
        val stripped = stripDecoration(text, legacy)
        val replaced = !legacy && NameText.plain(text) != text
        // Separators are interchangeable: the same release shows up dot-separated on one tracker
        // and space-separated on another.
        var normalised = spaced(stripped).trim()
        if (normalised.isEmpty()) return Read(ParsedName("", null), "")

        // "Trailer - Night Train (2024)": the word in front says what the file is, the rest names it.
        // Only with a dash or a colon after it, so "Sample Room Tales" stays a title.
        val leadingExtra = EXTRA.find(normalised)?.takeIf {
            it.range.first == 0 && LEADING_SEPARATOR.containsMatchIn(normalised.substring(it.range.last + 1))
        }
        if (leadingExtra != null) {
            normalised = clean(normalised.substring(leadingExtra.range.last + 1))
            if (normalised.isEmpty()) return Read(ParsedName("", null, extra = extraOf(leadingExtra.value)), "")
        }

        // "snake (4)", "Download(5)": the counter a browser or a second save adds, not the video's.
        // Never strip a trailing bracketed episode number ("EP(09)", "Episode (12)").
        COPY_COUNTER.find(normalised)?.takeIf { match ->
            val before = normalised.substring(0, match.range.first)
            before.any { it.isLetter() } && !EPISODE_WORD_TAIL.containsMatchIn(before)
        }?.let { normalised = normalised.substring(0, it.range.first).trimEnd() }

        // Patterns read every script's digits as 0 to 9; the title is given back with its own.
        val own = normalised
        if (!legacy) normalised = NameText.asciiDigits(own)
        fun owned(title: String): String {
            if (own == normalised || title.isEmpty()) return title
            val at = normalised.indexOf(title)
            return if (at < 0 || at + title.length > own.length) title else own.substring(at, at + title.length)
        }

        // "[Grp] 171 - Harbour Notes": counted through, the number first.
        if (!legacy && depth == 0 && text.trimStart().startsWith('[')) {
            NUMBER_FIRST.find(normalised)?.let { m ->
                val number = m.groupValues[1].toIntOrNull() ?: return@let
                val rest = read(normalised.substring(m.range.last + 1), maxYear, depth + 1).parsed
                if (number !in MIN_YEAR..2099 && !rest.isSeries && rest.title.isNotBlank()) {
                    return Read(rest.copy(title = owned(rest.title), episode = number), whole = clean(own), touched = true)
                }
            }
        }

        // "1965 - Le Bambole": a collection kept in year order names each video by its year first.
        if (depth < MAX_CODE_DEPTH) {
            val yearFirst = yearFirst(stripped, normalised, maxYear)
            if (yearFirst != null) {
                val inner = read(yearFirst.second, maxYear, depth + 1, legacy).parsed
                if (inner.title.isNotBlank() && inner.year == null && !inner.isSeries && inner.extra == null && inner.part == null) {
                    return Read(inner.copy(year = yearFirst.first), whole = clean(normalised))
                }
            }
        }

        // A daily show or a match is numbered by the day it aired, "Show 2024.10.14 720p".
        val date = findAirDate(normalised, stripped, maxYear)
        // A date is how a daily show is numbered only where the name states no episode of its own:
        // "Show S02E54 14-10-2024" is that episode, and the date says its year.
        val episode = findEpisode(normalised, fansub = GROUP_TAG.containsMatchIn(if (legacy) text else NameText.plain(text)), legacy)
            ?.takeIf { date == null || (!legacy && it.strong) }
        // "Ep-06 S2 Blue Box [Multi]", "Episode 6 - Blue Box", "S02E06 Blue Box": the code comes
        // first and the title after it. Nothing stands before the code, so the cut below would leave
        // an empty title and every episode would stand alone. Read what follows the leading codes as
        // the name and keep the codes as the season and episode.
        // Only a few levels deep: "Cap 1 Cap 1 Cap 1 ..." would otherwise read its tail again and again until the stack ran out.
        if (episode != null && episode.at == 0 && episode.number != null && depth < MAX_CODE_DEPTH) {
            val after = leadingCodesEnd(normalised)
            val rest = if (after > 0) clean(normalised.substring(after)) else ""
            if (rest.isNotEmpty()) {
                val inner = read(rest, maxYear, depth + 1, legacy)
                if (inner.parsed.title.isNotBlank() && !inner.parsed.isEpisode && inner.parsed.extra == null) {
                    return Read(
                        inner.parsed.copy(
                            season = episode.season,
                            episode = episode.number,
                            lastEpisode = episode.last,
                            episodePart = episode.part,
                        ),
                        whole = clean(normalised),
                        touched = replaced || inner.touched || episode.told,
                    )
                }
            }
        }
        val year = if (date != null) {
            Year(date.year, date.at)
        } else {
            findYear(normalised, maxYear, episode?.seaStart ?: -1, episode?.seaEnd ?: -1, episode?.numStart ?: -1, episode?.numEnd ?: -1)
        }

        // The title ends at whichever marker comes first: the year, the episode code, the air date,
        // the start of the technical block, a split film's "CD1", a trailer's own word, or a cast list.
        val dated = listOfNotNull(year?.at, episode?.at, date?.at).minOrNull()
        val markers = listOfNotNull(dated, titleEnd(normalised, dated)).minOrNull()
        val told = if (episode == null && !legacy) NumberedWords.find(normalised) else null
        // A part in another language's word is read only after the year or the tags, where no title is.
        val toldPart = told?.takeIf { it.part != null && markers != null && it.partAt > markers }
        val part = if (episode == null) findPart(normalised, markers) else null
        // The word has to end the title: "Night Train Trailer", "Night Train (2024) Teaser 2", but
        // not "The Sample Room (2020)", where more of the title follows it.
        val extra = EXTRA.findAll(normalised).firstOrNull { match ->
            match.range.first > 0 && (
                (markers != null && match.range.first > markers) ||
                    clean(normalised.substring(match.range.last + 1, maxOf(markers ?: normalised.length, match.range.last + 1))).isEmpty()
                )
        }
        val bracket = CAST_BRACKET.find(normalised)?.range?.first?.takeIf { it > 0 }
        val cut = listOfNotNull(markers, part?.at, extra?.range?.first, bracket).minOrNull() ?: normalised.length
        // "Dublado", "Lektor PL", "VF 1080p": how the file is voiced ends a title too.
        val tagCut = if (legacy) null else NumberedWords.tagCut(
            normalised,
            cut,
            tagged = { TAGS.find(normalised, it) != null },
            keep = { at -> endsOnJoiner(normalised.substring(0, at)) },
        )
        val uncut = withoutDuplicateYear(withoutLanguageTail(withoutAkaTail(clean(normalised.substring(0, cut)))), year?.value)
        var headline = if (tagCut == null) uncut else withoutLanguageTail(clean(normalised.substring(0, tagCut)))
        // What a word cut off is kept, and asked online when the short title finds nothing.
        // "X AKA Y": the second name is as good as the first to ask a provider by.
        var other: String? = akaTail(clean(normalised.substring(0, cut))) ?: uncut.takeIf { it != headline }
        var renamed = false
        if (!legacy && (episode != null || year != null || markers != null)) {
            twoScripts(headline)?.let {
                headline = it.first
                other = it.second
                renamed = true
            }
        }
        if (!legacy && episode != null) {
            withoutKindWord(headline)?.let {
                other = headline
                headline = it
                renamed = true
            }
        }
        // The newer reading of a bracket (one word, vowel signs) only where a year or a code says this is a name.
        val (mainTitle, bracketTitle) = withAltTitle(headline, newer = !legacy && (year != null || episode != null))
        val title = owned(mainTitle)
        val altTitle = (bracketTitle ?: other)?.let(::owned)
        return Read(
            ParsedName(
                title = title,
                altTitle = altTitle,
                year = year?.value,
                season = episode?.season,
                episode = episode?.number,
                lastEpisode = episode?.last,
                episodePart = episode?.part,
                seasonEnd = episode?.seasonEnd,
                seasonFrom = episode?.seasonFrom,
                part = part?.number ?: toldPart?.part,
                extra = (extra ?: leadingExtra)?.let { extraOf(it.value) },
                airDate = date?.text?.takeIf { episode == null },
            ),
            whole = clean(normalised),
            touched = replaced || renamed || tagCut != null || episode?.told == true,
        )
    }

    /**
     * The year and the rest of the name for "1965 - Le Bambole" ([normalised], separators as spaces)
     * and "1968_Riusciranno_i_nostri_eroi_a_ritrovare" ([stripped], with its underscores): a year, then
     * a dash or an underscore, then words. The dash needs only a word after it; the underscore at
     * least three, because "2012 Doomsday" and "1917 Home Front" are titles. Null for any other name,
     * and for a year outside the range a release can have.
     */
    private fun yearFirst(stripped: String, normalised: String, maxYear: Int): Pair<Int, String>? {
        val dashed = YEAR_DASH_TITLE.find(normalised)
        if (dashed != null) {
            val year = dashed.groupValues[1].toIntOrNull()?.takeIf { it in MIN_YEAR..maxYear } ?: return null
            return year to normalised.substring(dashed.range.last + 1)
        }
        val underscored = YEAR_UNDERSCORE_TITLE.find(stripped) ?: return null
        val year = underscored.groupValues[1].toIntOrNull()?.takeIf { it in MIN_YEAR..maxYear } ?: return null
        val rest = stripped.substring(underscored.range.last + 1)
        return if (rest.count { it == '_' } >= 2) year to rest else null
    }

    /**
     * Where the episode and season codes that open [text] end ("Ep-06 S2 " in "Ep-06 S2 Blue Box"),
     * or 0 when it does not open with one. Up to three codes, in any order, with the separators
     * between them; the title is what follows.
     */
    private fun leadingCodesEnd(text: String): Int {
        val forms = PAIRED_EPISODE + listOf(EPISODE_ONLY, SEASON_ONLY)
        var pos = 0
        var found = 0
        for (round in 0 until 3) {
            while (pos < text.length && (text[pos].isWhitespace() || text[pos] in LEADING_JOINERS)) pos++
            val hit = findEpisodeRange(text, pos)?.takeIf { it.range.first == pos }
                ?: forms.firstNotNullOfOrNull { form -> form.find(text, pos)?.takeIf { it.range.first == pos } }
                ?: break
            pos = hit.range.last + 1
            found++
        }
        if (found == 0) return 0
        while (pos < text.length && (text[pos].isWhitespace() || text[pos] in LEADING_JOINERS)) pos++
        return pos
    }

    private const val LEADING_JOINERS = "-:|._,"

    /**
     * [title] without the short audio language channels write after it ("Night Train Mal",
     * "Night Train #Hin", "Night Train Tam 2023" once cut at the year), up to three of them. Not
     * when it is the whole title ("Mal (2011)") or follows an article or a joining word ("Tales of
     * Tam"). They are not [TAGS]: as one of those, "Tam" would end a title wherever it stood.
     */
    /**
     * Drops a trailing duplicate of the parsed year ("[MM] Iraivan 2023 2023" -> "Iraivan" 2023),
     * leaving titles whose year differs ("2012 (2009)", "1917 (2019)") untouched.
     */
    private fun withoutDuplicateYear(title: String, year: Int?): String {
        if (year == null) return title
        val y = year.toString()
        val suffix = when {
            title.endsWith(" ($y)") -> " ($y)"
            title.endsWith(" $y") -> " $y"
            else -> return title
        }
        return clean(title.removeSuffix(suffix)).ifBlank { title }
    }

    /**
     * Splits at a standalone "aka", "a.k.a." or "a k a" ("Godzilla_Minus_One_A_K_A_Gojira_1_0_2023"
     * -> "Godzilla Minus One") and keeps the head, leaving bare titles like "Aka" untouched.
     */
    private fun withoutAkaTail(title: String): String {
        if (!mayHoldAka(title)) return title
        val match = AKA_SPLIT.find(title) ?: return title
        val head = clean(title.substring(0, match.range.first))
        val tail = title.substring(match.range.last + 1)
        if (head.none(Char::isLetter) || tail.none(Char::isLetterOrDigit)) return title
        return head
    }

    private fun akaTail(title: String): String? {
        if (!mayHoldAka(title)) return null
        val match = AKA_SPLIT.find(title) ?: return null
        val tail = clean(title.substring(match.range.last + 1))
        return tail.takeIf { rest -> rest.any { it.isLetter() } && title.substring(0, match.range.first).any { it.isLetter() } }
    }

    /** Zero-allocation check before running [AKA_SPLIT] on every cold-start title. */
    private fun mayHoldAka(text: String): Boolean {
        if (text.length < 5) return false
        for (i in 1 until text.length - 2) {
            val c = text[i]
            if (c != 'a' && c != 'A') continue
            val next = text[i + 1]
            if (next == 'k' || next == 'K') {
                val third = text[i + 2]
                if (third == 'a' || third == 'A') return true
            } else if ((next == '.' || next == ' ') && i + 3 < text.length) {
                val k = text[i + 2]
                if (k == 'k' || k == 'K') return true
            }
        }
        return false
    }

    /**
     * [title] split into the title and the second title in its closing bracket: "O.M Operation Mole
     * (Udhiram The Blood Wood)" gives "O.M Operation Mole" and "Udhiram The Blood Wood". Only a
     * bracket of two or more words made of letters (no digits, no tag, no language) after a head
     * with letters moves; "Hum Tum (Bobby)" and "Night Train (2k23)" stay whole.
     */
    private fun withAltTitle(title: String, newer: Boolean): Pair<String, String?> {
        if (!title.endsWith(')')) return title to null
        val open = title.lastIndexOf('(')
        if (open <= 0 || title.indexOf(')', open) != title.length - 1) return title to null
        val inner = title.substring(open + 1, title.length - 1).trim()
        val head = title.substring(0, open).trim { it.isWhitespace() || it in TRIM_CHARS }
        val words = inner.split(' ').filter { it.isNotEmpty() }
        // One word is enough in another script; a vowel sign is part of its letter.
        val enough = words.size >= 2 || (newer && words.size == 1 && scriptOf(inner) != scriptOf(head))
        val wordsOk = enough && words.all { w -> w.any { it.isLetter() } && w.all { it.isLetter() || (newer && isMark(it)) || it == '\'' || it == '.' || it == '-' } }
        if (!wordsOk || head.none { it.isLetter() }) return title to null
        if (LANGUAGE.containsMatchIn(inner) || TAGS.containsMatchIn(inner)) return title to null
        return head to inner
    }

    private fun withoutLanguageTail(title: String): String {
        var text = title
        repeat(3) {
            if (text.length < 4 || text.takeLast(3).lowercase() !in SHORT_LANGUAGE_WORDS) return text
            val match = SHORT_LANGUAGE_TAIL.find(text) ?: return text
            val before = text.substring(0, match.range.first).trim()
            if (clean(before).lowercase() in ARTICLES || before.substringAfterLast(' ').lowercase() in JOINING_WORDS) return text
            // A bracket the title closed stays closed: "Night Train (2k23) Mal".
            text = before.trimEnd { it.isWhitespace() || (it in TRIM_CHARS && it !in CLOSING) }
        }
        return text
    }

    private fun endsOnJoiner(head: String): Boolean {
        val tidy = clean(head).lowercase()
        val last = tidy.substringAfterLast(' ')
        return tidy in ARTICLES || last in JOINING_WORDS || last in JOIN_WORDS || tidy.none { it.isLetter() }
    }

    private const val KIND_ENDS = " :-|"

    private val JOIN_WORDS = NameWords.words("join").keys

    private val KIND_WORDS = NameWords.words("kind").keys.sortedByDescending { it.length }

    /** "مسلسل X", "Сериал X": the word that says the kind, off a title an episode follows. */
    private fun withoutKindWord(title: String): String? {
        val kind = KIND_WORDS.firstOrNull { title.length > it.length + 1 && title.startsWith(it, ignoreCase = true) && title[it.length] in KIND_ENDS }
            ?: return null
        var rest = title.substring(kind.length).trim()
        // "Serie Noire" is a title: a Latin kind word goes only where a sign sets it apart.
        val apart = rest.firstOrNull().let { it == ':' || it == '-' || it == '|' }
        if (kind[0].code < 0x0250 && !apart) return null
        rest = rest.trimStart(':', '-', '|', ' ')
        return rest.takeIf { rest -> rest.any { it.isLetter() } }
    }

    /** "Local / English", "Local | English": two titles only when the two sides are in two scripts. */
    private fun twoScripts(title: String): Pair<String, String>? {
        val at = title.indexOfFirst { it == '|' || it == '/' }
        if (at <= 0 || (title[at] == '/' && (title[at - 1] != ' ' || title.getOrNull(at + 1) != ' '))) return null
        val head = clean(title.substring(0, at))
        val tail = clean(title.substring(at + 1))
        val a = scriptOf(head) ?: return null
        val b = scriptOf(tail) ?: return null
        return if (a == b) null else head to tail
    }

    private fun isMark(c: Char): Boolean = c.code >= 0x0300 && c.category.let {
        it == CharCategory.NON_SPACING_MARK || it == CharCategory.COMBINING_SPACING_MARK
    }

    private fun scriptOf(text: String): Int? {
        val letter = text.firstOrNull { it.isLetter() } ?: return null
        return when (letter.code) {
            in 0x0000..0x024F, in 0x1E00..0x1EFF -> 0
            in 0x3040..0x30FF, in 0x3400..0x9FFF -> 1
            // Hangul is one script, however many blocks of 128 it fills.
            in 0x1100..0x11FF, in 0xAC00..0xD7AF -> 2
            else -> letter.code shr 7
        }
    }

    /** A piece of a split film, and where in the name its marker starts. */
    private data class Part(val number: Int, val at: Int)

    /**
     * "CD1", "Disc 2", "Part2", "pt.3": the piece of one film a file holds. "Part 2" with a space
     * reads as a sequel's title ("Night Train Part 2 (2021)") unless it comes after the year or the
     * release tags, where no title is; the run-together forms and a disc number never belong to a
     * title. [markers] is where the year, the episode or the tags begin.
     */
    private fun findPart(text: String, markers: Int?): Part? {
        val match = PART.findAll(text).firstOrNull { it.range.first > 0 } ?: return null
        val number = match.groupValues[2].toIntOrNull() ?: return null
        if (number !in 1..MAX_PARTS) return null
        val word = match.groupValues[1].lowercase()
        val runTogether = match.value.none { it == ' ' }
        val afterTitle = markers != null && match.range.first > markers
        val split = word == "cd" || word.startsWith("dis") || runTogether || afterTitle
        return if (split) Part(number, match.range.first) else null
    }

    private fun extraOf(word: String): ExtraKind {
        val text = word.lowercase()
        return when {
            "trailer" in text || TRAILER_WORDS.any { it in text } -> ExtraKind.Trailer
            "teaser" in text || TEASER_WORDS.any { it in text } -> ExtraKind.Teaser
            "promo" in text -> ExtraKind.Promo
            "sample" in text -> ExtraKind.Sample
            else -> ExtraKind.Extra
        }
    }

    /**
     * The audio languages [text] names after its title ("Night Train 2022 Tamil HDRip" gives
     * `ta`), as ISO 639-1 codes in the order written. A language word at the very front is the
     * title's own ("Tamil Lessons"), and is not counted.
     */
    fun languages(text: String): List<String> {
        val normalised = spaced(stripDecoration(stripExtension(text))).trim()
        return LANGUAGE.findAll(normalised)
            .filter { it.range.first > 0 }
            .mapNotNull { LANGUAGE_CODES[it.value.lowercase()] }
            .distinct()
            .toList()
    }

    /**
     * The languages a chat's own words name (its title: "Malayalam Movies HD"), ISO 639-1, as a
     * hint for which of two titles of one name is meant ([com.tmplayer.online.MetaQuery.hints]).
     * Only the full language names count and a word at the very start does too, unlike
     * [languages]: a chat is named for what it holds, and "Mal" or "Hin" inside one is not a
     * language. Any text is safe; one over 300 characters is read to its first 300.
     */
    fun languageHints(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        return HINT_LANGUAGE.findAll(MediaText.separated(text.take(300)))
            .mapNotNull { LANGUAGE_CODES[it.value.lowercase()] }
            .distinct()
            .toList()
    }

    /**
     * The file that carries on from [current], out of everything posted in the same chat.
     *
     * Matching is by title and by number rather than by position in the list, because a chat is in
     * the order things were posted, which is not the order they are watched in. Only the next
     * episode of the same season counts: rolling on to the next season would be guessing at where
     * a series ends.
     */
    fun <T> nextEpisode(
        current: String,
        candidates: List<T>,
        currentSize: Long = 0,
        sizeOf: (T) -> Long = { 0L },
        nameOf: (T) -> String,
    ): T? = episodeAt(current, candidates, step = 1, nameOf = nameOf, currentSize = currentSize, sizeOf = sizeOf)

    /** The episode before [current], found the same way [nextEpisode] finds the one after it. */
    fun <T> previousEpisode(
        current: String,
        candidates: List<T>,
        currentSize: Long = 0,
        sizeOf: (T) -> Long = { 0L },
        nameOf: (T) -> String,
    ): T? = episodeAt(current, candidates, step = -1, nameOf = nameOf, currentSize = currentSize, sizeOf = sizeOf)

    /**
     * When the chat holds several copies of the episode wanted (350 MB, 600 MB, 1.8 GB), the one
     * most like [current] at [currentSize] bytes: see [EpisodeCopies.closest].
     */
    private fun <T> episodeAt(
        current: String,
        candidates: List<T>,
        step: Int,
        nameOf: (T) -> String,
        currentSize: Long,
        sizeOf: (T) -> Long,
    ): T? {
        val here = parse(current)
        val season = here.season ?: return null
        val episode = here.episode ?: return null
        val title = here.title.lowercase()
        val wanted = episode + step
        if (wanted < 1) return null

        val copies = candidates.filter { candidate ->
            val other = parse(nameOf(candidate))
            other.season == season &&
                other.episode == wanted &&
                other.title.lowercase() == title
        }
        return EpisodeCopies.closest(current, currentSize, copies, nameOf, sizeOf)
    }

    /** A season and episode number, where the code starts, and the separate spans of season and episode numbers. */
    private data class Episode(
        val season: Int?,
        val number: Int?,
        val at: Int,
        val numStart: Int = at,
        val numEnd: Int = at,
        val seaStart: Int = -1,
        val seaEnd: Int = -1,
        val last: Int? = null,
        val part: Int? = null,
        val seasonEnd: Int? = null,
        val seasonFrom: Int? = null,
        /** A code nothing else explains: a written pair or an episode word, which beats a date in the same name. */
        val strong: Boolean = false,
        /** A word table had a say. */
        val told: Boolean = false,
    )

    /**
     * Four digits inside brackets after EP ("EP(0106)" -> 1..6) split into two ascending halves,
     * rejecting four-digit years ("EP(2024)") and out-of-range pairs.
     */
    private fun compactBracketRange(digits: String): Pair<Int, Int>? {
        if (digits.length != 4) return null
        val whole = digits.toIntOrNull() ?: return null
        if (whole in MIN_YEAR..2099) return null
        val start = digits.substring(0, 2).toIntOrNull() ?: return null
        val end = digits.substring(2, 4).toIntOrNull() ?: return null
        if (start !in 1..99 || end <= start || end - start > MAX_RANGE_STEPS) return null
        return start to end
    }

    private fun findEpisodeRange(text: String, pos: Int = 0): MatchResult? =
        EPISODE_RANGE.findAll(text, pos).firstOrNull { match ->
            val start = match.groupValues[1].toIntOrNull() ?: return@firstOrNull false
            val end = match.groupValues[2].toIntOrNull() ?: return@firstOrNull false
            end <= start || end - start <= MAX_RANGE_STEPS
        }

    /**
     * Finds an episode however the uploader chose to write it.
     *
     * Beyond "S02E04", names arrive as "2x04", "Season 2 Episode 4", a season and an episode
     * written separately as "S01 EP04", "Ep 04" on its own, or the fansub form "Show - 04", where
     * the number is absolute and there is no season at all.
     *
     * A season with no episode is a whole-season pack, and that is a real answer rather than a
     * failure: it still belongs to the television index, it just has no single episode to show.
     */
    private fun findEpisode(text: String, fansub: Boolean = false, legacy: Boolean = false): Episode? {
        PAIRED_EPISODE.asSequence()
            // "2x4 wood": a one digit episode needs a title in front of it, or it is a measure.
            .mapNotNull { form -> form.findAll(text).firstOrNull { !(it.range.first == 0 && SINGLE_DIGIT_X.matches(it.value)) } }
            .minByOrNull { it.range.first }
            ?.let {
                val number = it.groupValues[2].toIntOrNull()
                // A second code straight after the first, the file's last episode.
                val second = (it.groupValues.getOrNull(3)?.toIntOrNull() ?: it.groupValues.getOrNull(4)?.toIntOrNull())
                    ?.takeIf { last -> number != null && last > number && last - number <= MAX_RANGE_STEPS }
                return Episode(
                    season = it.groupValues[1].toIntOrNull(),
                    number = number,
                    at = it.range.first,
                    numStart = it.range.first,
                    numEnd = it.range.last + 1,
                    last = if (number == null) null else rangeAfter(text, it.range.last + 1, second ?: number) ?: second,
                    part = it.groupValues.getOrNull(5)?.firstOrNull()?.lowercaseChar()?.let { c -> c - 'a' + 1 },
                    strong = true,
                )
            }

        // "S01-S03", "Seasons 1-3": a pack of several seasons, which is no season at all.
        val letterSpan = SEASON_SPAN.find(text)
        (letterSpan ?: SEASONS_SPAN.find(text))?.let { span ->
            val from = span.groupValues[1].toIntOrNull()
            val to = span.groupValues[2].toIntOrNull()
            // "Season 2 - 05" is a fansub's season and episode, not seasons 2 to 5: no "Seasons 1-3"
            // pack pads its last season (the letter form, "S01-S03", does).
            val padded = letterSpan == null && span.groupValues[2].length == 2 && span.groupValues[2].startsWith('0')
            if (from != null && to != null && from in 0 until to && to <= MAX_SEASON && !padded) {
                return Episode(season = null, number = null, at = span.range.first, numStart = span.range.first, numEnd = span.range.last + 1, seasonEnd = to, seasonFrom = from)
            }
        }
        val range = findEpisodeRange(text)
        val word = EPISODE_ONLY.find(text)
        val season = SEASON_ONLY.find(text) ?: if (word != null) T_SEASON.find(text) else null
        // Every other language's words, asked for what the patterns above did not find.
        val told = if (!legacy && (season == null || (range == null && word == null))) NumberedWords.find(text) else null
        val toldSeason = told?.takeIf { season == null && it.season != null }
        val toldEpisode = told?.takeIf { range == null && word == null && it.episode != null }
        if (toldSeason?.seasonTo != null) {
            return Episode(season = null, number = null, at = toldSeason.seasonAt, numStart = toldSeason.seasonAt, numEnd = toldSeason.seasonEnd, seasonEnd = toldSeason.seasonTo, seasonFrom = toldSeason.season)
        }
        val number = range ?: word ?: if (toldEpisode != null) null else DASHED_EPISODE.find(text)?.takeUnless { notAnEpisode(it, text) }
        if (season == null && number == null && toldSeason == null && toldEpisode == null) {
            // "全24集": a count of episodes. The title ends there, and it is no episode.
            if (told != null && told.totalAt > 0) return Episode(season = null, number = null, at = told.totalAt)
            // The forms only an anime's files take: a special, one digit after a fansub's dash, "123v2".
            val anime = AnimeName.find(text, fansub)
            if (anime != null) return Episode(anime.season, anime.number, anime.at, numStart = anime.at, numEnd = anime.end, last = rangeAfter(text, anime.end, anime.number))
            return unmarkedEpisode(text) ?: titledBareEpisode(text)
        }
        if (season != null && number == null && toldEpisode == null) {
            dayEpisode(text, season)?.let { return it }
            codedEpisode(text, season)?.let { return it }
        }
        val bracketRaw = if (range == null && number === word) {
            word?.groupValues?.let { groups ->
                groups.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: groups.getOrNull(2)?.takeIf { it.isNotEmpty() }
            }
        } else {
            null
        }
        val compactRange = bracketRaw?.let(::compactBracketRange)
        // "Temporada 1 [Cap.102]": a Spanish tracker's season and episode run together, in its own bracket.
        val run = CAP_CODE.find(text)?.takeIf { !legacy && season != null && it.groupValues[1].toIntOrNull() == season.groupValues[1].toIntOrNull() }

        val first = run?.groupValues?.get(2)?.toIntOrNull() ?: compactRange?.first ?: toldEpisode?.episode ?: number?.groupValues?.let { groups ->
            (1 until groups.size).firstNotNullOfOrNull { idx -> groups[idx].takeIf { it.isNotEmpty() } }
        }?.toIntOrNull()
        val last = run?.groupValues?.get(3)?.toIntOrNull() ?: toldEpisode?.last ?: compactRange?.second
            ?: range?.groupValues?.get(2)?.toIntOrNull()?.takeIf { last -> first != null && last > first && last - first <= MAX_RANGE_STEPS }
        val sRange = season?.range ?: toldSeason?.let { it.seasonAt until it.seasonEnd }
        val nRange = toldEpisode?.let { it.episodeAt until it.episodeEnd } ?: number?.range
        val startAt = if (sRange != null && nRange != null) minOf(sRange.first, nRange.first) else (sRange ?: nRange)?.first ?: 0
        return Episode(
            season = season?.groupValues?.get(1)?.toIntOrNull() ?: toldSeason?.season,
            number = first,
            at = startAt,
            numStart = nRange?.first ?: -1,
            numEnd = if (nRange != null) nRange.last + 1 else -1,
            seaStart = sRange?.first ?: -1,
            seaEnd = if (sRange != null) sRange.last + 1 else -1,
            // "Ep 1~4", "Ep 1 to 4", "Ep 1, 2, 3": the codes after the first, where the name has them.
            last = if (first == null || nRange == null) null else rangeAfter(text, nRange.last + 1, last ?: first) ?: last,
            strong = first != null && (toldEpisode != null || number === range || number === word),
            told = toldSeason != null || toldEpisode != null || run != null,
        )
    }

    /**
     * "Harbour Notes 1-03": a season digit, a hyphen and a zero padded two digit episode, read only
     * after a title and before the release tags. Anything looser, "1-10" (lessons 1 to 10), "3-16"
     * or "101", stays part of the title. A bare "E05" is left to [looseEpisode], which takes it only
     * where the chat's other files already name the show.
     */
    private fun unmarkedEpisode(text: String): Episode? {
        val tagAt = TAGS.find(text)?.range?.first ?: text.length
        val match = HYPHEN_EPISODE.find(text) ?: return null
        if (match.range.first == 0 || match.range.first >= tagAt) return null
        val number = match.groupValues[2].toIntOrNull() ?: return null
        return Episode(season = match.groupValues[1].toIntOrNull(), number = number, at = match.range.first, numStart = match.range.first, numEnd = match.range.last + 1)
    }

    /**
     * "Heartless City E09 720p", "Show E20 END 720p": a bare E and its number read as an episode
     * where a title stands before it and the name ends or a release tag follows ("Room E4 Lighting
     * Guide" is a title, "E09" alone too). [looseEpisode] still joins only known shows.
     */
    private fun titledBareEpisode(text: String): Episode? {
        val match = TITLED_BARE_EPISODE.find(text) ?: return null
        val at = match.range.first
        if (text.substring(0, at).none { it.isLetter() }) return null
        val rest = text.substring(match.range.last + 1).trim()
        if (rest.isNotEmpty() && HARD_TAGS.find(rest)?.range?.first != 0) return null
        val number = match.groupValues[1].toIntOrNull()?.takeIf { it > 0 } ?: return null
        return Episode(season = null, number = number, at = at, numStart = at, numEnd = match.range.last + 1)
    }

    /** "Bigg Boss S08 Day 50 720p": "Day N" after a season names the episode; without a season, "Coast walk day 2" stays a title. */
    private fun dayEpisode(text: String, season: MatchResult): Episode? {
        val value = season.groupValues[1].toIntOrNull() ?: return null
        val tagAt = TAGS.find(text)?.range?.first ?: text.length
        val match = DAY_EPISODE.find(text, season.range.last + 1)?.takeIf { it.range.first < tagAt } ?: return null
        val number = match.groupValues[1].toIntOrNull()?.takeIf { it in 1..999 } ?: return null
        return Episode(
            season = value,
            number = number,
            at = season.range.first,
            numStart = match.range.first,
            numEnd = match.range.last + 1,
            seaStart = season.range.first,
            seaEnd = season.range.last + 1,
        )
    }

    /**
     * "Harbour Notes S2 205": three digits are a season and an episode only where the season is
     * written beside them and is the first digit, and before the release tags (a "720" or an
     * "x264" never counts). Null otherwise, so "Harbour Notes 101" alone is a title.
     */
    private fun codedEpisode(text: String, season: MatchResult): Episode? {
        val value = season.groupValues[1].toIntOrNull() ?: return null
        val tagAt = TAGS.find(text)?.range?.first ?: text.length
        val match = CODED_EPISODE.findAll(text, season.range.last + 1)
            .firstOrNull { it.range.first < tagAt && it.groupValues[1].toIntOrNull() == value && it.groupValues[2] != "00" && it.value != "264" && it.value != "265" }
            ?: return null
        if (match.range.first > 0 && !text[match.range.first - 1].isWhitespace()) return null
        val number = match.groupValues[2].toIntOrNull() ?: return null
        return Episode(
            season = value,
            number = number,
            at = season.range.first,
            numStart = match.range.first,
            numEnd = match.range.last + 1,
            seaStart = season.range.first,
            seaEnd = season.range.last + 1,
        )
    }

    /**
     * The last episode of a file that names several after the first code at [from]: "~04", " to E04",
     * "+E02", "&E02", ", E03", "-S01E04", "\u2013E06", read one after another while each is higher
     * than the one before (a list that is not ascending is not a range). Null when nothing follows.
     * Only a window of the text after the code is read, so a long garbage name costs the same.
     */
    private fun rangeAfter(text: String, from: Int, first: Int): Int? {
        var last: Int? = null
        var at = from
        repeat(MAX_RANGE_STEPS) {
            if (at >= text.length) return last
            val window = text.substring(at, minOf(text.length, at + RANGE_WINDOW))
            val match = RANGE_TAIL.find(window) ?: return last
            val number = (1..3).firstNotNullOfOrNull { match.groupValues[it].toIntOrNull() } ?: return last
            val prev = last ?: first
            if (number <= prev || number - prev > MAX_RANGE_STEPS || number > MAX_EPISODE) return last
            last = number
            at += match.range.last + 1
        }
        return last
    }

    private const val MAX_CODE_DEPTH = 4

    /**
     * The most of a name (a file name, or the first line of a caption) that is read: the first
     * [MAX_NAME_CHARS] characters. Reading cost grows with the length (about 1 s for a name of
     * 100,000 characters), so a hostile name (a caption pasted whole, a name built to be slow) could
     * hold a chat's whole listing up. No real name comes near it: file systems stop a file name at
     * 255 characters, release names with every tag run about 100 to 200, and the title, year and
     * episode all stand at the front. Whatever lies past the cut is ignored, not an error, and a
     * name this long or shorter is read exactly as written. The same bound [languageHints] puts on a
     * chat's title.
     */
    const val MAX_NAME_CHARS = 300

    /** [text] cut to its first [MAX_NAME_CHARS] characters, never in the middle of a surrogate pair. */
    private fun bounded(text: String): String {
        if (text.length <= MAX_NAME_CHARS) return text
        val end = if (text[MAX_NAME_CHARS - 1].isHighSurrogate()) MAX_NAME_CHARS - 1 else MAX_NAME_CHARS
        return text.substring(0, end)
    }

    private const val MIN_SAME_TITLE = 4
    private const val MAX_FACT_LINE = 160
    private const val MAX_GUESTS = 8
    private const val MAX_GUEST_CHARS = 60
    private val LOOKALIKE_CODE = Regex("""(?<!\d)(\d{1,2})[\u00D7\u0445\u0425](\d{2,3})(?!\d)""")

    private val CODE_FIRST = Regex("""^(?:s\d{1,2} ?e\d{1,3}|\d{1,2}x\d{2,3})(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)

    private val GUESTS_FROM = Regex("""\b(?:ft|feat|featuring)\.?\s+""", RegexOption.IGNORE_CASE)
    private val GUEST_SPLIT = Regex("""\s*(?:,|&|\|)\s*|\s+and\s+""", RegexOption.IGNORE_CASE)
    private const val MAX_RANGE_STEPS = 60
    private const val RANGE_WINDOW = 40
    private const val MAX_EPISODE = 9_999
    private const val MAX_SEASON = 99

    /**
     * What may follow an episode code to make it a range: "~" or "to" (a bare number is fine),
     * a hyphen, en dash, "+", "&" or a comma before an "E" (so "S01E05 - 1080p" and "E05, 5 Stars"
     * stay one episode), or one of them straight against a number ("E01,02", "E01\u201306").
     */
    private val RANGE_TAIL = Regex(
        """^(?:\s*(?:~|\bto\b)\s*(?:s\d{1,2}\s*)?(?:e(?:p(?:isode)?)?\s*)?(\d{1,4})""" +
            """|\s*[-\u2013\u2014+&,]\s*(?:s\d{1,2}\s*)?e(?:p(?:isode)?)?\s?(\d{1,4})""" +
            """|[-\u2013\u2014+&,](\d{1,3}))(?![\dxXpPiI])""",
        RegexOption.IGNORE_CASE,
    )

    /** "S01-S03", "S01 to S03": the word season, or its letter, on both numbers. */
    private val SEASON_SPAN = Regex(
        """\bs(\d{1,2})\s*(?:[-\u2013\u2014~+&,]|\bto\b)\s*s(\d{1,2})\b""",
        RegexOption.IGNORE_CASE,
    )

    /** "Seasons 1-3", "Season 1 to 3", "Seasons 1 & 2": the plural, or "season", then two numbers. */
    private val SEASONS_SPAN = Regex(
        """\bseasons?\s?(\d{1,2})\s*(?:[-\u2013\u2014~+&,]|\bto\b)\s*(?:season\s?)?(\d{1,2})\b(?!\s?e)""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * "Show - 2019" is a year, not episode 2019. A number after the release tags, "Film 2026
     * HDRip - 1080" or "- x264 - AAC - 40", is a picture height or what is left of a name Telegram
     * cut short, since a fansub's "One Piece - 1080" puts the number before any tag. Anime run to
     * four figures, so a bare 1080 with nothing in front of it is an episode.
     */
    private fun notAnEpisode(match: MatchResult, text: String): Boolean {
        if (TAGS.containsMatchIn(text.substring(0, match.range.first))) return true
        val digits = match.groupValues[1]
        return digits.length == 4 && digits.toIntOrNull() in MIN_YEAR..2099
    }

    /** A year and where in the name it was found, so the title can be cut at that point. */
    private data class Year(val value: Int, val at: Int)

    /**
     * Years are ambiguous because titles can contain them. Two rules settle almost every real
     * case: a bracketed year is always the recording year, and a year later than next year cannot
     * be one.
     */
    private fun findYear(
        text: String,
        maxYear: Int,
        ex1Start: Int = -1,
        ex1End: Int = -1,
        ex2Start: Int = -1,
        ex2End: Int = -1,
    ): Year? {
        fun allowed(pos: Int): Boolean =
            (ex1Start < 0 || pos < ex1Start || pos >= ex1End) &&
                (ex2Start < 0 || pos < ex2Start || pos >= ex2End)

        // A bracketed year is unambiguous, so it wins outright over anything bare.
        BRACKETED_YEAR.findAll(text)
            .mapNotNull { match -> match.groups[1]?.value?.toIntOrNull()?.let { Year(it, match.range.first) } }
            .lastOrNull { it.value in MIN_YEAR..maxYear && allowed(it.at) }
            ?.let { return it }

        // Otherwise the last plausible year wins, so "Studio Log 2049 2017" resolves to 2017
        // while "Studio Log 2049" keeps 2049 in the title, being beyond next year. A year that
        // opens the name is its title ("1944.1080p.mkv", "1944 2019 HDRip"): a release year
        // never stands in front of the title it dates. "[2014] Garden Notes" arrives here with
        // its opening bracket trimmed off, and the closing one still says it is a year.
        return BARE_YEAR.findAll(text)
            .mapNotNull { match -> match.groups[1]?.value?.toIntOrNull()?.let { Year(it, match.range.first) } }
            .lastOrNull {
                it.value in MIN_YEAR..maxYear &&
                    (it.at > 0 || text.getOrNull(4) in CLOSING) &&
                    allowed(it.at)
            }
    }

    /**
     * Where the technical markers start, or null when the name carries none.
     *
     * A marker at the very front is not a boundary: it would cut the title down to nothing. That
     * is what saves a title such as "Tamil Lessons" from losing its own first word to the language
     * list below.
     */
    private fun firstTagIndex(text: String): Int? =
        TAGS.findAll(text).map { it.range.first }.filter { it > 0 }.minOrNull()

    /**
     * Where the title ends on account of its tags, given that the year, the episode or the air date
     * (whichever comes first) is at [dated].
     *
     * A hard marker (a resolution, a codec, a source) is never part of a title, so it ends one
     * wherever it is. A softer word (a language, an edition, "Complete", "Web") ends it only where
     * nothing but tags follows it up to the next marker: "Harbour Notes Tamil 2022 HDRip" ends at
     * "Tamil", but "The Italian Job 2003" and "Learn Tamil Fast" keep their words, and so does a
     * title the cut would leave as a bare article ("The Final Cut").
     */
    private fun titleEnd(text: String, dated: Int?): Int? {
        val hard = HARD_TAGS.findAll(text).map { it.range.first }.firstOrNull { it > 0 }
        val bound = listOfNotNull(dated, hard).minOrNull() ?: text.length
        val candidates = TAGS.findAll(text).map { it.range.first }.takeWhile { it < bound }.filter { it > 0 }.toList()
        if (candidates.isEmpty()) return hard
        // Whether only tags follow a candidate up to the bound, for all of them in one pass over the
        // tail from the first: the scan from a later candidate is the same scan's end, so a
        // candidate past the last word that is not a tag has only tags after it. Scanned once per
        // candidate, as it was, a name with many soft tags read its tail again for each (HX73).
        val lastWord = lastUntagged(text, candidates.first(), bound)
        val soft = candidates.firstOrNull { at ->
            at > lastWord &&
                clean(text.substring(0, at)).lowercase() !in ARTICLES &&
                // "Into the Web", "Tales of Tamil": a word straight after "the" or "of" is the title's.
                text.substring(0, at).trim().substringAfterLast(' ').lowercase() !in JOINING_WORDS
        }
        return listOfNotNull(hard, soft).minOrNull()
    }

    /**
     * The index in [text] of the last character from [from] to [bound] that is neither in one of
     * the [TAGS] nor a separator, or -1 when there is none: what is left of that stretch once its
     * tags are taken out.
     */
    private fun lastUntagged(text: String, from: Int, bound: Int): Int {
        val tail = text.substring(from, bound)
        var last = -1
        var at = 0
        fun look(until: Int) {
            for (i in at until until) if (!tail[i].isWhitespace() && tail[i] !in TRIM_CHARS) last = from + i
        }
        for (match in TAGS.findAll(tail)) {
            look(match.range.first)
            at = match.range.last + 1
        }
        look(tail.length)
        return last
    }

    /** A date and where it starts. */
    private class AirDate(val text: String, val year: Int, val at: Int)

    /** "2024 10 14", "14 10 2024", "12th June 2024", "June 12 2024" or dotted "14.10.24", after a title. */
    private fun findAirDate(text: String, raw: String = text, maxYear: Int = 2099): AirDate? {
        ISO_DATE.find(text)?.takeIf { it.range.first > 0 }?.let { m ->
            val (y, mo, d) = m.destructured
            return AirDate("$y-$mo-$d", y.toIntOrNull() ?: return null, m.range.first)
        }
        DAY_FIRST_DATE.find(text)?.takeIf { it.range.first > 0 }?.let { m ->
            val (d, mo, y) = m.destructured
            return AirDate("$y-$mo-$d", y.toIntOrNull() ?: return null, m.range.first)
        }
        if (mayHoldMonthWord(text)) {
            DAY_MONTH_YEAR.find(text)?.takeIf { it.range.first > 0 && hasLetterBefore(text, it.range.first) }?.let { m ->
                val (d, monthWord, y) = m.destructured
                val year = y.toIntOrNull()?.takeIf { it in MIN_YEAR..maxYear } ?: return@let
                val mo = MONTHS[monthWord.lowercase()] ?: return@let
                return AirDate("$year-$mo-${d.padStart(2, '0')}", year, m.range.first)
            }
            MONTH_DAY_YEAR.find(text)?.takeIf { it.range.first > 0 && hasLetterBefore(text, it.range.first) }?.let { m ->
                val (monthWord, d, y) = m.destructured
                val year = y.toIntOrNull()?.takeIf { it in MIN_YEAR..maxYear } ?: return@let
                val mo = MONTHS[monthWord.lowercase()] ?: return@let
                return AirDate("$year-$mo-${d.padStart(2, '0')}", year, m.range.first)
            }
        }
        return findDottedShortDate(text, raw, maxYear)
    }

    private fun hasLetterBefore(text: String, until: Int): Boolean {
        for (i in 0 until until) if (text[i].isLetter()) return true
        return false
    }

    /** Zero-allocation filter before the month-name expressions run on a hot Home build. */
    private fun mayHoldMonthWord(text: String): Boolean {
        var hasCentury = false
        for (i in 0 until text.length - 3) {
            val c = text[i]
            if ((c == '1' && text[i + 1] == '9') || (c == '2' && text[i + 1] == '0')) {
                if (text[i + 2] in '0'..'9' && text[i + 3] in '0'..'9') {
                    hasCentury = true
                    break
                }
            }
        }
        if (!hasCentury) return false
        for (i in 1 until text.length - 2) {
            if (text[i - 1] != ' ') continue
            val c0 = text[i].lowercaseChar()
            val c1 = text[i + 1].lowercaseChar()
            val c2 = text[i + 2].lowercaseChar()
            val hit = (c0 == 'j' && ((c1 == 'a' && c2 == 'n') || (c1 == 'u' && (c2 == 'n' || c2 == 'l')))) ||
                (c0 == 'f' && c1 == 'e' && c2 == 'b') ||
                (c0 == 'm' && c1 == 'a' && (c2 == 'r' || c2 == 'y')) ||
                (c0 == 'a' && ((c1 == 'p' && c2 == 'r') || (c1 == 'u' && c2 == 'g'))) ||
                (c0 == 's' && c1 == 'e' && c2 == 'p') ||
                (c0 == 'o' && c1 == 'c' && c2 == 't') ||
                (c0 == 'n' && c1 == 'o' && c2 == 'v') ||
                (c0 == 'd' && c1 == 'e' && c2 == 'c')
            if (hit) return true
        }
        return false
    }

    /** Zero-allocation scan for dotted `dd.mm.yy` ("Evening.Report.14.10.24.720p"), rejecting version strings ("v13.04.21", "2.24.07.15"). */
    private fun findDottedShortDate(text: String, raw: String, maxYear: Int): AirDate? {
        if (raw.length < 10) return null
        var seenLetter = false
        for (i in 0..raw.length - 8) {
            val ch = raw[i]
            if (ch.isLetter()) seenLetter = true
            if (!seenLetter || ch !in '0'..'3') continue
            if (raw[i + 2] != '.' || raw[i + 5] != '.') continue
            if (raw[i + 1] !in '0'..'9' || raw[i + 3] !in '0'..'1' || raw[i + 4] !in '0'..'9' || raw[i + 6] !in '0'..'9' || raw[i + 7] !in '0'..'9') continue
            if (i > 0 && (raw[i - 1] in '0'..'9' || raw[i - 1] == 'v' || raw[i - 1] == 'V')) continue
            if (i >= 2 && raw[i - 1] == '.' && raw[i - 2] in '0'..'9') continue
            val after = i + 8
            if (after < raw.length && raw[after] in '0'..'9') continue
            if (after + 1 < raw.length && raw[after] == '.' && raw[after + 1] in '0'..'9') {
                // Allow a resolution right after the date (".720p", ".1080p"), reject a fourth version segment (".15").
                var dEnd = after + 1
                while (dEnd < raw.length && raw[dEnd] in '0'..'9') dEnd++
                val res = dEnd < raw.length && (raw[dEnd] == 'p' || raw[dEnd] == 'P' || raw[dEnd] == 'i' || raw[dEnd] == 'I') &&
                    (dEnd + 1 == raw.length || !raw[dEnd + 1].isLetterOrDigit())
                if (!res) continue
            }
            val day = (raw[i] - '0') * 10 + (raw[i + 1] - '0')
            val month = (raw[i + 3] - '0') * 10 + (raw[i + 4] - '0')
            val yy = (raw[i + 6] - '0') * 10 + (raw[i + 7] - '0')
            if (day !in 1..31 || month !in 1..12) continue
            val year = (if (2000 + yy <= maxYear) 2000 + yy else 1900 + yy).takeIf { it in MIN_YEAR..maxYear } ?: continue
            val d = raw.substring(i, i + 2)
            val mo = raw.substring(i + 3, i + 5)
            val y2 = raw.substring(i + 6, i + 8)
            val at = text.indexOf("$d $mo $y2").takeIf { it > 0 } ?: continue
            return AirDate("$year-$mo-$d", year, at)
        }
        return null
    }

    /**
     * Removes the branding uploaders staple to the front of a file name.
     *
     * Uploads get signed with whatever renders as a logo: "🅂🅂_Harbour_Notes_2025...",
     * "@CreatorClips - Workshop.mkv", "www.creatorfiles.org - Workshop.mkv". None of it is title.
     *
     * Symbols go by Unicode category rather than by an emoji list: the squared and circled letter
     * ranges channels favour are all OTHER_SYMBOL, alongside every emoji, so one rule covers
     * decoration nobody has invented yet. Letters and digits in any script are left alone, because
     * a title written in Tamil or Malayalam is a title.
     */
    private fun stripDecoration(name: String, legacy: Boolean = false): String =
        // "4×10", or with a Cyrillic x, is the code "4x10". Two digits after it, so a title's "3×3" stays as written.
        strippedOfDecoration(if (legacy) name else LOOKALIKE_CODE.replace(name, "$1x$2"), legacy)

    private fun strippedOfDecoration(name: String, legacy: Boolean): String {
        val decoded = decodedAscii(name)
        val visible = withoutInvisibles(if (legacy) decoded else NameText.plain(decoded))
        // Most names carry no symbol at all, and are not copied out a character at a time.
        val withoutSymbols = if (!hasOtherSymbol(visible)) visible else buildString(visible.length) {
            var i = 0
            while (i < visible.length) {
                val code = visible.codePointAtIndex(i)
                if (!isOtherSymbol(code)) appendCodePointValue(code)
                i += charCountOf(code)
            }
        }
        // A fansub group's tag, "[SubsPlease] Show - 02", is a signature in brackets.
        val folded = foldedLetters(withoutSymbols)
        val afterTag = folded.replace(GROUP_TAG, "")
        // "[BonoboSubs][4k] Show": a second bracket that only says the picture is part of the signature.
        val unsigned = if (afterTag.length != folded.length) afterTag.replace(QUALITY_TAG, "") else afterTag
        val unhandled = unsigned.replace(CHANNEL_LINK, " ").replace(HANDLE) {
            handleOf(it.value, unsigned.substring(0, it.range.first), unsigned.substring(it.range.last + 1))
        }
        return unhandled
            .replace(SITE) { if (isSite(it, unhandled)) " " else it.value }
            // Whatever the signature was attached with, once it is gone.
            .trimStart { it.isWhitespace() || it in TRIM_CHARS || it == '*' }
            .replace(LEADING_RELEASE_TAG, "")
            .replace(LEADING_CHANNEL_TAG, "")
    }

    /**
     * Whether [match] of [SITE] in [text] is a tracker's address and not words of the title joined by
     * dots: "Despicable.Me.4", "Letters.to.Juliet", "Rifle.Club.2024", "x264.Org.Auds" all hold a
     * label, a dot and a short word that is also a domain ending. A signature stands apart from the
     * title (in brackets, after a dash, or at the end of the name), so a match run into the words
     * on either side by a dot or an underscore is title text; so is one that is the whole name. A
     * "www." and an ending that no word of a title is (".com", ".cc", ".ws") settle it either way.
     */
    private fun isSite(match: MatchResult, text: String): Boolean {
        val value = match.value
        if (value.startsWith("www.", ignoreCase = true)) return true
        if (value.substringAfterLast('.').lowercase() !in WORD_ENDINGS) return true
        fun joined(separatorAt: Int, wordAt: Int): Boolean =
            text.getOrNull(separatorAt).let { it == '.' || it == '_' } && text.getOrNull(wordAt)?.isLetterOrDigit() == true
        if (joined(match.range.first - 1, match.range.first - 2) || joined(match.range.last + 1, match.range.last + 2)) return false
        return text.removeRange(match.range).any { it.isLetterOrDigit() }
    }

    /**
     * Styled Latin letters as the plain ones they are drawn from, so a styled name reads, matches
     * and searches like the plain one: mathematical alphanumerics (U+1D400 to U+1D7FF: "𝙰𝚜𝙷",
     * "𝐇𝐞𝐥𝐥𝐨"), the small capitals ("Fɪʟᴇ ɴᴀᴍᴇ"), fullwidth forms ("Ｆｉｌｅ") and circled letters.
     * Anything else, and text with none of these, comes back as it was.
     */
    fun foldedLetters(name: String): String {
        if (name.none { it.isHighSurrogate() || isBmpStyled(it.code) }) return name
        return buildString(name.length) {
            var i = 0
            while (i < name.length) {
                val code = name.codePointAtIndex(i)
                val plain = plainOfStyled(code) ?: plainOfBmpStyled(code)
                if (plain != null) append(plain) else appendCodePointValue(code)
                i += charCountOf(code)
            }
        }
    }

    private val SMALL_CAPS = mapOf(
        0x1D00 to 'a', 0x0299 to 'b', 0x1D04 to 'c', 0x1D05 to 'd', 0x1D07 to 'e', 0xA730 to 'f',
        0x0262 to 'g', 0x029C to 'h', 0x026A to 'i', 0x1D0A to 'j', 0x1D0B to 'k', 0x029F to 'l',
        0x1D0D to 'm', 0x0274 to 'n', 0x1D0F to 'o', 0x1D18 to 'p', 0x01EB to 'q', 0x0280 to 'r',
        0xA731 to 's', 0x1D1B to 't', 0x1D1C to 'u', 0x1D20 to 'v', 0x1D21 to 'w', 0x028F to 'y',
        0x1D22 to 'z',
    )

    private fun isBmpStyled(code: Int): Boolean =
        code in 0xFF10..0xFF5A || code in 0x24B6..0x24E9 || code in SMALL_CAPS

    /** The plain letter or digit a small capital, fullwidth or circled letter stands for, else null. */
    private fun plainOfBmpStyled(code: Int): Char? = when (code) {
        in 0xFF10..0xFF19 -> '0' + (code - 0xFF10)
        in 0xFF21..0xFF3A -> 'A' + (code - 0xFF21)
        in 0xFF41..0xFF5A -> 'a' + (code - 0xFF41)
        in 0x24B6..0x24CF -> 'A' + (code - 0x24B6)
        in 0x24D0..0x24E9 -> 'a' + (code - 0x24D0)
        else -> SMALL_CAPS[code]
    }

    /** The ASCII letter or digit a mathematical alphanumeric code stands for, or null for any other code. */
    private fun plainOfStyled(code: Int): Char? {
        if (code !in 0x1D400..0x1D7FF) return null
        if (code >= 0x1D7CE) return '0' + (code - 0x1D7CE) % 10
        // The Greek styles and the dotless i and j between the two runs are not Latin letters.
        if (code > 0x1D6A3) return null
        // Each style is 52 letters, capitals then small, in blocks of 52 from U+1D400; a few code
        // points of italic, script, fraktur and double struck sit in the Letterlike block instead
        // and are left as they are.
        val offset = (code - 0x1D400) % 52
        return if (offset < 26) 'A' + offset else 'a' + (offset - 26)
    }

    /**
     * [name] with its percent-encoded printable ASCII read as the characters ("Romeo %26 Juliets"
     * is "Romeo & Juliets", "%20" a space): a name that went through a link on its way. Only the
     * single byte escapes, 20 to 7E; a multi-byte sequence or an escape that is no escape ("100%
     * Wolf", "%ZZ") stays as written.
     */
    private fun decodedAscii(name: String): String {
        if ('%' !in name) return name
        return name.replace(PERCENT_ESCAPE) {
            val code = it.groupValues[1].toIntOrNull(16)
            if (code == null || code !in 0x20..0x7e) it.value else code.toChar().toString()
        }
    }

    /**
     * [name] without the characters that take no space: zero width spaces, direction marks, soft
     * hyphens and the variation selectors an emoji leaves behind, which a copied name carries in
     * front of its title. A zero width joiner or non-joiner after a letter of another script stays,
     * because Malayalam, Hindi and Persian spell words with them.
     */
    private fun withoutInvisibles(name: String): String {
        if (name.none { isInvisible(it) || it == ZWNJ || it == ZWJ }) return name
        return buildString(name.length) {
            for (index in name.indices) {
                val char = name[index]
                val joinerInWord = (char == ZWNJ || char == ZWJ) && name.getOrNull(index - 1)?.let { joinsInScript(it) } == true
                if (joinerInWord || !(isInvisible(char) || char == ZWNJ || char == ZWJ)) append(char)
            }
        }
    }

    private fun isInvisible(char: Char): Boolean =
        char == '​' || char == '‎' || char == '‏' || char in '‪'..'‮' ||
            char in '⁠'..'⁤' || char == '﻿' || char == '­' || char in '︀'..'️'

    /** A letter or a vowel sign or virama of a script past Latin, which a joiner may follow. */
    private fun joinsInScript(char: Char): Boolean =
        char.code > 0x24F && (
            char.isLetter() || char.category == CharCategory.NON_SPACING_MARK ||
                char.category == CharCategory.COMBINING_SPACING_MARK
            )

    private fun hasOtherSymbol(name: String): Boolean {
        var i = 0
        while (i < name.length) {
            val code = name.codePointAtIndex(i)
            if (isOtherSymbol(code)) return true
            i += charCountOf(code)
        }
        return false
    }

    /**
     * What a [HANDLE] match leaves behind, given the text [before] and [after] it. A handle can hold
     * underscores, and so can the name it is stapled to: "@TamilMob_LinkZz_BEAST_2022_Tamil_HQ_HDRip.mkv"
     * matches as one word. When the match runs on into a year or a release tag, it is a handle
     * followed by the name, and the handle is taken as its first two words, which is how channels
     * name themselves ("@TamilMob_LinkZz", "@HEVC_Mob"); the rest goes back as the name.
     *
     * Otherwise a one word handle goes whole, and so does one signed after the name ("... @cinema_company")
     * or before a name written apart ("@TG_Clips4u -Night Train"). A handle that opens the name and
     * has nothing after it but the year and the tags carries the name in its underscores
     * ("@CC_Night_Train", "@WMR_Night_Train.1990.Malayalam"): the handle is its first word, and the
     * second too when that is a word channels name themselves with ("@CC_MAL_..."), never a title's.
     */
    private fun handleOf(match: String, before: String, after: String): String {
        val words = match.removePrefix("@").split('_').filter { it.isNotEmpty() }
        val runsOn = words.drop(1).any { BARE_YEAR.matches(it) || TAGS.matches(it) }
        if (runsOn) {
            // A language right after the channel word is the audio's, not a second word of the handle:
            // "@Cinemahub182_Tamil_HQ_HDRip" is Tamil, and it is what tells "Idiot" of 2022 in Tamil from
            // the Czech one of the same year (a Tamil Idiot showed the Czech poster).
            val language = words.size > 1 && words[1].lowercase() in LANGUAGE_CODES
            // The handle is its first two words, but never so much of the name that no title is left
            // before the year or the tags: "@CC_Kaattu_2017_Malayalam" and
            // "@CineTamilOfficial_Unidentified_2006_HQ_HDRip" keep the word before the year. A word
            // channels name themselves with ("@HEVC_Mob_2022") is still the handle's.
            val marker = words.indices.firstOrNull { it > 0 && (BARE_YEAR.matches(words[it]) || TAGS.matches(words[it])) } ?: words.size
            val channelPair = words.size > 1 && words[1].lowercase() in CHANNEL_WORDS
            // A second word is the handle's only when it is a channel's kind of word ("LinkZz",
            // "Clips4u", "Mob"). A plain word ("Fall", "Unidentified") is the title's.
            val coined = channelPair || (words.size > 1 && looksCoined(words[1]))
            val room = if (channelPair) 2 else maxOf(1, marker - 1)
            val firstTitleWord = if (language) 1 else minOf(if (coined) 2 else 1, room)
            val rest = words.drop(if (language) 1 else lowercaseHandleEnd(words, firstTitleWord, marker))
            return if (rest.isNotEmpty()) " " + rest.joinToString(" ") else " "
        }
        if (words.size < 2) return " "
        val opensName = before.all { it.isWhitespace() || it in TRIM_CHARS }
        if (!opensName || !(after.isBlank() || startsWithMarker(after))) return " "
        val channelWord = words.size > 2 && words[1].lowercase() in CHANNEL_WORDS
        return " " + words.drop(if (channelWord) 2 else 1).joinToString(" ") + " "
    }

    /**
     * Where a handle written in lower case words ends: "@sillunu_oru_movies_Extra_Ordinary_Man_2023" is
     * the handle "sillunu_oru_movies" and the title "Extra Ordinary Man". From [from], the all lower
     * case words that stand right before a Capitalised (or digit led) word before the [marker] belong
     * to the handle, bar the words a title opens with ("the", "de"). With no capital to anchor on
     * ("@chan_some_movie_2020") or with nothing left before the year, [from] is kept.
     */
    private fun lowercaseHandleEnd(words: List<String>, from: Int, marker: Int): Int {
        var end = from
        while (end < marker && isLowercaseWord(words[end]) && words[end].lowercase() !in TITLE_OPENERS) end++
        if (end == from || end >= marker) return from
        val anchor = words[end].first()
        return if (anchor.isUpperCase() || anchor.isDigit()) end else from
    }

    private fun isLowercaseWord(word: String): Boolean = word.any { it.isLetter() } && word.all { it.isLetter() && !it.isUpperCase() }

    /** A word channels coin for themselves: a capital inside it ("LinkZz"), a digit ("Clips4u") or all capitals ("TG"). */
    private fun looksCoined(word: String): Boolean =
        word.any { it.isDigit() } || (word.length > 1 && word.all { !it.isLetter() || it.isUpperCase() }) ||
            word.drop(1).any { it.isUpperCase() }

    /** Whether [text], past its separators, opens on a year or a release tag. */
    private fun startsWithMarker(text: String): Boolean {
        val word = text.trimStart { it.isWhitespace() || it in TRIM_CHARS }
            .takeWhile { it.isLetterOrDigit() || it == '-' || it == '+' }
        return word.isNotEmpty() && (BARE_YEAR.matches(word) || TAGS.matches(word))
    }

    private fun clean(raw: String): String =
        // An unterminated "(" is what is left when the title is cut at a bracketed year.
        collapsedSpaces(withoutCutBracket(trimmedOutside(raw)))
            // A leading star is decoration ("*SAW X"); a leading # can be a real title ("#Alive") and stays.
            .trimStart { it == '*' || it.isWhitespace() }
            .trim()

    /**
     * [text] without a bracket opened at its very end and never closed, holding at most a cut year:
     * "Night Lantern (20", "Night Lantern [2", "Night Lantern (". Telegram cuts a file name at 64
     * characters, and a cut inside "(2019)" leaves exactly this behind, which no title has and which
     * made a poster search for "Night Lantern (20" find nothing. A bracket with words in it
     * ("Hum Tum (Bob") or a partner later ("Hum Tum (Bobby)") is left alone.
     */
    private fun withoutCutBracket(text: String): String {
        val open = text.lastIndexOfAny(OPENING)
        if (open < 0) return text
        // Only a short run of digits may follow: a cut year, not a word.
        for (i in open + 1 until text.length) if (!text[i].isDigit() || i - open > CUT_YEAR_DIGITS) return text
        return text.substring(0, open).trimEnd { it.isWhitespace() || it in TRIM_CHARS }
    }

    private val OPENING = charArrayOf('(', '[', '{')

    /** The most digits of a year a cut leaves in an open bracket: "(2019" is whole enough to read, "(201" is not. */
    private const val CUT_YEAR_DIGITS = 4

    /**
     * [raw] without the separators and brackets at its ends, except a bracket that has its partner
     * inside the text: "Hum Tum (Bobby) (" keeps "(Bobby)" whole, where cutting every bracket off
     * left "Hum Tum (Bobby" and "[Krishna" for a search to choke on.
     */
    private fun trimmedOutside(raw: String): String {
        if (raw.none { it == '(' || it == '[' || it == '{' || it in CLOSING }) return raw.trim { it.isWhitespace() || it in TRIM_CHARS }
        var start = 0
        var end = raw.length
        while (start < end && (raw[start].isWhitespace() || raw[start] in TRIM_CHARS) && !closedLater(raw, start, end)) start++
        while (end > start && (raw[end - 1].isWhitespace() || raw[end - 1] in TRIM_CHARS) && !openedEarlier(raw, start, end - 1)) end--
        return raw.substring(start, end)
    }

    /** Whether the opening bracket at [at] is closed before [end]. False for any other character. */
    private fun closedLater(text: String, at: Int, end: Int): Boolean {
        val open = text[at]
        val close = when (open) { '(' -> ')'; '[' -> ']'; '{' -> '}'; else -> return false }
        var depth = 0
        for (i in at until end) {
            if (text[i] == open) depth++ else if (text[i] == close && --depth == 0) return true
        }
        return false
    }

    /** Whether the closing bracket at [at] closes one opened from [start]. False for any other character. */
    private fun openedEarlier(text: String, start: Int, at: Int): Boolean {
        val close = text[at]
        val open = when (close) { ')' -> '('; ']' -> '['; '}' -> '{'; else -> return false }
        var depth = 0
        for (i in at downTo start) {
            if (text[i] == close) depth++ else if (text[i] == open && --depth == 0) return true
        }
        return false
    }

    /**
     * [text] with each run of dots and underscores a space and each run of whitespace one space,
     * as replacing `[._]+` and then `\s+` with a space gives it. Every name is read through
     * this, so the separators go in one scan and the expression only runs on a name that still has
     * a run of spaces or a tab, a line break or a wide space in it.
     */
    private fun spaced(text: String): String {
        val collapsed = collapsedSpaces(separatorsAsSpaces(text))
        // "Night Train 20241080p": a year run into its resolution is the two of them.
        if (!GLUED_YEAR.containsMatchIn(collapsed)) return collapsed
        return collapsed.replace(GLUED_YEAR) { "${it.groupValues[1]} ${it.groupValues[2]}" }
    }

    private fun separatorsAsSpaces(text: String): String {
        val first = text.indexOfFirst { it == '.' || it == '_' }
        if (first < 0) return text
        if (!mayHoldDottedAcronym(text)) {
            val out = StringBuilder(text.length).append(text, 0, first)
            var index = first
            while (index < text.length) {
                if (text[index] == '.' || text[index] == '_') {
                    out.append(' ')
                    while (index < text.length && (text[index] == '.' || text[index] == '_')) index++
                } else {
                    out.append(text[index++])
                }
            }
            return out.toString()
        }
        val firstAlnum = text.indexOfFirst { it.isLetterOrDigit() }
        val hasSpaces = ' ' in text
        val out = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            val ch = text[index]
            if (ch == '.' || ch == '_') {
                out.append(' ')
                while (index < text.length && (text[index] == '.' || text[index] == '_')) index++
            } else if (ch.isLetter() && (index == 0 || !text[index - 1].isLetterOrDigit())) {
                val acronymEnd = dottedAcronymEnd(text, index, firstAlnum, hasSpaces)
                if (acronymEnd > index) {
                    out.append(text, index, acronymEnd)
                    index = acronymEnd
                } else {
                    out.append(text[index++])
                }
            } else {
                out.append(text[index++])
            }
        }
        return out.toString()
    }

    /** Zero-allocation check for `L.L` bounded by non-alphanumerics before entering the acronym branch. */
    private fun mayHoldDottedAcronym(text: String): Boolean {
        for (i in 0 until text.length - 2) {
            if (text[i + 1] == '.' && text[i].isLetter() && text[i + 2].isLetter() &&
                (i == 0 || !text[i - 1].isLetterOrDigit()) &&
                (i + 3 == text.length || !text[i + 3].isLetterOrDigit())
            ) {
                return true
            }
        }
        return false
    }

    /**
     * End index (exclusive) of a dotted initialism at [start] ("A.R.M", "S.W.A.T", "M.A.S.H"), or -1
     * when it is not one. Three or more single letters always keep their dots; two single letters do
     * at the start of the name ("P.K", "A.B") or when spaces already separate the name's words, so
     * dot-separated "Episode.I.A.Phantom" never joins "I" and "A".
     */
    private fun dottedAcronymEnd(text: String, start: Int, firstAlnum: Int, hasSpaces: Boolean): Int {
        var end = start
        var count = 1
        while (end + 2 < text.length && text[end + 1] == '.' && text[end + 2].isLetter() && (end + 3 >= text.length || !text[end + 3].isLetterOrDigit())) {
            end += 2
            count++
        }
        return if (count >= 3 || (count == 2 && (start == firstAlnum || hasSpaces))) end + 1 else -1
    }

    /**
     * `replace(WHITESPACE, " ")`, run only where it would change something. What counts as
     * whitespace differs by platform (Android's expressions take every Unicode space), so the
     * check takes the widest reading and leaves the answer to the expression.
     */
    private fun collapsedSpaces(text: String): String {
        for (index in text.indices) {
            val char = text[index]
            val run = char == ' ' && index > 0 && text[index - 1] == ' '
            if (run || (char != ' ' && (char.isWhitespace() || char == '\u0085' || char == '\uFEFF'))) return text.replace(WHITESPACE, " ")
        }
        return text
    }

    private fun stripExtension(name: String): String {
        val whole = bounded(name)
        // A byte piece's suffix first ("Name.mkv.001", "Name.part007"): the name is its base's,
        // and a "part007" left in would read as a piece of a film cut into parts, or as a lesson.
        // Only a name that is surely a piece: "Name.part001.mkv" may be a whole file, "Part 1" of
        // a film in parts, and keeps its number for [findPart].
        val piece = SplitPieces.pieceOf(whole)?.takeIf { it.certain }
        // "Name.part001" kept no extension, and the base's last word is the name's, not one.
        if (piece != null && piece.base.substringAfterLast('.', "").lowercase() !in MediaText.VIDEO_EXTENSIONS) {
            return piece.base
        }
        val name = piece?.base ?: whole
        val dot = name.lastIndexOf('.')
        if (dot <= 0) return name
        val extension = name.substring(dot + 1).lowercase()
        // Only strip something that is actually an extension: "Workshop 2" must keep its 2,
        // "S.W.A.T" must keep its T, and "A.R.M.2024" must keep its year (a zero-padded ".001" piece suffix still strips).
        return if (extension.length in 2..4 && extension.all { it.isLetterOrDigit() } && (extension.any { it.isLetter() } || extension.startsWith('0'))) {
            name.substring(0, dot)
        } else {
            name
        }
    }

    /**
     * The year now, read again once a minute rather than on every name: a calendar is a dozen
     * objects on Android, and a chat's listing parses hundreds of names.
     */
    private fun thisYear(): Int {
        val now = monotonicMillis()
        val read = yearRead
        if (read != null && now - read.at in 0 until YEAR_RECHECK_MS) return read.year
        return currentYear().also { yearRead = YearRead(it, now) }
    }

    private class YearRead(val year: Int, val at: Long)

    @Volatile private var yearRead: YearRead? = null

    private const val YEAR_RECHECK_MS = 60_000L

    private const val MIN_YEAR = 1900

    /** More pieces than this is a numbered run of clips, not one film cut to fit a disc. */
    private const val MAX_PARTS = 9

    /** "Trailer" in Tamil, Hindi and Malayalam script. Declared before [EXTRA], which reads them. */
    private val TRAILER_WORDS = listOf("трейлер", "ட்ரெய்லர்", "டிரெய்லர்", "ट्रेलर", "ട്രെയിലർ")

    /** "Teaser" in the same scripts. */
    private val TEASER_WORDS = listOf("டீசர்", "टीज़र", "ടീസർ")

    /** "CD1", "Disc 2", "Part2", "Part 2", "pt.3" (a dot is a space by now), "Pt-1". */
    private val PART = Regex("""\b(cd|dis[ck]|part|pt)[\s-]?0*(\d{1,2})\b""", RegexOption.IGNORE_CASE)

    /**
     * What a trailer or a sample calls itself. "Official" goes with the word after it, so "Night
     * Train Official Trailer 2" keeps no "Official" in its title.
     */
    private val EXTRA = Regex(
        """\b(?:official\s+)?(?:trailer|teaser|promo|sample|sneak\s?peek|first\s?look|glimpse|making\s?of)\b(?:\s?\d{1,2}\b)?""" +
            // A fansub's creditless opening and ending: an extra of the show, never one of its episodes.
            """|\b(?:nc(?:op|ed)\d{0,2}|creditless(?:\s?(?:op|ed)\d{0,2})?)\b(?:\s?\d{1,2}\b)?""" +
            // The same words as the Tamil, Hindi and Malayalam channels write them, which end on a
            // vowel sign, so the edges are spelt out rather than left to \b.
            """|(?<![\p{L}\p{M}])(?:${TRAILER_WORDS.joinToString("|")}|${TEASER_WORDS.joinToString("|")})(?![\p{L}\p{M}])""",
        RegexOption.IGNORE_CASE,
    )

    private val CLOSING = setOf(')', ']', '}')

    private val ARTICLES = setOf("", "the", "a", "an")

    private val JOINING_WORDS = setOf("the", "a", "an", "of", "and", "in", "on", "into", "to", "for", "with", "from", "my", "our")

    private val ISO_DATE = Regex("""(?<!\d)((?:19|20)\d{2})[ -](0[1-9]|1[0-2])[ -](0[1-9]|[12]\d|3[01])(?!\d)""")
    private val DAY_FIRST_DATE = Regex("""(?<!\d)(0[1-9]|[12]\d|3[01])[ -](0[1-9]|1[0-2])[ -]((?:19|20)\d{2})(?!\d)""")
    private val MONTHS = mapOf(
        "january" to "01", "jan" to "01", "february" to "02", "feb" to "02", "march" to "03", "mar" to "03",
        "april" to "04", "apr" to "04", "may" to "05", "june" to "06", "jun" to "06", "july" to "07", "jul" to "07",
        "august" to "08", "aug" to "08", "september" to "09", "sep" to "09", "sept" to "09", "october" to "10", "oct" to "10",
        "november" to "11", "nov" to "11", "december" to "12", "dec" to "12",
    )
    private const val MONTH_WORD = """jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"""
    private val DAY_MONTH_YEAR = Regex("""\b(0?[1-9]|[12]\d|3[01])(?:st|nd|rd|th)?\s+($MONTH_WORD)[,\s]+((?:19|20)\d{2})\b""", RegexOption.IGNORE_CASE)
    private val MONTH_DAY_YEAR = Regex("""\b($MONTH_WORD)\s+(0?[1-9]|[12]\d|3[01])(?:st|nd|rd|th)?,?\s+((?:19|20)\d{2})\b""", RegexOption.IGNORE_CASE)

    /**
     * The markers that never belong to a title: a resolution, a codec, a source, a size. The rest
     * of [TAGS] (languages, editions, furniture) are words a title can hold.
     */
    private val HARD_TAGS = Regex(
        """\b(""" + listOf(
            "\\d{3,4}[pi]", "\\d{3,4}x\\d{3,4}", "4k", "uhd", "2160p",
            "bluray", "blu-ray", "bdrip", "brrip", "bdremux", "remux", "web-?rip", "web-?dl",
            "webrip", "hdrip", "hdtvrip", "dvdrip", "dvdr", "hdtv", "pdtv", "vodrip", "ds4k",
            "x264", "x265", "h ?264", "h ?265", "hevc", "xvid", "divx", "10bit", "8bit", "hdr10\\+?",
            "aac\\d?", "ac3", "eac3", "e-ac3", "dd5", "ddp5", "ddp", "dts-hd", "dts-ma", "truehd",
            "\\d\\.\\dch", "\\d+kbps", "esubs?", "msubs?", "\\d+(?:\\.\\d+)? ?[mg]b", "full ?movie",
        ).joinToString("|") + """)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** A dash, a colon or a bar, the long dashes written as escapes. */
    private val LEADING_SEPARATOR = Regex("^\\s*[-:|\\u2013\\u2014]")

    /**
     * A "[" after the title that opens on two words and holds no digit: "Night Train [ Arun Kumar,
     * Devi ...", the cast or the uploader's notes, which is a caption written as a file name. A
     * bracket with a number in it ("[1080p]", "[Part 1]") is left to the other rules.
     */
    private val CAST_BRACKET = Regex("""\[\s*(?=\p{L}{2,}\s+\p{L})(?![^\]]*\d)""")

    private val LANGUAGE_CODES = mapOf(
        "tamil" to "ta", "telugu" to "te", "hindi" to "hi", "malayalam" to "ml", "kannada" to "kn",
        "marathi" to "mr", "bengali" to "bn", "punjabi" to "pa", "english" to "en", "korean" to "ko",
        "japanese" to "ja", "chinese" to "zh", "spanish" to "es", "french" to "fr", "russian" to "ru",
        "german" to "de", "italian" to "it", "turkish" to "tr", "arabic" to "ar",
        // "Hindi-Japan": how a dubbed anime's release names its original audio.
        "japan" to "ja",
        // The short forms a multi-audio release lists: "Tam + Tel + Hin".
        "tam" to "ta", "tel" to "te", "hin" to "hi", "mal" to "ml", "eng" to "en",
    )

    private val LANGUAGE = Regex("""\b(""" + LANGUAGE_CODES.keys.joinToString("|") + """)\b""", RegexOption.IGNORE_CASE)

    private val HINT_LANGUAGE = Regex(
        """\b(""" + LANGUAGE_CODES.keys.filter { it.length >= 5 && it != "japan" }.joinToString("|") + """)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** The short forms of the languages channels write after a title: "Night Train Mal". */
    private val SHORT_LANGUAGE_WORDS = setOf("mal", "tam", "tel", "hin", "eng")

    private val SHORT_LANGUAGE_TAIL = Regex("""\s+#?(?:mal|tam|tel|hin|eng)$""", RegexOption.IGNORE_CASE)

    private val SHORT_LANGUAGE = Regex("""\s#?(?:mal|tam|tel|hin|eng)\b""", RegexOption.IGNORE_CASE)

    /** "20241080p", a year run into the resolution after it. */
    private val GLUED_YEAR = Regex("""(?<!\d)((?:19|20)\d{2})((?:480|576|720|1080|1440|2160)[pi])\b""", RegexOption.IGNORE_CASE)

    private val WHITESPACE = Regex("""\s+""")
    /** Includes the long dashes, written as escapes: "Show \u2014 E5" ends in one once cut. */
    private val TRIM_CHARS = charArrayOf('-', '\u2013', '\u2014', '(', ')', '[', ']', '{', '}', ',', ':', '_', '.', '|', '~')

    private const val ZWNJ = '\u200c'
    private const val ZWJ = '\u200d'

    private val PERCENT_ESCAPE = Regex("""%([0-9A-Fa-f]{2})""")

    /**
     * "DVDWO " at the very front: a release group's tag stapled on the title ("DVDWO Aniyathipraavu"),
     * which says where the file came from and is never the first word of one. Only when a name follows it.
     */
    private val LEADING_RELEASE_TAG = Regex("""^dvdwo[\s._-]+(?=\S)""", RegexOption.IGNORE_CASE)

    /** A link to a channel, "t.me/Chan" or "https://telegram.me/Chan_Name": the link only, never the words after it. */
    private val CHANNEL_LINK = Regex(
        """(?:https?://)?(?:www\.)?(?:t|telegram)\.(?:me|dog)/\+?[\p{L}\p{M}\p{N}_]+""",
        RegexOption.IGNORE_CASE,
    )

    /** An uploader's Telegram handle, wherever in the name they put it. "@CC" is one. */
    private val HANDLE = Regex("""@[\p{L}\p{M}\p{N}_]{2,}""")

    /** Words a spelling key leaves out, as a title is written with or without them. */
    private val SPELLING_DROPPED = setOf("the", "and")

    /** Words a title opens with, which a lower case handle never takes along. */
    private val TITLE_OPENERS = setOf("the", "a", "an", "of", "and", "in", "on", "to", "de", "la", "le", "el", "il", "un", "une", "das", "der", "die")

    /**
     * The second words of a channel's handle ("@CC_MAL_...", "@cinema_company_..."), lower case.
     * Only these go with the first word, so "@CC_Harbour_Night" keeps "Harbour".
     */
    private val CHANNEL_WORDS = setOf(
        "all", "mal", "tam", "tel", "hin", "eng", "new", "movies", "movie", "hd", "hevc", "mob", "files", "hub",
        "club", "official", "world", "company", "cinema", "tv", "tg", "dub", "dubbed",
    )

    /**
     * A tracker's domain. The label has to be three characters or more and the suffix has to be
     * one of these, so that "S.W.A.T" and a title ending in a short word are not mistaken for one.
     */
    private val SITE = Regex(
        """\b(?:www\.)?[a-z0-9][a-z0-9-]{2,62}\.(?:com|net|org|to|me|cc|io|xyz|site|link|club|ws|sbs|top|pw|info|biz)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** "1965 - Le Bambole": a year, a spaced dash, then a word. */
    private val YEAR_DASH_TITLE = Regex("""^((?:19|20)\d{2})\s+[-\u2013]\s+(?=\p{L})""")

    /** "1968_Le_Bambole": a year, an underscore, then a letter. */
    private val YEAR_UNDERSCORE_TITLE = Regex("""^((?:19|20)\d{2})_(?=\p{L})""")

    /** " (2)" or "(5)" at the very end: a copy's number, one to three digits (a year has four). */
    private val COPY_COUNTER = Regex("""\s*\(\d{1,3}\)$""")

    /** The domain endings that are also English words, so a title can end its dotted words with one. */
    private val WORD_ENDINGS = setOf("to", "me", "org", "net", "club", "top", "link", "info", "site")

    private val NUMBER_FIRST = Regex("""^(\d{1,4}) - (?=\p{L})""")

    /** "[4k]" or "[1080p]" right after a group's tag: part of the signature, never the title's first word. */
    private val QUALITY_TAG = Regex("""^\s*\[\s*(?:[48]k|uhd|hd|\d{3,4}[pi]|hevc|x26[45]|dual|multi|batch)\s*\]\s*""", RegexOption.IGNORE_CASE)

    /** "MM_", "CC." or "CC_All." at the very front: a channel's tag stapled on the title, as "DVDWO " is. */
    private val LEADING_CHANNEL_TAG = Regex("""^(?:MM|CC)[_.](?:All[_.])?(?=[\p{L}\d])""")

    private val BRACKETED_YEAR = Regex("""[(\[{]\s*((?:19|20)\d{2})\s*[)\]}]""")
    /**
     * A year, but not half of a picture size ("1920x1080" holds none) and not a decade: "1970s",
     * "1970's", German "1970er" and Russian "1970-х" are words of a title.
     */
    private val BARE_YEAR = Regex(
        """(?<!\d)(?<!\d[xX])((?:19|20)\d{2})(?!\d)(?![xX]\d)""" +
            """(?!(?<=0)(?:['\u2019]?[sS]|er[sn]?|-?[\u0445\u0435])(?![\p{L}\p{N}]))""",
    )

    /**
     * Season and episode written together. A multi-episode file ("S01E01E02", "S01E01-E02") is
     * the first of them, which is the one it opens on, and its last ([ParsedName.lastEpisode]).
     */
    private val PAIRED_EPISODE = listOf(
        // "S01E01-06" as well, the range a season split in two files writes (not "S01E05-720p").
        // A letter right after the number is the half of a split episode ("S08 E06b").
        // The dash may be spaced, "S01 - E02": read as a season alone it became a whole-season file.
        // "EP" for the E as well: "S01EP08", "S01 EP08", "S01.EP.08", "S1EP8", "S01EP08-09".
        // A comma between the two, spaced or not: "S02, E07".
        Regex("""\bs(\d{1,2})(?:\s?[-,]\s?|[\s.]?)e(?:p\s?)?(\d{1,4})(?:-?e(?:p\s?)?(\d{1,4})|-(\d{1,3})(?![\dpPiI]))?([a-d])?\b""", RegexOption.IGNORE_CASE),
        // "S05 [E04-06]", "S05 (E04~E06)", "S05 [Ep 4-6]": the episodes in a bracket after the season.
        Regex("""\bs(\d{1,2})[\s.-]*[\[(]\s*e(?:p(?:isode)?)?\.?\s?(\d{1,4})(?:\s*[-~]\s*e?(?:p\.?\s?)?(\d{1,4}))?\s*[\])]""", RegexOption.IGNORE_CASE),
        // Not "DDP5.1x265": an audio layout glued to the codec (x264, x265) is no season and episode.
        Regex("""\b(\d{1,2})x(?!26[45]\b)(\d{1,3})\b""", RegexOption.IGNORE_CASE),
        Regex("""\bseason\s?(\d{1,2})\s?episode\s?(\d{1,4})\b""", RegexOption.IGNORE_CASE),
        // Spanish and Portuguese: "T1 E1", "T01E02", "T2.E10", "T02, E07". The T has to have its E, so "T2 Trainspotting" stays a title.
        Regex("""\bt(\d{1,2})(?:\s?,\s?|[\s.-]?)e(\d{1,4})\b""", RegexOption.IGNORE_CASE),
        // "Temporada 2 Episodio 5", "Temporada 2 - Capitulo 05", "Temp 3 Cap 7", "Temporada 1 Ep. 4".
        Regex(
            """\btemp(?:orada)?\.?\s?(\d{1,2})[\s.,:-]{0,3}(?:ep(?:isode|isodio|is[\u00F3o]dio)?|cap(?:[\u00EDi]tulo)?)\.?[\s-]?(\d{1,4})\b""",
            RegexOption.IGNORE_CASE,
        ),
    )

    /**
     * The fansub form: "Show - 02", "Show - 1071", "Show - 02v2". Spaces on both sides of the dash
     * and at least two digits, which is how every group pads the number, so "Part - 2" stays a
     * title. A resolution never matches, because the number has to end the word, and a year is
     * turned away by [notAnEpisode].
     */
    private val DASHED_EPISODE = Regex("""\s-\s(\d{2,4})(?:v\d)?(?=\s|$|[-~]\d)""")

    /** A bracketed group name at the very front, before any title. Never a year. */
    private val GROUP_TAG = Regex("""^\s*\[(?!\s*(?:19|20)\d{2}\s*\])[^\]]{1,40}\]\s*""")

    private val SEASON_ONLY = Regex("""\b(?:s|season\s?|temporada\s?)(\d{1,2})\b""", RegexOption.IGNORE_CASE)

    // The closing bracket is escaped: the web build compiles this with the u flag, which refuses a lone one.
    private val CAP_CODE = Regex("""\[cap\s?([1-9])(\d\d)(?:[\s_]\1(\d\d))?\]""", RegexOption.IGNORE_CASE)

    private val DAY_EPISODE = Regex("""\bday\s?(\d{1,3})\b""", RegexOption.IGNORE_CASE)

    /**
     * The word has to be there. A bare "E04" is too easy to find inside a title, and guessing
     * wrong turns a standalone video into episode four of a series that does not exist.
     * "Capítulo 80" and "Capitulo 80" (Spanish, the soap channels) and "Episodio 4" count as the word.
     * Long-running shows run to four digits ("Episode 1045", "Ep. 1122"), and "Episode No 9" names one too.
     */
    private val EPISODE_ONLY = Regex(
        """\b(?:ep(?:isode|isodio|is[\u00F3o]dio|i|s)?(?:\s+no\.?)?\.?[\s-]?(?:\(\s*(\d{1,4})\s*\)|\[\s*(\d{1,4})\s*\]|(\d{1,4})\b(?![pPiI]\b))|cap(?:[\u00EDi]tulo)?\.?[\s-]?(\d{1,3}|(?!(?:19|20)\d\d\b)\d{4})\b(?![pPiI]\b))""",
        RegexOption.IGNORE_CASE,
    )

    private val EPISODE_WORD_TAIL = Regex("""\bep(?:isode|isodio|is[\u00F3o]dio|i|s)?(?:\s+no\.?)?\.?[\s-]?$""", RegexOption.IGNORE_CASE)

    /** Standalone "aka", "a.k.a." or "a k a" splitting an alternate title from the head (T1.11). */
    private val AKA_SPLIT = Regex("""(?:\s+[\(\[]?\s*|\s*[\(\[]\s*)(?:a\.k\.a\.?|a\s+k\s+a|aka)(?=[\s.,:;\-\)\]]|$)""", RegexOption.IGNORE_CASE)

    /** "T3", a Spanish season, read as one only beside an episode word ("T3 Cap 4"), never alone. */
    private val SINGLE_DIGIT_X = Regex("""\d{1,2}x\d""", RegexOption.IGNORE_CASE)

    private val T_SEASON = Regex("""\bt(\d{1,2})\b""", RegexOption.IGNORE_CASE)

    private val TITLED_BARE_EPISODE = Regex("""\sE(\d{1,3})(?:\s+END)?(?=\s|$)""", RegexOption.IGNORE_CASE)

    /** "Harbour Notes 1-03": one digit, a hyphen and a zero padded two. "1-10" is a range of lessons, not an episode. */
    private val HYPHEN_EPISODE = Regex("""(?<![\d-])([1-9])-(0[1-9])(?![\d-])""")

    /** "101": a season digit and two for the episode, read only where a season is written beside it. */
    private val CODED_EPISODE = Regex("""(?<![\d.])([1-9])(\d{2})(?![\d.pPiIkKxX])""")

    /**
     * A combined range of episodes in one file, "EP(29-32)", "Ep 29-32": the first and the last
     * ([ParsedName.lastEpisode]), the parenthesised form the "COMBINED" releases that post several
     * episodes together tend to write.
     */
    private val EPISODE_RANGE = Regex("""\bep(?:isode|i|s)?\.?[\s-]?\(?\s*(\d{1,4})\s*-\s*(\d{1,4})(?![\dpPiI])\b\s*\)?""", RegexOption.IGNORE_CASE)

    /** "E05" with no word in front, which only [looseEpisode] reads. */
    private val BARE_EPISODE = Regex("""\be(\d{1,3})\b""", RegexOption.IGNORE_CASE)

    /** The second code of a two-episode file, "-E02" or "&E02", just after the first. */
    private val EXTRA_EPISODE = Regex("""^\s*[-&+]?\s*e\d{1,3}\b""", RegexOption.IGNORE_CASE)

    /**
     * The technical vocabulary, used only to locate where the title stops.
     *
     * It does not need to be exhaustive; one hit is enough to find the boundary, and every real
     * release carries a resolution or a source somewhere.
     */
    private val TAGS = Regex(
        """\b(""" + listOf(
            // Resolution and scan
            "\\d{3,4}[pi]", "\\d{3,4}x\\d{3,4}", "4k", "uhd", "hd", "sd",
            // Source
            "bluray", "blu-ray", "bdrip", "brrip", "bdremux", "remux", "web-?rip", "web-?dl",
            "webrip", "web", "hdrip", "hdtvrip", "dvdrip", "dvdr", "hdtv", "pdtv",
            "vodrip", "ds4k",
            // Video codec
            "x264", "x265", "h ?264", "h ?265", "hevc", "avc", "xvid", "divx", "av1", "vp9",
            "10bit", "8bit", "hdr10\\+?", "hdr", "dolby ?vision", "dv",
            // Audio
            "aac\\d?", "ac3", "eac3", "e-ac3", "dd5", "ddp5", "ddp", "dd\\+", "dts", "dts-hd",
            "dts-ma", "truehd", "atmos", "flac", "mp3", "opus", "\\d\\.\\d?ch", "\\d+ch",
            "\\d+kbps", "dual ?audio", "multi",
            // Streaming source, which Indian releases in particular carry
            "nf", "amzn", "dsnp", "hmax", "hulu", "sonyliv", "zee5", "hotstar", "jiocinema",
            // Language. Uploaders name the audio track, and it otherwise reads as part of the
            // title: "Harbour Notes Tamil" should be grouped under "Harbour Notes".
            "tamil", "telugu", "hindi", "malayalam", "kannada", "marathi", "bengali", "punjabi",
            "english", "korean", "japanese", "chinese", "spanish", "french", "russian", "german",
            "italian", "turkish", "arabic",
            // Edition labels describe a particular cut, not the base title, so they only get in
            // the way of grouping neighbouring files.
            "director'?s ?cut", "theatrical", "imax", "remastered", "criterion",
            "anniversary", "special ?edition", "final ?cut",
            // Release furniture
            "proper", "repack", "extended", "unrated", "uncut", "limited", "internal",
            "complete", "retail", "subbed", "dubbed", "esubs?", "msubs?", "hq", "hs", "nuked",
            "full ?movie", "\\d+(?:\\.\\d+)? ?[mg]b",
        ).joinToString("|") + """)\b""",
        RegexOption.IGNORE_CASE,
    )
}
