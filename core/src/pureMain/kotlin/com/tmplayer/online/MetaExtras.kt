package com.tmplayer.online

import com.tmplayer.platform.LruMap
import com.tmplayer.platform.deviceLocaleTag
import com.tmplayer.platform.putIfMissing
import com.tmplayer.data.MediaItem
import com.tmplayer.json.JSONArray
import com.tmplayer.json.JSONObject

/** One name in the cast: the actor (or, for anime, the character) and who they play or voice. */
data class MetaPerson(
    val name: String,
    val role: String = "",
    val photoUrl: String? = null,
)

/**
 * The cast with each name once: a provider lists somebody twice for two parts, and the row showed
 * the same face twice. The first place is kept, and the parts are named together.
 */
fun List<MetaPerson>.onePerName(): List<MetaPerson> = groupBy { it.name.trim().lowercase() }.values.map { same ->
    same.first().copy(
        role = same.map { it.role }.filter { it.isNotBlank() }.distinct().joinToString(", "),
        photoUrl = same.firstNotNullOfOrNull { it.photoUrl },
    )
}

/**
 * A trailer on YouTube, the only site it is opened from. [key] is YouTube's video id, checked
 * with [TrailerEmbed.isValidKey] wherever one is read (TMDB, AniList, the cache).
 */
data class MetaTrailer(val key: String) {
    /** Opens in the YouTube app where one is installed. */
    val appUri: String get() = "vnd.youtube:$key"

    /** The same video in a browser, and in the QR code a television shows when nothing can open it. */
    val watchUrl: String get() = "https://www.youtube.com/watch?v=$key"
}

/** One season of a show as the provider lists it: its number, how many episodes, when it began. */
data class MetaSeason(val number: Int, val episodeCount: Int, val airDate: String? = null)

/** The next episode of a show still running, and the day it airs (`2026-10-14`). */
data class MetaAiring(val season: Int, val episode: Int, val airDate: String, val name: String = "")

/** A title the provider recommends, by the provider's own id. Only shown when the viewer has it. */
data class MetaRef(
    val provider: MetaProvider,
    val kind: MetaKind,
    val id: String,
    val title: String,
) {
    /** What it is matched on. AniList's ids are one series, so its kind is left out of the match. */
    val matchKey: String get() = matchKey(provider, kind, id)

    companion object {
        fun matchKey(provider: MetaProvider, kind: MetaKind, id: String): String =
            if (provider == MetaProvider.AniList) "AniList||$id" else "${provider.name}|${kind.name}|$id"
    }
}

/**
 * The detail page's second helping, asked for only once a detail page opens: the facts line
 * (genres, length, seasons, rating, age rating, director or creators), the cast, a trailer, and
 * what the provider recommends. Every field may be empty; the page shows what there is.
 */
