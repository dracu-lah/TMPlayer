package com.tmplayer.online

import com.tmplayer.json.JSONArray
import com.tmplayer.json.JSONObject
import com.tmplayer.platform.IOException
import com.tmplayer.platform.formEncode

/** A metadata provider's answer, sorted into what [OnlineMetadata] has to tell apart. */
sealed interface MetaReply<out T> {
    data class Ok<T>(val value: T) : MetaReply<T>

    /**
     * The key was refused, in the provider's own words: TMDB's JSON error ([isTmdbRefusal]), OMDb's
     * `"Error"` ([OmdbApi.read]). A bare 401 or 403 is not one: a network that blocks the site
     * answers with its own page, and that must never turn a working key off (2026-12-07).
     */
    data object Refused : MetaReply<Nothing>

    /** 429: wait [retryAfterMs] before asking this provider again. */
    data class Throttled(val retryAfterMs: Long) : MetaReply<Nothing>

    /** No connection, a server error, or an answer that could not be read. */
    data class Failed(val code: Int) : MetaReply<Nothing>
}

/** A TMDB show's seasons with their episode counts, and its episode groups (T11). */
/** A title TMDB found by another site's id: its TMDB id, and whether it is a film (else a show). */
data class TmdbFound(val id: String, val film: Boolean)

data class TmdbShowGuide(val seasons: List<MetaSeason>, val groups: List<TmdbEpisodeGroup>)

/**
 * One TMDB episode group: its id, its type (2 is "Absolute order"), how many episodes it holds, its
 * name ("Seasons", "Cours (Path)") and how many groups (seasons, cours, discs) it splits them into.
 * The name and the group count are empty in a guide kept before they were read.
 */
data class TmdbEpisodeGroup(val id: String, val type: Int, val episodeCount: Int, val name: String = "", val groupCount: Int = 0) {
    val absolute: Boolean get() = type == 2
}

/** A title's [MetaExtras] and, for a show, the episode groups TMDB lists for it. */
data class TmdbExtras(val extras: MetaExtras, val groups: List<TmdbEpisodeGroup>)

/** What AniList knows of one run's episodes: its count, the next to air, and the streaming list (T11). */
data class AniListRun(
    val episodes: Int?,
    val malId: String?,
    val next: MetaAiring?,
    val streaming: List<AnimeEpisodes.Piece>,
    val startDate: String?,
)

/** A title as a search lists it, before the closer look at the one that matched. */
data class MetaCandidate(
    val id: String,
    val names: List<String>,
    val year: Int?,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    /** AniList's format: a film is `MOVIE`, everything else is a show. Empty for the others. */
    val format: String = "",
    /** TMDB's `original_language`, ISO 639-1: the language the title was made in. */
    val originalLanguage: String = "",
    /** The ids TVmaze lists for a show, for a bridge to TMDB (`tt0096697`, TheTVDB's number); null when absent or malformed. */
    val imdbId: String? = null,
    val tvdbId: String? = null,
    /** The title's runtime in minutes when read off its own page (`movie/{id}` or `tv/{id}`), else null. */
    val runtimeMin: Int? = null,
    /** [GenreBook] bits, 0 when the provider said nothing. */
    val genreMask: Long = 0,
    /** A show's season names by number, as its own page lists them ([SeasonNames]); search answers have none. */
    val seasonNames: Map<Int, String> = emptyMap(),
    /** The day it came out (a show's premiere), as days since 1970; the answer's [year] is its year. */
    val released: Int? = null,
    /** A show's seasons by number with the day each began, from its own page. */
    val seasonDays: Map<Int, Int> = emptyMap(),
    /** The newest aired episode, as a show's own page says. */
    val lastAired: MetaAiring? = null,
)

private fun enc(text: String): String = formEncode(text)

/** The objects in [list], skipping anything that is not one. */
private fun objects(list: JSONArray?): List<JSONObject> =
    if (list == null) emptyList() else (0 until list.length()).mapNotNull { list.optJSONObject(it) }

private fun texts(list: JSONArray?): List<String> =
    if (list == null) emptyList() else (0 until list.length()).map { list.optString(it) }

/** TMDB's `genre_ids` of a search reply, or the `genres` objects of a title's own page. */
private fun tmdbGenres(json: JSONObject): Long {
    val ids = json.optJSONArray("genre_ids")
    return GenreBook.ofTmdb(
        if (ids != null) (0 until ids.length()).map { ids.optInt(it) }
        else objects(json.optJSONArray("genres")).map { it.optInt("id") },
    )
}

private fun yearOf(date: String?): Int? = date?.take(4)?.toIntOrNull()?.takeIf { it > 1800 }

/** Reads [response] through [read], with the statuses every provider shares sorted first. */
private inline fun <T> sort(response: HttpResponse, defaultWaitMs: Long, read: (JSONObject) -> T): MetaReply<T> =
    when (response.code) {
        in 200..299 -> runCatching { MetaReply.Ok(read(JSONObject(response.text))) }.getOrElse { MetaReply.Failed(response.code) }
        401, 403 -> if (isTmdbRefusal(response)) MetaReply.Refused else MetaReply.Failed(response.code)
        429 -> MetaReply.Throttled(retryAfter(response) ?: defaultWaitMs)
        else -> MetaReply.Failed(response.code)
    }

/**
 * Whether [response] is TMDB itself turning the key down: a 401 or 403 whose body is TMDB's JSON
 * error with `success:false` and `status_code` 7 (invalid key), 10 (suspended key) or 3 (no
 * permission). A carrier's or an office filter's block page (HTML, an empty body, cut-off JSON,
 * any other JSON) is not, so it is a [MetaReply.Failed] and nothing is stored.
 */
internal fun isTmdbRefusal(response: HttpResponse): Boolean {
    if (response.code != 401 && response.code != 403) return false
    val json = runCatching { JSONObject(response.text) }.getOrNull() ?: return false
    if (!json.has("success") || json.optBoolean("success", true)) return false
    return json.optInt("status_code", -1) in TMDB_REFUSAL_CODES
}

private val TMDB_REFUSAL_CODES = setOf(3, 7, 10)

/** Retry-After in seconds, or AniList's X-RateLimit-Reset as an epoch second. */
private fun retryAfter(response: HttpResponse): Long? {
    response.header("retry-after")?.trim()?.toLongOrNull()?.let { return (it * 1000).coerceIn(1_000, 600_000) }
    return null
}

/** Sends, and turns a failure to connect into [MetaReply.Failed] with code 0. */
private suspend fun <T> call(http: HttpTransport, request: HttpRequest, waitMs: Long, read: (JSONObject) -> T): MetaReply<T> {
    val response = try {
        http.send(request)
    } catch (e: IOException) {
        return MetaReply.Failed(0)
    }
    return sort(response, waitMs, read)
}

/**
 * TMDB's API, version 3: search a film or a show, then read it (and an episode) in the UI
 * language. https://developer.themoviedb.org/reference. The key travels as `api_key`; a v4 read
 * token (a long JWT) goes as a bearer header instead, so either kind works in Settings.
 */
