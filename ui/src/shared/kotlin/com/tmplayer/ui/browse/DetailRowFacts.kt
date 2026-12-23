package com.tmplayer.ui.browse

import androidx.compose.runtime.Immutable
import com.tmplayer.data.FormatFacts
import com.tmplayer.data.MediaItem
import com.tmplayer.data.SplitPieces
import com.tmplayer.data.VideoCopies
import com.tmplayer.data.WatchPoint
import com.tmplayer.i18n.Messages
import com.tmplayer.online.MetaExtras
import com.tmplayer.online.MetaInfo
import com.tmplayer.online.MetaScore
import com.tmplayer.online.ScoreSource
import com.tmplayer.online.withProviderScore

/**
 * Everything one row of the "Details" layout says about a video or a show (user, 2026-12-06): the
 * words, already formatted and already cleaned, so the row that draws them never meets a bad value.
 *
 * Built by [DetailRowFacts.of] (a video) and [DetailRowFacts.ofShow] from what a card already knows:
 * the file's own facts (name, size, length, quality, copies, where playback stopped) always, and
 * the provider's year, story, genres, length and score only when posters and details are on and
 * the title matched. With no match the row is the cleaned name, the size, the length and the
 * quality, and nothing stands in for what is missing: an absent part is left out, not blanked.
 */