data class MetaExtras(
    val genres: List<String> = emptyList(),
    /** A film's length, or a show's usual episode length, in minutes. */
    val runtimeMin: Int? = null,
    val seasons: Int? = null,
    /** Out of ten, and only once enough people have voted: see [MetaRules.rating]. */
    val rating: Double? = null,
    /** The age rating in the viewer's region, else the US one. */
    val certification: String? = null,
    val directors: List<String> = emptyList(),
    val creators: List<String> = emptyList(),
    val cast: List<MetaPerson> = emptyList(),
    val trailer: MetaTrailer? = null,
    val similar: List<MetaRef> = emptyList(),
    /** A show's seasons, specials left out, so the page can say which the chat lacks. */
    val seasonList: List<MetaSeason> = emptyList(),
    /** The next episode to air, where the provider knows one. */
    val nextEpisode: MetaAiring? = null,
    /** The show has ended or been cancelled: no new season to wait for. */
    val ended: Boolean = false,
    /**
     * The title's ids elsewhere, for asking the skip-time databases about it: IMDb's `tt0903747`
     * and TheTVDB's number from TVmaze, MyAnimeList's from AniList. Null where the provider gave none.
     */
    val imdbId: String? = null,
    val tvdbId: String? = null,
    val malId: String? = null,
    /**
     * Every site's score the page shows, in [ScoreSource] order: IMDb, Rotten Tomatoes and
     * Metacritic from OMDb by [imdbId] (Rotten Tomatoes and Metacritic from Wikidata where OMDb
     * could not be asked or did not have them), then the provider's own (TMDB, AniList or TVmaze).
     */
    val scores: List<MetaScore> = emptyList(),
    /**
     * OMDb or Wikidata answered for [scores] (whatever they said), so an answer kept from before
     * they were asked is asked once, and a revisit asks nobody until [scoresAt] is old.
     */
    val scoresAsked: Boolean = false,
    /** When [scores] were last asked for, in epoch seconds; zero for never. Asked again after 30 days. */
    val scoresAt: Long = 0,
    /** OMDb itself answered (not only Wikidata), so the page has IMDb's score if OMDb has one. */
    val scoresFromOmdb: Boolean = false,
    /**
     * The TMDB episode group whose split [seasonList] and [nextEpisode] follow ([SeasonSplit]): a
     * show TMDB lists as one season that the group splits into several. Null for every other title.
     */
    val seasonGroup: String? = null,
    /** TMDB's own seasons and next episode, kept beside a [seasonGroup] split for a chat numbered TMDB's way. */
    val listedSeasons: List<MetaSeason> = emptyList(),
    val listedNext: MetaAiring? = null,
    /** The answer came with the show's episode groups, so a split was looked for; false in one kept from before. */
    val groupsRead: Boolean = false,
    /** Wikidata's P154 logo image on Wikimedia Commons (`Special:FilePath/...?width=500`), piggybacked on [scores]. */
    val wikidataLogo: String? = null,
) {
    val isEmpty: Boolean
        get() = genres.isEmpty() && runtimeMin == null && seasons == null && rating == null && certification == null &&
            directors.isEmpty() && creators.isEmpty() && cast.isEmpty() && trailer == null && similar.isEmpty() &&
            seasonList.isEmpty() && nextEpisode == null && scores.isEmpty()

    fun toJson(): JSONObject = JSONObject()
        .put("genres", JSONArray(genres))
        .put("runtime", runtimeMin ?: 0)
        .put("seasons", seasons ?: 0)
        .put("rating", rating ?: 0.0)
        .put("certification", certification.orEmpty())
        .put("directors", JSONArray(directors))
        .put("creators", JSONArray(creators))
        .put("cast", JSONArray(cast.map { JSONObject().put("name", it.name).put("role", it.role).put("photo", it.photoUrl.orEmpty()) }))
        .put("trailer", trailer?.key.orEmpty())
        .put(
            "similar",
            JSONArray(similar.map { JSONObject().put("provider", it.provider.name).put("kind", it.kind.name).put("id", it.id).put("title", it.title) }),
        )
        .put("seasonList", seasonsJson(seasonList))
        .apply {
            nextEpisode?.let { put("next", airingJson(it)) }
            listedNext?.let { put("listedNext", airingJson(it)) }
            if (listedSeasons.isNotEmpty()) put("listedSeasons", seasonsJson(listedSeasons))
        }
        .put("seasonGroup", seasonGroup.orEmpty())
        .put("groupsRead", groupsRead)
        .put("ended", ended)
        .put("imdb", imdbId.orEmpty())
        .put("tvdb", tvdbId.orEmpty())
        .put("mal", malId.orEmpty())
        .put("scores", MetaScore.listToJson(scores))
        .put("scoresAsked", scoresAsked)
        .put("scoresAt", scoresAt)
        .put("scoresFromOmdb", scoresFromOmdb)
        .apply { if (!wikidataLogo.isNullOrBlank()) put("wikidataLogo", wikidataLogo) }

    companion object {
        private fun seasonsJson(list: List<MetaSeason>) =
            JSONArray(list.map { JSONObject().put("number", it.number).put("episodes", it.episodeCount).put("airDate", it.airDate.orEmpty()) })

        private fun airingJson(it: MetaAiring) =
            JSONObject().put("season", it.season).put("episode", it.episode).put("airDate", it.airDate).put("name", it.name)

        fun fromJson(json: JSONObject): MetaExtras? = runCatching {
            fun strings(name: String): List<String> {
                val list = json.optJSONArray(name) ?: return emptyList()
                return (0 until list.length()).map { list.optString(it) }.filter { it.isNotBlank() }
            }
            fun objects(name: String): List<JSONObject> {
                val list = json.optJSONArray(name) ?: return emptyList()
                return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
            }
            fun seasons(name: String) =
                objects(name).map { MetaSeason(it.optInt("number"), it.optInt("episodes"), it.optString("airDate").ifBlank { null }) }.filter { it.number > 0 }
            fun airing(name: String) = json.optJSONObject(name)?.let {
                MetaAiring(it.optInt("season"), it.optInt("episode"), it.optString("airDate"), it.optString("name"))
            }?.takeIf { it.airDate.isNotBlank() && it.season > 0 }
            MetaExtras(
                genres = GenreBook.words(strings("genres")),
                runtimeMin = json.optInt("runtime").takeIf { it > 0 },
                seasons = json.optInt("seasons").takeIf { it > 0 },
                rating = json.optDouble("rating", 0.0).takeIf { it > 0.0 },
                certification = json.optString("certification").ifBlank { null },
                directors = strings("directors"),
                creators = strings("creators"),
                cast = objects("cast").map { MetaPerson(it.optString("name"), it.optString("role"), it.optString("photo").ifBlank { null }) },
                trailer = json.optString("trailer").takeIf(TrailerEmbed::isValidKey)?.let { MetaTrailer(it) },
                similar = objects("similar").mapNotNull {
                    runCatching {
                        MetaRef(MetaProvider.valueOf(it.getString("provider")), MetaKind.valueOf(it.getString("kind")), it.getString("id"), it.optString("title"))
                    }.getOrNull()
                },
                seasonList = seasons("seasonList"),
                nextEpisode = airing("next"),
                ended = json.optBoolean("ended"),
                imdbId = json.optString("imdb").ifBlank { null },
                tvdbId = json.optString("tvdb").ifBlank { null },
                malId = json.optString("mal").ifBlank { null },
                scores = MetaScore.listFromJson(json.optJSONArray("scores")),
                scoresAsked = json.optBoolean("scoresAsked"),
                scoresAt = json.optLong("scoresAt"),
                scoresFromOmdb = json.optBoolean("scoresFromOmdb"),
                seasonGroup = json.optString("seasonGroup").ifBlank { null },
                listedSeasons = seasons("listedSeasons"),
                listedNext = airing("listedNext"),
                groupsRead = json.optBoolean("groupsRead"),
                wikidataLogo = json.optString("wikidataLogo").takeIf { it.startsWith("https://") },
            )
        }.getOrNull()
    }
}