class TmdbApi(
    private val http: HttpTransport,
    private val limiter: RateLimiter,
    private val userAgent: String,
) {
    suspend fun searchMovie(key: String, query: String, year: Int?, language: String): MetaReply<List<MetaCandidate>> =
        get(key, "search/movie", "query=${enc(query)}&include_adult=false&language=$language" + (year?.let { "&year=$it" } ?: "")) { json ->
            results(json) { movieCandidate(it) }
        }

    suspend fun searchTv(key: String, query: String, year: Int?, language: String): MetaReply<List<MetaCandidate>> =
        get(key, "search/tv", "query=${enc(query)}&include_adult=false&language=$language" + (year?.let { "&first_air_date_year=$it" } ?: "")) { json ->
            results(json) { tvCandidate(it) }
        }

    suspend fun movie(key: String, id: String, language: String): MetaReply<MetaCandidate> =
        get(key, "movie/$id", "language=$language") { movieCandidate(it) }

    suspend fun tv(key: String, id: String, language: String): MetaReply<MetaCandidate> =
        get(key, "tv/$id", "language=$language") { tvCandidate(it) }

    /**
     * The film or show an IMDb id (`tt0111161`) names, through TMDB's `find`: one call. Null when
     * TMDB knows no such id. A film wins where an id somehow names both.
     */
    suspend fun findByImdb(key: String, imdbId: String): MetaReply<TmdbFound?> =
        get(key, "find/$imdbId", "external_source=imdb_id") { json ->
            val film = objects(json.optJSONArray("movie_results")).firstNotNullOfOrNull { it.optInt("id").takeIf { id -> id > 0 } }
            val show = objects(json.optJSONArray("tv_results")).firstNotNullOfOrNull { it.optInt("id").takeIf { id -> id > 0 } }
            when {
                film != null -> TmdbFound(film.toString(), film = true)
                show != null -> TmdbFound(show.toString(), film = false)
                else -> null
            }
        }

    /** The show a TheTVDB number names, through TMDB's `find`: one call. Null when TMDB knows none. */
    suspend fun findByTvdb(key: String, tvdbId: String): MetaReply<TmdbFound?> =
        get(key, "find/$tvdbId", "external_source=tvdb_id") { json ->
            objects(json.optJSONArray("tv_results")).firstNotNullOfOrNull { it.optInt("id").takeIf { id -> id > 0 } }
                ?.let { TmdbFound(it.toString(), film = false) }
        }

    /**
     * A film or show in [language] with its posters in [imageLanguages] appended (ISO 639-1
     * codes, `null` for posters with no words), for [MetaRules.poster] to choose from.
     */
    suspend fun localized(key: String, film: Boolean, id: String, language: String, imageLanguages: List<String>): MetaReply<Pair<MetaCandidate, List<MetaPoster>>> =
        get(key, if (film) "movie/$id" else "tv/$id", "language=$language&append_to_response=images,external_ids&include_image_language=${imageLanguages.joinToString(",")}") { json ->
            val candidate = if (film) movieCandidate(json) else tvCandidate(json)
            val posters = objects(json.optJSONObject("images")?.optJSONArray("posters")).mapNotNull { p ->
                val path = p.optString("file_path").takeIf { it.startsWith("/") } ?: return@mapNotNull null
                val width = p.optInt("width")
                val height = p.optInt("height")
                MetaPoster(
                    path = path,
                    language = if (p.isNull("iso_639_1")) null else p.optString("iso_639_1").ifBlank { null },
                    aspect = p.optDouble("aspect_ratio", 0.0).takeIf { it > 0 } ?: if (height > 0) width.toDouble() / height else 0.0,
                    width = width,
                    voteAverage = p.optDouble("vote_average", 0.0),
                    voteCount = p.optInt("vote_count"),
                    country = if (p.isNull("iso_3166_1")) null else p.optString("iso_3166_1").ifBlank { null },
                )
            }
            candidate to posters
        }

    /** A film's or show's title logos in [imageLanguages] (ISO 639-1, `null` for none; none listed asks for every language), for [MetaRules.logo]. */
    suspend fun logos(key: String, film: Boolean, id: String, imageLanguages: List<String>): MetaReply<List<MetaPoster>> =
        get(key, if (film) "movie/$id/images" else "tv/$id/images", if (imageLanguages.isEmpty()) "" else "include_image_language=${imageLanguages.joinToString(",")}") { json ->
            objects(json.optJSONArray("logos")).mapNotNull { p ->
                val path = p.optString("file_path").takeIf { it.startsWith("/") } ?: return@mapNotNull null
                val width = p.optInt("width")
                val height = p.optInt("height")
                MetaPoster(
                    path = path,
                    language = if (p.isNull("iso_639_1")) null else p.optString("iso_639_1").ifBlank { null },
                    aspect = p.optDouble("aspect_ratio", 0.0).takeIf { it > 0 } ?: if (height > 0) width.toDouble() / height else 0.0,
                    width = width,
                    voteAverage = p.optDouble("vote_average", 0.0),
                    voteCount = p.optInt("vote_count"),
                    country = if (p.isNull("iso_3166_1")) null else p.optString("iso_3166_1").ifBlank { null },
                )
            }
        }

    /** The other titles TMDB lists for a film (`titles`) or show (`results`), capped at [MAX_ALT_TITLES]. */
    suspend fun alternativeTitles(key: String, film: Boolean, id: String): MetaReply<List<String>> =
        get(key, if (film) "movie/${enc(id)}/alternative_titles" else "tv/${enc(id)}/alternative_titles", "") { json ->
            readAlternativeTitles(json)
        }

    /** [logo]'s address at the size the carousel draws it. */
    fun logoUrl(logo: MetaPoster): String = "$IMAGES/$LOGO_SIZE${logo.path}"

    /** [poster]'s address at the size a tile draws. */
    fun posterUrl(poster: MetaPoster): String = "$IMAGES/$POSTER_SIZE${poster.path}"

    suspend fun episode(key: String, id: String, season: Int, number: Int, language: String): MetaReply<MetaEpisode> =
        get(key, "tv/$id/season/$season/episode/$number", "language=$language") { json ->
            MetaEpisode(
                season = season,
                number = number,
                name = json.optString("name"),
                overview = json.optString("overview"),
                stillUrl = image(json, "still_path", STILL_SIZE),
                airDate = json.optString("air_date").ifBlank { null },
            )
        }

    /** Every episode of one season, in order, with its name, picture, air date and length. */
    suspend fun season(key: String, id: String, season: Int, language: String): MetaReply<List<MetaEpisode>> =
        get(key, "tv/$id/season/$season", "language=$language") { json -> seasonEpisodes(season, json) }

    private fun seasonEpisodes(season: Int, json: JSONObject): List<MetaEpisode> =
        objects(json.optJSONArray("episodes")).mapNotNull { e ->
            val number = e.optInt("episode_number").takeIf { it > 0 } ?: return@mapNotNull null
            MetaEpisode(
                season = season,
                number = number,
                name = e.optString("name"),
                overview = e.optString("overview"),
                stillUrl = image(e, "still_path", STILL_SIZE),
                airDate = e.optString("air_date").ifBlank { null },
                runtimeMin = e.optInt("runtime").takeIf { it > 0 },
            )
        }.sortedBy { it.number }

    /**
     * A show's seasons (each with its episode count) and the episode groups it has, in one call
     * (T11): the groups' list is appended to the show's own page. Specials are left in; the guide
     * counts only the numbered seasons.
     */
    suspend fun showGuide(key: String, id: String, language: String): MetaReply<TmdbShowGuide> =
        get(key, "tv/$id", "language=$language&append_to_response=episode_groups") { json ->
            val seasons = objects(json.optJSONArray("seasons")).mapNotNull { s ->
                MetaSeason(
                    number = s.optInt("season_number", -1).takeIf { it >= 0 } ?: return@mapNotNull null,
                    episodeCount = s.optInt("episode_count").coerceAtLeast(0),
                    airDate = s.optString("air_date").ifBlank { null },
                )
            }
            TmdbShowGuide(seasons, episodeGroups(json))
        }

    /** The `episode_groups` appended to a show's page: the groups with an id, the rest skipped. */
    private fun episodeGroups(json: JSONObject): List<TmdbEpisodeGroup> =
        objects(json.optJSONObject("episode_groups")?.optJSONArray("results")).asSequence().mapNotNull { g ->
            TmdbEpisodeGroup(
                id = g.optString("id").trim().takeIf { it.isNotBlank() && it.length <= MAX_GROUP_ID } ?: return@mapNotNull null,
                type = g.optInt("type"),
                episodeCount = g.optInt("episode_count"),
                name = g.optString("name").trim().take(MAX_GROUP_NAME),
                groupCount = g.optInt("group_count"),
            )
        }.take(MAX_GROUPS).toList()

    /**
     * One episode group (the "Absolute order" one): its groups in order, each with its episodes,
     * every episode with the season and episode number TMDB files it under.
     */
    suspend fun episodeGroup(key: String, groupId: String, language: String): MetaReply<List<AnimeEpisodes.GroupEpisode>> =
        get(key, "tv/episode_group/${enc(groupId)}", "language=$language") { json ->
            objects(json.optJSONArray("groups")).flatMapIndexed { gi, group ->
                val groupOrder = group.optInt("order", gi)
                objects(group.optJSONArray("episodes")).mapIndexedNotNull { ei, e ->
                    val season = e.optInt("season_number", -1).takeIf { it >= 0 } ?: return@mapIndexedNotNull null
                    val episode = e.optInt("episode_number").takeIf { it > 0 } ?: return@mapIndexedNotNull null
                    AnimeEpisodes.GroupEpisode(
                        groupOrder = groupOrder,
                        order = e.optInt("order", ei),
                        season = season,
                        episode = episode,
                        piece = AnimeEpisodes.Piece(
                            absolute = 0,
                            name = e.optString("name"),
                            overview = e.optString("overview"),
                            stillUrl = image(e, "still_path", STILL_SIZE),
                            airDate = e.optString("air_date").ifBlank { null },
                            runtimeMin = e.optInt("runtime").takeIf { it > 0 },
                        ),
                    )
                }
            }
        }

    /**
     * Several seasons' episodes in one call: their pages are appended to the show's own, up to
     * [APPEND_LIMIT] of them (TMDB's cap), so 21 seasons cost two calls and not 21.
     */
    suspend fun seasons(key: String, id: String, numbers: List<Int>, language: String): MetaReply<Map<Int, List<MetaEpisode>>> {
        val wanted = numbers.distinct().take(APPEND_LIMIT)
        return get(key, "tv/$id", "language=$language&append_to_response=" + wanted.joinToString(",") { "season/$it" }) { json ->
            wanted.associateWith { n -> json.optJSONObject("season/$n")?.let { seasonEpisodes(n, it) }.orEmpty() }
        }
    }

    /**
     * The detail page's extras in one call: [MetaExtras] from the title's own page with its credits,
     * videos, age ratings and recommendations appended (and similar titles, for when nobody has
     * recommended any). Videos in the UI language and English, and those with no language.
     */
    suspend fun extras(key: String, film: Boolean, id: String, language: String, region: String): MetaReply<MetaExtras> =
        when (val reply = extrasAndGroups(key, film, id, language, region)) {
            is MetaReply.Ok -> MetaReply.Ok(reply.value.extras)
            MetaReply.Refused -> MetaReply.Refused
            is MetaReply.Throttled -> reply
            is MetaReply.Failed -> reply
        }

    /**
     * [extras], and for a show its episode groups, appended to the same call: a show TMDB lists as
     * one season may split it in a group ([SeasonSplit]), and this says so without a second call.
     */
    suspend fun extrasAndGroups(key: String, film: Boolean, id: String, language: String, region: String): MetaReply<TmdbExtras> {
        val append = if (film) {
            "credits,videos,release_dates,recommendations,similar"
        } else {
            "aggregate_credits,videos,content_ratings,recommendations,similar,external_ids,episode_groups"
        }
        val ui = language.substringBefore('-').lowercase()
        val videoLanguages = listOf(ui, "en", "null").distinct().joinToString(",")
        return get(key, if (film) "movie/$id" else "tv/$id", "language=$language&include_video_language=$videoLanguages&append_to_response=$append") { json ->
            TmdbExtras(tmdbExtras(json, film, language, region), if (film) emptyList() else episodeGroups(json))
        }
    }

    private fun tmdbExtras(json: JSONObject, film: Boolean, language: String, region: String): MetaExtras {
        val genres = objects(json.optJSONArray("genres")).map { it.optString("name") }.filter { it.isNotBlank() }
        val runtime = if (film) {
            json.optInt("runtime").takeIf { it > 0 }
        } else {
            val usual = json.optJSONArray("episode_run_time")?.let { list -> (0 until list.length()).map { list.optInt(it) }.firstOrNull { it > 0 } }
            usual ?: json.optJSONObject("last_episode_to_air")?.optInt("runtime")?.takeIf { it > 0 }
        }
        val certification = if (film) {
            val byRegion = objects(json.optJSONObject("release_dates")?.optJSONArray("results")).associate { r ->
                r.optString("iso_3166_1") to objects(r.optJSONArray("release_dates")).map { it.optString("certification").trim() to it.optInt("type") }
            }
            MetaRules.certification(MetaRules.filmCertifications(byRegion), region)
        } else {
            val byRegion = objects(json.optJSONObject("content_ratings")?.optJSONArray("results")).associate { it.optString("iso_3166_1") to it.optString("rating").trim() }
            MetaRules.certification(byRegion, region)
        }
        val credits = json.optJSONObject(if (film) "credits" else "aggregate_credits")
        val cast = objects(credits?.optJSONArray("cast"))
            .sortedBy { if (film) it.optInt("order", Int.MAX_VALUE) else -it.optInt("total_episode_count") }
            .take(MetaRules.CAST_LIMIT)
            .map { person ->
                val role = if (film) {
                    person.optString("character")
                } else {
                    objects(person.optJSONArray("roles")).maxByOrNull { it.optInt("episode_count") }?.optString("character").orEmpty()
                }
                MetaPerson(person.optString("name"), role.trim(), image(person, "profile_path", PROFILE_SIZE))
            }
            .filter { it.name.isNotBlank() }
        val directors = if (film) {
            objects(credits?.optJSONArray("crew")).filter { it.optString("job") == "Director" }.map { it.optString("name") }.filter { it.isNotBlank() }.distinct().take(3)
        } else {
            emptyList()
        }
        val creators = if (film) emptyList() else objects(json.optJSONArray("created_by")).map { it.optString("name") }.filter { it.isNotBlank() }.take(3)
        val videos = objects(json.optJSONObject("videos")?.optJSONArray("results")).map {
            MetaVideo(
                site = it.optString("site"),
                key = it.optString("key"),
                type = it.optString("type"),
                official = it.optBoolean("official"),
                language = it.optString("iso_639_1"),
                published = it.optString("published_at"),
            )
        }
        fun refs(name: String) = objects(json.optJSONObject(name)?.optJSONArray("results")).mapNotNull { r ->
            val id = r.opt("id")?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            MetaRef(MetaProvider.Tmdb, if (film) MetaKind.Film else MetaKind.Show, id, r.optString(if (film) "title" else "name"))
        }
        val similar = refs("recommendations").ifEmpty { refs("similar") }.take(MetaRules.SIMILAR_LIMIT)
        // Season 0 is TMDB's specials, which no release names as a season.
        val seasonList = if (film) {
            emptyList()
        } else {
            objects(json.optJSONArray("seasons")).map {
                MetaSeason(it.optInt("season_number"), it.optInt("episode_count"), it.optString("air_date").ifBlank { null })
            }.filter { it.number > 0 }.sortedBy { it.number }
        }
        val next = json.optJSONObject("next_episode_to_air")?.let {
            MetaAiring(it.optInt("season_number"), it.optInt("episode_number"), it.optString("air_date"), it.optString("name"))
        }?.takeIf { !film && it.airDate.isNotBlank() && it.season > 0 }
        val rating = MetaRules.rating(json.optDouble("vote_average", 0.0), json.optInt("vote_count"))
        return MetaExtras(
            genres = GenreBook.words(genres),
            runtimeMin = runtime,
            seasons = if (film) null else json.optInt("number_of_seasons").takeIf { it > 0 },
            rating = rating,
            scores = listOfNotNull(rating?.let { MetaScore(ScoreSource.Tmdb, it) }),
            certification = certification,
            directors = directors,
            creators = creators,
            cast = cast,
            trailer = MetaRules.trailer(videos, language),
            similar = similar,
            seasonList = seasonList,
            nextEpisode = next,
            ended = !film && json.optString("status") in setOf("Ended", "Canceled"),
            // A film carries its IMDb id itself; a show's comes in `external_ids`, with TheTVDB's.
            imdbId = (json.optJSONObject("external_ids")?.optString("imdb_id") ?: json.optString("imdb_id"))
                ?.takeIf { it.startsWith("tt") },
            tvdbId = json.optJSONObject("external_ids")?.optInt("tvdb_id")?.takeIf { it > 0 }?.toString(),
        )
    }

    /**
     * Where a film or show can be streamed, rented or bought in [region] (HX41): TMDB's
     * `watch/providers`, data from JustWatch, read by [WatchOfferRules]. One call, names only.
     */
    suspend fun watchProviders(key: String, film: Boolean, id: String, region: String): MetaReply<WatchOffers> =
        get(key, if (film) "movie/${enc(id)}/watch/providers" else "tv/${enc(id)}/watch/providers", "") { json ->
            WatchOfferRules.read(json, region)
        }

    private suspend fun <T> get(key: String, path: String, params: String, read: (JSONObject) -> T): MetaReply<T> {
        limiter.acquire()
        val bearer = key.length > 40
        val url = "$BASE/$path?$params" + if (bearer) "" else "&api_key=${enc(key)}"
        val headers = buildMap {
            put("Accept", "application/json")
            put("User-Agent", userAgent)
            if (bearer) put("Authorization", "Bearer $key")
        }
        return call(http, HttpRequest("GET", url, headers), DEFAULT_WAIT_MS, read)
    }

    private fun results(json: JSONObject, each: (JSONObject) -> MetaCandidate): List<MetaCandidate> {
        val list = json.optJSONArray("results") ?: JSONArray()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it)?.let(each) }
    }

    private fun movieCandidate(it: JSONObject) = MetaCandidate(
        id = it.get("id").toString(),
        names = listOf(it.optString("title"), it.optString("original_title")),
        year = yearOf(it.optString("release_date")),
        released = releaseDay(it.optString("release_date")),
        overview = it.optString("overview"),
        posterUrl = image(it, "poster_path", POSTER_SIZE),
        backdropUrl = image(it, "backdrop_path", BACKDROP_SIZE),
        originalLanguage = it.optString("original_language"),
        runtimeMin = it.optInt("runtime").takeIf { r -> r > 0 },
        imdbId = it.optString("imdb_id").takeIf { id -> id.startsWith("tt") },
        genreMask = tmdbGenres(it),
    )

    private fun tvCandidate(it: JSONObject): MetaCandidate {
        val usual = it.optJSONArray("episode_run_time")?.let { list -> (0 until list.length()).map { i -> list.optInt(i) }.firstOrNull { r -> r > 0 } }
        val runtime = usual ?: it.optJSONObject("last_episode_to_air")?.optInt("runtime")?.takeIf { r -> r > 0 }
        return MetaCandidate(
            id = it.get("id").toString(),
            names = listOf(it.optString("name"), it.optString("original_name")),
            year = yearOf(it.optString("first_air_date")),
            released = releaseDay(it.optString("first_air_date")),
            seasonDays = objects(it.optJSONArray("seasons")).take(SeasonNames.MAX_SEASON)
                .mapNotNull { season ->
                    val number = season.optInt("season_number", -1).takeIf { n -> n in 0..SeasonNames.MAX_SEASON }
                    val day = releaseDay(season.optString("air_date"))
                    if (number != null && day != null) number to day else null
                }
                .toMap(),
            lastAired = it.optJSONObject("last_episode_to_air")?.let { last ->
                MetaAiring(last.optInt("season_number"), last.optInt("episode_number"), last.optString("air_date"))
            }?.takeIf { last -> last.season > 0 && last.episode > 0 && releaseDay(last.airDate) != null },
            overview = it.optString("overview"),
            posterUrl = image(it, "poster_path", POSTER_SIZE),
            backdropUrl = image(it, "backdrop_path", BACKDROP_SIZE),
            originalLanguage = it.optString("original_language"),
            runtimeMin = runtime,
            imdbId = it.optJSONObject("external_ids")?.optString("imdb_id")?.takeIf { id -> id.startsWith("tt") },
            genreMask = tmdbGenres(it),
            seasonNames = objects(it.optJSONArray("seasons")).take(SeasonNames.MAX_SEASON)
                .associate { season -> season.optInt("season_number", -1) to season.optString("name").take(SeasonNames.MAX_NAME) }
                .filterKeys { number -> number >= 0 },
        )
    }

    private fun image(json: JSONObject, field: String, size: String): String? =
        json.optString(field).takeIf { it.startsWith("/") }?.let { "$IMAGES/$size$it" }

    companion object {
        const val BASE = "https://api.themoviedb.org/3"
        const val IMAGES = "https://image.tmdb.org/t/p"
        const val API_HOST = "api.themoviedb.org"
        const val IMAGE_HOST = "image.tmdb.org"

        /**
         * TMPlayer's own way to TMDB, for a network that does not let TMDB through ([TmdbRoute]): the
         * web player's server (webapp/tmdb/handler.ts), which adds its own key. Injectable through
         * [OnlineMetadata]'s `tmdbRoute`.
         */
        const val ROUTE = "https://web.tmplayer.org/tmdb"
        const val ROUTE_HOST = "web.tmplayer.org"

        /** The sizes and files the route's picture path takes (handler.ts `SIZES` and `FILE`). */
        private val ROUTE_IMAGE = Regex("""w(92|154|185|300|342|500|780|1280)/[A-Za-z0-9_-]{8,64}\.(jpg|png|webp)""")

        /**
         * [url], a direct call to TMDB's API or picture host, as the same call on the route at
         * [route]: the API's path and parameters with the key left out (the server adds its own),
         * a picture's size and file. Null for anything the route does not carry.
         */
        fun routeUrl(url: String, route: String = ROUTE): String? = when {
            url.startsWith("$BASE/") -> {
                val path = url.removePrefix("$BASE/").substringBefore('?').substringBefore('#')
                val query = url.substringAfter('?', "").substringBefore('#')
                    .split('&').filter { it.isNotEmpty() && !it.startsWith("api_key=") }.joinToString("&")
                if (path.isEmpty() || ".." in path || '%' in path) null else "$route/raw/3/$path" + if (query.isEmpty()) "" else "?$query"
            }
            url.startsWith("$IMAGES/") -> url.removePrefix("$IMAGES/").takeIf { ROUTE_IMAGE.matches(it) }?.let { "$route/img/$it" }
            else -> null
        }

        /**
         * About 40 requests a second per address is TMDB's ceiling. A screenful of titles is a
         * search and a details call apiece, so half the ceiling: a tenth of it made a Home row's
         * posters wait their turn for two seconds and more.
         */
        const val GAP_MS = 50L
        const val DEFAULT_WAIT_MS = 10_000L

        // Sizes that fit what draws them: a poster at most ~240 dp wide, a 16:9 tile ~400 px.
        const val POSTER_SIZE = "w342"
        const val BACKDROP_SIZE = "w780"
        const val STILL_SIZE = "w300"

        /** A title logo, set at most about 300 dp wide in the carousel. */
        const val LOGO_SIZE = "w500"

        /** A face in the cast row, drawn at most ~96 dp wide. */
        const val PROFILE_SIZE = "w185"

        /** How many `append_to_response` pieces TMDB takes in one call. */
        const val APPEND_LIMIT = 20

        /** More episode groups than any show has, and the longest id and name kept of one. */
        const val MAX_GROUPS = 100
        const val MAX_GROUP_ID = 64
        const val MAX_GROUP_NAME = 200
        const val MAX_ALT_TITLES = 100
        const val MAX_ALT_TITLE_LEN = 200

        fun readAlternativeTitles(json: JSONObject): List<String> =
            (objects(json.optJSONArray("titles")) + objects(json.optJSONArray("results")))
                .asSequence()
                .map { it.optString("title").trim().take(MAX_ALT_TITLE_LEN) }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(MAX_ALT_TITLES)
                .toList()
    }
}

