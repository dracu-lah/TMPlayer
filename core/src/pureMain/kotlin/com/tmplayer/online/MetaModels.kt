package com.tmplayer.online

import com.tmplayer.platform.stripCombiningMarks
import com.tmplayer.data.MediaName
import com.tmplayer.data.MediaText
import com.tmplayer.json.JSONObject
import kotlin.math.abs
import kotlin.concurrent.Volatile

/** Where a poster and an overview came from. Each one is credited where its words appear. */
enum class MetaProvider(val label: String) {
    Tmdb("TMDB"),
    TvMaze("TVmaze"),
    AniList("AniList"),
}

/** A film or a show. Anime is either; [MetaQuery.anime] says which provider to ask first. */
enum class MetaKind { Film, Show }

/**
 * What is asked for one video, read off its file name and caption by [MediaName].
 *
 * [tmdbId] is the `{tmdb-123}` a file name can carry to force a match; [anime] is a guess from the
 * fansub shapes (a leading `[Group]`, an ` - 02` episode with no season) that sends a show to
 * AniList first.
 */
data class MetaQuery(
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val anime: Boolean = false,
    val tmdbId: Int? = null,
    val kind: MetaKind = if (season != null || episode != null) MetaKind.Show else MetaKind.Film,
    /**
     * The audio languages the name lists after its title, ISO 639-1 ("Tamil-Hindi" gives `ta`,
     * `hi`): a hint for which of two titles of the same name and year is meant, never a reason to
     * take one. Part of [cacheKey] when the list is not empty (a Tamil and a Hindi copy of the
     * same name can be two films, and an answer chosen without the hint must not stand for one
     * with it); a name that lists none keeps its old key, so answers already kept for it stand.
     */
    val languages: List<String> = emptyList(),
    /**
     * An IMDb id (`tt0111161`) the post's own words give for this video ([MetaLinks]): resolved
     * through TMDB once, and only where [tmdbId] is not already set. Part of [cacheKey] when set.
     */
    val imdbId: String? = null,
    /**
     * True when [tmdbId] or [imdbId] came from a link in the post's words rather than from a
     * `{tmdb-123}` or the viewer's pick: the answer is then marked [MetaInfo.linked] and rests on
     * the link, unless the file's own year or episode contradicts it ([OnlineMetadata]).
     */
    val fromLink: Boolean = false,
    /**
     * The languages the chat's own title names ([ChatLanguageHints]), ISO 639-1: a weaker hint than
     * [languages], for the same case (two shows called "Bigg Boss" in Tamil and Malayalam, the
     * chat named "Malayalam ..."). Never a reason to accept a title, only to prefer one; part of
     * [cacheKey] when not empty, so a chat with no such word keeps the keys it had.
     */
    val hints: List<String> = emptyList(),
    /**
     * The guests the file names after "Ft." ([MediaName.guests]): a provider's episode N whose name
     * holds none of them is another episode, so [OnlineMetadata] hides its words. Part of [cacheKey]
     * when not empty.
     */
    val guests: List<String> = emptyList(),
    /**
     * The video's container length in seconds when known (0 otherwise): used only to back a
     * yearless film query against TMDB's runtime ([MetaConfidence.runtimeAgrees]).
     */
    val durationSec: Int = 0,
    /**
     * Whether [season] came directly from the file name or caption (false when defaulted to 1
     * for a bare "Episode N" so match-time fallbacks like "Mirzapur 3 Episode 1" can tell).
     */
    val seasonExplicit: Boolean = true,
    /**
     * The second title of a name like "O.M Operation Mole (Udhiram The Blood Wood)"
     * ([ParsedName.altTitle]): searched once, and only when [title] found nothing. Not part of
     * [cacheKey]: it is the same video, only another way to find it.
     */
    val altTitle: String? = null,
    /**
     * What else the same video is asked by, in order, when [title] finds nothing: the caption's
     * title, then the file name without a collection's number ([OtherTitles]). Each is a question of
     * its own ([otherQueries]), with its own kept answer, so none of them is part of [cacheKey].
     */
    val others: List<OtherTitle> = emptyList(),
    /**
     * A question from [others], or a caption's title standing in for a name that says nothing: one
     * search of TMDB's films in the viewer's language, and nothing else.
     */
    val fallbackOnly: Boolean = false,
    /** The video's length for [others] alone, so [title] is asked and kept as it was ([withLength]). */
    val lengthSec: Int = 0,
) {
    internal data class ResolveContext(
        val fileName: String,
        val caption: String = "",
        val chatId: Long = 0L,
        val chatTitle: String? = null,
        val chatKind: com.tmplayer.data.ChatKind? = null,
        val topicTitle: String? = null,
        val edgeOnly: Boolean = false,
        val prebuilt: ParseConfidence.ResolveAskItem? = null,
    )

    internal var resolveContext: ResolveContext? = null
        set(value) {
            field = value
            keyRead = null
        }

    /** [cacheKey]'s last answer: every [OnlineMetadata.peek] asks for it, on every grouping. */
    @Volatile private var keyRead: Pair<String, String>? = null

    private fun carrying(ctx: ResolveContext? = resolveContext): MetaQuery = apply {
        if (ctx != null) resolveContext = ctx
    }

    /** The same question with the chat's language [hints] ([ChatLanguageHints.of]); this one when there are none. */
    fun withHints(hints: List<String>): MetaQuery =
        if (hints.isEmpty() || hints == this.hints) this else copy(hints = hints).carrying()

    /**
     * Attaches chat context for the `POST /tmdb/resolve` batch fallback: channel, supergroup and
     * forum topic titles are PII-scrubbed when needed, while 1:1 private user chats are excluded.
     */
    fun withChat(
        chatId: Long,
        chatTitle: String?,
        chatKind: com.tmplayer.data.ChatKind? = null,
        topicTitle: String? = null,
    ): MetaQuery {
        val current = resolveContext
        val nextCtx = ResolveContext(
            fileName = current?.fileName ?: title,
            caption = current?.caption.orEmpty(),
            chatId = chatId,
            chatTitle = chatTitle,
            chatKind = chatKind,
            topicTitle = topicTitle,
            edgeOnly = current?.edgeOnly == true,
            prebuilt = null,
        )
        return copy().carrying(nextCtx)
    }

    /** True when an episode's own name and words are wanted, not only the show's. */
    val wantsEpisode: Boolean get() = kind == MetaKind.Show && episode != null

    /** [others] as the questions they are. */
    fun otherQueries(): List<MetaQuery> = others.map {
        MetaQuery(
            title = it.title,
            year = it.year,
            kind = MetaKind.Film,
            languages = languages,
            hints = hints,
            durationSec = maxOf(durationSec, lengthSec),
            fallbackOnly = true,
        )
    }

    /**
     * This question knowing the video is [seconds] long, which only its other names use: one with no
     * year is asked, and taken, where the length fits the provider's runtime and not otherwise.
     */
    fun withLength(seconds: Int): MetaQuery = when {
        fallbackOnly -> copy(durationSec = seconds).carrying()
        others.isNotEmpty() -> copy(lengthSec = seconds).carrying()
        else -> this
    }

    /** The same question for the show alone, which is all a tile needs. */
    fun showOnly(): MetaQuery = copy(season = null, episode = null).carrying()

    /** True when [durationSec] can change a yearless film's match verdict. */
    val usesDuration: Boolean
        get() = year == null && kind == MetaKind.Film && tmdbId == null && imdbId == null && durationSec >= 60

    /**
     * What the cache files the answer under: the cleaned title, never the file's own name. In a
     * language other than English the answer has been asked in English too and its poster chosen
     * by [MetaRules.poster], which "+en" marks, so answers kept from before either (a title not
     * found in Arabic, a poster TMDB named) are asked again rather than kept for months. The
     * audio [languages] (sorted, joined with "-") come last and only when there are some.
     */
    fun cacheKey(language: String): String {
        keyRead?.let { if (it.first == language) return it.second }
        return keyFor(language).also { keyRead = language to it }
    }

    /** The key this question's answer was kept under while every mark was dropped, or null where it is the same. */
    fun keyDroppingMarks(language: String): String? {
        val old = MetaMatch.normaliseDroppingMarks(title)
        return if (old == MetaMatch.normalise(title)) null else keyFor(language, old)
    }

    private fun keyFor(language: String, name: String = MetaMatch.normalise(title)): String = listOfNotNull(
        kind.name,
        resolveContext?.takeIf { it.edgeOnly }?.prebuilt?.let { "resolve:${it.sig}" } ?: name,
        year?.toString().orEmpty(),
        if (wantsEpisode) "${season ?: 1}x$episode" else "",
        if (anime) "anime" else "",
        tmdbId?.toString().orEmpty(),
        if (language.startsWith("en")) language else "$language+en",
        languages.takeIf { it.isNotEmpty() }?.sorted()?.joinToString("-"),
        imdbId?.let { "imdb:$it" },
        if (fromLink) "link" else null,
        hints.takeIf { it.isNotEmpty() }?.sorted()?.joinToString("-", prefix = "hint:"),
        guests.takeIf { it.isNotEmpty() }?.map { MetaMatch.squash(it) }?.sorted()?.joinToString("-", prefix = "guests:"),
        if (usesDuration) "dur:${(durationSec + 30) / 60}" else null,
        if (fallbackOnly) "alt" else null,
        POSTER_RULE,
    ).joinToString("|")

    companion object {
        /** Marks the poster-pick rule in [cacheKey]: bump it and kept answers are asked again, so posters are chosen anew. */
        private const val POSTER_RULE = "pv3"
        private val FORCED = Regex("""\{tmdb-(\d{1,9})\}""", RegexOption.IGNORE_CASE)
        private val FANSUB_GROUP = Regex("""^\s*\[[^\]]{2,40}\]""")
        private val DASH_EPISODE = Regex("""\s-\s\d{1,4}(?:v\d)?(?:\s|\(|\[|$)""")
        private val WORDY = Regex("""^\p{L}[\p{L}\p{M}]+""")
        private val TAG_WORDS = setOf("hevc", "web", "webrip", "bluray", "brrip", "hdrip", "dvdrip", "hdr", "remux", "mkv", "mp4", "avi", "x264", "x265", "h264", "h265")
        private val GENERIC_INITIALS = setOf("img", "vid", "dsc", "pxl", "mov", "cam", "rec")

        /** A title with a word in it, a dotted acronym ("A.R.M", "S.W.A.T"), or a number standing for a film with its year ("1917 (2019)"). */
        private fun meaningful(title: String, year: Int?, isSeries: Boolean = false): Boolean {
            val words = MetaMatch.normalise(title).split(' ').filter { it.isNotEmpty() }
            // A post's id ("AQN4kJ2x...") or a caption cut into a title is no film: asking TMDB about it
            // costs a call and can come back with some other video's poster.
            if (title.split(' ').any { looksLikeAnId(it) } || (year == null && words.size >= SENTENCE_WORDS)) return false
            // "video.mp4": the name a phone or a messenger gave a file, not a film called Video.
            if (MediaText.isGenericTitleWord(title, year)) return false
            if (words.any { WORDY.containsMatchIn(it) && it !in TAG_WORDS }) return true
            val folded = MetaMatch.foldInitials(title, allowShortPair = year != null || isSeries)
                .split(' ').filter { it.isNotEmpty() }
            if (folded.any { WORDY.containsMatchIn(it) && it !in TAG_WORDS && (year != null || isSeries || (it.length >= 3 && it !in GENERIC_INITIALS)) }) {
                return true
            }
            return year != null && words.size == 1 && words[0].all { it.isDigit() }
        }

        /** Ten words and no year: a sentence somebody wrote under a video, not a title. */
        private const val SENTENCE_WORDS = 10

        private fun OtherTitle.askable(): Boolean = meaningful(title, year)

        private fun looksLikeAnId(word: String) = MediaText.looksLikeAnId(word)

        private val SXXEXX = Regex("""\bS\d{1,2}\s?E\d{1,4}\b|\b\d{1,2}x\d{2,3}\b""", RegexOption.IGNORE_CASE)

        /**
         * The unique season a chat or group's other files name for a show when [episode] fits that
         * season (or when only one season is named in the group), or null when ambiguous (two
         * seasons both cover [episode], or none is named).
         */
        fun inferSeason(episode: Int, siblings: Iterable<com.tmplayer.data.ParsedName>): Int? {
            val bySeason = HashMap<Int, MutableList<Int>>()
            for (s in siblings) {
                val sea = s.season ?: continue
                if (sea <= 0) continue
                val list = bySeason.getOrPut(sea) { ArrayList() }
                s.episode?.let { list += it }
            }
            if (bySeason.isEmpty()) return null
            if (bySeason.size == 1) return bySeason.keys.first()
            val matching = bySeason.entries.filter { (_, eps) ->
                eps.isNotEmpty() && episode in (eps.minOrNull() ?: 1)..(eps.maxOrNull() ?: 0)
            }
            return if (matching.size == 1) matching.first().key else null
        }

        /**
         * The question for a video, or null when there is nothing worth asking: a name with no
         * title left once the release tags are gone, or one too short to match safely.
         *
         * When [inferredSeason] is given (from the group's other files via [inferSeason]) and the
         * file itself names an episode with no season, it is used instead of assuming season 1.
         */
        fun of(fileName: String, caption: String? = null, inferredSeason: Int? = null): MetaQuery? {
            val forced = FORCED.find(fileName)?.groupValues?.get(1)?.toIntOrNull()
                ?: caption?.let { FORCED.find(it) }?.groupValues?.get(1)?.toIntOrNull()
            val name = fileName.replace(FORCED, " ")
            // The words' own link, only where nothing stronger (a `{tmdb-123}`, the viewer's pick) was said.
            val parsed = MediaName.parse(name, caption?.replace(FORCED, " "))
            val read = if (forced == null) MetaLinks.read(fileName, caption) else MetaLinks.Found()
            // A film's link on a file that names an episode is somebody else's title: not taken.
            val link = if (read.tmdbId != null && !read.show && parsed.isSeries) MetaLinks.Found() else read
            var title = parsed.title.trim()
            var year = parsed.year
            var others = emptyList<OtherTitle>()
            var fallbackOnly = false
            if (forced == null && !link.any) {
                // Only a film is asked a second way: a show's title and numbering stay as they are.
                val film = !parsed.isSeries && parsed.extra == null
                val fromCaption = if (film) OtherTitles.ofCaption(caption)?.takeIf { it.askable() } else null
                val fromName = if (film) OtherTitles.withoutNumber(name)?.takeIf { it.askable() } else null
                others = listOfNotNull(fromCaption, fromName).distinctBy { MetaMatch.normalise(it.title) to it.year }
                // A camera's or a counter's name says nothing where the caption names the video.
                val usable = meaningful(title, year, parsed.isSeries) &&
                    !(fromCaption != null && MediaText.isGenericName(name))
                if (!usable) {
                    val first = others.firstOrNull() ?: return null
                    title = first.title
                    year = first.year
                    others = others.drop(1)
                    fallbackOnly = true
                } else {
                    others = others.filterNot { MetaMatch.normalise(it.title) == MetaMatch.normalise(title) && it.year == year }
                }
            }
            val anime = parsed.season == null && parsed.episode != null &&
                (FANSUB_GROUP.containsMatchIn(name) || DASH_EPISODE.containsMatchIn(name)) && !SXXEXX.containsMatchIn(MediaText.separated(name))
            val resolvedSeason = parsed.season
                ?: inferredSeason?.takeIf { parsed.episode != null && it > 0 }
                ?: if (parsed.episode != null) 1 else null
            return MetaQuery(
                title = title,
                year = year,
                season = resolvedSeason,
                episode = parsed.episode,
                anime = anime,
                tmdbId = forced ?: link.tmdbId,
                // A daily show named by its air date is a show, though it names no episode number.
                // A TMDB link says which kind the title is.
                kind = if (link.tmdbId != null) (if (link.show) MetaKind.Show else MetaKind.Film) else if (parsed.isSeries) MetaKind.Show else MetaKind.Film,
                languages = (MediaName.languages(name) + (caption?.let { MediaName.languages(it.replace(FORCED, " ")) } ?: emptyList())).distinct(),
                imdbId = link.imdbId.takeIf { forced == null && link.tmdbId == null },
                fromLink = forced == null && link.any,
                guests = if (parsed.episode != null) MediaName.guests(name) else emptyList(),
                seasonExplicit = parsed.season != null || (inferredSeason != null && inferredSeason > 0),
                altTitle = parsed.altTitle.takeUnless { fallbackOnly },
                others = others,
                fallbackOnly = fallbackOnly,
            ).apply {
                resolveContext = ResolveContext(fileName = fileName, caption = caption.orEmpty())
            }
        }

        /**
         * Builds a [MetaQuery] including low-[ParseConfidence] and channel-backed bare-episode
         * (`S01E01.mkv`) fallback support for `POST /tmdb/resolve`. Returns `null` for camera and
         * personal clips (`VID_`, `IMG_`, `PXL_`, `DSC_`, `WhatsApp Video`, `Screen Recording`, etc.)
         * and for bare episodes in 1:1 private user chats.
         */
        fun forResolve(
            fileName: String,
            caption: String? = null,
            chatId: Long = 0L,
            chatTitle: String? = null,
            chatKind: com.tmplayer.data.ChatKind? = null,
            topicTitle: String? = null,
            durationSec: Int = 0,
            hints: List<String> = ChatLanguageHints.of(chatId),
        ): MetaQuery? {
            if (ParseConfidence.isPersonalOrGeneric(fileName, caption)) return null
            val direct = of(fileName, caption)
            if (direct != null) {
                val withDur = if (durationSec > 0 && direct.durationSec == 0) direct.copy(durationSec = durationSec).carrying(direct.resolveContext) else direct
                return withDur.withHints(hints).withChat(chatId, chatTitle, chatKind, topicTitle)
            }
            val askItem = ParseConfidence.buildResolveItem(
                fileName = fileName,
                caption = caption,
                chatId = chatId,
                chatTitle = chatTitle,
                chatKind = chatKind,
                topicTitle = topicTitle,
                durationSec = durationSec,
                hints = hints,
            ) ?: return null
            val series = askItem.season != null || askItem.episode != null
            return MetaQuery(
                title = askItem.chat ?: askItem.name,
                year = askItem.year,
                season = askItem.season,
                episode = askItem.episode,
                anime = askItem.anime,
                kind = if (series) MetaKind.Show else MetaKind.Film,
                languages = askItem.languages,
                hints = askItem.hints,
                durationSec = askItem.durationSec,
            ).apply {
                resolveContext = ResolveContext(
                    fileName = fileName,
                    caption = caption.orEmpty(),
                    chatId = chatId,
                    chatTitle = chatTitle,
                    chatKind = chatKind,
                    topicTitle = topicTitle,
                    edgeOnly = true,
                    prebuilt = askItem,
                )
            }
        }
    }
}