/** A video the viewer has, and the provider's title it was matched to: one "More like this" tile. */
data class KnownTitle(val item: MediaItem, val info: MetaInfo)

/** One video in a provider's list of videos for a title, before [MetaRules.trailer] picks one. */
data class MetaVideo(
    val site: String,
    val key: String,
    val type: String,
    val official: Boolean = false,
    val language: String = "",
    val published: String = "",
)

/**
 * One poster in TMDB's list of a title's images, before [MetaRules.poster] picks one. [language]
 * is ISO 639-1, or null for a poster with no words on it.
 */
data class MetaPoster(
    val path: String,
    val language: String?,
    val aspect: Double,
    val width: Int,
    val voteAverage: Double = 0.0,
    val voteCount: Int = 0,
    /** ISO 3166-1, where TMDB says which country's picture this is: Spain's and Mexico's are both "es". */
    val country: String? = null,
)

/** The choices behind [MetaExtras], kept apart from the parsing so each one is tested on its own. */
object MetaRules {

    /** Fewer votes than this and the average says nothing: one vote of 10 is not a 10.0 film. */
    const val MIN_VOTES = 25

    /** At most this many people in the cast row, and recommendations kept per title. */
    const val CAST_LIMIT = 10
    const val SIMILAR_LIMIT = 20