/**
 * TVmaze: shows and episodes, no key, CC BY-SA. At least 20 calls in 10 seconds are allowed, so
 * one every half second stays inside it. https://www.tvmaze.com/api
 */
class TvMazeApi(
    private val http: HttpTransport,
    private val limiter: RateLimiter,
    private val userAgent: String,
) {
    /**
     * The best match TVmaze has for [name], or Ok(null) when it has none (a 404). Its other names
     * (`embed=akas`) join [MetaCandidate.names], each also without a trailing country tag.
     */
    suspend fun show(name: String): MetaReply<MetaCandidate?> {
        limiter.acquire()
        val request = HttpRequest("GET", "$BASE/singlesearch/shows?q=${enc(name)}&embed=akas", headers())
        val response = try {
            http.send(request)
        } catch (e: IOException) {
            return MetaReply.Failed(0)
        }
        if (response.code == 404) return MetaReply.Ok(null)
        return sort(response, DEFAULT_WAIT_MS) { json ->
            MetaCandidate(
                id = json.get("id").toString(),
                names = showNames(json),
                year = yearOf(json.optString("premiered")),
                released = releaseDay(json.optString("premiered")),
                overview = metaPlain(json.optString("summary")),
                posterUrl = json.optJSONObject("image")?.optString("medium")?.ifBlank { null },
                backdropUrl = null,
                imdbId = json.optJSONObject("externals")?.optString("imdb")?.trim()?.takeIf { IMDB_ID.matches(it) },
                tvdbId = json.optJSONObject("externals")?.optInt("thetvdb")?.takeIf { it in 1..MAX_TVDB }?.toString(),
                genreMask = GenreBook.ofNames(texts(json.optJSONArray("genres"))),
            )
        }
    }

    private fun showNames(json: JSONObject): List<String> {
        val akas = objects(json.optJSONObject("_embedded")?.optJSONArray("akas"))
            .take(MAX_AKAS)
            .map { it.optString("name").take(MAX_NAME) }
        return (listOf(json.optString("name").take(MAX_NAME)) + akas)
            .filter { it.isNotBlank() }
            .flatMap { listOf(it, withoutCountryTag(it)) }
            .distinct()
    }

    suspend fun episode(showId: String, season: Int, number: Int): MetaReply<MetaEpisode?> {
        limiter.acquire()
        val request = HttpRequest("GET", "$BASE/shows/$showId/episodebynumber?season=$season&number=$number", headers())
        val response = try {
            http.send(request)
        } catch (e: IOException) {
            return MetaReply.Failed(0)
        }
        if (response.code == 404) return MetaReply.Ok(null)
        return sort(response, DEFAULT_WAIT_MS) { json ->
            MetaEpisode(
                season = season,
                number = number,
                name = json.optString("name"),
                overview = metaPlain(json.optString("summary")),
                stillUrl = json.optJSONObject("image")?.optString("medium")?.ifBlank { null },
                airDate = json.optString("airdate").ifBlank { null },
            )
        }
    }

    /** Every episode of the show, all seasons, in airing order. */
    suspend fun episodes(showId: String): MetaReply<List<MetaEpisode>> {
        limiter.acquire()
        val request = HttpRequest("GET", "$BASE/shows/$showId/episodes", headers())
        val response = try {
            http.send(request)
        } catch (e: IOException) {
            return MetaReply.Failed(0)
        }
        if (response.code == 404) return MetaReply.Ok(emptyList())
        if (response.code !in 200..299) return sort(response, DEFAULT_WAIT_MS) { emptyList() }
        return runCatching {
            val list = JSONArray(response.text)
            MetaReply.Ok(
                objects(list).mapNotNull { e ->
                    val season = e.optInt("season").takeIf { it > 0 } ?: return@mapNotNull null
                    val number = e.optInt("number").takeIf { it > 0 } ?: return@mapNotNull null
                    MetaEpisode(
                        season = season,
                        number = number,
                        name = e.optString("name"),
                        overview = metaPlain(e.optString("summary")),
                        stillUrl = e.optJSONObject("image")?.optString("medium")?.ifBlank { null },
                        airDate = e.optString("airdate").ifBlank { null },
                        runtimeMin = e.optInt("runtime").takeIf { it > 0 },
                    )
                },
            )
        }.getOrElse { MetaReply.Failed(response.code) }
    }

    /** The show's genres, episode length, cast, seasons and next episode, in one call. */
    suspend fun extras(showId: String): MetaReply<MetaExtras> {
        limiter.acquire()
        // `embed[]` written out, since a bracket is not allowed bare in a URL.
        val request = HttpRequest("GET", "$BASE/shows/$showId?embed%5B%5D=cast&embed%5B%5D=seasons&embed%5B%5D=nextepisode", headers())
        return call(http, request, DEFAULT_WAIT_MS) { json ->
            val genres = json.optJSONArray("genres")?.let { list -> (0 until list.length()).map { list.optString(it) } }.orEmpty().filter { it.isNotBlank() }
            val cast = objects(json.optJSONObject("_embedded")?.optJSONArray("cast")).take(MetaRules.CAST_LIMIT).mapNotNull { entry ->
                val person = entry.optJSONObject("person") ?: return@mapNotNull null
                MetaPerson(
                    name = person.optString("name"),
                    role = entry.optJSONObject("character")?.optString("name").orEmpty(),
                    photoUrl = person.optJSONObject("image")?.optString("medium")?.ifBlank { null },
                ).takeIf { it.name.isNotBlank() }
            }
            val embedded = json.optJSONObject("_embedded")
            val seasonList = objects(embedded?.optJSONArray("seasons")).map {
                MetaSeason(it.optInt("number"), it.optInt("episodeOrder"), it.optString("premiereDate").ifBlank { null })
            }.filter { it.number > 0 }.sortedBy { it.number }
            val next = embedded?.optJSONObject("nextepisode")?.let {
                MetaAiring(it.optInt("season"), it.optInt("number"), it.optString("airdate"), it.optString("name"))
            }?.takeIf { it.airDate.isNotBlank() && it.season > 0 }
            // TVmaze gives the average alone, no count of votes. [MetaExtras.rating] stays empty for
            // that (one vote of ten is not a 10.0), but the scores row names its source, so the
            // average is listed there as TVmaze's whenever it gives one.
            val average = json.optJSONObject("rating")?.optDouble("average", 0.0)?.takeIf { !it.isNaN() } ?: 0.0
            val tvmazeScore = if (average > 0.0) MetaRules.rating(average, MetaRules.MIN_VOTES) else null
            MetaExtras(
                genres = GenreBook.words(genres),
                runtimeMin = json.optInt("runtime").takeIf { it > 0 } ?: json.optInt("averageRuntime").takeIf { it > 0 },
                scores = listOfNotNull(tvmazeScore?.let { MetaScore(ScoreSource.TvMaze, it) }),
                seasons = seasonList.size.takeIf { it > 0 },
                cast = cast,
                seasonList = seasonList,
                nextEpisode = next,
                ended = json.optString("status") == "Ended",
                imdbId = json.optJSONObject("externals")?.optString("imdb")?.takeIf { it.startsWith("tt") },
                tvdbId = json.optJSONObject("externals")?.optInt("thetvdb")?.takeIf { it > 0 }?.toString(),
            )
        }
    }

    private fun headers() = mapOf("Accept" to "application/json", "User-Agent" to userAgent)

    companion object {
        const val BASE = "https://api.tvmaze.com"
        const val GAP_MS = 500L

        /** More other names than any show has, and the longest one kept. */
        const val MAX_AKAS = 100
        const val MAX_NAME = 200
        private const val MAX_TVDB = 999_999_999
        private val IMDB_ID = Regex("tt\\d{5,10}")

        private val PAREN_TAG = Regex("""^(.*\S)\s*\((?:US|UK|AU|CA|NZ|IN)\)$""")
        private val BARE_TAG = Regex("""^(.*\S)\s+(?:US|UK|AU|CA|NZ|IN)$""")
        private const val BARE_TAG_MIN_WORDS = 3

        /**
         * "Shameless (US)" is "Shameless"; a bare tag goes only from a name that keeps three words
         * ("Skins Original Cast UK"), so "This Is Us", "Shameless US" and "US" stay as they are.
         */
        internal fun withoutCountryTag(name: String): String {
            val text = name.trim()
            PAREN_TAG.matchEntire(text)?.groupValues?.get(1)?.trim()?.ifBlank { null }?.let { return it }
            BARE_TAG.matchEntire(text)?.groupValues?.get(1)?.trim()
                ?.takeIf { head -> head.split(' ').count { it.isNotBlank() } >= BARE_TAG_MIN_WORDS }?.let { return it }
            return name
        }
        const val DEFAULT_WAIT_MS = 10_000L
    }
}

