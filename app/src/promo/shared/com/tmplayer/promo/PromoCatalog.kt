package com.tmplayer.promo

import com.tmplayer.data.ChatKind
import com.tmplayer.data.MediaItem
import com.tmplayer.online.HttpRequest
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.online.MetaMatch
import java.net.URLDecoder

/**
 * The demo library the screenshot fixtures share: the Android promo build (`app/src/promo/`) and
 * the desktop's promo render test both compile this file, so a phone, a television and a computer
 * show the same chats, files and frames.
 *
 * Every title and file name is a personal or sample video (family trips, lectures, talks, outdoor
 * walks, weekend clips), with no years, resolution or codec tags, episode codes, or release names,
 * so a shot can be published as it is. The placeholder frames are Unsplash photos (credited in
 * docs/promo-art/CREDITS.md). Some videos have no picture on purpose: the app's generated cover
 * stands in, as it does for a real file without a thumbnail.
 *
 * Pictures are asked for by resource name ("promo_quiet_orbit_backdrop"); each fixture answers from
 * `app/src/promo/res/drawable-nodpi/`.
 */
object PromoCatalog {

    /** A picture by resource name, or null when the fixture does not ship it. */
    fun interface Pictures {
        fun bytes(name: String): ByteArray?
    }

    // ----------------------------------------------------------------------------------------
    // The chats.

    const val CINEMA = 101L
    const val ANIME = 102L
    const val STUDY = 103L
    const val NATURE = 104L
    const val CLIPS = 105L
    const val FAMILY = 106L

    /** [avatar] is a picture by name, or null for the initials the app draws for a chat without a photo. */
    class Chat(val id: Long, val title: String, val avatar: String?, val kind: ChatKind)

    val chats = listOf(
        Chat(CINEMA, "Family Trips", "promo_saltwater_lanterns_backdrop", ChatKind.Group),
        Chat(ANIME, "Glider Club", "promo_paper_kingdoms_backdrop", ChatKind.Group),
        Chat(STUDY, "Study Lectures", "demo_tutorial", ChatKind.Channel),
        Chat(NATURE, "Outdoor Walks", "demo_forest", ChatKind.Channel),
        Chat(CLIPS, "Weekend Clips", "demo_workshop", ChatKind.Group),
        Chat(FAMILY, "Family Archive", "demo_birthday", ChatKind.Group),
    )

    fun chatTitle(id: Long): String = chats.first { it.id == id }.title

    // ----------------------------------------------------------------------------------------
    // Personal videos.

    /** One file as a chat posted it. Width and height stay 0 so store shots carry no resolution badge. */
    class Copy(val fileName: String, val sizeMb: Long, val width: Int = 0, val height: Int = 0)

    class Film(
        val slug: String,
        val title: String,
        val year: Int,
        val tmdbId: Int,
        val directors: List<String>,
        val durationSec: Int,
        val genres: List<String>,
        /** Left empty in this fixture: a rating tag in a public picture reads as an age claim about a title. */
        val certification: String,
        val overview: String,
        /** The single posted file for this clip. */
        val copies: List<Copy>,
        /** False for a video the fixture has no frame for, which then shows the generated cover. */
        val art: Boolean = true,
    ) {
        val poster get() = "promo_${slug}_poster"
        val backdrop get() = "promo_${slug}_backdrop"
    }

    private fun clip(file: String, mb: Long) = Copy(file, mb)