    /** The rating to show, rounded to one decimal, or null when too few voted or nobody did. */
    fun rating(average: Double, votes: Int): Double? {
        if (votes < MIN_VOTES || average <= 0.0 || average.isNaN()) return null
        return kotlin.math.round(average.coerceAtMost(10.0) * 10) / 10.0
    }

    /** The viewer's region: the device's country, or the US where it has none. */
    fun region(tag: String = deviceLocaleTag()): String = tag.replace('_', '-').split('-').drop(1).firstOrNull { it.length == 2 && it.all(Char::isLetter) }?.uppercase() ?: "US"

    /** The age rating for [region], else the US one, else none. Blank ratings are none. */
    fun certification(byRegion: Map<String, String>, region: String): String? {
        val clean = byRegion.filterValues { it.isNotBlank() }.mapKeys { it.key.uppercase() }
        return clean[region.uppercase()] ?: clean["US"]
    }

    /**
     * A film's age rating per region from TMDB's release dates: the theatrical release's where it
     * has one, then digital, physical, television, limited and premiere.
     */
    fun filmCertifications(byRegion: Map<String, List<Pair<String, Int>>>): Map<String, String> =
        byRegion.mapValues { (_, releases) ->
            releases.filter { it.first.isNotBlank() }
                .minByOrNull { RELEASE_ORDER.indexOf(it.second).let { at -> if (at < 0) RELEASE_ORDER.size else at } }
                ?.first.orEmpty()
        }

    private val RELEASE_ORDER = listOf(3, 4, 5, 6, 2, 1)

    /**
     * The trailer to offer: YouTube only; a trailer before a teaser; an official one first; then
     * one in the UI language, then English, then any; the newest of what is left. A key that is
     * not a YouTube id is outside data gone wrong and never offered.
     */
    fun trailer(videos: List<MetaVideo>, uiLanguage: String): MetaTrailer? {
        val ui = uiLanguage.substringBefore('-').lowercase()
        fun languageRank(v: MetaVideo): Int {
            val lang = v.language.lowercase()
            return when {
                lang.isNotEmpty() && lang == ui -> 0
                lang == "en" -> 1
                else -> 2
            }
        }
        return videos
            .filter { it.site.equals("YouTube", ignoreCase = true) && TrailerEmbed.isValidKey(it.key) }
            .filter { it.type.equals("Trailer", ignoreCase = true) || it.type.equals("Teaser", ignoreCase = true) }
            .sortedWith(
                compareBy<MetaVideo>({ if (it.type.equals("Trailer", ignoreCase = true)) 0 else 1 }, { if (it.official) 0 else 1 }, { languageRank(it) })
                    .thenByDescending { it.published },
            )
            .firstOrNull()
            ?.let { MetaTrailer(it.key) }
    }