/**
 * OMDb, for the scores TMDB, TVmaze and AniList do not carry: IMDb's, Rotten Tomatoes' critics
 * and Metacritic's, asked by IMDb id. A free key allows 1,000 requests a day; its data is
 * CC BY-NC 4.0. https://www.omdbapi.com
 *
 * With no key of the viewer's own the scores come from TMPlayer's web proxy ([proxyUrl], which
 * holds the build's key server side and caches each title): `<proxyUrl>/<imdbId>` answers the
 * same slim JSON, 429 for a spent day ([SPENT]), 503 or 502 for anything else ([MetaReply.Failed],
 * never [MetaReply.Refused], so a proxy outage cannot turn a viewer's key off).
 *
 * [MetaReply.Refused] means the key was refused (`"Error":"Invalid API key!"`); a spent day
 * (`"Error":"Request limit reached!"`, with a 401 or a 200) is [MetaReply.Throttled] with
 * [SPENT], which waits for the next UTC day; a title OMDb does not know is an empty list.
 */
class OmdbApi(
    private val http: HttpTransport,
    private val limiter: RateLimiter,
    private val userAgent: String,
    /** The web proxy's route, without the id; blank has no proxy, so a blank key asks nothing. */
    private val proxyUrl: String = "",
) {
    suspend fun scores(key: String, imdbId: String): MetaReply<List<MetaScore>> = ask(key, imdbId, ::read) { emptyList() }

    /** IMDb's poster for [imdbId] (OMDb's `Poster`), or null when OMDb lists none ("N/A") or an address that is not https. */
    suspend fun poster(key: String, imdbId: String): MetaReply<String?> = ask(key, imdbId, ::readPoster) { null }

    private suspend fun <T> ask(key: String, imdbId: String, reader: (JSONObject) -> MetaReply<T>, empty: () -> T): MetaReply<T> {
        if (key.isBlank()) return viaProxy(imdbId, reader)
        limiter.acquire()
        val url = "$BASE/?i=${enc(imdbId)}&apikey=${enc(key)}"
        val request = HttpRequest("GET", url, mapOf("Accept" to "application/json", "User-Agent" to userAgent))
        val response = try {
            http.send(request)
        } catch (e: IOException) {
            return MetaReply.Failed(0)
        }
        // OMDb answers a refused or spent key with a 401 and its reason in the body.
        val json = runCatching { JSONObject(response.text) }.getOrNull()
        if (json != null && (response.code in 200..299 || json.has("Error"))) return reader(json)
        if (response.code !in 200..299) return sort(response, DEFAULT_WAIT_MS) { empty() }
        return MetaReply.Failed(response.code)
    }

    private suspend fun <T> viaProxy(imdbId: String, reader: (JSONObject) -> MetaReply<T>): MetaReply<T> {
        if (proxyUrl.isBlank()) return MetaReply.Failed(0)
        limiter.acquire()
        val request = HttpRequest("GET", "${proxyUrl.trimEnd('/')}/${enc(imdbId)}", mapOf("Accept" to "application/json", "User-Agent" to userAgent))
        val response = try {
            http.send(request)
        } catch (e: IOException) {
            return MetaReply.Failed(0)
        }
        return when (response.code) {
            // The proxy's own spent day; its Retry-After is the time to midnight UTC, which SPENT already means.
            429 -> MetaReply.Throttled(SPENT)
            in 200..299 -> runCatching { reader(JSONObject(response.text)) }.getOrElse { MetaReply.Failed(response.code) }
                // A key problem on the proxy side is the proxy's, never the viewer's refused key.
                .let { if (it === MetaReply.Refused) MetaReply.Failed(response.code) else it }
            else -> MetaReply.Failed(response.code)
        }
    }

    companion object {
        const val BASE = "https://www.omdbapi.com"
        /** The web proxy's route in a release build; the id goes after it. */
        const val PROXY_URL = "https://web.tmplayer.org/tmdb/omdb"
        /** OMDb publishes no rate, only the daily allowance; a small gap keeps a burst polite. */
        const val GAP_MS = 200L
        const val DEFAULT_WAIT_MS = 60_000L

        /** The wait in a [MetaReply.Throttled] that means the day's requests are spent: until the next UTC day. */
        const val SPENT = Long.MAX_VALUE

        /** The scores in one OMDb answer, in [ScoreSource] order. */
        fun read(json: JSONObject): MetaReply<List<MetaScore>> {
            if (json.optString("Response").equals("False", ignoreCase = true)) {
                val error = json.optString("Error").lowercase()
                return when {
                    "limit" in error -> MetaReply.Throttled(SPENT)
                    "api key" in error || "no api" in error -> MetaReply.Refused
                    else -> MetaReply.Ok(emptyList())
                }
            }
            val scores = ArrayList<MetaScore>()
            val votes = number(json.optString("imdbVotes"))?.toInt() ?: 0
            number(json.optString("imdbRating"))?.let { MetaRules.rating(it, votes) }
                ?.let { scores += MetaScore(ScoreSource.Imdb, it) }
            val ratings = objects(json.optJSONArray("Ratings"))
            fun rating(source: String) = ratings.firstOrNull { it.optString("Source") == source }?.optString("Value")
            rating("Rotten Tomatoes")?.substringBefore('%')?.let(::number)?.takeIf { it in 0.0..100.0 }
                ?.let { scores += MetaScore(ScoreSource.RottenTomatoes, it) }
            (rating("Metacritic")?.substringBefore('/') ?: json.optString("Metascore")).let(::number)
                ?.takeIf { it in 0.0..100.0 }
                ?.let { scores += MetaScore(ScoreSource.Metacritic, it) }
            return MetaReply.Ok(scores.filter { it.value > 0.0 }.sortedBy { it.source.ordinal })
        }

        /** The `Poster` of one OMDb answer: an https address, else null. */
        fun readPoster(json: JSONObject): MetaReply<String?> {
            if (json.optString("Response").equals("False", ignoreCase = true)) {
                return when (val r = read(json)) {
                    is MetaReply.Ok -> MetaReply.Ok(null)
                    is MetaReply.Throttled -> r
                    MetaReply.Refused -> MetaReply.Refused
                    is MetaReply.Failed -> r
                }
            }
            val url = json.optString("Poster").trim()
            return MetaReply.Ok(url.takeIf { it.startsWith("https://") && it.length <= 512 })
        }

        /** "8.5", "1,234,567" or "92" as a number; "N/A", blank or anything else as null. */
        private fun number(text: String?): Double? =
            text?.trim()?.replace(",", "")?.toDoubleOrNull()?.takeIf { !it.isNaN() }
    }
}