@Immutable
data class DetailRowFacts(
    val title: String,
    val year: Int? = null,
    /** The title's one rating ([MetaScore.rating]), or null. */
    val score: MetaScore? = null,
    /** What the score is read as, for a screen reader ("7.8 out of 10 on IMDb"). */
    val scoreSpoken: String? = null,
    val certification: String? = null,
    /** At most [MAX_GENRES], trimmed, each cut to [GENRE_CHARS]. */
    val genres: List<String> = emptyList(),
    /** A film's length, or a show's "2 seasons, 18 eps", already written. */
    val runtime: String? = null,
    /** The story, one paragraph, no line breaks, at most [STORY_CHARS]. */
    val story: String? = null,
    val quality: FormatFacts.Tag? = null,
    val size: String? = null,
    /** How many copies the row stands for, only when more than one. */
    val versions: String? = null,
    /** Where playback stopped (0 for not started, never above 1). */
    val progress: Float = 0f,
    /** "Stopped at 12:03", "Watched", "3 of 18 watched", or null. */
    val progressText: String? = null,
    val watched: Boolean = false,
    /** Whether the provider's words are still on their way, so the row keeps room for them. */
    val pending: Boolean = false,
) {
    /** Year, length, age rating and genres on the one line under the title, in that order. */
    val infoLine: String
        get() = listOfNotNull(year?.toString(), runtime, certification, genres.takeIf { it.isNotEmpty() }?.joinToString(", "))
            .joinToString("  ·  ")

    /** The facts line under the story: size, copies and quality as plain words (the quality is a badge besides). */
    val fileLine: String
        get() = listOfNotNull(size, versions).joinToString("  ·  ")

    /** Whether the row has anything to say beside the name. */
    val hasDetails: Boolean get() = infoLine.isNotEmpty() || story != null || score != null

    /**
     * What a screen reader says for the row, one sentence of the name, the year, the quality, the
     * size, the copies and where playback stopped. The Play button is its own control and says its
     * own name.
     */
    val spoken: String
        get() = listOfNotNull(title, year?.toString(), quality?.text, size, versions, progressText, scoreSpoken).joinToString(", ")

    companion object {
        const val MAX_GENRES = 3
        const val GENRE_CHARS = 24
        const val STORY_CHARS = 600
        const val TITLE_CHARS = 300
        const val FIRST_YEAR = 1888
        const val LAST_YEAR = 2100

        /** A year a film could have: the first films were shot in 1888. */
        fun cleanYear(raw: Int?): Int? = raw?.takeIf { it in FIRST_YEAR..LAST_YEAR }

        /** The provider's story as one paragraph: control characters and runs of space and line breaks gone. */
        fun cleanStory(raw: String?): String? {
            val text = raw ?: return null
            val out = StringBuilder(minOf(text.length, STORY_CHARS + 1))
            var gap = false
            for (ch in text) {
                if (out.length >= STORY_CHARS) break
                if (ch.isWhitespace() || ch.isISOControl()) {
                    gap = out.isNotEmpty()
                } else {
                    if (gap) out.append(' ')
                    gap = false
                    out.append(ch)
                }
            }
            return out.toString().take(STORY_CHARS).trimEnd().takeIf { it.isNotBlank() }
        }

        /** Genres trimmed, without blanks or repeats, the first [MAX_GENRES], each cut short. */
        fun cleanGenres(raw: List<String>?): List<String> =
            raw.orEmpty().asSequence().map { it.trim().take(GENRE_CHARS).trim() }.filter { it.isNotEmpty() }.distinct().take(MAX_GENRES).toList()

        /** A fraction of the video watched: never NaN, never outside 0 to 1. */
        fun cleanFraction(raw: Float): Float = if (raw.isNaN()) 0f else raw.coerceIn(0f, 1f)

        /** A name to show: the one given, else the file's own, else the words for a video without a name. */
        private val SPACES = Regex(" {2,}")

        fun cleanTitle(title: String?, fileName: String?, fallback: String): String {
            fun tidy(raw: String?): String? {
                val text = raw ?: return null
                val one = text.filter { !it.isISOControl() || it == ' ' }.replace(SPACES, " ").trim()
                return one.take(TITLE_CHARS).takeIf { it.isNotBlank() }
            }
            return tidy(title) ?: tidy(fileName) ?: fallback
        }

        /**
         * One score as it is written, or null for a value no site would give: not a number, not
         * above zero, over ten for a score out of ten, over a hundred for a percentage. A
         * rating of 99.9 out of ten is a bad answer, not a great film.
         */
        fun scoreText(score: MetaScore?, s: Messages): Pair<String, String>? {
            score ?: return null
            val value = score.value
            if (value.isNaN() || value.isInfinite() || value <= 0.0) return null
            val percent = score.source == ScoreSource.RottenTomatoes || score.source == ScoreSource.AniList
            return when {
                percent -> {
                    if (value > 100.0) return null
                    val whole = value.toInt()
                    s.formatter.percent((whole + 0.5) / 100.0) to s.metadataScorePerCent(site = scoreSite(score.source), score = s.formatter.number(whole))
                }
                score.outOfHundred -> {
                    if (value > 100.0) return null
                    val whole = value.toInt()
                    s.formatter.number(whole) to s.metadataScoreOutOfHundred(site = scoreSite(score.source), score = s.formatter.number(whole))
                }
                else -> {
                    if (value > 10.0) return null
                    val text = s.formatter.decimal(value, 1)
                    text to s.metadataScoreOutOfTen(site = scoreSite(score.source), score = text)
                }
            }
        }

        private fun scoreSite(source: ScoreSource): String = when (source) {
            ScoreSource.Imdb -> "IMDb"
            ScoreSource.RottenTomatoes -> "Rotten Tomatoes"
            ScoreSource.Metacritic -> "Metacritic"
            ScoreSource.Tmdb -> "TMDB"
            ScoreSource.AniList -> "AniList"
            ScoreSource.TvMaze -> "TVmaze"
        }

        /** Where playback stopped, as words: "Stopped at 12:03" while part way, "Watched" once done. */
        fun progressText(watched: WatchPoint?, finished: Boolean, s: Messages): String? = when {
            finished -> s.commonWatched
            watched != null && watched.positionMs > 0 -> s.gridStoppedAt(s.formatter.clock(watched.positionMs))
            else -> null
        }

        /**
         * A video's row. [meta] and [extras] are the provider's answer, null for none (lookups off,
         * no match, still on its way: [pending]). [score] is the card's cached score, null for none.
         */
        fun of(
            item: MediaItem,
            title: String,
            watched: WatchPoint?,
            finished: Boolean,
            s: Messages,
            meta: MetaInfo? = null,
            extras: MetaExtras? = null,
            score: MetaScore? = null,
            pending: Boolean = false,
            untitled: String = s.gridRowUntitled,
        ): DetailRowFacts {
            val copies = VideoCopies.versionCount(item)
            val shownSize = if (copies > 1) s.formatter.size(item.sizeBytes) else SplitPieces.sizeFact(item, s.formatter.size(item.sizeBytes))
            val length = s.formatter.duration(item.durationSec.toLong())
            val runtime = extras?.runtimeMin?.takeIf { it in 1..1000 }?.let { s.formatter.duration(it * 60L) }
                ?: length.ifEmpty { null }
            val rating = score ?: extras?.withProviderScore(meta?.provider ?: com.tmplayer.online.MetaProvider.Tmdb)?.scores?.let { MetaScore.rating(it) }
            val pair = scoreText(rating, s)
            val fraction = watched?.takeIf { !finished }?.fraction?.let(::cleanFraction) ?: 0f
            return DetailRowFacts(
                title = cleanTitle(title, item.fileName, untitled),
                year = cleanYear(meta?.year ?: item.titleYear ?: item.parsedName.year),
                score = rating?.takeIf { pair != null },
                scoreSpoken = pair?.second,
                certification = extras?.certification?.trim()?.take(8)?.takeIf { it.isNotEmpty() },
                genres = cleanGenres(extras?.genres),
                runtime = runtime,
                story = cleanStory(meta?.episode?.overview?.takeIf { it.isNotBlank() } ?: meta?.overview),
                quality = FormatFacts.resolutionOf(item),
                size = shownSize.ifEmpty { null },
                versions = if (copies > 1) s.detailVersions(copies) else null,
                progress = fraction,
                progressText = progressText(watched, finished, s),
                watched = finished,
                pending = pending,
            )
        }

        /** A show's row: its name, "2 seasons, 18 eps", how far through, and the provider's words for the show. */
        fun ofShow(
            title: String,
            summary: String,
            watched: Int,
            total: Int,
            finished: Boolean,
            s: Messages,
            meta: MetaInfo? = null,
            extras: MetaExtras? = null,
            score: MetaScore? = null,
            pending: Boolean = false,
            untitled: String = s.gridRowUntitled,
        ): DetailRowFacts {
            val safeTotal = total.coerceAtLeast(0)
            val safeWatched = watched.coerceIn(0, safeTotal)
            val rating = score ?: extras?.withProviderScore(meta?.provider ?: com.tmplayer.online.MetaProvider.Tmdb)?.scores?.let { MetaScore.rating(it) }
            val pair = scoreText(rating, s)
            val progressWords = when {
                finished && safeTotal > 0 -> s.seriesAllWatched
                safeWatched > 0 -> s.seriesProgress(safeWatched, safeTotal)
                else -> null
            }
            return DetailRowFacts(
                title = cleanTitle(title, null, untitled),
                year = cleanYear(meta?.year),
                score = rating?.takeIf { pair != null },
                scoreSpoken = pair?.second,
                certification = extras?.certification?.trim()?.take(8)?.takeIf { it.isNotEmpty() },
                genres = cleanGenres(extras?.genres),
                runtime = summary.trim().takeIf { it.isNotEmpty() },
                story = cleanStory(meta?.overview),
                progress = if (safeTotal > 0) safeWatched.toFloat() / safeTotal else 0f,
                progressText = progressWords,
                watched = finished,
                pending = pending,
            )
        }
    }
}