    /**
     * The poster to show from a title's [posters]: one in the UI language first, then one in
     * English or with no words on it, then one in the title's [original] language; the best voted
     * of that tier, the widest on a tie. Never a picture that is not a poster: anything far from
     * the 2:3 shape (a banner, a square logo or a channel's badge uploaded in the wrong place) or
     * too small to fill a tile is passed over. Null when none is left, and the caller keeps what
     * the title's own record names.
     */
    /**
     * The title logo to draw for a film or show from TMDB's `logos`: one in the UI language, else
     * English, else one with no words, else one in another language, the UI language's script first
     * (an Indian film's logo is often only in `hi`, `te` or `ml`), wide (`>= 1.2`) before stacked
     * (`0.75..1.19` when no wide logo exists, `0.5..0.74` after those), PNG or CDN-rasterized SVG (`.svg` rewritten
     * to `.png`), community-voted (`>= 3` votes) before single-vote uploads, then by average, vote
     * count and width. Null when there is none worth drawing, and the carousel sets the name as text.
     */
    fun logo(logos: List<MetaPoster>, uiLanguage: String): MetaPoster? {
        val ui = uiLanguage.substringBefore('-').lowercase()
        fun langTier(p: MetaPoster): Int {
            val lang = p.language?.lowercase()?.takeIf { it.isNotBlank() && it != "xx" }
            return when {
                lang != null && lang == ui -> 0
                lang == "en" -> 1
                lang == null -> 2
                latin(lang) == latin(ui) -> 3
                else -> 4
            }
        }
        return logos
            .mapNotNull { p ->
                if (p.width < LOGO_MIN_WIDTH || p.aspect.isNaN() || p.aspect < LOGO_STACKED_MIN_ASPECT) return@mapNotNull null
                val png = logoPngPath(p.path) ?: return@mapNotNull null
                val shape = when {
                    p.aspect >= LOGO_MIN_ASPECT -> 0
                    p.aspect >= LOGO_UPRIGHT_ASPECT -> 1
                    else -> 2
                }
                val tier = (shape * LOGO_LANGUAGES + langTier(p)) * COUNTRY_TIERS + abroad(p, uiLanguage)
                tier to if (png == p.path) p else p.copy(path = png)
            }
            .sortedWith(
                compareBy<Pair<Int, MetaPoster>> { it.first }
                    .thenByDescending { it.second.voteCount >= LOGO_MIN_VOTES }
                    .thenByDescending { it.second.voteAverage }
                    .thenByDescending { it.second.voteCount }
                    .thenByDescending { it.second.width },
            )
            .firstOrNull()
            ?.second
    }

    private val LOGO_FILE = Regex("""^/[A-Za-z0-9_-]{1,64}\.(png|svg)$""", RegexOption.IGNORE_CASE)

    /** Normalises a TMDB `.png` or `.svg` logo path to `.png` so TMDB's CDN serves rasterized PNG bytes. */
    private fun logoPngPath(path: String): String? =
        if (LOGO_FILE.matches(path)) path.dropLast(4) + ".png" else null

    /**
     * The languages asked of TMDB for logos, at most [LOGO_LANGUAGES]: the UI language, English,
     * none, the title's original language and one language that shares its script or audience
     * ([SIBLINGS]), so a Malayalam show's `ml` logo is asked for and a Tamil one's `ml` sibling too.
     * Not the whole list of Indian languages: a long list was one slow call for every title.
     */
    fun logoLanguages(uiLanguage: String, original: String? = null): List<String> {
        val ui = uiLanguage.substringBefore('-').lowercase()
        val first = original?.substringBefore('-')?.lowercase()?.takeIf { it.length in 2..3 }
        return listOfNotNull(ui, "en", "null", first, first?.let { SIBLINGS[it] })
            .filter { it.isNotBlank() }.distinct().take(LOGO_LANGUAGES)
    }

    const val LOGO_LANGUAGES = 5

    /** The language whose logos a title of the key is most often given instead (a shared script or a shared market). */
    private val SIBLINGS = mapOf(
        "hi" to "te", "te" to "ta", "ta" to "ml", "ml" to "ta", "kn" to "te", "mr" to "hi", "bn" to "hi", "pa" to "hi", "gu" to "hi",
        "ne" to "hi", "ur" to "hi", "ja" to "ko", "ko" to "ja", "zh" to "ja", "cn" to "zh",
    )

    /** Whether [lang] is written in the Latin alphabet; the logo tiers prefer the UI language's script. */
    private fun latin(lang: String): Boolean = lang !in NON_LATIN

    private val NON_LATIN = setOf(
        "hi", "te", "ta", "ml", "kn", "bn", "mr", "pa", "gu", "ur", "ne", "si", "ko", "ja", "zh", "cn", "th",
        "ru", "uk", "bg", "sr", "el", "ar", "fa", "he", "hy", "ka",
    )