/**
 * Wikidata, for Rotten Tomatoes' and Metacritic's scores without a key: the title is found by its
 * IMDb id (P345) on the Wikidata Query Service, and its review scores (P444) read where they were
 * given by Rotten Tomatoes (Q105584) or Metacritic (Q150248). Its data is CC0. Wikidata has no
 * IMDb rating. Wikimedia asks for a User-Agent that names the app and how to reach it; a browser
 * cannot set one, so it goes as Api-User-Agent too, which the service allows across origins.
 * https://www.wikidata.org/wiki/Wikidata:SPARQL_query_service
 */
class WikidataApi(
    private val http: HttpTransport,
    private val limiter: RateLimiter,
    private val userAgent: String,
) {
    data class Answer(val scores: List<MetaScore>, val logoUrl: String? = null)

    suspend fun lookup(imdbId: String): MetaReply<Answer> {
        if (!IMDB_ID.matches(imdbId)) return MetaReply.Ok(Answer(emptyList()))
        limiter.acquire()
        val url = "$BASE?format=json&query=${enc(query(imdbId))}"
        val headers = mapOf(
            "Accept" to "application/sparql-results+json",
            "User-Agent" to userAgent,
            "Api-User-Agent" to userAgent,
        )
        return call(http, HttpRequest("GET", url, headers), DEFAULT_WAIT_MS) { readAnswer(it) }
    }

    suspend fun scores(imdbId: String): MetaReply<List<MetaScore>> = when (val r = lookup(imdbId)) {
        is MetaReply.Ok -> MetaReply.Ok(r.value.scores)
        MetaReply.Refused -> MetaReply.Refused
        is MetaReply.Throttled -> r
        is MetaReply.Failed -> r
    }

    companion object {
        const val BASE = "https://query.wikidata.org/sparql"
        const val COMMONS_FILEPATH = "https://commons.wikimedia.org/wiki/Special:FilePath/"
        const val LOGO_WIDTH = 500
        /** The service has no fixed rate for light use; one query a second stays well inside it. */
        const val GAP_MS = 1_000L
        const val DEFAULT_WAIT_MS = 60_000L

        const val ROTTEN_TOMATOES = "Q105584"
        const val METACRITIC = "Q150248"
        /** P459 "determination method": Rotten Tomatoes' Tomatometer, not its average rating or audience score. */
        const val TOMATOMETER = "Q108403393"
        /** P459 for Metacritic's critics' Metascore, not its users' score. */
        const val METASCORE = "Q106515043"

        private val IMDB_ID = Regex("tt\\d{5,10}")
        private const val MAX_COMMONS_INPUT = 512
        private const val MAX_COMMONS_FILE = 240
        private val COMMONS_PREFIXES = listOf(
            "https://commons.wikimedia.org/wiki/Special:FilePath/",
            "http://commons.wikimedia.org/wiki/Special:FilePath/",
            "https://commons.wikimedia.org/wiki/File:",
            "http://commons.wikimedia.org/wiki/File:",
        )
        private val COMMONS_LOGO_EXT = Regex("""\.(svg|png|webp)$""", RegexOption.IGNORE_CASE)
        private const val HEX = "0123456789ABCDEF"

        /** Every Rotten Tomatoes and Metacritic review score of [imdbId], plus one deduplicated P154 logo image when present. */
        fun query(imdbId: String): String =
            "SELECT ?src ?score ?when ?method ?rank ?logo WHERE { ?item wdt:P345 \"$imdbId\" . " +
                "OPTIONAL { { SELECT ?item (SAMPLE(?l) AS ?logo) WHERE { " +
                "?item wdt:P345 \"$imdbId\" ; wdt:P154 ?l . FILTER(REGEX(STR(?l), \"\\\\.(svg|png|webp)$\", \"i\")) " +
                "} GROUP BY ?item } } " +
                "OPTIONAL { ?item p:P444 ?st . ?st ps:P444 ?score ; pq:P447 ?src ; wikibase:rank ?rank . " +
                "OPTIONAL { ?st pq:P585 ?when } OPTIONAL { ?st pq:P459 ?method } " +
                "VALUES ?src { wd:$ROTTEN_TOMATOES wd:$METACRITIC } } }"

        fun readAnswer(json: JSONObject): Answer = Answer(read(json), readLogo(json))

        /**
         * The first usable Wikimedia Commons P154 logo in one SPARQL answer, turned into a 500 px
         * rasterized `Special:FilePath/<encoded>?width=500` URL (Commons rasterizes SVGs to PNG).
         */
        fun readLogo(json: JSONObject): String? {
            val bindings = objects(json.optJSONObject("results")?.optJSONArray("bindings"))
            return bindings.firstNotNullOfOrNull { b ->
                b.optJSONObject("logo")?.optString("value")?.let(::commonsLogoUrl)
            }
        }

        /**
         * Turns a Wikidata P154 Commons URI or filename into `https://commons.wikimedia.org/wiki/Special:FilePath/<encoded>?width=500`,
         * or null when [raw] is not a Commons SVG/PNG/WebP logo file.
         */
        fun commonsLogoUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_COMMONS_INPUT) return null
            val extracted = if ("://" in trimmed || trimmed.startsWith("http", ignoreCase = true)) {
                val prefix = COMMONS_PREFIXES.firstOrNull { trimmed.startsWith(it, ignoreCase = true) } ?: return null
                val tail = trimmed.drop(prefix.length).substringBefore('?').substringBefore('#')
                percentDecode(tail) ?: return null
            } else {
                if ('?' in trimmed || '#' in trimmed || ':' in trimmed && !trimmed.startsWith("File:", ignoreCase = true)) return null
                trimmed
            }
            val withoutNamespace = if (extracted.startsWith("File:", ignoreCase = true)) extracted.drop(5) else extracted
            val file = withoutNamespace.trim().replace(' ', '_')
            if (file.length !in 5..MAX_COMMONS_FILE || file.startsWith('.')) return null
            if ('/' in file || '\\' in file || ".." in file || file.any { it.code < 0x20 || it.code == 0x7F }) return null
            if (!COMMONS_LOGO_EXT.containsMatchIn(file)) return null
            if (file.substringBeforeLast('.').isBlank()) return null
            return "$COMMONS_FILEPATH${pathEncode(file)}?width=$LOGO_WIDTH"
        }

        private fun percentDecode(text: String): String? = runCatching {
            val bytes = ByteArray(text.encodeToByteArray().size)
            var out = 0
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c == '%') {
                    if (i + 2 >= text.length) return null
                    val hi = hexDigit(text[i + 1])
                    val lo = hexDigit(text[i + 2])
                    if (hi < 0 || lo < 0) return null
                    bytes[out++] = ((hi shl 4) or lo).toByte()
                    i += 3
                } else {
                    if (c.code > 0x7F) {
                        for (b in c.toString().encodeToByteArray()) bytes[out++] = b
                    } else {
                        bytes[out++] = c.code.toByte()
                    }
                    i++
                }
            }
            bytes.decodeToString(0, out, throwOnInvalidSequence = true)
        }.getOrNull()

        private fun hexDigit(c: Char): Int = when (c) {
            in '0'..'9' -> c.code - '0'.code
            in 'a'..'f' -> c.code - 'a'.code + 10
            in 'A'..'F' -> c.code - 'A'.code + 10
            else -> -1
        }

        private fun pathEncode(file: String): String {
            val out = StringBuilder(file.length + 16)
            for (b in file.encodeToByteArray()) {
                val c = b.toInt() and 0xFF
                val unreserved = c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code || c in '0'.code..'9'.code ||
                    c == '-'.code || c == '.'.code || c == '_'.code || c == '~'.code
                if (unreserved) {
                    out.append(c.toChar())
                } else {
                    out.append('%').append(HEX[c shr 4]).append(HEX[c and 15])
                }
            }
            return out.toString()
        }

        /**
         * The scores in one answer, in [ScoreSource] order: Rotten Tomatoes' Tomatometer (a
         * percentage) and Metacritic's Metascore (out of a hundred), the newest by point in time
         * (P585) where there are several, deprecated statements left out. A Rotten Tomatoes
         * average out of ten, or a users' score, is not the score the page means and is skipped.
         */
        fun read(json: JSONObject): List<MetaScore> {
            val bindings = objects(json.optJSONObject("results")?.optJSONArray("bindings"))
            class Found(val source: ScoreSource, val value: Double, val at: String, val preferred: Boolean)
            val found = bindings.mapNotNull { b ->
                fun field(name: String) = b.optJSONObject(name)?.optString("value").orEmpty()
                fun entity(name: String) = field(name).substringAfterLast('/')
                val rank = field("rank").substringAfterLast('#')
                if (rank == "DeprecatedRank") return@mapNotNull null
                val method = entity("method").ifBlank { null }
                val (value, scale) = value(field("score")) ?: return@mapNotNull null
                val percent = field("score").trim().endsWith("%")
                val source = when (entity("src")) {
                    ROTTEN_TOMATOES -> ScoreSource.RottenTomatoes.takeIf {
                        (method == TOMATOMETER || method == null) && scale == 100 && (percent || method == TOMATOMETER)
                    }
                    METACRITIC -> ScoreSource.Metacritic.takeIf { (method == METASCORE || method == null) && scale == 100 }
                    else -> null
                } ?: return@mapNotNull null
                if (value <= 0.0) return@mapNotNull null
                Found(source, value, field("when"), rank == "PreferredRank")
            }
            return found.groupBy { it.source }
                .mapNotNull { (_, list) -> list.sortedWith(compareByDescending<Found> { it.at }.thenByDescending { it.preferred }).firstOrNull() }
                .map { MetaScore(it.source, it.value) }
                .sortedBy { it.source.ordinal }
        }

        /**
         * A review score as Wikidata writes it, as the number and what it is out of: "92%" is 92
         * of 100, "78/100" is 78 of 100, "7.8/10" is 7.8 of 10. Anything else, or a number past
         * its scale, is null.
         */
        fun value(text: String): Pair<Double, Int>? {
            val t = text.trim().replace(" ", "")
            val (number, scale) = when {
                t.endsWith("%") -> t.dropLast(1) to 100
                "/" in t -> t.substringBefore('/') to (t.substringAfter('/').toDoubleOrNull()?.takeIf { it == 10.0 || it == 100.0 }?.toInt() ?: return null)
                else -> return null
            }
            val v = number.replace(',', '.').toDoubleOrNull()?.takeIf { !it.isNaN() && it >= 0.0 && it <= scale } ?: return null
            return v to scale
        }
    }
}