/** One episode's own name, words and picture, when the provider has them. */
data class MetaEpisode(
    val season: Int,
    val number: Int,
    val name: String = "",
    val overview: String = "",
    val stillUrl: String? = null,
    /** When it first aired (or will), as the provider writes it: `2026-10-14`. */
    val airDate: String? = null,
    val runtimeMin: Int? = null,
    /**
     * Which site gave the title, empty where the list is one provider's own (TMDB, TVmaze): an
     * anime's episodes are merged from several ([AnimeEpisodes]), and each says whose words it carries.
     */
    val source: String = "",
)

/** The first and last day an answer is believed for: 1 January 1880 and 31 December 2100, as days since 1970. */
private const val FIRST_DAY = -32_872
private const val LAST_DAY = 47_846

/** [day] as days since 1970 when it can be a release's, else null. */
fun validDay(day: Int): Int? = day.takeIf { it in FIRST_DAY..LAST_DAY }

/** A provider's `YYYY-MM-DD` as days since 1970; null for anything that is not a real day written so. */
fun releaseDay(text: String?): Int? {
    if (text == null || text.length != 10 || text[4] != '-' || text[7] != '-') return null
    if (text.indices.any { it != 4 && it != 7 && text[it] !in '0'..'9' }) return null
    val year = text.substring(0, 4).toInt()
    val month = text.substring(5, 7).toInt()
    val day = text.substring(8).toInt()
    if (month !in 1..12) return null
    val leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)
    val length = when (month) {
        2 -> if (leap) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }
    if (day !in 1..length) return null
    // Howard Hinnant's days_from_civil: the year begins in March, so the leap day ends it.
    val y = if (month <= 2) year - 1 else year
    val era = y.floorDiv(400)
    val yearOfEra = y - era * 400
    val dayOfYear = (153 * ((month + 9) % 12) + 2) / 5 + day - 1
    val dayOfEra = yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear
    return validDay(era * 146_097 + dayOfEra - 719_468)
}