    val films = listOf(
        Film(
            "quiet_orbit", "Trip to the coast", 0, 9101, emptyList(), 1_620, emptyList(), "",
            "A weekend drive down the coastal highway, stopping at the overlook and the lighthouse before sunset.",
            listOf(clip("Trip to the coast.mp4", 240)),
        ),
        Film(
            "saltwater_lanterns", "Birthday dinner", 0, 9102, emptyList(), 1_140, emptyList(), "",
            "Family dinner by the backwaters with lanterns along the dock and everyone singing after dessert.",
            listOf(clip("Birthday dinner.mp4", 185)),
        ),
        Film(
            "monsoon_express", "Garden in spring", 0, 9103, emptyList(), 780, emptyList(), "",
            "Morning walk through the backyard garden after the first rain of the season.",
            listOf(clip("Garden in spring.mp4", 130)),
        ),
        Film(
            "paper_kingdoms", "Paper crafts", 0, 9104, emptyList(), 920, emptyList(), "",
            "Step by step folding session from the weekend craft table with the kids.",
            listOf(clip("Paper crafts.mp4", 148)),
        ),
        Film(
            "kestrel_point", "Harbour walk", 0, 9105, emptyList(), 1_050, emptyList(), "",
            "Early fog lifting over the harbour headland on a Sunday morning walk.",
            listOf(clip("Harbour walk.mp4", 164)),
            art = false,
        ),
        Film(
            "neon_tiffin", "Street food night", 0, 9106, emptyList(), 840, emptyList(), "",
            "Evening walk through the night market sampling dosas, chaat and filter coffee.",
            listOf(clip("Street food night.mp4", 118)),
            art = false,
        ),
    )

    fun film(slug: String): Film = films.first { it.slug == slug }

    /** The clip's frame for a Telegram thumbnail. */
    fun filmItems(pictures: Pictures, chatId: Long, list: List<Film>, firstId: Long, newest: Int, posterThumbnails: Boolean = false): List<MediaItem> {
        var id = firstId
        var date = newest
        return list.flatMap { film ->
            film.copies.map { copy ->
                MediaItem(
                    chatId = chatId,
                    messageId = id++,
                    fileId = 0,
                    title = copy.fileName,
                    sizeBytes = copy.sizeMb * 1024 * 1024,
                    durationSec = film.durationSec,
                    mimeType = "video/mp4",
                    thumbnailFileId = 0,
                    miniThumbnail = if (film.art) pictures.bytes(film.backdrop) else null,
                    date = date--,
                    fileName = copy.fileName,
                    width = copy.width,
                    height = copy.height,
                )
            }
        }
    }

    // ----------------------------------------------------------------------------------------
    // Grouped clip sets.

    class Episode(val number: Int, val name: String, val durationSec: Int, val sizeMb: Long, val overview: String)

    class Show(
        val slug: String,
        val title: String,
        val year: Int,
        /** Fixture id. */
        val id: Int,
        val anime: Boolean,
        val genres: List<String>,
        val creators: List<String>,
        val certification: String,
        val overview: String,
        val episodes: List<Episode>,
        /** The file name each clip was posted under. */
        val fileName: (Episode) -> String,
        val art: Boolean = true,
    ) {
        val poster get() = "promo_${slug}_poster"
        val backdrop get() = "promo_${slug}_backdrop"
        fun still(e: Episode) = "promo_${slug}_e${e.number}"
    }

    val harbourLines = Show(
        "harbour_lines", "Harbour Walks", 0, 9201, anime = false,
        genres = emptyList(), creators = emptyList(), certification = "",
        overview = "Short recordings from four days spent around the old harbour and fish market.",
        episodes = listOf(
            Episode(1, "Morning at the dock", 680, 112, "Boats unloading the early catch along the stone quay."),
            Episode(2, "Evening talk", 740, 124, "Recorded Q&A with the harbour master at the community hall."),
            Episode(3, "Boat ride", 810, 136, "Crossing the bay on the ferry as the wind picks up."),
            Episode(4, "Market visit", 690, 118, "Walking through the morning stalls at the weekend market."),
        ),
        fileName = { "Harbour walk - ${it.name}.mp4" },
    )

    val skybound = Show(
        "skybound_academy", "Glider Club", 0, 9301, anime = false,
        genres = emptyList(), creators = emptyList(), certification = "",
        overview = "Weekend flights and workshop talks recorded by members of the local glider club.",
        episodes = listOf(
            Episode(1, "First flight", 840, 142, ""),
            Episode(2, "Race day", 910, 154, ""),
            Episode(3, "Club workshop", 780, 131, ""),
            Episode(4, "Sunset ridge", 720, 122, ""),
        ),
        fileName = { "Glider club - ${it.name}.mp4" },
    )

