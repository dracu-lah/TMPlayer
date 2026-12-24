package com.tmplayer.data

import com.tmplayer.online.MatchBasis
import com.tmplayer.online.MatchedMeta
import com.tmplayer.online.MetaQuery
import com.tmplayer.online.MetaResult
import com.tmplayer.online.OnlineMetadata
import kotlin.math.abs

/**
 * The title line of a player's controls: [name], and the [year] when it is known. A view that has
 * too little room cuts [name] and keeps the year.
 */
data class TitleLine(val name: String, val year: Int? = null) {
    val text: String get() = if (year == null) name else "$name ($year)"
}

/**
 * What every player calls the video it plays (PY-1), in the order of what is known best: the title
 * the viewer gave it, a certain match from the lookup, the name read from the file or caption, the
 * file's name as it is.
 */
object PlayerTitle {

    /**
     * [parsed] is the name as [SeriesShelf.episodeOf] reads it (the viewer's rename included),
     * [fallback] the file's own name, [renamed] whether the viewer gave the title. [matchTitle] and
     * [matchYear] are a match already judged certain, [picked] whether the viewer chose it by hand:
     * a renamed video takes a year from a match only then. An episode keeps the show's name alone: its
     * number has the line under it, and a year there is as often the season's as the show's.
     */
    fun line(
        parsed: ParsedName,
        episode: EpisodeTag?,
        fallback: String,
        renamed: Boolean = false,
        matchTitle: String? = null,
        matchYear: Int? = null,
        picked: Boolean = false,
    ): TitleLine {
        if (episode != null || parsed.isSeries) {
            return TitleLine((episode?.show ?: parsed.title).ifBlank { parsed.title }.ifBlank { fallback })
        }
        val matched = matchTitle?.takeIf { !renamed && it.isNotBlank() }
        val name = matched ?: parsed.title.ifBlank { fallback }
        val year = when {
            matched != null -> matchYear ?: parsed.year
            // The file's own name as it is already says whatever year it says.
            parsed.title.isBlank() -> null
            renamed -> parsed.year ?: matchYear.takeIf { picked }
            else -> parsed.year
        }
        return TitleLine(name, year?.takeUnless { holds(name, it) })
    }

    /** [line] for [item], with the lookup's [match] where there is one. */
    fun of(
        item: MediaItem,
        episode: EpisodeTag?,
        match: MatchedMeta?,
        corrections: Map<String, VideoCorrection> = VideoCorrections.current,
    ): TitleLine {
        val parsed = SeriesShelf.episodeOf(item, corrections)
        val sure = match?.takeIf { certain(parsed, it) }?.info
        val correction = corrections[item.id]
        return line(parsed, episode, item.title, correction?.title != null, sure?.title, sure?.year, correction?.pick != null)
    }

    /**
     * A match the file's length alone backs, against a name that says another year, is a doubtful
     * one for its title and year.
     */
    fun certain(parsed: ParsedName, match: MatchedMeta): Boolean {
        val named = parsed.year ?: return true
        val found = match.info.year ?: return true
        return match.basis != MatchBasis.Runtime || abs(named - found) <= 1
    }

    /** The match already in memory, for the first frame: no disk, no request. */
    fun peekMatch(item: MediaItem, online: OnlineMetadata?): MatchedMeta? {
        val (name, query) = question(item, online) ?: return null
        val info = (online!!.peek(query) as? MetaResult.Found)?.info ?: return null
        return online.peekMatched(item, name, info)
    }

    /** The match the lookup finds, or null: lookups off, an episode, "Wrong match" or nothing certain. */
    suspend fun match(item: MediaItem, online: OnlineMetadata?): MatchedMeta? = runCatchingCancellable {
        val (name, query) = question(item, online) ?: return null
        val info = (online!!.lookup(query) as? MetaResult.Found)?.info ?: return null
        online.matched(item, name, info)
    }.getOrNull()

    private fun question(item: MediaItem, online: OnlineMetadata?): Pair<ParsedName, MetaQuery>? {
        if (online == null || !online.settings.value.enabled) return null
        val correction = VideoCorrections.current[item.id]
        if (correction?.wrongMatch == true) return null
        // A renamed video shows its own name, so there is nothing to ask unless a title was picked for it.
        if (correction?.title != null && correction.pick == null) return null
        val name = SeriesShelf.episodeOf(item)
        if (name.isSeries) return null
        val base = correction?.title?.let { MetaQuery.of(it, null) } ?: item.metaQuery
        return name to (VideoCorrections.queryOf(item, base) ?: return null)
    }

    private fun holds(name: String, year: Int): Boolean {
        val digits = year.toString()
        // A video called by a number, "1917" or "2012", still has its year to say.
        return name.trim() != digits && name.split(NOT_DIGIT).any { it == digits }
    }

    private val NOT_DIGIT = Regex("""\D+""")
}