/**
 * What the detail panel, the series page and the tiles show for a video: the provider's title,
 * year and overview in the UI language where it has one (English otherwise), a poster (2:3), a
 * wide picture for 16:9 tiles, and the episode when the video is one.
 */
data class MetaInfo(
    val provider: MetaProvider,
    val id: String,
    val kind: MetaKind,
    val title: String,
    val year: Int? = null,
    val overview: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    /** The language [overview] is in, as the provider was asked for it. */
    val language: String = "en",
    val episode: MetaEpisode? = null,
    /**
     * The other names the provider gave the title (AniList's English, romaji and synonyms), kept so
     * the same show can be found on another provider by a name it spells the same way. Empty for the
     * others, and for an answer kept before it was added.
     */
    val aliases: List<String> = emptyList(),
    /**
     * Found by an IMDb or TMDB link in the post's own words ([MetaLinks]), so the link is what
     * backs it ([MetaConfidence]): a file named "clip_720p" with a link in its caption has no
     * year to agree with.
     */
    val linked: Boolean = false,
    /** TMDB's `original_language` of the title (ISO 639-1), for the logo languages to ask; empty when unknown or from another provider. */
    val originalLanguage: String = "",
    /**
     * True when a secondary step (localized images, TMDB find bridge) failed while building this
     * answer: kept in the cache for [MetaKeep.INCOMPLETE_TTL_MS] (6 h) rather than 60 days, while
     * staying available offline until re-asked.
     */
    val incomplete: Boolean = false,
    /** [GenreBook] bits of the title, 0 when unknown; answers kept before it have none. */
    val genreMask: Long = 0,
    /** The season of this show the asked title is the name of ([SeasonNames]), else null. */
    val titleSeason: Int? = null,
    /** The day the title came out (a show's premiere) as days since 1970 ([releaseDay]); null when unknown or kept from before. */
    val released: Int? = null,
    /** A show's seasons by number, each with the day it began, where its own page listed them. */
    val seasonDays: Map<Int, Int> = emptyMap(),
    /** The newest episode that had aired when the show's page was read. */
    val lastAired: MetaAiring? = null,
) {
    /** The best picture for a 16:9 tile: the episode's own still, the show's backdrop, its poster. */
    val wideUrl: String? get() = episode?.stillUrl ?: backdropUrl

    fun toJson(): JSONObject = JSONObject()
        .put("provider", provider.name)
        .put("id", id)
        .put("kind", kind.name)
        .put("title", title)
        .put("year", year ?: 0)
        .put("overview", overview)
        .put("poster", posterUrl.orEmpty())
        .put("backdrop", backdropUrl.orEmpty())
        .put("language", language)
        .apply { if (aliases.isNotEmpty()) put("aliases", com.tmplayer.json.JSONArray(aliases)) }
        .apply { if (linked) put("linked", true) }
        .apply { if (originalLanguage.isNotEmpty()) put("original", originalLanguage) }
        .apply { if (incomplete) put("incomplete", true) }
        .apply { if (genreMask != 0L) put("genreMask", genreMask) }
        .apply { titleSeason?.let { put("titleSeason", it) } }
        .apply { released?.let { put("released", it) } }
        .apply {
            if (seasonDays.isNotEmpty()) put("seasonDays", JSONObject().also { days -> seasonDays.forEach { (n, day) -> days.put(n.toString(), day) } })
        }
        .apply { lastAired?.let { put("lastAired", JSONObject().put("season", it.season).put("episode", it.episode).put("airDate", it.airDate)) } }
        .apply {
            episode?.let {
                put(
                    "episode",
                    JSONObject().put("season", it.season).put("number", it.number).put("name", it.name)
                        .put("overview", it.overview).put("still", it.stillUrl.orEmpty()).put("source", it.source)
                        .apply { it.airDate?.let { date -> put("airDate", date) } },
                )
            }
        }

    companion object {
        fun fromJson(json: JSONObject): MetaInfo? = runCatching {
            MetaInfo(
                provider = MetaProvider.valueOf(json.getString("provider")),
                id = json.getString("id"),
                kind = MetaKind.valueOf(json.getString("kind")),
                title = json.getString("title"),
                year = json.optInt("year").takeIf { it > 0 },
                overview = json.optString("overview"),
                posterUrl = json.optString("poster").ifBlank { null },
                backdropUrl = json.optString("backdrop").ifBlank { null },
                language = json.optString("language", "en"),
                linked = json.optBoolean("linked", false),
                originalLanguage = json.optString("original").lowercase().takeIf { it.length in 2..3 && it.all { c -> c in 'a'..'z' } }.orEmpty(),
                incomplete = json.optBoolean("incomplete", false),
                genreMask = GenreBook.clean(json.optLong("genreMask")),
                titleSeason = json.optInt("titleSeason").takeIf { it in 1..SeasonNames.MAX_SEASON },
                released = if (json.has("released")) validDay(json.optInt("released", Int.MIN_VALUE)) else null,
                seasonDays = json.optJSONObject("seasonDays")?.let { days ->
                    buildMap {
                        for (n in 0..SeasonNames.MAX_SEASON) if (days.has("$n")) validDay(days.optInt("$n", Int.MIN_VALUE))?.let { put(n, it) }
                    }
                }.orEmpty(),
                lastAired = json.optJSONObject("lastAired")?.let {
                    MetaAiring(it.optInt("season"), it.optInt("episode"), it.optString("airDate"))
                }?.takeIf { releaseDay(it.airDate) != null },
                aliases = json.optJSONArray("aliases")?.let { list -> (0 until minOf(list.length(), 16)).map { list.optString(it) }.filter { it.isNotBlank() } }.orEmpty(),
                episode = json.optJSONObject("episode")?.let {
                    MetaEpisode(
                        season = it.optInt("season"),
                        number = it.optInt("number"),
                        name = it.optString("name"),
                        overview = it.optString("overview"),
                        stillUrl = it.optString("still").ifBlank { null },
                        source = it.optString("source"),
                        airDate = it.optString("airDate").takeIf { date -> releaseDay(date) != null },
                    )
                },
            )
        }.getOrNull()
    }
}