/**
 * AniList's GraphQL API for anime: no key, about 30 requests a minute while it is degraded (90
 * otherwise), so one every two seconds. https://docs.anilist.co
 */
class AniListApi(
    private val http: HttpTransport,
    private val limiter: RateLimiter,
    private val userAgent: String,
) {
    suspend fun search(name: String): MetaReply<List<MetaCandidate>> {
        limiter.acquire()
        val body = JSONObject()
            .put("query", QUERY)
            .put("variables", JSONObject().put("search", name))
            .toString()
        val headers = mapOf(
            "Content-Type" to "application/json",
            "Accept" to "application/json",
            "User-Agent" to userAgent,
        )
        return call(http, HttpRequest("POST", BASE, headers, body), DEFAULT_WAIT_MS) { json ->
            val list = json.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media") ?: JSONArray()
            (0 until list.length()).mapNotNull { list.optJSONObject(it) }.map { media ->
                val title = media.optJSONObject("title") ?: JSONObject()
                val synonyms = media.optJSONArray("synonyms") ?: JSONArray()
                MetaCandidate(
                    id = media.get("id").toString(),
                    names = listOf(title.optString("english"), title.optString("romaji"), title.optString("native")) +
                        (0 until synonyms.length()).map { synonyms.optString(it) },
                    year = media.optInt("seasonYear").takeIf { it > 0 }
                        ?: media.optJSONObject("startDate")?.optInt("year")?.takeIf { it > 0 },
                    overview = metaPlain(media.optString("description")),
                    posterUrl = media.optJSONObject("coverImage")?.optString("large")?.ifBlank { null },
                    backdropUrl = media.optString("bannerImage").takeIf { it.startsWith("http") },
                    format = media.optString("format"),
                    genreMask = GenreBook.ofNames(texts(media.optJSONArray("genres"))),
                    released = media.optJSONObject("startDate")?.let { d ->
                        val month = d.optInt("month").toString().padStart(2, '0')
                        releaseDay("${d.optInt("year")}-$month-${d.optInt("day").toString().padStart(2, '0')}")
                    },
                )
            }
        }
    }

    /** An anime's genres, score, episode length, characters, trailer and recommendations, by id. */
    suspend fun extras(id: String): MetaReply<MetaExtras> {
        limiter.acquire()
        val body = JSONObject()
            .put("query", EXTRAS_QUERY)
            .put("variables", JSONObject().put("id", id.toIntOrNull() ?: 0))
            .toString()
        val headers = mapOf(
            "Content-Type" to "application/json",
            "Accept" to "application/json",
            "User-Agent" to userAgent,
        )
        return call(http, HttpRequest("POST", BASE, headers, body), DEFAULT_WAIT_MS) { json ->
            val media = json.optJSONObject("data")?.optJSONObject("Media") ?: JSONObject()
            val genres = media.optJSONArray("genres")?.let { list -> (0 until list.length()).map { list.optString(it) } }.orEmpty().filter { it.isNotBlank() }
            val cast = objects(media.optJSONObject("characters")?.optJSONArray("edges")).take(MetaRules.CAST_LIMIT).mapNotNull { edge ->
                val node = edge.optJSONObject("node") ?: return@mapNotNull null
                MetaPerson(
                    name = node.optJSONObject("name")?.optString("full").orEmpty(),
                    role = objects(edge.optJSONArray("voiceActors")).firstOrNull()?.optJSONObject("name")?.optString("full").orEmpty(),
                    photoUrl = node.optJSONObject("image")?.optString("medium")?.takeIf { it.startsWith("https://") },
                ).takeIf { it.name.isNotBlank() }
            }
            val trailer = media.optJSONObject("trailer")?.let { t ->
                MetaRules.trailer(listOf(MetaVideo(site = t.optString("site"), key = t.optString("id"), type = "Trailer")), "en")
            }
            val similar = objects(media.optJSONObject("recommendations")?.optJSONArray("nodes")).mapNotNull { node ->
                val rec = node.optJSONObject("mediaRecommendation") ?: return@mapNotNull null
                if (rec.optBoolean("isAdult")) return@mapNotNull null
                val title = rec.optJSONObject("title")
                MetaRef(
                    provider = MetaProvider.AniList,
                    kind = if (rec.optString("format") == "MOVIE") MetaKind.Film else MetaKind.Show,
                    id = rec.opt("id")?.toString() ?: return@mapNotNull null,
                    title = title?.optString("english")?.takeIf { it.isNotBlank() && it != "null" } ?: title?.optString("romaji").orEmpty(),
                )
            }.take(MetaRules.SIMILAR_LIMIT)
            // AniList leaves the average out until enough people have scored a title.
            val score = media.optInt("averageScore")
            MetaExtras(
                genres = GenreBook.words(genres),
                runtimeMin = media.optInt("duration").takeIf { it > 0 },
                rating = if (score > 0) MetaRules.rating(score / 10.0, MetaRules.MIN_VOTES) else null,
                scores = if (score > 0) listOf(MetaScore(ScoreSource.AniList, score.coerceAtMost(100).toDouble())) else emptyList(),
                cast = cast,
                trailer = trailer,
                similar = similar,
                malId = media.optInt("idMal").takeIf { it > 0 }?.toString(),
            )
        }
    }

    /**
     * One run's episode facts, by id (T11): how many AniList counts, the next to air, the
     * MyAnimeList id the other lists are found by, and the streaming episodes (a title and a picture each).
     */
    suspend fun episodes(id: String): MetaReply<AniListRun> {
        limiter.acquire()
        val body = JSONObject()
            .put("query", EPISODES_QUERY)
            .put("variables", JSONObject().put("id", id.toIntOrNull() ?: 0))
            .toString()
        val headers = mapOf(
            "Content-Type" to "application/json",
            "Accept" to "application/json",
            "User-Agent" to userAgent,
        )
        return call(http, HttpRequest("POST", BASE, headers, body), DEFAULT_WAIT_MS) { json ->
            val media = json.optJSONObject("data")?.optJSONObject("Media") ?: JSONObject()
            val next = media.optJSONObject("nextAiringEpisode")?.let { n ->
                val episode = n.optInt("episode").takeIf { it > 0 } ?: return@let null
                val date = AnimeEpisodes.dateOf(n.optLong("airingAt")) ?: return@let null
                MetaAiring(season = 1, episode = episode, airDate = date)
            }
            val start = media.optJSONObject("startDate")?.let { d ->
                val y = d.optInt("year").takeIf { it > 1900 } ?: return@let null
                val m = d.optInt("month").takeIf { it in 1..12 } ?: 1
                val day = d.optInt("day").takeIf { it in 1..31 } ?: 1
                "$y-${m.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
            }
            AniListRun(
                episodes = media.optInt("episodes").takeIf { it > 0 },
                malId = media.optInt("idMal").takeIf { it > 0 }?.toString(),
                next = next,
                streaming = objects(media.optJSONArray("streamingEpisodes")).take(AnimeEpisodes.MAX_EPISODES).mapNotNull { e ->
                    AnimeEpisodes.streamingPiece(e.optString("title"), e.optString("thumbnail").takeIf { it.startsWith("https://") })
                },
                startDate = start,
            )
        }
    }

    companion object {
        const val BASE = "https://graphql.anilist.co"
        const val GAP_MS = 2_100L
        const val DEFAULT_WAIT_MS = 60_000L

        private const val QUERY =
            "query (\$search: String) { Page(perPage: 5) { media(search: \$search, type: ANIME, isAdult: false) { " +
                "id format seasonYear startDate { year month day } title { romaji english native } synonyms " +
                "description(asHtml: false) coverImage { large } bannerImage genres } } }"

        private const val EPISODES_QUERY =
            "query (\$id: Int) { Media(id: \$id, type: ANIME) { idMal episodes nextAiringEpisode { episode airingAt } " +
                "startDate { year month day } streamingEpisodes { title thumbnail } } }"

        private const val EXTRAS_QUERY =
            "query (\$id: Int) { Media(id: \$id, type: ANIME) { idMal genres averageScore duration trailer { id site } " +
                "characters(sort: [ROLE, RELEVANCE], perPage: 10) { edges { node { name { full } image { medium } } " +
                "voiceActors(language: JAPANESE) { name { full } } } } " +
                "recommendations(perPage: 20, sort: RATING_DESC) { nodes { mediaRecommendation { id format isAdult title { romaji english } } } } } }"
    }
}

/**
 * Kitsu's JSON API for an anime's episodes (T11): a title, a synopsis, a picture and a date for
 * each, found by the MyAnimeList id through Kitsu's mappings. No key. Twenty episodes a page is its
 * ceiling, so a long show is several calls (made once and kept), spaced out. https://kitsu.docs.apiary.io
 */