    val wildCoasts = Show(
        "wild_coasts", "Coastal Walks", 0, 9401, anime = false,
        genres = emptyList(), creators = emptyList(), certification = "",
        overview = "Trail recordings along northern cliffs, mangroves and calm coves.",
        episodes = listOf(
            Episode(1, "Seabird cliffs", 960, 168, "Trail walk along the northern cliffs looking over the sea."),
            Episode(2, "Mangrove path", 890, 152, "Boardwalk through the mangroves at low tide."),
            Episode(3, "Reef swim", 920, 160, "Snorkelling clip from the sheltered bay."),
        ),
        fileName = { "Coastal walk - ${it.name}.mp4" },
        art = false,
    )

    val shows = listOf(harbourLines, skybound, wildCoasts)

    /** Every clip in [show], newest first, posted from [newest] down. */
    fun episodeItems(pictures: Pictures, chatId: Long, show: Show, firstId: Long, newest: Int): List<MediaItem> {
        var id = firstId
        return show.episodes.reversed().mapIndexed { index, e ->
            val name = show.fileName(e)
            MediaItem(
                chatId = chatId,
                messageId = id++,
                fileId = 0,
                title = name,
                sizeBytes = e.sizeMb * 1024 * 1024,
                durationSec = e.durationSec,
                mimeType = "video/mp4",
                thumbnailFileId = 0,
                miniThumbnail = if (show.art) pictures.bytes(show.still(e)) else null,
                date = newest - index,
                fileName = name,
                width = 0,
                height = 0,
            )
        }
    }

    // ----------------------------------------------------------------------------------------
    // The course and the clips.

    const val COURSE = "Coding from Zero"

    class Lesson(val number: Int, val name: String, val durationSec: Int, val sizeMb: Long)

    val lessons = listOf(
        Lesson(1, "Variables", 1_420, 212),
        Lesson(2, "Loops", 1_655, 248),
        Lesson(3, "Functions", 1_892, 281),
        Lesson(4, "Files", 1_530, 229),
    )

    fun lessonFile(l: Lesson) = "$COURSE - Lesson ${two(l.number)} - ${l.name}.mp4"

    /**
     * The course's welcome video, then its lessons, newest first, posted without pictures as
     * screen recordings often are, so each shows the generated cover.
     */
    fun courseItems(pictures: Pictures, chatId: Long, firstId: Long, newest: Int): List<MediaItem> {
        var id = firstId
        fun item(name: String, picture: String?, durationSec: Int, sizeMb: Long, date: Int) = MediaItem(
            chatId = chatId,
            messageId = id++,
            fileId = 0,
            title = name,
            sizeBytes = sizeMb * 1024 * 1024,
            durationSec = durationSec,
            mimeType = "video/mp4",
            thumbnailFileId = 0,
            miniThumbnail = picture?.let(pictures::bytes),
            date = date,
            fileName = name,
            width = 0,
            height = 0,
        )
        val run = lessons.reversed().mapIndexed { index, l ->
            item(lessonFile(l), null, l.durationSec, l.sizeMb, newest - index)
        }
        return run + item("$COURSE - Welcome and setup.mp4", null, 486, 74, newest - run.size)
    }

    /**
     * Two personal videos people share themselves, a concert filmed from the crowd and a day of a
     * road trip, sent as files without a thumbnail, so they show the generated cover.
     */
    fun clipItems(pictures: Pictures, chatId: Long, firstId: Long, newest: Int): List<MediaItem> = listOf(
        MediaItem(
            chatId = chatId, messageId = firstId, fileId = 0, title = "Concert from the crowd",
            sizeBytes = 310L * 1024 * 1024, durationSec = 1_380, mimeType = "video/mp4", thumbnailFileId = 0,
            miniThumbnail = null, date = newest,
            fileName = "Concert from the crowd.mp4", caption = "Concert from the crowd", width = 0, height = 0,
        ),
        MediaItem(
            chatId = chatId, messageId = firstId + 1, fileId = 0, title = "Mountain ride, day 3",
            sizeBytes = 270L * 1024 * 1024, durationSec = 1_162, mimeType = "video/mp4", thumbnailFileId = 0,
            miniThumbnail = null, date = newest - 1,
            fileName = "Mountain ride, day 3.mp4", caption = "Mountain ride, day 3", width = 0, height = 0,
        ),
    )