/** How a lookup ended. Only [Found] and [NoMatch] are kept in the cache. */
sealed interface MetaResult {
    data class Found(val info: MetaInfo) : MetaResult

    /** Asked, and nobody had a title close enough to trust. The filename stays the title. */
    data object NoMatch : MetaResult

    /** Switched off in Settings. */
    data object Off : MetaResult

    /** Every provider that could answer was offline, refusing, or asking us to slow down. */
    data object Unavailable : MetaResult
}

/**
 * Whether a provider's title is the one asked for. Strict on purpose: a wrong poster is worse
 * than none, so a home video called "coast walk day 2" must not turn into somebody's film.
 */
object MetaMatch {

    /**
     * The matching rules' version, written into cached misses: a miss made by an older one is asked
     * again, a found answer stays. Bump it with every change to what [accepts] or the name parsing
     * lets through, and `MATCHER_VERSION` in `webapp/tmdb/match.ts` with it.
     */
    const val VERSION = 8

    /** Sorensen-Dice bigram similarity threshold when a year, episode code or runtime backs the match. */
    const val DICE_THRESHOLD = 0.88
    private const val MIN_DICE_CHARS = 8

    private val MARKS = Regex("""\p{M}+""")
    private val NOT_WORD = Regex("""[^\p{L}\p{M}\p{N}]+""")
    private val MARKS_AND_NOT_WORD = Regex("""[^\p{L}\p{N}]+""")
    private val ARTICLE = Regex("""^(the|a|an) """)