class KitsuApi(
    private val http: HttpTransport,
    private val limiter: RateLimiter,
    private val userAgent: String,
) {
    /** Kitsu's own id for the anime with MyAnimeList id [malId], or null where Kitsu has none. */
    suspend fun idFor(malId: String): MetaReply<String?> =
        get("mappings?filter%5BexternalSite%5D=myanimelist%2Fanime&filter%5BexternalId%5D=${enc(malId)}&include=item") { json ->
            objects(json.optJSONArray("data")).firstNotNullOfOrNull { mapping ->
                val item = mapping.optJSONObject("relationships")?.optJSONObject("item")?.optJSONObject("data")
                item?.takeIf { it.optString("type") == "anime" }?.opt("id")?.toString()?.takeIf { id -> id.isNotBlank() && id.all(Char::isDigit) }
            }
        }

    /** One page of [kitsuId]'s episodes from [offset], and whether another follows. */
    suspend fun episodes(kitsuId: String, offset: Int): MetaReply<Pair<List<MetaEpisode>, Boolean>> =
        get("anime/${enc(kitsuId)}/episodes?page%5Blimit%5D=$PAGE&page%5Boffset%5D=$offset&sort=number") { json ->
            val list = objects(json.optJSONArray("data")).mapNotNull { e ->
                val a = e.optJSONObject("attributes") ?: return@mapNotNull null
                val number = a.optInt("number").takeIf { it in 1..AnimeEpisodes.MAX_NUMBER } ?: return@mapNotNull null
                val titles = a.optJSONObject("titles")
                MetaEpisode(
                    season = 1,
                    number = number,
                    name = titles?.optString("en_us")?.takeIf { it.isNotBlank() && it != "null" }
                        ?: titles?.optString("en")?.takeIf { it.isNotBlank() && it != "null" }
                        ?: a.optString("canonicalTitle").takeIf { it != "null" }.orEmpty(),
                    overview = a.optString("synopsis").takeIf { it != "null" }.orEmpty(),
                    stillUrl = a.optJSONObject("thumbnail")?.optString("original")?.takeIf { it.startsWith("https://") },
                    airDate = a.optString("airdate").take(10).takeIf { it.length == 10 && it[4] == '-' },
                    runtimeMin = a.optInt("length").takeIf { it > 0 },
                )
            }
            list to (json.optJSONObject("links")?.optString("next")?.isNotBlank() == true && list.isNotEmpty())
        }

    private suspend fun <T> get(path: String, read: (JSONObject) -> T): MetaReply<T> {
        limiter.acquire()
        val headers = mapOf("Accept" to "application/vnd.api+json", "User-Agent" to userAgent)
        return call(http, HttpRequest("GET", "$BASE/$path", headers), DEFAULT_WAIT_MS, read)
    }

    companion object {
        const val BASE = "https://kitsu.io/api/edge"
        const val PAGE = 20
        const val GAP_MS = 400L
        const val DEFAULT_WAIT_MS = 30_000L

        /** The most pages one show costs: 3,000 episodes. */
        const val MAX_PAGES = AnimeEpisodes.MAX_EPISODES / PAGE
    }
}

/**
 * Jikan, the open MyAnimeList API, for an anime's episode titles and air dates (T11): a hundred a
 * page, 3 calls a second and 60 a minute at most. No key. https://docs.api.jikan.moe
 */
class JikanApi(
    private val http: HttpTransport,
    private val limiter: RateLimiter,
    private val userAgent: String,
) {
    /** Page [page] of the episodes of MyAnimeList's [malId], and whether another follows. */
    suspend fun episodes(malId: String, page: Int): MetaReply<Pair<List<MetaEpisode>, Boolean>> {
        limiter.acquire()
        val headers = mapOf("Accept" to "application/json", "User-Agent" to userAgent)
        return call(http, HttpRequest("GET", "$BASE/anime/${enc(malId)}/episodes?page=$page", headers), DEFAULT_WAIT_MS) { json ->
            val list = objects(json.optJSONArray("data")).mapNotNull { e ->
                val number = e.optInt("mal_id").takeIf { it in 1..AnimeEpisodes.MAX_NUMBER } ?: return@mapNotNull null
                MetaEpisode(
                    season = 1,
                    number = number,
                    name = e.optString("title").takeIf { it != "null" }.orEmpty(),
                    airDate = e.optString("aired").take(10).takeIf { it.length == 10 && it[4] == '-' },
                )
            }
            list to (json.optJSONObject("pagination")?.optBoolean("has_next_page") == true && list.isNotEmpty())
        }
    }

    companion object {
        const val BASE = "https://api.jikan.moe/v4"
        const val GAP_MS = 1_100L
        const val DEFAULT_WAIT_MS = 30_000L

        /** The most pages one show costs: 3,000 episodes. */
        const val MAX_PAGES = AnimeEpisodes.MAX_EPISODES / 100
    }
}

private val TAGS = Regex("<[^>]+>")
private val SPACES = Regex("""[ \t]+""")

/** TVmaze's summaries are HTML and AniList's carry `<br>`; both read as plain text here. */
internal fun metaPlain(html: String): String = html
    .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
    .replace(TAGS, "")
    .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
    .replace("&nbsp;", " ")
    .replace(SPACES, " ")
    .lines().joinToString("\n") { it.trim() }
    .replace(Regex("\n{3,}"), "\n\n")
    .trim()

/**
 * The two skip-time databases: TheIntroDB for shows and films (by TMDB, IMDb or TheTVDB id), and
 * AniSkip for anime (by MyAnimeList id). Neither wants a key for reading. A 404 is their way of
 * saying nobody has timed this one yet, which is an empty answer rather than a failure.
 */
class SkipTimesApi(
    private val http: HttpTransport,
    private val introLimiter: RateLimiter,
    private val aniLimiter: RateLimiter,
    private val userAgent: String,
) {
    /**
     * TheIntroDB's segments for a film ([season] and [episode] null) or one episode. Times there
     * are in milliseconds, a null start meaning the very start and a null end the very end.
     * https://github.com/TheIntroDB/theintrodb-npm
     */
    suspend fun theIntroDb(
        tmdbId: String?,
        imdbId: String?,
        tvdbId: String?,
        season: Int?,
        episode: Int?,
    ): MetaReply<List<SkipSegment>> {
        val id = when {
            tmdbId != null -> "tmdb_id=${enc(tmdbId)}"
            imdbId != null -> "imdb_id=${enc(imdbId)}"
            tvdbId != null -> "tvdb_id=${enc(tvdbId)}"
            else -> return MetaReply.Ok(emptyList())
        }
        val numbers = if (season != null && episode != null) "&season=$season&episode=$episode" else ""
        introLimiter.acquire()
        val request = HttpRequest("GET", "$INTRO_BASE/media?$id$numbers", headers())
        val response = try {
            http.send(request)
        } catch (e: IOException) {
            return MetaReply.Failed(0)
        }
        if (response.code == 404) return MetaReply.Ok(emptyList())
        return sort(response, DEFAULT_WAIT_MS) { json ->
            fun read(name: String, kind: SkipKind) = objects(json.optJSONArray(name)).mapNotNull { seg ->
                val start = if (seg.isNull("start_ms")) 0L else seg.optLong("start_ms", -1)
                val end = if (seg.isNull("end_ms")) null else seg.optLong("end_ms", -1)
                if (start < 0 || (end != null && end <= start)) null else SkipSegment(kind, start, end)
            }
            read("recap", SkipKind.Recap) + read("intro", SkipKind.Intro) +
                read("credits", SkipKind.Credits) + read("preview", SkipKind.Preview)
        }
    }

    /**
     * AniSkip's opening, ending and recap for one episode, in seconds. [lengthSec] is the file's
     * running time, which AniSkip matches against the length the times were taken on, so a cut
     * with a different length does not get times that land in the wrong place; 0 takes any.
     * https://github.com/aniskip/aniskip-api
     */
    suspend fun aniSkip(malId: String, episode: Int, lengthSec: Int): MetaReply<List<SkipSegment>> {
        aniLimiter.acquire()
        val types = listOf("op", "ed", "mixed-op", "mixed-ed", "recap").joinToString("") { "&types=$it" }
        val request = HttpRequest("GET", "$ANISKIP_BASE/skip-times/${enc(malId)}/$episode?episodeLength=$lengthSec$types", headers())
        val response = try {
            http.send(request)
        } catch (e: IOException) {
            return MetaReply.Failed(0)
        }
        if (response.code == 404) return MetaReply.Ok(emptyList())
        return sort(response, DEFAULT_WAIT_MS) { json ->
            objects(json.optJSONArray("results")).mapNotNull { result ->
                val interval = result.optJSONObject("interval") ?: return@mapNotNull null
                val kind = when (result.optString("skipType")) {
                    "op", "mixed-op" -> SkipKind.Opening
                    "ed", "mixed-ed" -> SkipKind.Ending
                    "recap" -> SkipKind.Recap
                    else -> return@mapNotNull null
                }
                val start = (interval.optDouble("startTime", -1.0) * 1000).toLong()
                val end = (interval.optDouble("endTime", -1.0) * 1000).toLong()
                if (start < 0 || end <= start) null else SkipSegment(kind, start, end)
            }
        }
    }

    /**
     * IntroDB.app's segments for one episode or film, by IMDb id: a second community database,
     * separate from TheIntroDB, asked when that one has nothing. Each kind is one object or null,
     * with times in milliseconds. https://api.introdb.app/openapi.json
     */
    suspend fun introDbApp(imdbId: String, season: Int?, episode: Int?): MetaReply<List<SkipSegment>> {
        val numbers = if (season != null && episode != null) "&season=$season&episode=$episode" else "&is_movie=true"
        introLimiter.acquire()
        val request = HttpRequest("GET", "$INTRODB_APP_BASE/segments?imdb_id=${enc(imdbId)}$numbers", headers())
        val response = try {
            http.send(request)
        } catch (e: IOException) {
            return MetaReply.Failed(0)
        }
        if (response.code == 404) return MetaReply.Ok(emptyList())
        return sort(response, DEFAULT_WAIT_MS) { json ->
            listOf("recap" to SkipKind.Recap, "intro" to SkipKind.Intro, "outro" to SkipKind.Credits).mapNotNull { (name, kind) ->
                val seg = json.optJSONObject(name) ?: return@mapNotNull null
                val start = seg.optLong("start_ms", -1)
                val end = seg.optLong("end_ms", -1)
                if (start < 0 || end <= start) null else SkipSegment(kind, start, end)
            }
        }
    }

    private fun headers() = mapOf("Accept" to "application/json", "User-Agent" to userAgent)

    companion object {
        const val INTRODB_APP_BASE = "https://api.introdb.app"
        const val INTRO_BASE = "https://api.theintrodb.org/v3"
        const val ANISKIP_BASE = "https://api.aniskip.com/v2"

        /** TheIntroDB allows 30 requests in ten seconds. */
        const val INTRO_GAP_MS = 400L

        /** AniSkip allows 120 a minute. */
        const val ANISKIP_GAP_MS = 500L
        const val DEFAULT_WAIT_MS = 10_000L
    }
}

/**
 * fanart.tv clearlogos (`hdmovielogo` / `movielogo`, `hdtvlogo` / `clearlogo`), asked through
 * TMPlayer's web proxy (`web.tmplayer.org/tmdb/fanart`) so `FANART_API_KEY` stays server-side and
 * every build (including F-Droid) behaves identically. Answers are kept 30 days at the edge.
 */