    /** Wide clearlogos sit at or above this aspect ratio; stacked marks (`0.75..1.19`) come after, taller ones (`0.5..0.74`) last. */
    const val LOGO_MIN_ASPECT = 1.2
    const val LOGO_UPRIGHT_ASPECT = 0.75
    const val LOGO_STACKED_MIN_ASPECT = 0.5

    /** Logos with at least this many votes outrank single-vote uploads in the same language tier. */
    const val LOGO_MIN_VOTES = 3

    /** Smaller than this and a logo is soft at the carousel's size. */
    const val LOGO_MIN_WIDTH = 200

    /** Kind of TMDB art ranked by [art]: 2:3 posters or 16:9 backdrops. */
    enum class ArtKind { Poster, Backdrop }

    /**
     * One art choice for every language. Posters: UI language first, then English, then the title's
     * [original] language, and textless (`null`/`xx`) only last (T30: a tile shows the title, so
     * the caller tries IMDb's poster before a wordless one, see [wordless]). Backdrops keep
     * textless first (the logo is drawn separately), then the same order. Within each tier, community vote count
     * comes before vote average (averages under [ART_MIN_VOTES] votes are ignored), and widest
     * wins a tie. Rejects wrong shapes (banners/squares for posters, tall/banner for backdrops)
     * and thumbnails narrower than the kind's minimum width.
     */
    fun art(
        items: List<MetaPoster>,
        uiLanguage: String,
        original: String?,
        kind: ArtKind = ArtKind.Poster,
    ): MetaPoster? {
        val ui = uiLanguage.substringBefore('-').lowercase()
        val first = original?.substringBefore('-')?.lowercase()?.takeIf { it.isNotBlank() }
        val aspectRange = if (kind == ArtKind.Poster) POSTER_ASPECT else BACKDROP_ASPECT
        val minWidth = if (kind == ArtKind.Poster) POSTER_MIN_WIDTH else BACKDROP_MIN_WIDTH
        fun tier(p: MetaPoster): Int? {
            val lang = p.language?.lowercase()?.takeIf { it.isNotBlank() && it != "xx" }
            val poster = kind == ArtKind.Poster
            return when {
                lang == null -> if (poster) 3 else 0
                lang == ui -> if (poster) 0 else 1
                lang == "en" -> if (poster) 1 else 2
                lang == first -> if (poster) 2 else 3
                else -> null
            }
        }
        var bestTier = Int.MAX_VALUE
        var best: MetaPoster? = null
        for (p in items) {
            if (!p.path.startsWith("/") || p.aspect.isNaN() || p.aspect !in aspectRange || p.width < minWidth) continue
            val t = tier(p)?.let { it * COUNTRY_TIERS + abroad(p, uiLanguage) } ?: continue
            if (best == null || isBetterArt(t, p, bestTier, best)) {
                bestTier = t
                best = p
            }
        }
        return best
    }

    /**
     * Spanish has two catalogues with different titles on the art: of the Spanish pictures, the
     * asked country's (`es-ES`, `es-MX`) is 0, one with no country or another Latin American one 1,
     * the other side's 2. Every other language is 0.
     */
    private fun abroad(p: MetaPoster, uiLanguage: String): Int {
        val asked = uiLanguage.substringAfter('-', "").uppercase()
        if (asked.isEmpty() || !SpanishTitles.applies(uiLanguage) || !p.language.equals("es", ignoreCase = true)) return 0
        val country = p.country?.uppercase()?.takeIf { it.isNotBlank() }
        return when {
            country == asked -> 0
            country == null || (asked != "ES" && country != "ES") -> 1
            else -> 2
        }
    }

    private const val COUNTRY_TIERS = 3

    private fun isBetterArt(t: Int, a: MetaPoster, bestTier: Int, b: MetaPoster): Boolean {
        if (t != bestTier) return t < bestTier
        if (a.voteCount != b.voteCount) return a.voteCount > b.voteCount
        val avgA = if (a.voteCount >= ART_MIN_VOTES && !a.voteAverage.isNaN()) a.voteAverage else 0.0
        val avgB = if (b.voteCount >= ART_MIN_VOTES && !b.voteAverage.isNaN()) b.voteAverage else 0.0
        if (avgA != avgB) return avgA > avgB
        return a.width > b.width
    }