    private val SUBTITLE = Regex("""^(.+?)(?::\s|\s[-\u2013\u2014]\s)\s*\S.*$""")
    private val DASH_SPLIT = Regex("""\s[-\u2013\u2014]\s""")
    private const val HEAD_MIN_WORDS = 2
    private const val HEAD_MIN_LETTERS = 6
    private const val SUBTITLE_HEAD_MIN_LETTERS = 5

    private val DOTTED_THREE_PLUS = Regex("""(?<![\p{L}\p{N}])\p{L}(?:[.*]\p{L}){2,}\.?(?![\p{L}\p{N}])""")
    private val DOTTED_PAIR = Regex("""(?<![\p{L}\p{N}])\p{L}[.*]\p{L}\.?(?![\p{L}\p{N}])""")
    private val SPACED_THREE_PLUS = Regex("""\b\p{L}(?: \p{L}){2,}\b""")
    private val DIGITS = Regex("""\d+""")

    private val GENERIC_HEADS = setOf(
        "movie", "movies", "video", "videos", "film", "films", "story", "stories",
        "episode", "season", "chapter", "volume", "part", "trailer", "teaser", "sample", "promo",
    )
    private val GENERIC_HEAD_OPENERS = setOf("part", "chapter", "episode", "ep", "season", "volume", "vol", "act", "book")
    private val NUMBER_WORDS = mapOf(
        "one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5",
        "six" to "6", "seven" to "7", "eight" to "8", "nine" to "9", "ten" to "10",
        "eleven" to "11", "twelve" to "12", "thirteen" to "13", "fourteen" to "14", "fifteen" to "15",
        "sixteen" to "16", "seventeen" to "17", "eighteen" to "18", "nineteen" to "19", "twenty" to "20",
        "ii" to "2", "iii" to "3", "iv" to "4", "v" to "5", "vi" to "6",
        "vii" to "7", "viii" to "8", "ix" to "9", "x" to "10",
        "xi" to "11", "xii" to "12", "xiii" to "13", "xiv" to "14", "xv" to "15",
        "xvi" to "16", "xvii" to "17", "xviii" to "18", "xix" to "19", "xx" to "20",
    )

    val LANGUAGE_NAMES = mapOf(
        "ta" to "Tamil", "te" to "Telugu", "hi" to "Hindi", "ml" to "Malayalam", "kn" to "Kannada",
        "mr" to "Marathi", "bn" to "Bengali", "pa" to "Punjabi", "en" to "English", "ko" to "Korean",
        "ja" to "Japanese", "zh" to "Chinese", "es" to "Spanish", "fr" to "French", "ru" to "Russian",
        "de" to "German", "it" to "Italian", "tr" to "Turkish", "ar" to "Arabic",
    )