    // ----------------------------------------------------------------------------------------
    // The library and where the viewer is in it.

    /**
     * Every chat's videos, newest first, and the demo viewer's state over them: a trip video part
     * way through, club and walk clips, a course two lessons in, a few clips put aside for later,
     * and four starred chats.
     */
    class Library(
        pictures: Pictures,
        /** Kept for signature compatibility with callers; frames always use the clip's backdrop. */
        posterThumbnails: Boolean = false,
    ) {
        val cinema = filmItems(pictures, CINEMA, films, firstId = 1_000, newest = 9_000, posterThumbnails = posterThumbnails) +
            episodeItems(pictures, CINEMA, harbourLines, firstId = 1_100, newest = 8_950)
        val anime = episodeItems(pictures, ANIME, skybound, firstId = 1_200, newest = 8_800)
        val study = courseItems(pictures, STUDY, firstId = 1_300, newest = 8_600)
        val nature = episodeItems(pictures, NATURE, wildCoasts, firstId = 1_400, newest = 8_400)
        val clips = clipItems(pictures, CLIPS, firstId = 1_500, newest = 8_200)

        val byChat: Map<Long, List<MediaItem>> = mapOf(CINEMA to cinema, ANIME to anime, STUDY to study, NATURE to nature, CLIPS to clips)
        val all: List<MediaItem> get() = byChat.values.flatten()

        /**
         * The chats starred in this demo, which Home gives a row each: family trips, glider club,
         * study lectures and outdoor walks.
         */
        val favourites = setOf(CINEMA, ANIME, STUDY, NATURE)

        private fun named(part: String) = all.first { part in it.fileName }

        val quietOrbit = named("Trip to the coast")
        private val harbour3 = named("Boat ride")
        private val sky2 = named("Race day")
        private val lesson3 = named("Lesson 03")
        private val ladakh = named("Mountain ride")

        /** Watched to the end: the clips and lessons before the ones in progress. */
        val finished: Set<String> = listOf(
            named("Morning at the dock"), named("Evening talk"), named("First flight"),
            named("Lesson 01"), named("Lesson 02"), named("Welcome and setup"),
        ).mapTo(HashSet()) { it.id }

        /** Where the viewer stopped, as a fraction of each video. */
        private val stopped: List<Pair<MediaItem, Float>> = listOf(
            quietOrbit to 0.57f, harbour3 to 0.38f, sky2 to 0.62f, lesson3 to 0.45f, ladakh to 0.3f,
        )

        fun point(item: MediaItem): com.tmplayer.data.WatchPoint? = stopped.firstOrNull { it.first.id == item.id }?.let { (video, at) ->
            com.tmplayer.data.WatchPoint((video.durationSec * 1000L * at).toLong(), video.durationSec * 1000L)
        }

        fun isFinished(item: MediaItem) = item.id in finished

        val continueWatching: List<com.tmplayer.data.ResumeRecord> = stopped.mapIndexed { index, (item, _) ->
            val at = point(item)!!
            com.tmplayer.data.ResumeRecord(
                chatId = item.chatId, messageId = item.messageId, fileId = item.fileId, title = item.title,
                chatTitle = chatTitle(item.chatId), sizeBytes = item.sizeBytes, durationSec = item.durationSec,
                positionMs = at.positionMs, durationMs = at.durationMs, updatedAt = 1_000L - index,
            )
        }

        val watchLater: List<com.tmplayer.data.WatchLaterRecord> = listOf(
            named("Garden in spring"), named("Seabird cliffs"), named("Paper crafts"), named("Harbour walk.mp4"),
        ).mapIndexed { index, item ->
            com.tmplayer.data.WatchLaterRecord(
                chatId = item.chatId, messageId = item.messageId, fileId = item.fileId, title = item.title,
                fileName = item.fileName, chatTitle = chatTitle(item.chatId), sizeBytes = item.sizeBytes,
                durationSec = item.durationSec, mimeType = item.mimeType, addedAt = 500L - index,
            )
        }

        /** None: personal videos carry no episode codes. */
        val newEpisodes: List<com.tmplayer.data.NewEpisode> = emptyList()

        /** Each Continue and Watch later record's video, for the tiles' pictures. */
        val art: Map<String, MediaItem> = (stopped.map { it.first } + watchLater.mapNotNull { r -> all.firstOrNull { it.chatId == r.chatId && it.messageId == r.messageId } })
            .associateBy { com.tmplayer.data.SettingsStore.progressKey(it.chatId, it.messageId) }
    }