    /** True for art with no words on it (no language, or TMDB's `xx`). */
    fun wordless(p: MetaPoster): Boolean = p.language?.lowercase()?.takeIf { it.isNotBlank() && it != "xx" } == null

    fun poster(posters: List<MetaPoster>, uiLanguage: String, original: String?): MetaPoster? =
        art(posters, uiLanguage, original, ArtKind.Poster)

    fun backdrop(backdrops: List<MetaPoster>, uiLanguage: String, original: String?): MetaPoster? =
        art(backdrops, uiLanguage, original, ArtKind.Backdrop)

    /** Averages with fewer votes than this are ignored when ranking art. */
    const val ART_MIN_VOTES = 3

    /** Width over height a poster may have: 2:3 is 0.667, and TMDB takes 0.6 to 0.75 or so. */
    private val POSTER_ASPECT = 0.6..0.76

    /** Narrower than this and a poster is a thumbnail, softer than the tile it fills. */
    private const val POSTER_MIN_WIDTH = 300

    /** Width over height a backdrop may have: 16:9 is 1.778, rejecting squares and wide banners. */
    private val BACKDROP_ASPECT = 1.5..2.0

    /** Narrower than this and a backdrop is too small to fill a hero. */
    private const val BACKDROP_MIN_WIDTH = 500

    /**
     * "More like this", narrowed to what the viewer can play: each of [similar] that one of
     * [known] was matched to, in the provider's order, once each, never [self], at most [limit].
     */
    fun moreLikeThis(similar: List<MetaRef>, self: MetaInfo, known: List<KnownTitle>, limit: Int = 10): List<KnownTitle> {
        if (similar.isEmpty() || known.isEmpty()) return emptyList()
        val selfKey = MetaRef.matchKey(self.provider, self.kind, self.id)
        val byKey = LinkedHashMap<String, KnownTitle>()
        for (k in known) byKey.putIfMissing(MetaRef.matchKey(k.info.provider, k.info.kind, k.info.id), k)
        return similar.asSequence()
            .map { it.matchKey }
            .filter { it != selfKey }
            .distinct()
            .mapNotNull { byKey[it] }
            .take(limit)
            .toList()
    }
}

/**
 * The videos this app has listed lately (Home's rows, a chat's grid, a search), so "More like
 * this" can offer only what the viewer has. Filled where the pages are loaded; bounded, oldest
 * first out, so a long session on a 1 GB television does not keep every video it ever showed.
 */
object KnownMedia {
    private const val LIMIT = 1_500

    private val items = LruMap<String, MediaItem>(LIMIT)

    private val changes = kotlinx.coroutines.flow.MutableStateFlow(0)

    /**
     * Goes up each time videos are noted, so a page built from [all] (the detail page's episode
     * list) redraws when a chat's listing is loaded or refreshed and a new episode turns up.
     */
    val version: kotlinx.coroutines.flow.StateFlow<Int> get() = changes

    /** [stamp] is the profile the page was asked for: a page answering after a switch is dropped. */
    fun note(list: Collection<MediaItem>, stamp: com.tmplayer.data.AccountStamp? = null) {
        if (list.isEmpty()) return
        com.tmplayer.data.LibraryIndex.note(list, stamp)
        // Asked under the lock [clear] takes, and the stamp moves before the clear of a switch.
        val taken = items.locked {
            if (stamp != null && stamp != com.tmplayer.data.ProfileTurn.now) return@locked false
            list.forEach { this[it.id] = it }
            true
        }
        if (taken) changes.value = changes.value + 1
    }

    /** Most recently listed last. */
    fun all(): List<MediaItem> = items.values.toList()

    fun clear() {
        items.clear()
        changes.value = changes.value + 1
    }
}