    /**
     * "A" of "A: B" or "A - B", for a second search when the whole title finds nothing; null when
     * there is no subtitle or "A" is too short to stand alone (under [HEAD_MIN_WORDS] words or
     * [HEAD_MIN_LETTERS] letters: "Star: Wars" must not become "Star").
     */
    fun titleBeforeSubtitle(title: String): String? {
        val head = SUBTITLE.matchEntire(title.trim())?.groupValues?.get(1)?.trim() ?: return null
        if (head.split(' ').count { it.isNotBlank() } < HEAD_MIN_WORDS) return null
        if (head.count { it.isLetter() } < HEAD_MIN_LETTERS) return null
        return head
    }

    /**
     * Lower case, accents and punctuation gone, "&" as "and", a leading article dropped. A mark is
     * an accent only on Latin, Greek, Cyrillic, Hebrew and Arabic letters: in the Indian scripts it
     * is a vowel and in kana it tells one sound from another, so it stays.
     */
    fun normalise(title: String): String {
        val lower = title.lowercase()
        // Plain ASCII has no marks to strip: skips the platform normaliser and the regex pass.
        val plain = if (lower.all { it.code < 0x80 }) lower else withoutAccents(lower)
        return plain.replace("&", " and ").replace(NOT_WORD, " ").trim().replace(ARTICLE, "")
    }

    /** [normalise] as it was when it dropped every mark: the key an answer kept before then is under. */
    fun normaliseDroppingMarks(title: String): String {
        val lower = title.lowercase()
        val plain = if (lower.all { it.code < 0x80 }) lower else stripCombiningMarks(lower).replace(MARKS, "")
        return plain.replace("&", " and ").replace(MARKS_AND_NOT_WORD, " ").trim().replace(ARTICLE, "")
    }

    private fun withoutAccents(text: String): String {
        fun accented(c: Char) = c.code < 0x0900 || c.code in 0x1E00..0x1FFF
        val out = StringBuilder(text.length)
        var start = 0
        while (start < text.length) {
            val strip = accented(text[start])
            var end = start + 1
            while (end < text.length && accented(text[end]) == strip) end++
            val run = text.substring(start, end)
            if (strip) {
                out.append(stripCombiningMarks(run).replace(MARKS, ""))
            } else {
                // The Indian dot that only makes a letter foreign, and the joiners, are spelling.
                for (c in run) if (c !in SPELLING_MARKS) out.append(c)
            }
            start = end
        }
        return out.toString()
    }

    private val SPELLING_MARKS = setOf('\u093c', '\u09bc', '\u0a3c', '\u0abc', '\u0b3c', '\u0cbc', '\u200c', '\u200d')

    /**
     * [normalise] with dotted/asterisked acronyms ("A.R.M.", "S.W.A.T.", "M*A*S*H") and runs of
     * three or more spaced single letters closed into one word, so "A.R.M." and "ARM" agree while
     * two spaced letters ("A B") stay apart.
     */
    fun foldInitials(title: String, allowShortPair: Boolean = false): String {
        val bounded = title.take(600).replace("\u02BC", "")
        var collapsed = DOTTED_THREE_PLUS.replace(bounded) { m -> m.value.filter(Char::isLetter) }
        if (DOTTED_PAIR.containsMatchIn(collapsed)) {
            val restHasWord = normalise(DOTTED_PAIR.replace(collapsed, " ")).split(' ').any { it.count(Char::isLetter) >= 2 }
            if (allowShortPair || restHasWord) {
                collapsed = DOTTED_PAIR.replace(collapsed) { m -> m.value.filter(Char::isLetter) }
            }
        }
        return SPACED_THREE_PLUS.replace(normalise(collapsed)) { m -> m.value.replace(" ", "") }
    }

    /** [title] with dotted acronyms closed ("A.R.M" -> "ARM") for a fallback search on a miss, or null when unchanged. */
    fun undottedAcronym(title: String): String? {
        val bounded = title.trim().take(300)
        var collapsed = DOTTED_THREE_PLUS.replace(bounded) { m -> m.value.filter(Char::isLetter) }
        collapsed = DOTTED_PAIR.replace(collapsed) { m -> m.value.filter(Char::isLetter) }
        return collapsed.takeIf { it != bounded && it.isNotBlank() }
    }

    /** True when at least one side writes an acronym as initials and both fold to the same words. */
    fun sameInitials(a: String, b: String, backed: Boolean = false): Boolean {
        val fa = foldInitials(a, backed)
        if (fa.isEmpty()) return false
        val fb = foldInitials(b, backed)
        if (fa != fb) return false
        return fa != normalise(a) || fb != normalise(b)
    }

    /**
     * [normalise] with the spaces gone too, and standalone number words (`one`..`twenty`) and
     * roman numerals (`ii`..`xx`, never lone `i`) folded to digits, so an apostrophe, a hyphen,
     * dotted initials, glued numbers or sequel numerals ("Indias", "Spiderman", "KGF", "Stree2",
     * "Rocky II", "Ocean's Eleven") read as the provider's spelling. U+02BC, the modifier
     * apostrophe, is a letter to Unicode, so it goes here as well.
     */
    fun squash(title: String): String {
        val norm = normalise(title.replace("\u02BC", ""))
        if (norm.isEmpty()) return ""
        return norm.split(' ').joinToString("") { NUMBER_WORDS[it] ?: it }
    }

    /**
     * The same words once squashed. Short titles collide too easily ("Bat Man" and "Batman"), so
     * it takes 7 letters and digits, or 6 when [yearAgrees].
     */
    fun sameSquashed(a: String, b: String, yearAgrees: Boolean): Boolean {
        val x = squash(a)
        return x.length >= (if (yearAgrees) 6 else 7) && x == squash(b)
    }