    // ----------------------------------------------------------------------------------------
    // TMDB, AniList and TVmaze as far as the demo library goes.

    /**
     * Answers the metadata lookups for the demo library without a network: TMDB's searches, a
     * title's page with its extras, a show's seasons and episodes with their stills, AniList for
     * the anime, and the pictures by their path. TVmaze finds nothing. [refuse] turns the TMDB key
     * away, as a revoked key would be.
     */
    class Canned(private val pictures: Pictures, private val refuse: Boolean = false) : HttpTransport {
        override suspend fun send(request: HttpRequest): HttpResponse {
            val url = URLDecoder.decode(request.url, "UTF-8")
            val path = url.substringBefore('?')
            if (path.endsWith(".webp")) {
                val bytes = pictures.bytes(path.substringAfterLast('/').removeSuffix(".webp"))
                return if (bytes != null) HttpResponse(200, body = bytes) else HttpResponse(404)
            }
            if (refuse && "themoviedb" in url) return json(401, """{"status_code":7}""")
            if ("api.tvmaze.com" in url) return json(404, "{}")
            if ("graphql.anilist.co" in url) return json(200, anilist(request.body.orEmpty()))
            val query = Regex("""[?&]query=([^&]*)""").find(url)?.groupValues?.get(1)?.let(MetaMatch::normalise)
            val tmdbShows = shows.filter { !it.anime }
            val body = when {
                "search/movie" in path -> """{"results":[${films.firstOrNull { MetaMatch.normalise(it.title) == query }?.let(::movie).orEmpty()}]}"""
                "search/tv" in path -> """{"results":[${tmdbShows.firstOrNull { MetaMatch.normalise(it.title) == query }?.let(::tv).orEmpty()}]}"""
                Regex("""/movie/\d+$""").containsMatchIn(path) -> {
                    val id = path.substringAfterLast('/').toInt()
                    movieExtras(films.firstOrNull { it.tmdbId == id } ?: return json(404, "{}"))
                }
                else -> {
                    val match = Regex("""/tv/(\d+)(?:/season/(\d+)(?:/episode/(\d+))?)?$""").find(path)
                        ?: return json(200, """{"results":[]}""")
                    val show = tmdbShows.firstOrNull { it.id.toString() == match.groupValues[1] } ?: return json(404, "{}")
                    val season = match.groupValues[2]
                    val number = match.groupValues[3]
                    when {
                        season.isEmpty() -> tvExtras(show)
                        season != "1" -> return json(404, "{}")
                        number.isEmpty() -> """{"episodes":[${show.episodes.joinToString(",") { episode(show, it) }}]}"""
                        else -> show.episodes.firstOrNull { it.number.toString() == number }?.let { episode(show, it) } ?: return json(404, "{}")
                    }
                }
            }
            return json(200, body)
        }

        private fun json(code: Int, body: String) = HttpResponse(code, mapOf("Content-Type" to "application/json"), body.toByteArray())
    }

    private fun path(art: Boolean, name: String) = if (art) "\"/$name.webp\"" else "null"