class FanartApi(
    private val http: HttpTransport,
    private val limiter: RateLimiter,
    private val userAgent: String,
    private val proxyBase: String = "",
) {
    data class Answer(val url: String?, val configured: Boolean = true)

    val configured: Boolean get() = proxyBase.isNotBlank()

    suspend fun logo(film: Boolean, tmdbId: String?, tvdbId: String?, uiLanguage: String): MetaReply<Answer> {
        if (!configured) return MetaReply.Ok(Answer(null, configured = false))
        val cleanTmdb = tmdbId?.trim()?.takeIf { NUMERIC_ID.matches(it) && it != "0" }
        val cleanTvdb = tvdbId?.trim()?.takeIf { NUMERIC_ID.matches(it) && it != "0" }
        if (film && cleanTmdb == null) return MetaReply.Ok(Answer(null))
        if (!film && cleanTmdb == null && cleanTvdb == null) return MetaReply.Ok(Answer(null))
        val ui = uiLanguage.substringBefore('-').lowercase().takeIf { LANG_TAG.matches(it) } ?: "en"
        val params = buildString {
            append("k=").append(if (film) "film" else "show")
            if (cleanTmdb != null) append("&id=").append(enc(cleanTmdb))
            if (!film && cleanTvdb != null) append("&tvdb=").append(enc(cleanTvdb))
            append("&lang=").append(enc(ui))
        }
        limiter.acquire()
        val request = HttpRequest(
            method = "GET",
            url = "${proxyBase.trimEnd('/')}/fanart?$params",
            headers = mapOf("Accept" to "application/json", "User-Agent" to userAgent),
            connectTimeoutMs = CONNECT_MS,
            readTimeoutMs = READ_MS,
        )
        val response = try {
            http.send(request)
        } catch (e: IOException) {
            return MetaReply.Failed(0)
        }
        if (response.header(TmdbRoute.ROUTE_HEADER) != "1") return MetaReply.Failed(response.code)
        return when (response.code) {
            in 200..299 -> runCatching { MetaReply.Ok(readAnswer(JSONObject(response.text))) }.getOrElse { MetaReply.Failed(response.code) }
            429 -> MetaReply.Throttled(retryAfter(response) ?: DEFAULT_WAIT_MS)
            else -> MetaReply.Failed(response.code)
        }
    }

    companion object {
        const val ASSETS_HOST = "assets.fanart.tv"
        const val GAP_MS = 100L
        const val DEFAULT_WAIT_MS = 30_000L
        private const val CONNECT_MS = 4_000
        private const val READ_MS = 6_000
        private const val MAX_URL_LEN = 260
        private val NUMERIC_ID = Regex("""^\d{1,10}$""")
        private val LANG_TAG = Regex("""^[a-z]{2,3}$""")
        private val ASSET_URL = Regex(
            """^https://assets\.fanart\.tv/fanart/(movies|tv)/\d{1,10}/(hdmovielogo|movielogo|hdtvlogo|clearlogo)/[A-Za-z0-9._-]{1,160}\.png$""",
            RegexOption.IGNORE_CASE,
        )

        fun validLogoUrl(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            if (trimmed.length > MAX_URL_LEN || ".." in trimmed) return null
            val https = if (trimmed.startsWith("http://assets.fanart.tv/", ignoreCase = true)) {
                "https://" + trimmed.drop(7)
            } else {
                trimmed
            }
            return https.takeIf { ASSET_URL.matches(it) }
        }

        fun readAnswer(json: JSONObject): Answer {
            val configured = json.optBoolean("configured", true)
            val url = if (json.isNull("url")) null else validLogoUrl(json.optString("url"))
            return Answer(url = url, configured = configured)
        }
    }
}

/**
 * Global edge filename resolver (`POST <proxyBase>/resolve`), batching up to [ParseConfidence.MAX_BATCH]
 * unmatched or low-[ParseConfidence] items per request. Server-side Workers AI output is already
 * verified against TMDB, AniList or TVmaze + [MetaConfidence] before arriving here; every returned
 * picture address is validated again against [OnlineMetadata.IMAGE_HOSTS] before use.
 */
class ResolveApi(
    private val http: HttpTransport,
    private val userAgent: String,
    private val proxyBase: String = "",
) {
    sealed interface BatchReply {
        data class Ok(val results: List<MetaInfo?>) : BatchReply
        data class Unavailable(val retryAfterMs: Long) : BatchReply
    }

    val configured: Boolean get() = proxyBase.isNotBlank()

    suspend fun resolve(items: List<ParseConfidence.ResolveAskItem>): BatchReply {
        if (items.isEmpty()) return BatchReply.Ok(emptyList())
        if (!configured) return BatchReply.Unavailable(DEFAULT_WAIT_MS)
        val capped = items.take(ParseConfidence.MAX_BATCH)
        val body = JSONObject().put("items", JSONArray(capped.map { it.toJson() })).toString()
        val request = HttpRequest(
            method = "POST",
            url = "${proxyBase.trimEnd('/')}/resolve",
            headers = mapOf(
                "Content-Type" to "application/json",
                "Accept" to "application/json",
                "User-Agent" to userAgent,
            ),
            body = body,
            connectTimeoutMs = CONNECT_MS,
            readTimeoutMs = READ_MS,
        )
        val response = try {
            http.send(request)
        } catch (e: IOException) {
            return BatchReply.Unavailable(NETWORK_WAIT_MS)
        }
        if (response.code == 429 || response.code == 503) {
            val waitMs = (retryAfter(response) ?: DEFAULT_WAIT_MS).coerceIn(MIN_WAIT_MS, MAX_WAIT_MS)
            return BatchReply.Unavailable(waitMs)
        }
        if (response.header(TmdbRoute.ROUTE_HEADER) != "1") {
            return BatchReply.Unavailable(DEFAULT_WAIT_MS)
        }
        if (response.code !in 200..299) {
            return BatchReply.Unavailable(DEFAULT_WAIT_MS)
        }
        val parsed = runCatching { readResults(JSONObject(response.text), capped.size) }.getOrNull()
            ?: return BatchReply.Unavailable(DEFAULT_WAIT_MS)
        return BatchReply.Ok(parsed)
    }

    companion object {
        const val DEFAULT_WAIT_MS = 30_000L
        private const val NETWORK_WAIT_MS = 15_000L
        private const val MIN_WAIT_MS = 5_000L
        private const val MAX_WAIT_MS = 3_600_000L
        private const val CONNECT_MS = 4_000
        private const val READ_MS = 10_000
        private const val MAX_TITLE_LEN = 300
        private const val MAX_OVERVIEW_LEN = 2_000
        private const val MAX_URL_LEN = 400

        private val NUMERIC_ID = Regex("""^\d{1,10}$""")
        private val TMDB_FILE = Regex("""^/[A-Za-z0-9_-]{4,80}\.(?:jpg|png|webp)$""", RegexOption.IGNORE_CASE)
        private val ANILIST_TAIL = Regex(
            """^(cover/[a-zA-Z]{3,12}/|character/[a-zA-Z]{3,12}/|banner/)([A-Za-z0-9_-]{2,80}\.(?:jpg|jpeg|png|webp))$""",
        )

        /**
         * Parses a `POST /tmdb/resolve` response body of `{"results": [...]}` into [expectedCount]
         * validated [MetaInfo] entries (`null` for `{ "match": false }`), or `null` if malformed.
         */
        fun readResults(json: JSONObject, expectedCount: Int): List<MetaInfo?>? {
            if (expectedCount < 0 || expectedCount > ParseConfidence.MAX_BATCH) return null
            val array = json.optJSONArray("results") ?: return null
            if (array.length() != expectedCount) return null
            val out = ArrayList<MetaInfo?>(expectedCount)
            for (i in 0 until expectedCount) {
                val obj = array.optJSONObject(i) ?: return null
                if (!obj.has("match")) return null
                if (!obj.optBoolean("match", false)) {
                    out += null
                    continue
                }
                val info = readMatchedInfo(obj) ?: return null
                out += info
            }
            return out
        }

        private fun readMatchedInfo(obj: JSONObject): MetaInfo? {
            val provider = when (obj.optString("provider")) {
                "tmdb" -> MetaProvider.Tmdb
                "anilist" -> MetaProvider.AniList
                "tvmaze" -> MetaProvider.TvMaze
                else -> return null
            }
            val id = obj.optString("id").trim().takeIf { NUMERIC_ID.matches(it) && it != "0" } ?: return null
            val kind = when (obj.optString("kind")) {
                "film" -> MetaKind.Film
                "show" -> MetaKind.Show
                else -> return null
            }
            val title = obj.optString("title").trim().take(MAX_TITLE_LEN).takeIf { it.isNotEmpty() } ?: return null
            val year = if (obj.isNull("year")) null else obj.optInt("year").takeIf { it in 1880..2100 }
            val posterRaw = if (obj.isNull("poster")) null else obj.optString("poster").trim().ifEmpty { null }
            val posterUrlRaw = if (obj.isNull("posterUrl")) null else obj.optString("posterUrl").trim().ifEmpty { null }
            val backdropRaw = if (obj.isNull("backdrop")) null else obj.optString("backdrop").trim().ifEmpty { null }

            val posterUrl = resolveImageUrl(provider, posterRaw ?: posterUrlRaw, backdrop = false)
            val backdropUrl = resolveImageUrl(provider, backdropRaw, backdrop = true)
            val overview = obj.optString("overview").trim().take(MAX_OVERVIEW_LEN)
            val originalLang = obj.optString("originalLanguage").trim().lowercase()
                .takeIf { it.length in 2..3 && it.all { c -> c in 'a'..'z' } }
                .orEmpty()

            return MetaInfo(
                provider = provider,
                id = id,
                kind = kind,
                title = title,
                year = year,
                released = releaseDay(obj.optString("released")),
                overview = overview,
                posterUrl = posterUrl,
                backdropUrl = backdropUrl,
                language = "en",
                originalLanguage = originalLang,
                genreMask = GenreBook.ofTmdb(obj.optJSONArray("genreIds")?.let { list -> (0 until minOf(list.length(), 32)).map { list.optInt(it) } }.orEmpty()) or
                    GenreBook.ofNames(texts(obj.optJSONArray("genres")).take(32)),
            )
        }

        private fun resolveImageUrl(provider: MetaProvider, raw: String?, backdrop: Boolean): String? {
            if (raw.isNullOrBlank() || raw.length > MAX_URL_LEN || ".." in raw) return null
            val url = when {
                raw.startsWith("https://") -> raw
                provider == MetaProvider.Tmdb && TMDB_FILE.matches(raw) ->
                    "${TmdbApi.IMAGES}/${if (backdrop) TmdbApi.BACKDROP_SIZE else TmdbApi.POSTER_SIZE}$raw"
                provider == MetaProvider.AniList && raw.startsWith("/al/") -> {
                    val tail = raw.removePrefix("/al/")
                    val match = ANILIST_TAIL.matchEntire(tail) ?: return null
                    val mediaPrefix = if (match.groupValues[1].startsWith("cover") || match.groupValues[1].startsWith("banner")) "media/anime/" else ""
                    "https://s4.anilist.co/file/anilistcdn/$mediaPrefix$tail"
                }
                else -> return null
            }
            val host = hostOf(url) ?: return null
            return url.takeIf { host in OnlineMetadata.IMAGE_HOSTS }
        }
    }
}