    /**
     * Valid candidate heads before `:` or ` - ` ("Bouma" of "Bouma: The Beginning", "Pushpa 2" of
     * "Pushpa 2: The Rule"), rejecting short or generic prefixes ("Star: Wars", "Part 1: ...").
     */
    fun subtitleHeads(title: String): List<String> {
        val trimmed = title.trim().take(300)
        if (trimmed.isEmpty()) return emptyList()
        var colonAt = -1
        for (i in 1 until trimmed.lastIndex) {
            if (trimmed[i] == ':' && !(trimmed[i - 1].isDigit() && trimmed[i + 1].isDigit())) {
                if (trimmed.substring(0, i).isNotBlank() && trimmed.substring(i + 1).isNotBlank()) {
                    colonAt = i
                    break
                }
            }
        }
        val dash = DASH_SPLIT.find(trimmed)?.takeIf {
            trimmed.substring(0, it.range.first).isNotBlank() && trimmed.substring(it.range.last + 1).isNotBlank()
        }
        val dashAt = dash?.range?.first ?: -1
        val raw = ArrayList<String>(2)
        val firstAt = listOf(colonAt, dashAt).filter { it > 0 }.minOrNull() ?: return emptyList()
        raw += trimmed.substring(0, firstAt).trim()
        if (colonAt > 0 && dashAt > colonAt) {
            raw += trimmed.substring(0, dashAt).trim()
        }
        return raw.filter(::validSubtitleHead).distinct()
    }

    private fun validSubtitleHead(head: String): Boolean {
        val folded = foldInitials(head, allowShortPair = false)
        if (folded.isEmpty() || folded in GENERIC_HEADS) return false
        val words = folded.split(' ').filter { it.isNotEmpty() }
        if (words.size == 2 && words[0] in GENERIC_HEAD_OPENERS && (words[1].all(Char::isDigit) || words[1] in NUMBER_WORDS)) return false
        val letters = folded.count(Char::isLetter)
        return letters >= SUBTITLE_HEAD_MIN_LETTERS ||
            (words.size >= 2 && letters >= 3 && words.count { it.length >= 2 || it.all(Char::isDigit) } >= 2)
    }

    /** True when one title equals the other's head before its subtitle (gated on year or show code by the caller). */
    fun sameHead(a: String, b: String, yearAgrees: Boolean): Boolean {
        fun matchesHeadOf(whole: String, other: String): Boolean {
            val target = normalise(other)
            if (target.isEmpty()) return false
            return subtitleHeads(whole).any { h ->
                normalise(h) == target || sameInitials(h, other, true) || sameSquashed(h, other, yearAgrees) || sameSpelling(h, other)
            }
        }
        return matchesHeadOf(b, a) || matchesHeadOf(a, b)
    }

    /** Equal romanised [MediaName.spellingKey] for Latin titles of at least [MediaName.MIN_FOLDED_LETTERS] letters. */
    fun sameSpelling(a: String, b: String): Boolean {
        if (a.count { it in 'a'..'z' || it in 'A'..'Z' } < MediaName.MIN_FOLDED_LETTERS) return false
        if (b.count { it in 'a'..'z' || it in 'A'..'Z' } < MediaName.MIN_FOLDED_LETTERS) return false
        val ka = MediaName.spellingKey(a)
        return ka.isNotEmpty() && ka == MediaName.spellingKey(b)
    }

    private fun numberTokens(folded: String): List<String> {
        val out = ArrayList<String>(2)
        for (word in folded.split(' ')) {
            if (word.isEmpty()) continue
            val mapped = NUMBER_WORDS[word]
            if (mapped != null) {
                out += mapped
            } else {
                for (m in DIGITS.findAll(word)) out += m.value
            }
        }
        return out
    }

    /**
     * Sorensen-Dice multiset character bigram similarity (0 to 1) over squashed titles of at least
     * [MIN_DICE_CHARS] characters whose number tokens agree, so sequels ("Part 1" vs "Part 2") and
     * short names ("Bad" vs "Pad") score 0.
     */
    fun sorensenDice(a: String, b: String): Double {
        val fa = foldInitials(a.take(300))
        val fb = foldInitials(b.take(300))
        if (fa.isEmpty() || fb.isEmpty()) return 0.0
        if (numberTokens(fa) != numberTokens(fb)) return 0.0
        val sa = fa.replace(" ", "")
        val sb = fb.replace(" ", "")
        if (sa.length < MIN_DICE_CHARS || sb.length < MIN_DICE_CHARS) return 0.0
        if (sa == sb) return 1.0
        val counts = HashMap<Int, Int>(sa.length)
        for (i in 0 until sa.length - 1) {
            val bg = (sa[i].code shl 16) or sa[i + 1].code
            counts[bg] = (counts[bg] ?: 0) + 1
        }
        var shared = 0
        for (i in 0 until sb.length - 1) {
            val bg = (sb[i].code shl 16) or sb[i + 1].code
            val left = counts[bg] ?: 0
            if (left > 0) {
                shared++
                counts[bg] = left - 1
            }
        }
        return (2.0 * shared) / ((sa.length - 1) + (sb.length - 1))
    }

    /** "`<title> <Language>`" for ISO 639-1 [code], or null when unknown or already ending in that language word. */
    fun withLanguageName(title: String, code: String): String? {
        val word = LANGUAGE_NAMES[code.lowercase()] ?: return null
        val clean = title.trim()
        if (clean.isEmpty()) return null
        val norm = normalise(clean)
        val lower = word.lowercase()
        if (norm == lower || norm.endsWith(" $lower")) return null
        return "$clean $word"
    }

    /** True when [candidateName] is "`<wanted> <Language>`" for one of [languages] ("Bigg Boss Tamil"). */
    fun sameLanguageTitle(wanted: String, languages: List<String>, candidateName: String, yearAgrees: Boolean): Boolean =
        languages.any { code ->
            val titled = withLanguageName(wanted, code) ?: return@any false
            normalise(candidateName) == normalise(titled) || sameSquashed(titled, candidateName, yearAgrees)
        }

    /** Exact, initialism or squashed match against an alternative title, gated on year agreement or show code. */
    fun matchesAlias(
        wanted: String,
        wantedYear: Int?,
        alias: String,
        year: Int?,
        show: Boolean = false,
        hasCode: Boolean = show,
    ): Boolean {
        val target = normalise(wanted)
        if (target.isEmpty() || alias.isBlank()) return false
        val yearAgrees = wantedYear != null && year != null && abs(wantedYear - year) <= 1
        val laterSeason = show && hasCode && wantedYear != null && year != null && wantedYear > year
        if (wantedYear != null && year != null && !yearAgrees && !laterSeason) return false
        val backed = yearAgrees || (show && hasCode)
        return normalise(alias) == target || sameInitials(wanted, alias, backed) || sameSquashed(wanted, alias, yearAgrees)
    }