    private fun esc(text: String) = text.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun names(list: List<String>, job: String? = null) =
        list.joinToString(",") { if (job != null) """{"name":"${esc(it)}","job":"$job"}""" else """{"name":"${esc(it)}"}""" }

    private fun dateOrEmpty(year: Int, suffix: String) = if (year > 0) "$year$suffix" else ""

    private fun movie(f: Film) = """{"id":${f.tmdbId},"title":"${esc(f.title)}","original_title":"${esc(f.title)}","release_date":"${dateOrEmpty(f.year, "-03-14")}",
        "overview":"${esc(f.overview)}","poster_path":${path(f.art, f.backdrop)},"backdrop_path":${path(f.art, f.backdrop)}}"""

    /** A clip's page with its extras appended, which is also what a lookup by id reads. */
    private fun movieExtras(f: Film): String {
        val others = films.filter { it !== f }
        return movie(f).dropLast(1) + """,
            "genres":[${names(f.genres)}],"runtime":${(f.durationSec + 59) / 60},"vote_average":0,"vote_count":0,
            "credits":{"cast":[],"crew":[${names(f.directors, "Director")}]},
            "videos":{"results":[]},
            "release_dates":{"results":[${if (f.certification.isBlank()) "" else """{"iso_3166_1":"US","release_dates":[{"certification":"${f.certification}","type":3}]}"""}]},
            "recommendations":{"results":[${others.joinToString(",") { """{"id":${it.tmdbId},"title":"${esc(it.title)}"}""" }}]},
            "similar":{"results":[]}}"""
    }

    private fun tv(s: Show) = """{"id":${s.id},"name":"${esc(s.title)}","original_name":"${esc(s.title)}","first_air_date":"${dateOrEmpty(s.year, "-02-01")}",
        "overview":"${esc(s.overview)}","poster_path":${path(s.art, s.backdrop)},"backdrop_path":${path(s.art, s.backdrop)}}"""

    private fun tvExtras(s: Show) = tv(s).dropLast(1) + """,
        "genres":[${names(s.genres)}],"episode_run_time":[${s.episodes.first().durationSec / 60}],"number_of_seasons":1,"vote_average":0,"vote_count":0,
        "status":"Returning Series","created_by":[${names(s.creators)}],
        "seasons":[{"season_number":1,"episode_count":${s.episodes.size},"air_date":"${dateOrEmpty(s.year, "-02-01")}"}],
        "aggregate_credits":{"cast":[]},
        "content_ratings":{"results":[${if (s.certification.isBlank()) "" else """{"iso_3166_1":"US","rating":"${s.certification}"}"""}]},
        "videos":{"results":[]},
        "recommendations":{"results":[]},"similar":{"results":[]}}"""

    private fun episode(s: Show, e: Episode) = """{"episode_number":${e.number},"season_number":1,"name":"${esc(e.name)}","overview":"${esc(e.overview)}",
        "air_date":"${dateOrEmpty(s.year, "-02-${two(e.number * 7 - 6)}")}","runtime":${e.durationSec / 60},"still_path":${path(s.art, s.still(e))}}"""

    /** AniList's search for the anime by its title; anything else finds nothing. */
    private fun anilist(body: String): String {
        val show = shows.firstOrNull { it.anime && it.title in body } ?: return """{"data":{"Page":{"media":[]}}}"""
        return """{"data":{"Page":{"media":[{"id":${show.id},"format":"TV","seasonYear":${show.year},
            "title":{"romaji":"${esc(show.title)}","english":"${esc(show.title)}","native":""},"synonyms":[],
            "description":"${esc(show.overview)}",
            "coverImage":{"large":"https://s4.anilist.co/${show.poster}.webp"},"bannerImage":"https://s4.anilist.co/${show.backdrop}.webp"}]}}}"""
    }
}

/**
 * [n] in two digits, always Western: `String.format` follows the device's language, and an Arabic or
 * Persian one wrote the file names in its own digits, which the library then could not find by name.
 */
private fun two(n: Int): String = n.toString().padStart(2, '0')