    /** Share of words the two titles have in common, 0 to 1. */
    fun overlap(a: String, b: String): Double {
        val x = normalise(a).split(' ').filter { it.isNotEmpty() }.toSet()
        val y = normalise(b).split(' ').filter { it.isNotEmpty() }.toSet()
        if (x.isEmpty() || y.isEmpty()) return 0.0
        return (x intersect y).size.toDouble() / (x union y).size
    }

    /**
     * True when one of [names] is [wanted]: the same words, or most of them with the year agreeing
     * (within a year, since festival and release dates differ). With no year on either side only
     * the same words will do, unless [hasCode] (an episode code on a show) or [runtimeBacked]
     * (a container runtime verified against the provider) backs a head, spelling or bigram match.
     *
     * For a [show], the year in an episode's file name is often its season's, not the premiere's
     * ("Loki 2023 S02E01" for a show from 2021), so a later year does not rule out the same words.
     * It still takes a year within one for most of the words to do.
     */
    fun accepts(
        wanted: String,
        wantedYear: Int?,
        names: List<String>,
        year: Int?,
        show: Boolean = false,
        hasCode: Boolean = show,
        runtimeBacked: Boolean = false,
        languages: List<String> = emptyList(),
    ): Boolean {
        val target = normalise(wanted)
        if (target.isEmpty()) return false
        val yearAgrees = wantedYear != null && year != null && abs(wantedYear - year) <= 1
        val laterSeason = show && hasCode && wantedYear != null && year != null && wantedYear > year
        if (wantedYear != null && year != null && !yearAgrees && !laterSeason) return false
        val headBacked = yearAgrees || (show && hasCode)
        val fuzzyBacked = headBacked || runtimeBacked
        return names.filter { it.isNotBlank() }.any { name ->
            normalise(name) == target ||
                sameInitials(wanted, name, headBacked) ||
                sameSquashed(wanted, name, yearAgrees) ||
                (show && hasCode && sameLanguageTitle(wanted, languages, name, yearAgrees)) ||
                (fuzzyBacked && (sameSpelling(wanted, name) || sorensenDice(wanted, name) >= DICE_THRESHOLD)) ||
                (headBacked && sameHead(wanted, name, yearAgrees)) ||
                (yearAgrees && overlap(wanted, name) >= 0.6)
        }
    }
}

/**
 * Which of a search's results is the title asked for, once [MetaMatch] has said which may be:
 * the same words before most of them, the same year before a year one off, a title made in one
 * of the languages the file lists before one that is not, and otherwise the provider's own order
 * (its relevance and popularity). "Clap 2022 Tamil-Hindi" so takes the 2022 film called exactly
 * that over an older "Clap" or a "Clap Clap", and of two films of one name and year, the Tamil one.
 */
object MetaPick {

    fun best(query: MetaQuery, candidates: List<MetaCandidate>, show: Boolean, runtimeBacked: Boolean = false): MetaCandidate? {
        val hasCode = show && query.kind == MetaKind.Show
        return candidates.withIndex()
            .filter { MetaMatch.accepts(query.title, query.year, it.value.names, it.value.year, show, hasCode, runtimeBacked, query.languages) }
            .maxWithOrNull(compareBy<IndexedValue<MetaCandidate>> { score(query, it.value, show, runtimeBacked) }.thenByDescending { it.index })
            ?.value
    }

    /**
     * Higher is closer. The weights keep the order above: words, then year, then language. The
     * chat's hint is a tie break only: it is 1 and every other step is 2 or more, so it decides
     * only between candidates equal on words, year and language.
     */
    fun score(query: MetaQuery, candidate: MetaCandidate, show: Boolean = query.kind == MetaKind.Show, runtimeBacked: Boolean = false): Int {
        val target = MetaMatch.normalise(query.title)
        var score = 0
        val wanted = query.year
        val year = candidate.year
        val yearAgrees = wanted != null && year != null && abs(wanted - year) <= 1
        val hasCode = show && query.kind == MetaKind.Show
        val headBacked = yearAgrees || hasCode
        val fuzzyBacked = headBacked || runtimeBacked
        val cleanNames = candidate.names.filter { it.isNotBlank() }
        val languageNamed = hasCode && cleanNames.any { MetaMatch.sameLanguageTitle(query.title, query.languages, it, yearAgrees) }
        val exact = cleanNames.any {
            MetaMatch.normalise(it) == target || MetaMatch.sameInitials(query.title, it, headBacked) || MetaMatch.sameSquashed(query.title, it, yearAgrees)
        }
        val spellingOrFuzzy = !exact && fuzzyBacked && cleanNames.any {
            MetaMatch.sameSpelling(query.title, it) || MetaMatch.sorensenDice(query.title, it) >= MetaMatch.DICE_THRESHOLD
        }
        val head = !exact && !spellingOrFuzzy && headBacked && cleanNames.any { MetaMatch.sameHead(query.title, it, yearAgrees) }
        when {
            languageNamed -> score += EXACT_WORDS + NAMED_LANGUAGE
            exact -> score += EXACT_WORDS
            spellingOrFuzzy -> score += SPELLING_WORDS
            head -> score += HEAD_WORDS
        }
        if (wanted != null && year != null) {
            if (wanted == year) score += SAME_YEAR else if (abs(wanted - year) <= 1) score += NEAR_YEAR
        }
        val original = candidate.originalLanguage.lowercase()
        if (original.isNotEmpty()) {
            if (original in query.languages) score += LANGUAGE
            // The chat's language never outweighs the file's own words or the year.
            if (original in query.hints) score += HINT
        }
        return score
    }

    private const val EXACT_WORDS = 16
    private const val SPELLING_WORDS = 14
    private const val HEAD_WORDS = 10
    private const val SAME_YEAR = 8
    private const val LANGUAGE = 4
    private const val NAMED_LANGUAGE = 2
    private const val NEAR_YEAR = 2
    private const val HINT = 1
}

/** What is known of a title's logo: its address, or null for a title that has none. */
data class LogoAnswer(val url: String?, val recent: Boolean = false)
