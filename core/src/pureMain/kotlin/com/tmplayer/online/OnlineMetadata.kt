package com.tmplayer.online

import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import com.tmplayer.data.runCatchingCancellable
import com.tmplayer.data.MediaItem
import com.tmplayer.i18n.Translator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.tmplayer.platform.deviceLocaleTag
import com.tmplayer.platform.IOException
import com.tmplayer.platform.LruMap
import com.tmplayer.platform.PlainLock
import com.tmplayer.platform.monotonicMillis
import com.tmplayer.platform.nowMillis
import com.tmplayer.platform.sha256
import kotlin.concurrent.Volatile
import kotlinx.coroutines.sync.withPermit

/**
 * Posters and overviews for videos, looked up by name: the one place phone, TV and desktop all
 * go through, so the rules below hold the same everywhere.
 *
 * - **Off until asked.** Nothing is looked up until the viewer turns it on in Settings (or from
 *   the detail panel): a lookup sends a video's cleaned name to a provider.
 * - **Providers.** TMDB for films and shows, with the build's key (`TMDB_API_KEY`) or the
 *   viewer's own; TVmaze for shows and their episodes, with no key; AniList for anime, with no
 *   key. A show from TMDB takes its episode from TMDB too, in the UI language; one from TVmaze
 *   from TVmaze. Anime asks AniList first. A detail page with an IMDb id also asks OMDb, with the
 *   viewer's own key or the build's web proxy (`OMDB_PROXY_URL`), for IMDb's, Rotten Tomatoes' and
 *   Metacritic's scores, and Wikidata, with no key, for Rotten Tomatoes' and Metacritic's where
 *   OMDb could not be asked or lacked them; the answer is kept 30 days.
 * - **Safe matching.** Only a title with the same words, or most of them and the same year, is
 *   taken ([MetaMatch]); otherwise the file keeps its own name. `{tmdb-123}` in a name forces it.
 * - **Never in the way.** A refused TMDB key turns TMDB off with a sentence saying so (shows still
 *   come from TVmaze and AniList); a 429 pauses that provider for as long as it asks; offline,
 *   whatever is cached keeps showing. No feature of the app waits on any of this.
 * - **Polite.** One request at a time per provider, spaced to its published limit; one lookup per
 *   title at a time; TVmaze and AniList asked through TMPlayer's shared cache first ([MetaProxy]); everything kept in [cache] for up to six months, with a purge in Settings.
 * - **Language.** Overviews in the UI language where the provider has one, English otherwise.
 */
class OnlineMetadata(
    private val buildKey: String,
    val store: MetaSettingsStore,
    val cache: MetaCacheStore,
    appVersion: String,
    http: HttpTransport = defaultTransport,
    private val now: () -> Long = { nowMillis() },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val language: () -> String = { Translator.messages.tag },
    /** The viewer's region, for the age rating: the device's country, else the US. */
    private val region: () -> String = { MetaRules.region() },
    /** The web proxy that asks OMDb for the other sites' scores ([OmdbApi.PROXY_URL]); blank, with no key of the viewer's own, asks OMDb nothing. */
    private val omdbProxyUrl: String = "",
    /** The build's anime-skip.com client id; blank (the default until the user registers one) asks that site nothing. */
    animeSkipClientId: String = SkipSources.ANIME_SKIP_CLIENT_ID,
    /** For how long things last (pauses, breakers, gaps between calls): a clock the viewer cannot set back. */
    private val elapsed: () -> Long = { monotonicMillis() },
    /** How each provider's hosts are doing, shared by the API calls and the pictures ([SourceHealth]). */
    val health: SourceHealth = SourceHealth(elapsed),
    /** TMPlayer's own way to TMDB for a network that blocks it ([TmdbRoute]); a test points it elsewhere. */
    tmdbRoute: String = TmdbApi.ROUTE,
    /** TMPlayer's cache for TVmaze and AniList, asked before them ([MetaProxy]); blank asks them directly. */
    metaProxy: String = MetaProxy.BASE,
    /** The reviewer demo's lookups (CP35): its clips have no online match to fix, so no "Why no poster?" line. */
    val demo: Boolean = false,
    /** The device's own locale, not this app's language: whether it is in Spain ([SpanishTitles]). */
    private val deviceTag: () -> String = { deviceLocaleTag() },
) {
    /**
     * Every call goes through [health]: counted, logged once a minute per host, skipped while its
     * breaker is open; a TMDB call the network will not let through goes through [TmdbRoute]; a
     * TVmaze or AniList call asks TMPlayer's cache first ([MetaProxy]).
     */
    private val net = MetaProxy(TmdbRoute(WatchedTransport(http, health), health, tmdbRoute, elapsed, sleep), metaProxy, now)

    /**
     * Moves on when an unknown answer is worth asking for again ([MetaEpoch]): [networkChanged], a
     * host whose breaker had opened answering again, and the end of a pause a 429 or 503 asked for.
     * The tiles on screen with no answer wait on it.
     */
    val epoch = MetaEpoch(elapsed)

    init {
        com.tmplayer.data.LibraryIndex.genresOn = store.now.enabled
        health.onRecovered = { epoch.bump() }
        health.onPaused = { epoch.resumeAfter(it) }
    }

    /**
     * Another network, or the same one back (Android's NetworkMonitor; Telegram reconnecting on the
     * desktop and iOS, [telegramReconnected]): every host gets a fresh chance and the tiles on screen
     * with no answer ask again. Cached answers are not asked for.
     */
    fun networkChanged() {
        health.networkChanged()
        net.networkChanged()
        fanartPausedUntil = 0L
        fanartUnconfigured = false
        resolvePausedUntil = 0L
        unsetLogoUntil.clear()
        epoch.forgetPauses()
        epoch.bump()
    }

    /** The app went out of view or came back: a pause that ends meanwhile is acted on once it is back. */
    fun setForeground(visible: Boolean) {
        epoch.foreground.value = visible
    }

    /**
     * Telegram's connection came back after being down. Where the platform tells [networkChanged]
     * itself ([platformWatchesNetwork], Android), that is enough; elsewhere this stands in for it.
     */
    fun telegramReconnected() {
        if (!platformWatchesNetwork) networkChanged()
    }

    private val userAgent = "TMPlayer/$appVersion (+https://tmplayer.org)"
    private val tmdb = TmdbApi(net, RateLimiter(TmdbApi.GAP_MS, elapsed, sleep), userAgent)
    private val tvmaze = TvMazeApi(net, RateLimiter(TvMazeApi.GAP_MS, elapsed, sleep), userAgent)
    private val anilist = AniListApi(net, RateLimiter(AniListApi.GAP_MS, elapsed, sleep), userAgent)
    private val kitsu = KitsuApi(net, RateLimiter(KitsuApi.GAP_MS, elapsed, sleep), userAgent)
    private val jikan = JikanApi(net, RateLimiter(JikanApi.GAP_MS, elapsed, sleep), userAgent)
    private val omdb = OmdbApi(net, RateLimiter(OmdbApi.GAP_MS, elapsed, sleep), userAgent, omdbProxyUrl)
    private val wikidata = WikidataApi(net, RateLimiter(WikidataApi.GAP_MS, elapsed, sleep), userAgent)
    private val fanart = FanartApi(net, RateLimiter(FanartApi.GAP_MS, elapsed, sleep), userAgent, metaProxy)
    private val resolveApi = ResolveApi(net, userAgent, metaProxy)
    /**
     * Pictures fetched side by side. They come from the providers' image CDNs, which carry no
     * request limit of their own, so they are not queued behind one another as the API calls are:
     * a row of ten posters spaced 50 ms apart, each over a fresh connection, was most of the wait
     * for Home's posters (2026-10-21).
     */
    private val imageGate = TurnGate(IMAGE_PARALLEL) { Turns.ahead(3, 2, 1) }

    /** Lookups that go to the providers, side by side. */
    private val lookupGate = TurnGate(LOOKUP_PARALLEL) { Turns.ahead(3, 2, 2) }
    private val skipApi = SkipTimesApi(
        net,
        RateLimiter(SkipTimesApi.INTRO_GAP_MS, elapsed, sleep),
        RateLimiter(SkipTimesApi.ANISKIP_GAP_MS, elapsed, sleep),
        userAgent,
    )
    private val animeSkip = AnimeSkipApi(net, RateLimiter(AnimeSkipApi.GAP_MS, elapsed, sleep), userAgent, animeSkipClientId, now)
    private val idMap = IdMapApi(net, RateLimiter(IdMapApi.GAP_MS, elapsed, sleep), userAgent)
    private val idMaps = LruMap<String, AnimeIds>(64)
    private var animeSkipPausedUntil = 0L
    private var idMapPausedUntil = 0L

    private val locks = HashMap<String, Mutex>()
    private val locksLock = PlainLock()
    /** The answers [claimSeasonRead] has looked at, and how many of them it asked again. */
    private val seasonLooked = HashSet<String>()
    private var seasonReads = 0
    private val memory = LruMap<String, MetaResult>(MEMORY_ENTRIES)
    private val resolveItemMemory = LruMap<String, EdgeCachedAnswer>(MEMORY_ENTRIES)
    private val resolveBatchLock = PlainLock()
    private val resolveBuckets = HashMap<Long, ResolveBucket>()
    @Volatile
    private var resolvePausedUntil = 0L
    private val pausedUntil = HashMap<MetaProvider, Long>()
    private val pausedLock = PlainLock()

    val settings: StateFlow<MetaSettings> get() = store.settings

    private val brought = MutableStateFlow(0)

    /** Moves each time a lookup brings a film's answer, or a show's [MetaInfo.titleSeason], into memory: a listing may join or move its cards. */
    val filmsBrought: StateFlow<Int> get() = brought

    private fun counted(result: MetaResult): MetaResult = result.also {
        if (it is MetaResult.Found && (it.info.kind != MetaKind.Show || it.info.titleSeason != null)) brought.update { n -> n + 1 }
    }

    /** Whether this build carries a TMDB key of its own. */
    val buildHasKey: Boolean get() = buildKey.isNotBlank()

    /** Whether this build carries an OMDb key of its own. */
    val buildHasOmdbKey: Boolean get() = omdbProxyUrl.isNotBlank()

    fun setEnabled(value: Boolean) {
        store.update { it.copy(enabled = value, offByChoice = !value) }
        com.tmplayer.data.LibraryIndex.genresOn = value
    }

    /**
     * Keeps the genres of [info] with [item] in the index, for the Genre chip, and its release
     * days. No request. [replaces]: the viewer picked this title, so what it does not say is taken off.
     */
    fun noteGenres(item: MediaItem, info: MetaInfo, replaces: Boolean = false) {
        if (!store.now.enabled) return
        val at = (now() / 1000).toInt()
        if (info.genreMask != 0L || replaces) com.tmplayer.data.LibraryIndex.setGenres(mapOf(item.id to info.genreMask), at)
        val film = info.kind == MetaKind.Film
        val season = if (film) null else info.episode?.season ?: item.parsedName.season ?: info.titleSeason
        val number = info.episode?.number ?: item.parsedName.episode
        // The premiere is the first season's day, not a later one's.
        val released = if (film) info.released else info.seasonDays[season] ?: info.released.takeIf { season == null || season == 1 }
        val aired = if (film) null else releaseDay(info.episode?.airDate)
            ?: releaseDay(info.lastAired?.takeIf { it.season == season && it.episode == number }?.airDate)
        if (released != null || aired != null || replaces) {
            com.tmplayer.data.LibraryIndex.setReleased(item.id, released, aired, at, replaces)
        }
    }

    fun setSkipTimes(value: Boolean) = store.update { it.copy(skipTimes = value) }

    /** Trailers in TMPlayer's own player ([MetaSettings.trailersInApp]), or in the YouTube app and the browser. */
    fun setTrailersInApp(value: Boolean) = store.update { it.copy(trailersInApp = value) }

    /** Search reads the viewer's own chats alone ([MetaSettings.searchOnlyMine]): no online titles, no Where to watch. */
    fun setSearchOnlyMine(value: Boolean) = store.update { it.copy(searchOnlyMine = value) }

    /** What the player does at [group]'s stretches: ask, skip by itself, or leave them alone. */
    fun setSkipMode(group: SkipGroup, mode: SkipMode) = store.update { it.copy(skipModes = it.skipModes.with(group, mode)) }

    /** The viewer's own TMDB key; blank goes back to the build's. A new key gets a fresh chance. */
    fun setOwnKey(key: String) = store.update { it.copy(ownKey = key.trim(), refusedKey = "", refusedAt = 0) }

    /** Titles and posters asked for in the other Spanish: the tiles on screen with no answer ask again. */
    fun setSpanishTitles(choice: SpanishTitles) {
        store.update { it.copy(spanishTitles = choice) }
        epoch.bump()
    }

    /**
     * The viewer's own OMDb key; blank goes back to the build's. A new key gets a fresh chance:
     * the pause is lifted, and pages whose scores came from Wikidata alone ask OMDb on the next visit.
     */
    fun setOmdbKey(key: String) {
        store.update { it.copy(omdbKey = key.trim(), omdbRefusedKey = "") }
        omdbPausedUntil = 0
    }

    /** What Settings says about OMDb. */
    fun omdbState(s: MetaSettings = store.now): OmdbState {
        val own = s.omdbKey.isNotBlank()
        return when {
            own && s.omdbRefusedKey.isNotEmpty() && s.omdbRefusedKey == print(s.omdbKey) -> OmdbState.OwnKeyRefused
            own -> OmdbState.OwnKey
            omdbProxyUrl.isNotBlank() -> OmdbState.AppKey
            else -> OmdbState.NoKey
        }
    }

    /** True when OMDb can be asked right now: a key it has not refused, and no pause. */
    private fun omdbUsable(s: MetaSettings = store.now): Boolean =
        omdbState(s).let { it == OmdbState.AppKey || it == OmdbState.OwnKey } && now() >= omdbPausedUntil

    /** What Settings says about TMDB, whether or not lookups are on. */
    fun tmdbState(s: MetaSettings = store.now): TmdbState {
        val own = s.ownKey.isNotBlank()
        val key = activeKey(s)
        return when {
            key.isBlank() -> TmdbState.NoKey
            refused(s, key, own) -> if (own) TmdbState.OwnKeyRefused else TmdbState.AppKeyRefused
            own -> TmdbState.OwnKey
            else -> TmdbState.AppKey
        }
    }

    /** True when TMDB can be asked right now. */
    private fun tmdbUsable(s: MetaSettings): Boolean =
        tmdbState(s).let { it == TmdbState.AppKey || it == TmdbState.OwnKey }

    private fun activeKey(s: MetaSettings): String = s.ownKey.ifBlank { buildKey }

    /** The build's key is retried once a day after a refusal, in case it was a blip; the viewer's own until they change it. */
    private fun refused(s: MetaSettings, key: String, own: Boolean): Boolean =
        s.refusedKey.isNotEmpty() && s.refusedKey == print(key) && (own || now() - s.refusedAt < REFUSED_RETRY_MS)

    private fun print(key: String): String =
        sha256(key.encodeToByteArray()).take(6).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

    /** [language], as Spain's or Latin America's Spanish where the app is in Spanish ([SpanishTitles]). */
    private fun askedTag(): String {
        val ui = language()
        return if (SpanishTitles.applies(ui)) store.now.spanishTitles.tag(ui, deviceTag()) else ui
    }

    /**
     * The language tag TMDB is asked in: the UI's as a BCP 47 tag with its region, the pseudo-locales
     * and plain English as en-US. The region matters: bare `pt` returns Portugal's titles (Vaiana),
     * `pt-BR` Brazil's (Moana), and TMDB has no `es-419`, only `es-MX` and `es-ES`. Underscored
     * (`pt_BR`) and lower case (`pt-br`) spellings are put right, and a tag that already has a
     * region is kept.
     */
    fun tmdbLanguage(tag: String = askedTag()): String {
        val parts = tag.trim().replace('_', '-').split('-').filter { it.isNotEmpty() }
        val language = parts.firstOrNull()?.lowercase() ?: return ENGLISH
        if (language.startsWith("en")) return ENGLISH
        val region = parts.drop(1).firstOrNull { it.length == 2 || (it.length == 3 && it.all(Char::isDigit)) }?.uppercase()
        val script = parts.drop(1).firstOrNull { it.length == 4 }?.lowercase()
        return when {
            // Latin America has one Spanish catalogue and TMDB no tag for it: Mexico's is its biggest.
            language == "es" && (region == null || region == "419") -> "es-MX"
            language == "pt" && region == null -> "pt-BR"
            // Hans and Hant without a region: the mainland's and Taiwan's.
            language == "zh" && region == null -> if (script == "hant") "zh-TW" else "zh-CN"
            region != null -> "$language-$region"
            else -> language
        }
    }

    // ---- lookups ------------------------------------------------------------------------------

    /** Whether [peek] could answer anything: lookups on, and an answer in memory. */
    fun mayKnow(): Boolean = store.now.enabled && memory.size > 0

    /** What is already known for [query] in memory, for the first frame. Never touches the disk or the network. */
    fun peek(query: MetaQuery): MetaResult? {
        if (!store.now.enabled) return MetaResult.Off
        val lang = tmdbLanguage()
        return withOthers(query) { memory[keyOf(it, lang, memoryOnly = true)] }
    }

    /**
     * [read] of [query], then of its other names. Where the name found nothing, the first of them to
     * find something wins. Where it found a title, only a caption that states a year, for a name
     * that states none, can take its place, and only by finding exactly what it says. One not yet
     * read leaves the whole question unanswered (null).
     */
    private inline fun withOthers(query: MetaQuery, read: (MetaQuery) -> MetaResult?): MetaResult? {
        val first = read(query)
        val dated = if (query.year == null && !query.fallbackOnly) query.others.firstOrNull { it.year != null } else null
        val asked = when (first) {
            is MetaResult.NoMatch -> query.others
            is MetaResult.Found -> listOfNotNull(dated?.takeUnless { first.info.says(it) })
            else -> return first
        }
        if (asked.isEmpty()) return first
        for ((other, ask) in query.others.zip(query.otherQueries())) {
            if (other !in asked) continue
            val result = read(ask) ?: return null
            // The post's own words, title and year both, back it as a link there would.
            if (result is MetaResult.Found && result.info.says(other)) return MetaResult.Found(result.info.copy(linked = true))
            if (first is MetaResult.NoMatch && result !is MetaResult.NoMatch) return result
        }
        return first
    }

    /** Whether this is the very title and year [other] states, "&", "and" and "e" taken as one. */
    private fun MetaInfo.says(other: OtherTitle): Boolean {
        val stated = other.year ?: return false
        val own = year ?: return false
        fun words(text: String) = MetaMatch.normalise(text).split(' ').filterNot { it == "and" || it == "e" }
        return kotlin.math.abs(stated - own) <= 1 && words(title) == words(other.title)
    }

    /**
     * The poster and overview for [query]: from memory, then the disk cache, then the providers
     * (falling back to per-chat batch-8 `POST /tmdb/resolve` on `NoMatch` or low [ParseConfidence]).
     * Two callers asking for the same title wait for one lookup. Its [MetaQuery.others] are asked
     * as [withOthers] says.
     */
    // Never null: every [lookupOne] answers.
    suspend fun lookup(query: MetaQuery): MetaResult = withOthers(query) { lookupOne(it) } ?: MetaResult.NoMatch

    private suspend fun lookupOne(query: MetaQuery): MetaResult {
        if (!store.now.enabled) return MetaResult.Off
        val lang = tmdbLanguage()
        val key = keyOf(query, lang)
        (memory[key] ?: remembered(key)?.let(::counted))?.let { kept ->
            return if (claimSeasonRead(key, query, kept)) readSeason(key, query, lang, kept) else kept
        }
        return lockFor(key).withLock {
            remembered(key)?.let { return@withLock it }
            // Only the providers are waited for: memory and the disk answered above.
            val (result, keep) = if (askedByViewer()) resolve(query, lang) else lookupGate.withTurn { resolve(query, lang) }
            if (result is MetaResult.Unavailable) {
                cache.staleAnswer(key)?.let { stale ->
                    memory[key] = stale
                    return@withLock counted(stale)
                }
            }
            if (keep) {
                // Read again: the show's answer, just looked up, may have named the season.
                val under = keyOf(query, lang)
                cache.putAnswer(under, result)
                memory[under] = result
                val _ = counted(result)
            }
            result
        }
    }

    /**
     * Whether [kept], a show's answer from before seasons were named, is to be asked again now:
     * only where the title could be a season's name (it is not the show's own), each key looked at
     * once, and [SEASON_READS] at most in one run, so a first start sends no burst. The rest wait
     * for a later run.
     */
    private fun claimSeasonRead(key: String, query: MetaQuery, kept: MetaResult): Boolean {
        val info = (kept as? MetaResult.Found)?.info ?: return false
        if (query.wantsEpisode || info.kind != MetaKind.Show || info.provider != MetaProvider.Tmdb || info.titleSeason != null) return false
        if (MetaMatch.normalise(query.title) == MetaMatch.normalise(info.title)) return false
        if (!locksLock.locked { seasonLooked.add(key) }) return false
        if (!cache.seasonsUnread(key)) return false
        return locksLock.locked { (seasonReads < SEASON_READS).also { if (it) seasonReads++ } }
    }

    /** [kept] asked again; a failure, or no show this time, leaves it standing. */
    private suspend fun readSeason(key: String, query: MetaQuery, lang: String, kept: MetaResult): MetaResult = lockFor(key).withLock {
        val (result, keep) = resolve(query, lang)
        if (!keep || result !is MetaResult.Found) return@withLock kept
        cache.putAnswer(key, result)
        memory[key] = result
        counted(result)
    }

    /**
     * Convenience lookup for a [MediaItem] with its optional chat context: excludes camera/personal
     * clips (`VID_`, `IMG_`, `PXL_`, `DSC_`, `WhatsApp Video`, `Screen Recording`, etc.) and excludes
     * 1:1 private user chat titles while allowing channel/supergroup/topic titles to resolve bare
     * episode files (`S01E01.mkv`).
     */
    suspend fun lookup(
        item: MediaItem,
        chatTitle: String? = null,
        chatKind: com.tmplayer.data.ChatKind? = null,
        topicTitle: String? = null,
        showOnly: Boolean = false,
    ): MetaResult {
        if (!store.now.enabled) return MetaResult.Off
        val rawName = item.fileName.ifBlank { item.nameForParsing }
        val built = MetaQuery.forResolve(
            fileName = rawName,
            caption = item.caption.ifBlank { null },
            chatId = item.chatId,
            chatTitle = chatTitle,
            chatKind = chatKind,
            topicTitle = topicTitle,
            durationSec = item.durationSec,
        ) ?: return MetaResult.NoMatch
        return lookup(if (showOnly) built.showOnly() else built)
    }

    // ---- choosing the right title --------------------------------------------------------------

    private val choicesMemory = LruMap<String, List<PosterChoice>>(CHOICES_MEMORY_ENTRIES)

    /**
     * The titles TMDB has that [query] could mean, for "Choose the right poster": films and shows,
     * each searched with the year and without it (so the right one is there when the file's year is
     * off), merged and ranked by [PosterChoiceRules.merge]. Up to four calls through the same rate
     * limiter as every lookup, asked only when the viewer opens the picker, and kept in memory only
     * for this run. Offline, throttled, refused and "no key" are answers of their own
     * ([PosterChoices]); this never throws. A forced id in [query] is ignored: the search is for
     * the name.
     */
    suspend fun candidates(query: MetaQuery): PosterChoices {
        val s = store.now
        if (!s.enabled) return PosterChoices.Off
        if (!tmdbUsable(s)) return PosterChoices.NoKey
        val title = query.title.trim()
        if (title.isEmpty()) return PosterChoices.Found(emptyList())
        val lang = tmdbLanguage()
        val key = listOf(title.lowercase(), query.year?.toString().orEmpty(), query.kind.name, query.languages.joinToString(","), lang).joinToString("|")
        locksLock.locked { choicesMemory[key] }?.let { return PosterChoices.Found(it) }
        return try {
            askedByViewer { askCandidates(activeKey(s), query.copy(title = title), lang, key) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            PosterChoices.Unavailable
        }
    }

    private suspend fun askCandidates(apiKey: String, query: MetaQuery, lang: String, memoryKey: String): PosterChoices {
        val lists = ArrayList<Pair<Boolean, List<MetaCandidate>>>()
        var blocked = false
        val years = listOf(query.year, null).distinct()
        // The kind the file looks like first, so a throttle part way still leaves its titles.
        for (film in if (query.kind == MetaKind.Film) listOf(true, false) else listOf(false, true)) {
            for (year in years) {
                if (paused(MetaProvider.Tmdb)) {
                    blocked = true
                    continue
                }
                val reply = retrying { if (film) tmdb.searchMovie(apiKey, query.title, year, lang) else tmdb.searchTv(apiKey, query.title, year, lang) }
                val problem = trouble(MetaProvider.Tmdb, reply, apiKey)
                when {
                    problem == null -> lists += film to (reply as MetaReply.Ok).value
                    problem === Outcome.Blocked -> blocked = true
                }
            }
        }
        // A key TMDB just turned down is a message of its own, not a throttle to wait out.
        if (lists.isEmpty() && !tmdbUsable(store.now)) return PosterChoices.NoKey
        // Nothing learned and something in the way: say so, so Try again is offered; never "no titles".
        if (lists.isEmpty() && blocked) return PosterChoices.Unavailable
        val choices = PosterChoiceRules.merge(query, lists)
        // A partial answer (one search was throttled) is shown but not kept, so a later try fills it in.
        if (!blocked) locksLock.locked { choicesMemory[memoryKey] = choices }
        return PosterChoices.Found(choices)
    }

    private val watchMemory = LruMap<String, WhereToWatch>(CHOICES_MEMORY_ENTRIES)

    /**
     * Where [choice] can be watched legally in the viewer's region (HX41's "Where to watch"): one
     * TMDB call through the same rate limiter, asked only when the viewer opens the sheet, kept in
     * memory for this run. Names of services only, no links. Never throws.
     */
    suspend fun whereToWatch(choice: PosterChoice): WhereToWatch {
        val s = store.now
        if (!s.enabled) return WhereToWatch.Off
        if (!tmdbUsable(s)) return WhereToWatch.NoKey
        if (choice.tmdbId <= 0) return WhereToWatch.Unavailable
        val region = region()
        val key = "${choice.onlineKey}|$region"
        locksLock.locked { watchMemory[key] }?.let { return it }
        if (paused(MetaProvider.Tmdb)) return WhereToWatch.Unavailable
        val apiKey = activeKey(s)
        return try {
            val reply = askedByViewer { retrying { tmdb.watchProviders(apiKey, !choice.show, choice.tmdbId.toString(), region) } }
            val problem = trouble(MetaProvider.Tmdb, reply, apiKey)
            val answer = when {
                problem == null -> (reply as MetaReply.Ok).value.let { if (it.isEmpty) WhereToWatch.NoneHere(it.region) else WhereToWatch.Found(it) }
                // A 404 is TMDB saying it has no such title: nothing listed, said plainly.
                problem === Outcome.Nothing -> WhereToWatch.NoneHere(region.uppercase())
                !tmdbUsable(store.now) -> WhereToWatch.NoKey
                else -> WhereToWatch.Unavailable
            }
            if (answer is WhereToWatch.Found || answer is WhereToWatch.NoneHere) locksLock.locked { watchMemory[key] = answer }
            answer
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            WhereToWatch.Unavailable
        }
    }

    /**
     * The key [query]'s answer is read and kept under. An episode asked of the season its title
     * names ([MetaInfo.titleSeason]) has one of its own, or "Show - 01" and "Show S01E01" of that
     * title would share one answer. [memoryOnly] for a caller that may not read the disk.
     */
    private fun keyOf(query: MetaQuery, lang: String, memoryOnly: Boolean = false): String {
        val key = keptKey(query, lang, memoryOnly)
        if (!query.wantsEpisode || query.seasonExplicit) return key
        val showKey = keptKey(query.showOnly(), lang, memoryOnly)
        val show = if (memoryOnly) memory[showKey] else remembered(showKey)
        if ((show as? MetaResult.Found)?.info?.titleSeason == null) return key
        return keptKey(query, lang, memoryOnly, "|titled")
    }

    /**
     * [MetaQuery.cacheKey], or the key an answer already stands under from when vowel signs were
     * dropped. Two titles shared such a key, so its answer is taken only where the title it names
     * is this one, or is written without such signs and cannot tell them apart.
     */
    private fun keptKey(query: MetaQuery, lang: String, memoryOnly: Boolean, suffix: String = ""): String {
        val key = query.cacheKey(lang) + suffix
        val old = (query.keyDroppingMarks(lang) ?: return key) + suffix
        fun read(at: String) = if (memoryOnly) memory[at] else remembered(at)
        if (read(key) != null) return key
        val info = (read(old) as? MetaResult.Found)?.info ?: return key
        val wanted = MetaMatch.normalise(query.title)
        val named = MetaMatch.normalise(info.title)
        return if (named == wanted || named == MetaMatch.normaliseDroppingMarks(info.title)) old else key
    }

    private fun remembered(key: String): MetaResult? {
        memory[key]?.let { return it }
        val stored = cache.answer(key) ?: return null
        memory[key] = stored
        return stored
    }

    private fun lockFor(key: String): Mutex = locksLock.locked {
        if (locks.size > MEMORY_ENTRIES) locks.entries.removeAll { !it.value.isLocked }
        locks.getOrPut(key) { Mutex() }
    }

    /** The answer, and whether it may be kept: only what every provider could be asked about is. */
    private suspend fun resolve(query: MetaQuery, lang: String): Pair<MetaResult, Boolean> {
        if (query.wantsEpisode) {
            val showQuery = query.showOnly()
            val showKey = showQuery.cacheKey(lang)
            val show = lookup(showQuery)
            if (show !is MetaResult.Found) {
                // T1.17: "Title N" + episode + no explicit season that missed -> search "Title"
                // and take N as the season when that show has at least N seasons.
                if (show is MetaResult.NoMatch && !query.seasonExplicit && query.tmdbId == null && !query.fromLink) {
                    val split = splitTrailingSeason(query.title)
                    if (split != null) {
                        val (baseTitle, impliedSeason) = split
                        val baseShow = lookup(showQuery.copy(title = baseTitle))
                        if (baseShow is MetaResult.Found) {
                            val seasons = seasonCountOf(baseShow.info)
                            if (seasons != null && seasons >= impliedSeason) {
                                val (episode, complete) = episodeFor(
                                    baseShow.info,
                                    query.copy(title = baseTitle, season = impliedSeason, seasonExplicit = true),
                                    lang,
                                )
                                return MetaResult.Found(baseShow.info.copy(episode = episode?.let { withoutForeignWords(it, query.guests) }, titleSeason = null)) to complete
                            }
                        }
                    }
                }
                return show to (show is MetaResult.NoMatch)
            }
            val (episode, complete) = episodeFor(show.info, query, lang)
            return MetaResult.Found(show.info.copy(episode = episode?.let { withoutForeignWords(it, query.guests) })) to complete
        }
        if (query.resolveContext?.edgeOnly == true) {
            return resolveEdgeFallback(query, lang, noLocalTmdbKey = !tmdbUsable(store.now), hadDeterministicProviders = false)
        }
        // Another name is taken on a year or a fitting length, never on a title alone: with neither
        // there is nothing to ask ([MetaQuery.usesDuration] has [pickVerified] check the length).
        if (query.fallbackOnly && query.year == null && !query.usesDuration) return MetaResult.NoMatch to true
        var networkBlocked = false
        var noLocalTmdbKey = false
        val order = when {
            query.fallbackOnly -> listOf(MetaProvider.Tmdb)
            query.kind == MetaKind.Film && query.anime -> listOf(MetaProvider.Tmdb, MetaProvider.AniList)
            query.kind == MetaKind.Film -> listOf(MetaProvider.Tmdb)
            query.anime -> listOf(MetaProvider.AniList, MetaProvider.Tmdb, MetaProvider.TvMaze)
            else -> listOf(MetaProvider.Tmdb, MetaProvider.TvMaze)
        }
        var lowConfidenceUnbacked: MetaInfo? = null
        val isLowConfidence = query.tmdbId == null && !query.fromLink && query.resolveContext?.let { ctx ->
            ParseConfidence.levelOf(ctx.fileName, ctx.caption.ifBlank { null }) == ParseConfidence.Level.Low
        } == true

        for (provider in order) {
            if (provider == MetaProvider.Tmdb && tmdbState(store.now) == TmdbState.NoKey) {
                noLocalTmdbKey = true
                continue
            }
            when (val outcome = ask(provider, query, lang)) {
                is Outcome.Found -> {
                    val info = outcome.info
                    if (isLowConfidence && !info.linked && !query.usesDuration) {
                        val parsed = com.tmplayer.data.ParsedName(title = query.title, year = query.year, season = query.season, episode = query.episode)
                        if (MetaConfidence.basis(parsed, info, query.durationSec) == null) {
                            if (lowConfidenceUnbacked == null) lowConfidenceUnbacked = info
                            continue
                        }
                    }
                    return MetaResult.Found(info) to true
                }
                Outcome.Nothing -> Unit
                Outcome.Blocked -> networkBlocked = true
            }
        }
        val hasChannelContext = query.resolveContext?.let { ctx ->
            ParseConfidence.scrubChatTitle(ctx.chatId, ctx.chatTitle, ctx.chatKind, ctx.topicTitle) != null
        } == true
        val eligibleForEdge = !query.fallbackOnly && (isLowConfidence || hasChannelContext || noLocalTmdbKey)
        if (!networkBlocked && eligibleForEdge && query.tmdbId == null && !query.fromLink && resolveApi.configured) {
            val (edgeResult, edgeKeep) = resolveEdgeFallback(
                query = query,
                lang = lang,
                noLocalTmdbKey = noLocalTmdbKey,
                hadDeterministicProviders = !noLocalTmdbKey || order.size > 1,
            )
            if (edgeResult is MetaResult.Found || lowConfidenceUnbacked == null) {
                return edgeResult to edgeKeep
            }
        }
        if (lowConfidenceUnbacked != null) {
            return MetaResult.Found(lowConfidenceUnbacked) to true
        }
        return if (networkBlocked || noLocalTmdbKey) MetaResult.Unavailable to false else MetaResult.NoMatch to true
    }

    private class EdgeCachedAnswer(val info: MetaInfo?)

    private sealed interface EdgeWaitOutcome {
        data class Ok(val info: MetaInfo?) : EdgeWaitOutcome
        data object Unavailable : EdgeWaitOutcome
    }

    private class ResolveWaiter(
        val item: ParseConfidence.ResolveAskItem,
        val deferred: CompletableDeferred<EdgeWaitOutcome>,
    )

    private class ResolveBucket {
        var hasLeader: Boolean = false
        var fullSignal: CompletableDeferred<Unit> = CompletableDeferred()
        val waiters: ArrayList<ResolveWaiter> = ArrayList()
    }

    private fun buildEdgeAskItem(query: MetaQuery): ParseConfidence.ResolveAskItem? {
        val ctx = query.resolveContext
        ctx?.prebuilt?.let { return it }
        val fileName = ctx?.fileName ?: query.title
        val caption = ctx?.caption?.ifBlank { null }
        return ParseConfidence.buildResolveItem(
            fileName = fileName,
            caption = caption,
            chatId = ctx?.chatId ?: 0L,
            chatTitle = ctx?.chatTitle,
            chatKind = ctx?.chatKind,
            topicTitle = ctx?.topicTitle,
            durationSec = query.durationSec,
            hints = query.hints,
            fallbackYear = query.year,
            fallbackSeason = query.season,
            fallbackEpisode = query.episode,
            fallbackLanguages = query.languages,
            fallbackAnime = query.anime,
        )
    }

    private suspend fun resolveEdgeFallback(
        query: MetaQuery,
        lang: String,
        noLocalTmdbKey: Boolean,
        hadDeterministicProviders: Boolean,
    ): Pair<MetaResult, Boolean> {
        if (!store.now.enabled) return MetaResult.Off to false
        if (!resolveApi.configured) {
            return (if (noLocalTmdbKey && !hadDeterministicProviders) MetaResult.Unavailable else MetaResult.NoMatch) to !noLocalTmdbKey
        }
        val askItem = buildEdgeAskItem(query)
            ?: return (if (noLocalTmdbKey && !hadDeterministicProviders) MetaResult.Unavailable else MetaResult.NoMatch) to !noLocalTmdbKey

        resolveItemMemory[askItem.sig]?.let { cached ->
            val info = cached.info?.let { localizeEdgeInfo(it, lang) }
            return (if (info != null) MetaResult.Found(info) else MetaResult.NoMatch) to true
        }

        // Refused by a pause is no answer: the tile asks again when it is over.
        if (elapsed() < resolvePausedUntil) return MetaResult.Unavailable to false

        val chatKey = query.resolveContext?.chatId ?: 0L
        return when (val outcome = enqueueEdgeResolve(chatKey, askItem)) {
            is EdgeWaitOutcome.Ok -> {
                resolveItemMemory[askItem.sig] = EdgeCachedAnswer(outcome.info)
                val info = outcome.info?.let { localizeEdgeInfo(it, lang) }
                (if (info != null) MetaResult.Found(info) else MetaResult.NoMatch) to true
            }
            EdgeWaitOutcome.Unavailable -> MetaResult.Unavailable to false
        }
    }

    /**
     * The poster to show (T30): a titled TMDB one (UI language, English, original), else IMDb's through
     * OMDb when the title has an IMDb id and OMDb can be asked, else the wordless one, else [fallback]
     * (TMDB's own pick). With no TMDB poster listed at all, [fallback] stands in as before.
     */
    private suspend fun pickPoster(posters: List<MetaPoster>, lang: String, original: String, imdbId: String?, fallback: String?): String? {
        val picked = MetaRules.poster(posters, lang, original) ?: return fallback
        if (!MetaRules.wordless(picked)) return tmdb.posterUrl(picked)
        val imdbPoster = imdbId?.takeIf { omdbUsable() }?.let { id ->
            (omdb.poster(store.now.omdbKey, id) as? MetaReply.Ok)?.value?.takeIf { hostOf(it) in IMAGE_HOSTS }
        }
        return imdbPoster ?: tmdb.posterUrl(picked)
    }

    private suspend fun localizeEdgeInfo(info: MetaInfo, lang: String): MetaInfo {
        if (lang == ENGLISH || info.provider != MetaProvider.Tmdb) return info
        val s = store.now
        if (paused(MetaProvider.Tmdb) || !tmdbUsable(s)) return info
        val apiKey = activeKey(s)
        val ui = lang.substringBefore('-').lowercase()
        val film = info.kind == MetaKind.Film
        val imageLangs = listOf(ui, "en", "null", info.originalLanguage.lowercase()).filter { it.isNotBlank() }.distinct()
        val localized = retrying { tmdb.localized(apiKey, film, info.id, lang, imageLangs) }
        if (localized !is MetaReply.Ok) return info
        val (local, posters) = localized.value
        val original = local.originalLanguage.ifBlank { info.originalLanguage }
        val poster = pickPoster(posters, lang, original, local.imdbId, local.posterUrl ?: info.posterUrl)
        return info.copy(
            title = local.names.firstOrNull { it.isNotBlank() } ?: info.title,
            overview = local.overview.ifBlank { info.overview },
            posterUrl = poster,
            backdropUrl = local.backdropUrl ?: info.backdropUrl,
            language = if (local.overview.isNotBlank()) lang else info.language,
            originalLanguage = original.lowercase(),
        )
    }

    /**
     * Enqueues [item] into the per-chat batch-8 coalescer: the first caller in [chatKey]'s window
     * yields and waits a brief micro-batch window (or flushes immediately once 8 items arrive) so
     * opening a chat with 8 noisy files sends 1 single `POST /tmdb/resolve` instead of 8 serial calls.
     */
    private suspend fun enqueueEdgeResolve(chatKey: Long, item: ParseConfidence.ResolveAskItem): EdgeWaitOutcome {
        val deferred = CompletableDeferred<EdgeWaitOutcome>()
        var isLeader = false
        var fullSignal: CompletableDeferred<Unit>? = null
        resolveBatchLock.locked {
            val bucket = resolveBuckets.getOrPut(chatKey) { ResolveBucket() }
            bucket.waiters += ResolveWaiter(item, deferred)
            if (!bucket.hasLeader) {
                bucket.hasLeader = true
                isLeader = true
                fullSignal = bucket.fullSignal
            } else if (bucket.waiters.size >= ParseConfidence.MAX_BATCH && !bucket.fullSignal.isCompleted) {
                bucket.fullSignal.complete(Unit)
            }
        }
        if (!isLeader) {
            return try {
                deferred.await()
            } catch (e: kotlinx.coroutines.CancellationException) {
                deferred.cancel(e)
                throw e
            }
        }
        try {
            yield()
            if (fullSignal?.isCompleted != true) {
                sleep(RESOLVE_COALESCE_MS)
                yield()
            }
            withContext(NonCancellable) {
                drainResolveBucket(chatKey)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            withContext(NonCancellable) {
                deferred.cancel(e)
                drainResolveBucket(chatKey)
            }
            throw e
        }
        return deferred.await()
    }

    private suspend fun drainResolveBucket(chatKey: Long) {
        while (true) {
            val chunk: List<ResolveWaiter> = resolveBatchLock.locked {
                val bucket = resolveBuckets[chatKey] ?: return@locked emptyList()
                val live = bucket.waiters.filter { it.deferred.isActive }
                bucket.waiters.clear()
                bucket.waiters.addAll(live)
                if (bucket.waiters.isEmpty()) {
                    resolveBuckets.remove(chatKey)
                    return@locked emptyList()
                }
                val count = minOf(ParseConfidence.MAX_BATCH, bucket.waiters.size)
                val taken = ArrayList<ResolveWaiter>(count)
                repeat(count) { taken += bucket.waiters.removeAt(0) }
                if (bucket.waiters.isEmpty()) {
                    resolveBuckets.remove(chatKey)
                } else {
                    bucket.fullSignal = CompletableDeferred()
                    if (bucket.waiters.size >= ParseConfidence.MAX_BATCH) {
                        bucket.fullSignal.complete(Unit)
                    }
                }
                taken
            }
            if (chunk.isEmpty()) return

            if (!store.now.enabled) {
                chunk.forEach { it.deferred.complete(EdgeWaitOutcome.Unavailable) }
                continue
            }
            if (elapsed() < resolvePausedUntil) {
                chunk.forEach { it.deferred.complete(EdgeWaitOutcome.Unavailable) }
                continue
            }

            // Deduplicate identical normalized signatures inside the chunk of <= 8 items.
            val uniqueItems = ArrayList<ParseConfidence.ResolveAskItem>(chunk.size)
            val sigToIndex = HashMap<String, Int>(chunk.size)
            for (w in chunk) {
                val sig = w.item.sig
                if (sig !in sigToIndex) {
                    sigToIndex[sig] = uniqueItems.size
                    uniqueItems += w.item
                }
            }

            val reply = runCatching { resolveApi.resolve(uniqueItems) }
                .getOrElse { ResolveApi.BatchReply.Unavailable(ResolveApi.DEFAULT_WAIT_MS) }
            when (reply) {
                is ResolveApi.BatchReply.Ok -> {
                    for (w in chunk) {
                        val idx = sigToIndex[w.item.sig] ?: 0
                        val info = reply.results.getOrNull(idx)
                        w.deferred.complete(EdgeWaitOutcome.Ok(info))
                    }
                }
                is ResolveApi.BatchReply.Unavailable -> {
                    resolvePausedUntil = maxOf(resolvePausedUntil, elapsed() + reply.retryAfterMs)
                    epoch.resumeAfter(reply.retryAfterMs)
                    for (w in chunk) {
                        w.deferred.complete(EdgeWaitOutcome.Unavailable)
                    }
                }
            }
        }
    }

    private sealed interface Outcome {
        data class Found(val info: MetaInfo) : Outcome
        data object Nothing : Outcome

        /** Refused, throttled or offline: no answer, so no "nothing matched" may be kept. */
        data object Blocked : Outcome
    }

    private suspend fun ask(provider: MetaProvider, query: MetaQuery, lang: String): Outcome {
        if (paused(provider)) return Outcome.Blocked
        val s = store.now
        return when (provider) {
            MetaProvider.Tmdb -> if (!tmdbUsable(s)) Outcome.Blocked else tmdbLookup(activeKey(s), query, lang)
            MetaProvider.TvMaze -> tvmazeLookup(query, lang)
            MetaProvider.AniList -> anilistLookup(query)
        }
    }

    private fun paused(provider: MetaProvider): Boolean = pausedLock.locked {
        (pausedUntil[provider] ?: 0L) > elapsed()
    }

    /** Sorts a failed reply: pauses on 429, turns TMDB off on a refused key. Null when [reply] is Ok. */
    private fun <T> trouble(provider: MetaProvider, reply: MetaReply<T>, key: String? = null): Outcome? = when (reply) {
        is MetaReply.Ok -> null
        is MetaReply.Throttled -> {
            pausedLock.locked { pausedUntil[provider] = elapsed() + reply.retryAfterMs }
            epoch.resumeAfter(reply.retryAfterMs)
            Outcome.Blocked
        }
        MetaReply.Refused -> {
            if (key != null) store.update { it.copy(refusedKey = print(key), refusedAt = now()) }
            Outcome.Blocked
        }
        // A 404 is an answer: that id or episode does not exist.
        is MetaReply.Failed -> if (reply.code == 404) Outcome.Nothing else Outcome.Blocked
    }

    /** One more try after a second for a dropped connection or a server error, then give up. */
    private suspend fun <T> retrying(call: suspend () -> MetaReply<T>): MetaReply<T> {
        val first = call()
        if (first is MetaReply.Failed && (first.code == 0 || first.code >= 500)) {
            sleep(RETRY_MS)
            return call()
        }
        return first
    }

    private val linkedMemory = LruMap<String, LinkedAnswer>(MEMORY_ENTRIES)

    /** What `find` said for an IMDb id, kept for this run (a miss too, so a wrong link is asked once). */
    private class LinkedAnswer(val title: TmdbFound?)

    /** The TMDB title an IMDb id names, asked once per id per run; null for none, offline or refused. */
    private suspend fun linkedTitle(key: String, imdbId: String): TmdbFound? =
        bridged(imdbId) { tmdb.findByImdb(key, imdbId) }

    /** The TMDB show a TheTVDB number names, asked once per number per run (the key cannot clash with an IMDb id). */
    private suspend fun linkedTvdb(key: String, tvdbId: String): TmdbFound? =
        bridged("tvdb:$tvdbId") { tmdb.findByTvdb(key, tvdbId) }

    private suspend fun bridged(memoryKey: String, ask: suspend () -> MetaReply<TmdbFound?>): TmdbFound? {
        linkedMemory[memoryKey]?.let { return it.title }
        val reply = retrying { ask() }
        if (reply !is MetaReply.Ok) return null
        linkedMemory[memoryKey] = LinkedAnswer(reply.value)
        return reply.value
    }

    private suspend fun tmdbLookup(key: String, query: MetaQuery, lang: String): Outcome {
        var film = query.kind == MetaKind.Film
        // The title an IMDb id in the post's words names (TS): found once per id, and a miss or a
        // failure leaves the title guess to run below.
        val linked = if (query.tmdbId == null) query.imdbId?.let { linkedTitle(key, it) } else null
        if (linked != null) film = linked.film
        var forcedId = query.tmdbId?.toString() ?: linked?.id
        var forcedCandidate: MetaCandidate? = null
        val asked = forcedId
        if (asked != null) {
            val reply = retrying { if (film) tmdb.movie(key, asked, lang) else tmdb.tv(key, asked, lang) }
            if (query.fromLink && reply is MetaReply.Failed && reply.code == 404) {
                // A link to a title TMDB does not have: the title guess runs.
                forcedId = null
            } else {
                trouble(MetaProvider.Tmdb, reply, key)?.let { return it }
                forcedCandidate = (reply as MetaReply.Ok).value
            }
            // A link that the file's own year or episode contradicts is another title's: not taken.
            if (query.fromLink && forcedCandidate != null && !linkAgrees(query, forcedCandidate, film)) forcedCandidate = null
            if (forcedCandidate == null) film = query.episode == null && query.season == null
        }
        val viaLink = query.fromLink && forcedCandidate != null
        // The match as the English search gave it, when that is where it was found.
        var inEnglish: MetaCandidate? = null
        var candidate: MetaCandidate = if (forcedCandidate != null) {
            forcedCandidate
        } else {
            // In another language the titles TMDB answers with are that language's, or the original
            // where nobody translated it ("Le Fabuleux Destin d'Amélie Poulain" in Arabic), and a
            // file named in English matches neither. So a search that finds nothing in the UI
            // language is asked once more in English.
            var found: MetaCandidate? = null
            val altBudget = AltBudget()
            val kinds = when {
                query.fallbackOnly -> listOf(true)
                film -> listOf(true, false)
                else -> listOf(false)
            }
            val searchLangs = if (query.fallbackOnly) listOf(lang) else listOf(lang, ENGLISH).distinct()
            // A name with no episode code is asked as a film first; a series posted whole or by
            // season with no S01E01 in its name ("Scam 1992 Complete Hindi") is found as a show
            // once no film matches. The year or the file's length still has to back it
            // ([MetaConfidence]) before it is shown.
            for (asFilm in kinds) {
                val lastLang = searchLangs.last()
                for (searchLang in searchLangs) {
                    val budget = if (searchLang == lastLang && !query.fallbackOnly) altBudget else null
                    when (val outcome = tmdbSearch(key, query, searchLang, asFilm, budget)) {
                        is SearchOutcome.Found -> {
                            found = outcome.candidate
                            if (searchLang != lang) inEnglish = outcome.candidate
                            break
                        }
                        is SearchOutcome.Stopped -> return outcome.outcome
                        SearchOutcome.None -> Unit
                    }
                }
                if (found != null) {
                    film = asFilm
                    break
                }
            }
            // A fallback name is one search: none of the retries below.
            if (found == null && query.fallbackOnly) return Outcome.Nothing
            // Dotted initialisms ("A.R.M", "S.W.A.T") that TMDB indexes closed ("ARM", "SWAT"), tried once on a miss (T1.3).
            if (found == null) {
                val undotted = MetaMatch.undottedAcronym(query.title)
                if (undotted != null) {
                    for (asFilm in kinds) {
                        when (val outcome = tmdbSearch(key, query.copy(title = undotted), lang, asFilm, altBudget)) {
                            is SearchOutcome.Found -> {
                                found = outcome.candidate
                                film = asFilm
                                break
                            }
                            is SearchOutcome.Stopped -> return outcome.outcome
                            SearchOutcome.None -> Unit
                        }
                    }
                }
            }
            // A soft language word stripped from the end of a title ("Johnny English" -> "Johnny" + [en],
            // "Bigg Boss Tamil" -> "Bigg Boss" + [ta]): retry "<title> <Language>" on a miss (T1.16).
            if (found == null && query.languages.isNotEmpty()) {
                val withLang = MetaMatch.withLanguageName(query.title, query.languages.first())
                if (withLang != null) {
                    for (asFilm in kinds) {
                        when (val outcome = tmdbSearch(key, query.copy(title = withLang), lang, asFilm, altBudget, allowLanguageExpand = false)) {
                            is SearchOutcome.Found -> {
                                found = outcome.candidate
                                film = asFilm
                                break
                            }
                            is SearchOutcome.Stopped -> return outcome.outcome
                            SearchOutcome.None -> Unit
                        }
                    }
                }
            }
            // T1.9(b): a show with a bare year that missed ("Scam.1992.S01E01") asks once more
            // with "<title> <year>" and no year; never runs when the primary search succeeded ("Loki 2023 S02E01").
            if (found == null && !film && query.kind == MetaKind.Show && query.year != null) {
                val yearInTitle = "${query.title} ${query.year}"
                when (val outcome = tmdbSearch(key, query.copy(title = yearInTitle, year = null), lang, film = false, altBudget = altBudget)) {
                    is SearchOutcome.Found -> found = outcome.candidate
                    is SearchOutcome.Stopped -> return outcome.outcome
                    SearchOutcome.None -> Unit
                }
            }
            // "Title: Subtitle" that nobody lists whole: the title alone, once (T1.21).
            if (found == null) {
                val head = MetaMatch.titleBeforeSubtitle(query.title)
                if (head != null) {
                    when (val outcome = tmdbSearch(key, query.copy(title = head), lang, film, altBudget)) {
                        is SearchOutcome.Found -> found = outcome.candidate
                        is SearchOutcome.Stopped -> return outcome.outcome
                        SearchOutcome.None -> Unit
                    }
                }
            }
            found ?: return Outcome.Nothing
        }
        var poster = candidate.posterUrl
        var incomplete = false
        // T1.22: ask details with `append_to_response=images` for every language (English included)
        // so [MetaRules.poster] picks textless art first, then UI language, English, original.
        val ui = lang.substringBefore('-').lowercase()
        val imageLanguages = listOf(ui, "en", "null", candidate.originalLanguage.lowercase()).filter { it.isNotBlank() }.distinct()
        val localized = retrying { tmdb.localized(key, film, candidate.id, lang, imageLanguages) }
        if (localized is MetaReply.Ok) {
            val (local, posters) = localized.value
            val original = local.originalLanguage.ifBlank { candidate.originalLanguage }
            poster = pickPoster(posters, lang, original, local.imdbId ?: candidate.imdbId, local.posterUrl ?: poster)
            candidate = local.copy(
                names = (local.names + candidate.names).filter { it.isNotBlank() }.distinct(),
                backdropUrl = local.backdropUrl ?: candidate.backdropUrl,
                originalLanguage = original,
            )
        } else {
            incomplete = true
            if (lang != ENGLISH && inEnglish != null) {
                // Not localized after all: what is shown came from the English search.
                return Outcome.Found(info(query, candidate, film, poster, candidate.overview, ENGLISH, viaLink, incomplete = true))
            }
        }
        var overview = candidate.overview
        var overviewLang = lang
        if (overview.isBlank() && lang != ENGLISH) {
            val english = inEnglish?.let { MetaReply.Ok(it) }
                ?: retrying { if (film) tmdb.movie(key, candidate.id, ENGLISH) else tmdb.tv(key, candidate.id, ENGLISH) }
            if (english is MetaReply.Ok) {
                overview = english.value.overview
                overviewLang = ENGLISH
            }
        }
        val named = if (film) null else SeasonNames.seasonOf(query.title, candidate.names, candidate.seasonNames)
        return Outcome.Found(info(query, candidate, film, poster, overview, overviewLang, viaLink, incomplete = incomplete).copy(titleSeason = named))
    }

    /**
     * Whether the title a link names can be the video's: not a film for a file that names an
     * episode, and not a title from another year than the file's own (a year one off is allowed,
     * and a later season's year on an older show). Nothing else is compared: a link is the
     * poster's word for a file whose name says nothing ("clip_720p").
     */
    private fun linkAgrees(query: MetaQuery, candidate: MetaCandidate, film: Boolean): Boolean {
        if (film && query.episode != null) return false
        val wanted = query.year
        val year = candidate.year
        if (wanted != null && year != null && kotlin.math.abs(wanted - year) > 1 && !(!film && wanted > year)) return false
        return true
    }

    private fun info(
        query: MetaQuery,
        candidate: MetaCandidate,
        film: Boolean,
        poster: String?,
        overview: String,
        overviewLang: String,
        linked: Boolean = false,
        incomplete: Boolean = false,
    ) = MetaInfo(
        provider = MetaProvider.Tmdb,
        id = candidate.id,
        kind = if (film) MetaKind.Film else MetaKind.Show,
        title = candidate.names.firstOrNull { it.isNotBlank() } ?: query.title,
        year = candidate.year,
        overview = overview,
        posterUrl = poster,
        backdropUrl = candidate.backdropUrl,
        language = overviewLang,
        linked = linked,
        originalLanguage = candidate.originalLanguage.lowercase(),
        incomplete = incomplete,
        genreMask = candidate.genreMask,
        released = candidate.released,
        seasonDays = candidate.seasonDays,
        lastAired = candidate.lastAired,
    )

    private fun splitTrailingSeason(title: String): Pair<String, Int>? {
        val m = TRAILING_SEASON.matchEntire(title.trim()) ?: return null
        val base = m.groupValues[1].trim()
        val n = m.groupValues[2].toIntOrNull() ?: return null
        if (n !in 2..99 || base.count(Char::isLetter) < 2) return null
        return base to n
    }

    private suspend fun seasonCountOf(info: MetaInfo): Int? {
        val extras = providerExtras(info) ?: return null
        return extras.seasons ?: extras.seasonList.count { it.number > 0 }.takeIf { it > 0 }
    }

    private sealed interface SearchOutcome {
        data class Found(val candidate: MetaCandidate) : SearchOutcome
        data object None : SearchOutcome

        /** Refused, throttled or offline: the lookup ends with [outcome]. */
        data class Stopped(val outcome: Outcome) : SearchOutcome
    }

    /** At most [MAX_ALT_CALLS] `alternative_titles` calls across a single lookup (T1.14). */
    private class AltBudget(var remaining: Int = MAX_ALT_CALLS, val seen: HashSet<String> = HashSet())

    private sealed interface RuntimeVerdictCheck {
        class Ok(val agrees: Boolean) : RuntimeVerdictCheck
        class Stopped(val outcome: Outcome) : RuntimeVerdictCheck
    }

    private suspend fun verifyFilmRuntime(key: String, durationSec: Int, candidate: MetaCandidate, lang: String): RuntimeVerdictCheck {
        if (candidate.runtimeMin != null) {
            return RuntimeVerdictCheck.Ok(MetaConfidence.runtimeAgrees(durationSec, candidate.runtimeMin))
        }
        val detail = retrying { tmdb.movie(key, candidate.id, lang) }
        val problem = trouble(MetaProvider.Tmdb, detail, key)
        if (problem != null) {
            return if (problem === Outcome.Nothing) RuntimeVerdictCheck.Ok(false) else RuntimeVerdictCheck.Stopped(problem)
        }
        return RuntimeVerdictCheck.Ok(MetaConfidence.runtimeAgrees(durationSec, (detail as MetaReply.Ok).value.runtimeMin))
    }

    private suspend fun pickVerified(
        key: String,
        query: MetaQuery,
        candidates: List<MetaCandidate>,
        searchLang: String,
        film: Boolean,
    ): SearchOutcome {
        val direct = MetaPick.best(query, candidates, show = !film, runtimeBacked = false)
        if (direct != null) {
            if (film && query.usesDuration) {
                return when (val check = verifyFilmRuntime(key, query.durationSec, direct, searchLang)) {
                    is RuntimeVerdictCheck.Ok -> if (check.agrees) SearchOutcome.Found(direct) else SearchOutcome.None
                    is RuntimeVerdictCheck.Stopped -> SearchOutcome.Stopped(check.outcome)
                }
            }
            return SearchOutcome.Found(direct)
        }
        if (film && query.usesDuration) {
            val fuzzy = MetaPick.best(query, candidates, show = false, runtimeBacked = true)
            if (fuzzy != null) {
                return when (val check = verifyFilmRuntime(key, query.durationSec, fuzzy, searchLang)) {
                    is RuntimeVerdictCheck.Ok -> if (check.agrees) SearchOutcome.Found(fuzzy) else SearchOutcome.None
                    is RuntimeVerdictCheck.Stopped -> SearchOutcome.Stopped(check.outcome)
                }
            }
        }
        return SearchOutcome.None
    }

    /** TMDB's search in [searchLang] for the title that [MetaMatch] takes, with the year and then without it. */
    private suspend fun tmdbSearch(
        key: String,
        query: MetaQuery,
        searchLang: String,
        film: Boolean = query.kind == MetaKind.Film,
        altBudget: AltBudget? = null,
        allowLanguageExpand: Boolean = true,
    ): SearchOutcome {
        suspend fun searchTitle(title: String, year: Int?): MetaReply<List<MetaCandidate>> = retrying {
            if (film) tmdb.searchMovie(key, title, year, searchLang) else tmdb.searchTv(key, title, year, searchLang)
        }
        val first = searchTitle(query.title, query.year)
        trouble(MetaProvider.Tmdb, first, key)?.let { return SearchOutcome.Stopped(it) }
        val firstList = (first as MetaReply.Ok).value
        var outcome = pickVerified(key, query, firstList, searchLang, film)
        if (outcome is SearchOutcome.Stopped) return outcome

        // Language-named shows ("Bigg Boss" + [ta] -> "Bigg Boss Tamil", T1.16): when a show's bare search
        // matched only a show in another original language, also search "<title> <Language>" once and rank together.
        if (
            allowLanguageExpand && !film && query.kind == MetaKind.Show && query.languages.isNotEmpty() &&
            outcome is SearchOutcome.Found &&
            outcome.candidate.originalLanguage.isNotEmpty() &&
            outcome.candidate.originalLanguage.lowercase() !in query.languages &&
            outcome.candidate.names.none { MetaMatch.sameLanguageTitle(query.title, query.languages, it, yearAgrees = false) }
        ) {
            val langTitle = MetaMatch.withLanguageName(query.title, query.languages.first())
            if (langTitle != null) {
                val extra = searchTitle(langTitle, query.year)
                trouble(MetaProvider.Tmdb, extra, key)?.let { return SearchOutcome.Stopped(it) }
                val merged = (firstList + (extra as MetaReply.Ok).value).distinctBy { it.id }
                outcome = pickVerified(key, query, merged, searchLang, film = false)
                if (outcome is SearchOutcome.Stopped) return outcome
            }
        }

        // A year one off (a festival date, a late release) is filtered out by TMDB's own year,
        // so ask once more without it and let the match allow the difference. So is a show's
        // later season, whose file names carry the season's year rather than the premiere's.
        var secondList: List<MetaCandidate> = emptyList()
        if (outcome is SearchOutcome.None && query.year != null && !query.fallbackOnly) {
            val again = searchTitle(query.title, null)
            trouble(MetaProvider.Tmdb, again, key)?.let { return SearchOutcome.Stopped(it) }
            secondList = (again as MetaReply.Ok).value
            outcome = pickVerified(key, query, secondList, searchLang, film)
            if (outcome is SearchOutcome.Stopped) return outcome
        }

        // A second title the name carried in a bracket ("O.M Operation Mole (Udhiram The Blood Wood)"):
        // one more search with it, only when the main title found nothing.
        val alt = query.altTitle
        if (outcome is SearchOutcome.None && alt != null && alt.isNotBlank()) {
            val altQuery = query.copy(title = alt, altTitle = null)
            val extra = searchTitle(alt, query.year)
            trouble(MetaProvider.Tmdb, extra, key)?.let { return SearchOutcome.Stopped(it) }
            val altOutcome = pickVerified(key, altQuery, (extra as MetaReply.Ok).value, searchLang, film)
            if (altOutcome is SearchOutcome.Stopped) return altOutcome
            if (altOutcome is SearchOutcome.Found) return altOutcome
        }

        // Page 1 had results, none accepted on primary names: check alternative_titles for at most top 2
        // candidates whose year, show code or container runtime confirms (T1.14).
        if (outcome is SearchOutcome.None && altBudget != null && altBudget.remaining > 0) {
            val hasCode = !film && query.kind == MetaKind.Show
            val combined = (firstList + secondList).distinctBy { it.id }
            for (c in combined) {
                if (altBudget.remaining <= 0) break
                val wanted = query.year
                val year = c.year
                val yearAgrees = wanted != null && year != null && kotlin.math.abs(wanted - year) <= 1
                val laterSeason = hasCode && wanted != null && year != null && wanted > year
                if (wanted != null && year != null && !yearAgrees && !laterSeason) continue
                val eligible = if (film) yearAgrees || query.usesDuration else (hasCode || yearAgrees)
                if (!eligible) continue
                if (!altBudget.seen.add("${if (film) "m" else "t"}:${c.id}")) continue
                altBudget.remaining--
                val altReply = retrying { tmdb.alternativeTitles(key, film, c.id) }
                if (altReply is MetaReply.Failed && altReply.code == 404) continue
                trouble(MetaProvider.Tmdb, altReply, key)?.let { return SearchOutcome.Stopped(it) }
                val aliases = (altReply as MetaReply.Ok).value
                if (aliases.any { MetaMatch.matchesAlias(query.title, query.year, it, c.year, show = !film, hasCode = hasCode) }) {
                    if (film && query.usesDuration) {
                        when (val check = verifyFilmRuntime(key, query.durationSec, c, searchLang)) {
                            is RuntimeVerdictCheck.Ok -> if (check.agrees) return SearchOutcome.Found(c)
                            is RuntimeVerdictCheck.Stopped -> return SearchOutcome.Stopped(check.outcome)
                        }
                    } else {
                        return SearchOutcome.Found(c)
                    }
                }
            }
        }
        return outcome
    }

    private suspend fun tvmazeLookup(query: MetaQuery, lang: String): Outcome {
        if (query.kind != MetaKind.Show) return Outcome.Nothing
        val reply = retrying { tvmaze.show(query.title) }
        trouble(MetaProvider.TvMaze, reply)?.let { return it }
        val show = (reply as MetaReply.Ok).value ?: return Outcome.Nothing
        if (!MetaMatch.accepts(query.title, query.year, show.names, show.year, show = true, hasCode = true, languages = query.languages)) return Outcome.Nothing
        val bridge = tmdbBridge(query, show, lang)
        if (bridge is BridgeResult.Found) return Outcome.Found(bridge.info)
        return Outcome.Found(
            MetaInfo(
                provider = MetaProvider.TvMaze,
                id = show.id,
                kind = MetaKind.Show,
                title = show.names.firstOrNull() ?: query.title,
                year = show.year,
                overview = show.overview,
                posterUrl = show.posterUrl,
                language = ENGLISH,
                incomplete = bridge is BridgeResult.Failed,
                genreMask = show.genreMask,
                released = show.released,
            ),
        )
    }

    private sealed interface BridgeResult {
        data class Found(val info: MetaInfo) : BridgeResult
        data object None : BridgeResult
        data object Failed : BridgeResult
    }

    /**
     * The TMDB answer for a show TVmaze matched, through the ids TVmaze lists (IMDb, else TheTVDB):
     * TMDB has the art, the logo and the seasons TVmaze lacks. Returns [BridgeResult.None] when
     * there are no external ids or TMDB has no matching show, and [BridgeResult.Failed] when TMDB
     * was temporarily unavailable so the TVmaze answer gets the short 6 h TTL (T1.27).
     */
    private suspend fun tmdbBridge(query: MetaQuery, show: MetaCandidate, lang: String): BridgeResult {
        if (show.imdbId == null && show.tvdbId == null) return BridgeResult.None
        val s = store.now
        if (paused(MetaProvider.Tmdb)) return BridgeResult.Failed
        if (!tmdbUsable(s)) return BridgeResult.None
        val key = activeKey(s)
        var blocked = false
        val found = show.imdbId?.let { imdb ->
            when (val r = retrying { tmdb.findByImdb(key, imdb) }) {
                is MetaReply.Ok -> r.value?.takeIf { !it.film }
                is MetaReply.Failed -> {
                    if (r.code != 404) blocked = true
                    null
                }
                else -> {
                    blocked = true
                    null
                }
            }
        } ?: show.tvdbId?.let { tvdb ->
            when (val r = retrying { tmdb.findByTvdb(key, tvdb) }) {
                is MetaReply.Ok -> r.value
                is MetaReply.Failed -> {
                    if (r.code != 404) blocked = true
                    null
                }
                else -> {
                    blocked = true
                    null
                }
            }
        } ?: return if (blocked) BridgeResult.Failed else BridgeResult.None
        val outcome = tmdbLookup(key, query.copy(tmdbId = found.id.toIntOrNull(), kind = MetaKind.Show, imdbId = null, fromLink = false), lang)
        if (outcome is Outcome.Blocked) return BridgeResult.Failed
        val info = (outcome as? Outcome.Found)?.info ?: return BridgeResult.None
        val yearsAgree = show.year == null || info.year == null || kotlin.math.abs(show.year - info.year) <= 1
        return if (yearsAgree) BridgeResult.Found(info) else BridgeResult.None
    }

    private suspend fun anilistLookup(query: MetaQuery): Outcome {
        val reply = retrying { anilist.search(query.title) }
        trouble(MetaProvider.AniList, reply)?.let { return it }
        val wantFilm = query.kind == MetaKind.Film
        val found = (reply as MetaReply.Ok).value
            .filter { (it.format == "MOVIE") == wantFilm }
            .firstOrNull { MetaMatch.accepts(query.title, query.year, it.names, it.year, show = !wantFilm, hasCode = !wantFilm && query.kind == MetaKind.Show, languages = query.languages) }
            ?: return Outcome.Nothing
        return Outcome.Found(
            MetaInfo(
                provider = MetaProvider.AniList,
                id = found.id,
                kind = query.kind,
                title = found.names.firstOrNull { it.isNotBlank() } ?: query.title,
                year = found.year,
                overview = found.overview,
                posterUrl = found.posterUrl,
                backdropUrl = found.backdropUrl,
                language = ENGLISH,
                aliases = found.names.filter { it.isNotBlank() }.distinct().take(ALIASES),
                genreMask = found.genreMask,
                released = found.released,
            ),
        )
    }

    /**
     * [episode] with its name, overview and still hidden when the file names guests and none is in
     * the provider's episode name: the provider's episode N is then another episode, and the show's
     * words are all that is known (squashed compare, so a transliterated name still agrees).
     */
    private fun withoutForeignWords(episode: MetaEpisode, guests: List<String>): MetaEpisode {
        if (guests.isEmpty()) return episode
        val name = MetaMatch.squash(episode.name)
        val named = guests.any { guest -> MetaMatch.squash(guest).let { it.length >= MIN_GUEST_LETTERS && it in name } }
        return if (named) episode else episode.copy(name = "", overview = "", stillUrl = null)
    }

    /** The episode from the provider the show came from, and whether that answer is final. */
    private suspend fun episodeFor(show: MetaInfo, query: MetaQuery, lang: String): Pair<MetaEpisode?, Boolean> {
        val season = query.season ?: 1
        val number = query.episode ?: return null to true
        if (paused(show.provider)) return null to false
        return when (show.provider) {
            MetaProvider.Tmdb -> {
                val s = store.now
                if (!tmdbUsable(s)) return null to false
                val key = activeKey(s)
                // A title that is a season's own name asks for that season; the answer stays under the file's numbers.
                val titled = show.titleSeason?.takeIf { !query.seasonExplicit && splitGroupOf(show, lang, memoryOnly = false) == null }
                val asked = titled ?: season
                val reply = retrying { tmdb.episode(key, show.id, asked, number, lang) }
                if (reply is MetaReply.Failed && reply.code == 404) {
                    // Past that season's end: the file keeps its own name, not one from a later season.
                    if (titled != null) return null to true
                    // A number no season of a TMDB show reaches is an anime counted straight through
                    // ("Show 123.mkv" with nothing to say so): the same title asked of AniList finds the run.
                    val absolute = if (number > ABSOLUTE_FROM) absoluteFallback(query, season, number) else null
                    if (absolute != null) return absolute to true
                    // Issue 31: a chat that counts straight through ("S02E13" for the second season's
                    // first) asks TMDB for an episode it does not have; its seasons place the number.
                    return placedEpisode(show, season, number)
                }
                trouble(MetaProvider.Tmdb, reply, key)?.let { return null to false }
                var episode = (reply as MetaReply.Ok).value
                if (episode.overview.isBlank() && lang != ENGLISH) {
                    val english = retrying { tmdb.episode(key, show.id, asked, number, ENGLISH) }
                    if (english is MetaReply.Ok) {
                        episode = episode.copy(
                            name = episode.name.ifBlank { english.value.name },
                            overview = english.value.overview,
                        )
                    }
                }
                episode.copy(season = season) to true
            }
            MetaProvider.TvMaze -> {
                val reply = retrying { tvmaze.episode(show.id, season, number) }
                trouble(MetaProvider.TvMaze, reply)?.let { return null to false }
                (reply as MetaReply.Ok).value to true
            }
            // AniList lists no episodes: the guide (TMDB's groups and seasons, Kitsu, Jikan, AniList's
            // streaming list) names this one by its absolute number, or the show's words stand for it.
            MetaProvider.AniList -> animeEpisodeFor(show, season, number, query.title)
        }
    }

    // ---- episode dates for New releases --------------------------------------------------------

    /** One request at a time ([askEpisodeDates]). */
    private val datesLock = Mutex()

    /**
     * Learns when the episodes of one of [shows] (their files in the index, the latest upload's
     * first) aired, and keeps the days in the index. At most one request a call: TMDB's page of
     * the show with the seasons of its new uploads. Only for a show already matched on this device
     * whose premiere is over a year old and whose new uploads have no date yet; one request a show
     * a week, [EpisodeDates.limit] a day, a failed one counted. [mayAsk] is asked again right
     * before the request. When to call it at all is the caller's ([HomeRest]).
     */
    suspend fun askEpisodeDates(
        shows: List<List<com.tmplayer.data.LibraryEntry>>,
        weak: Boolean,
        mayAsk: () -> Boolean = { true },
    ): EpisodeDates.Outcome = datesLock.withLock {
        val s = store.now
        if (!s.enabled || !tmdbUsable(s) || paused(MetaProvider.Tmdb)) return@withLock EpisodeDates.Outcome.Nothing
        val lang = tmdbLanguage()
        val today = (now() / MetaKeep.DAY_MS).toInt()
        val since = (today - EpisodeDates.RECENT_DAYS).toLong() * (MetaKeep.DAY_MS / 1000)
        val corrections = com.tmplayer.data.VideoCorrections.current
        var applied = false
        for (files in shows) {
            val recent = files.filter { it.date >= since && it.aired == null && it.episode > 0 }
            if (recent.isEmpty() || files.any { corrections[it.id]?.wrongMatch == true }) continue
            val info = keptShow(files, lang) ?: continue
            if (info.provider != MetaProvider.Tmdb || !beganLongAgo(info, today)) continue
            // A title that is a season's own name: its files count from 1.
            val asked = { season: Int -> info.titleSeason?.takeIf { season <= 1 } ?: season.coerceAtLeast(1) }
            val seasons = recent.map { asked(it.season) }.distinct().take(TmdbApi.APPEND_LIMIT)
            val kept = cache.episodeDays(info.id)
                // A show whose page was opened has its seasons on disk already.
                ?: seasons.map { cache.season(seasonKey(info, it, lang)) }.takeIf { lists -> lists.all { it != null } }
                    ?.let { lists -> airDays(lists.flatMap { it.orEmpty() }) }
            if (kept != null) {
                applied = applyDays(files, kept, asked) || applied
                continue
            }
            if (cache.releaseAsks(today) >= EpisodeDates.limit(weak)) {
                return@withLock if (applied) EpisodeDates.Outcome.Learnt else EpisodeDates.Outcome.Spent
            }
            // Counted and marked before the request, so a failure or a killed app counts too.
            if (!mayAsk()) return@withLock if (applied) EpisodeDates.Outcome.Learnt else EpisodeDates.Outcome.Later
            if (!cache.noteReleaseAsk(today)) break
            cache.putEpisodeDays(info.id, null)
            val key = activeKey(s)
            val reply = tmdb.seasons(key, info.id, seasons, lang)
            when (trouble(MetaProvider.Tmdb, reply, key)) {
                null -> {
                    val days = airDays((reply as MetaReply.Ok).value.values.flatten())
                    cache.putEpisodeDays(info.id, days)
                    val _ = applyDays(files, days, asked)
                }
                Outcome.Nothing -> cache.putEpisodeDays(info.id, emptyMap())
                else -> Unit
            }
            return@withLock EpisodeDates.Outcome.Learnt
        }
        if (applied) EpisodeDates.Outcome.Learnt else EpisodeDates.Outcome.Nothing
    }

    /** The show [files] were matched to, from what is kept on this device only. */
    private fun keptShow(files: List<com.tmplayer.data.LibraryEntry>, lang: String): MetaInfo? =
        files.sortedByDescending { it.date }.asSequence().take(KEPT_SHOW_FILES)
            .mapNotNull { com.tmplayer.data.VideoCorrections.queryOf(it.asItem()) }
            .map { it.showOnly() }.distinctBy { it.cacheKey(lang) }
            .firstNotNullOfOrNull { (remembered(keptKey(it, lang, memoryOnly = false)) as? MetaResult.Found)?.info?.takeIf { info -> info.kind == MetaKind.Show } }

    private fun beganLongAgo(info: MetaInfo, today: Int): Boolean {
        info.released?.let { return today - it > EpisodeDates.PREMIERE_DAYS }
        // The year alone: two calendar years back is over a year whatever the day.
        val year = info.year ?: return false
        return releaseDay("${year + 1}-12-31")?.let { today - it > EpisodeDates.PREMIERE_DAYS } == true
    }

    private fun airDays(episodes: List<MetaEpisode>): Map<String, Int> =
        episodes.mapNotNull { e -> releaseDay(e.airDate)?.let { "${e.season}:${e.number}" to it } }.toMap()

    private fun applyDays(files: List<com.tmplayer.data.LibraryEntry>, days: Map<String, Int>, asked: (Int) -> Int): Boolean {
        val at = (now() / 1000).toInt()
        var any = false
        for (file in files) {
            val day = days["${asked(file.season)}:${file.episode}"] ?: continue
            if (file.aired == day) continue
            com.tmplayer.data.LibraryIndex.setReleased(file.id, released = null, aired = day, at = at)
            any = true
        }
        return any
    }

    // ---- the detail page's extras -------------------------------------------------------------

    private val extrasMemory = LruMap<String, MetaExtras>(EXTRAS_MEMORY_ENTRIES)

    private fun extrasKey(info: MetaInfo, lang: String, region: String): String =
        listOf("extras2", info.provider.name, info.kind.name, info.id, lang, region).joinToString("|")

    /** The extras for [info] already in memory, for the first frame. Never touches the disk or the network. */
    fun peekExtras(info: MetaInfo): MetaExtras? {
        if (!store.now.enabled) return null
        return extrasMemory[extrasKey(info, tmdbLanguage(), region())]
    }

    /**
     * The facts, cast, trailer and recommendations for a title already matched: one call to the
     * provider it came from (TMDB with everything appended, TVmaze with the cast embedded, one
     * AniList query), then kept as long as the match is. Null while off, or when the provider
     * could not be asked; an empty [MetaExtras] when it had nothing.
     */
    /**
     * Where [item]'s intro, recap and credits are, for the player's skip button: empty when
     * lookups or skip times are off, when the video matched no title, or when nobody has timed it.
     *
     * The title comes from the same lookup as its poster. A TMDB match asks TheIntroDB by TMDB id;
     * a TVmaze match asks it by the IMDb or TheTVDB id TVmaze lists; an AniList match asks AniSkip
     * by MyAnimeList id, with the episode's absolute number. Where TheIntroDB has nothing,
     * IntroDB.app is asked by IMDb id, then for a show AniSkip by the title's AniList match.
     * Answers, empty ones too, are kept.
     */
    suspend fun skipTimes(item: com.tmplayer.data.MediaItem): List<SkipSegment> {
        val settings = store.now
        if (!settings.enabled || !settings.skipTimes) return emptyList()
        val query = item.metaQuery ?: return emptyList()
        // The show alone: the skip lookup needs its ids, not this episode's name, so it does not wake the episode guide.
        val info = (lookup(query.showOnly()) as? MetaResult.Found)?.info ?: return emptyList()
        val show = info.kind == MetaKind.Show
        if (show && query.episode == null) return emptyList()
        val season = if (show) query.season ?: 1 else null
        val episode = if (show) query.episode else null
        val key = listOf("skips", info.provider.name, info.kind.name, info.id, season ?: 0, episode ?: 0).joinToString("|")
        cache.skipTimes(key)?.let { return it }
        return lockFor(key).withLock {
            cache.skipTimes(key)?.let { return@withLock it }
            val reply = when (info.provider) {
                MetaProvider.Tmdb -> {
                    val first = skipApi.theIntroDb(info.id, null, null, season, episode)
                    // TheIntroDB keys some titles by IMDb or TheTVDB id only: the ids TMDB lists are the second try.
                    val ids = if (first is MetaReply.Ok && first.value.isEmpty()) providerExtras(info) else null
                    if (ids == null) {
                        first
                    } else {
                        // IMDb first, then TheTVDB: it keys by one id at a time.
                        var reply: MetaReply<List<SkipSegment>> = first
                        if (ids.imdbId != null) reply = skipApi.theIntroDb(null, ids.imdbId, null, season, episode)
                        if (ids.tvdbId != null && (reply as? MetaReply.Ok)?.value?.isEmpty() == true) {
                            reply = skipApi.theIntroDb(null, null, ids.tvdbId, season, episode)
                        }
                        reply
                    }
                }
                MetaProvider.TvMaze -> {
                    val ids = providerExtras(info) ?: return@withLock emptyList()
                    if (ids.imdbId == null && ids.tvdbId == null) return@withLock emptyList()
                    skipApi.theIntroDb(null, ids.imdbId, ids.tvdbId, season, episode)
                }
                MetaProvider.AniList -> animeSkips(info, episode ?: 1, item.durationSec.coerceAtLeast(0))
            }
            // Only a real answer is kept; a failure is asked about again next time.
            var segments = (reply as? MetaReply.Ok)?.value ?: return@withLock emptyList()
            // TheIntroDB had nothing: IntroDB.app, the other community database, by IMDb id.
            if (segments.isEmpty() && info.provider != MetaProvider.AniList) {
                val imdb = providerExtras(info)?.imdbId
                if (imdb != null) {
                    val second = skipApi.introDbApp(imdb, season, episode)
                    segments = (second as? MetaReply.Ok)?.value ?: return@withLock emptyList()
                }
            }
            // An anime matched on TMDB or TVmaze: TheIntroDB has few of those, and neither gives a
            // MyAnimeList id. The same title asked of AniList first finds it if it is an anime,
            // and AniSkip is asked by that. A show AniList does not know comes back as before.
            if (segments.isEmpty() && show && info.provider != MetaProvider.AniList) {
                val anime = (lookup(query.showOnly().copy(anime = true)) as? MetaResult.Found)?.info
                    ?.takeIf { it.provider == MetaProvider.AniList }
                if (anime != null) {
                    val aniReply = animeSkips(anime, episode ?: 1, item.durationSec.coerceAtLeast(0))
                    segments = (aniReply as? MetaReply.Ok)?.value ?: return@withLock emptyList()
                }
            }
            cache.putSkipTimes(key, segments)
            segments
        }
    }

    /**
     * The anime databases for AniList title [anime]'s episode: AniSkip by MyAnimeList id (AniList's
     * own, else the id mapping service's when AniList has none), then anime-skip.com by AniList id
     * when AniSkip has nothing. Ok with an empty list only when every source asked answered; a
     * source that is paused (it said to wait) or failed makes the whole answer a failure, which is
     * not kept, so it is asked again later rather than remembered as "nobody timed this".
     */
    private suspend fun animeSkips(anime: MetaInfo, episode: Int, lengthSec: Int): MetaReply<List<SkipSegment>> {
        var complete = true
        var mal = providerExtras(anime)?.malId
        if (mal == null) {
            var ids = idMaps[anime.id]
            if (ids == null) {
                if (now() < idMapPausedUntil) {
                    complete = false
                } else {
                    when (val reply = idMap.forAniList(anime.id)) {
                        is MetaReply.Ok -> { ids = reply.value; idMaps[anime.id] = reply.value }
                        is MetaReply.Throttled -> { idMapPausedUntil = now() + reply.retryAfterMs; complete = false }
                        else -> complete = false
                    }
                }
            }
            mal = ids?.mal
        }
        if (mal != null) {
            when (val reply = skipApi.aniSkip(mal, episode, lengthSec)) {
                is MetaReply.Ok -> if (reply.value.isNotEmpty()) return reply
                else -> complete = false
            }
        }
        if (animeSkip.configured) {
            if (now() < animeSkipPausedUntil) {
                complete = false
            } else {
                when (val reply = animeSkip.segments(anime.id, episode, lengthSec)) {
                    is MetaReply.Ok -> if (reply.value.isNotEmpty()) return reply
                    is MetaReply.Throttled -> { animeSkipPausedUntil = now() + reply.retryAfterMs; complete = false }
                    else -> complete = false
                }
            }
        }
        return if (complete) MetaReply.Ok(emptyList()) else MetaReply.Failed(0)
    }

    /**
     * [info] for [item], if anything backs it beyond the title ([MetaConfidence]): the year, the
     * episode code, or failing both the file's length against the runtime, which takes the
     * provider's extras (one call, kept like any other). Null leaves the video with its own name
     * and picture. [name] is how the file reads, the viewer's own title where they gave one.
     */
    suspend fun matched(item: MediaItem, name: com.tmplayer.data.ParsedName, info: MetaInfo): MatchedMeta? {
        chosen(item, info)?.let { return it }
        val totalDurationSec = item.parts.ifEmpty { listOf(item) }.sumOf { it.durationSec.coerceAtLeast(0) }
        val knownRuntime = peekExtras(info)?.runtimeMin
        MetaConfidence.basis(name, info, totalDurationSec, knownRuntime)?.let { return MatchedMeta(info, it) }
        if (!MetaConfidence.needsRuntime(name, info, totalDurationSec)) return null
        val key = runtimeKey(item, name, info)
        runtimeVerdicts[key]?.let { return it.matched }
        val extras = providerExtras(info) ?: return null
        var verdict = MetaConfidence.basis(name, info, totalDurationSec, extras.runtimeMin)?.let { MatchedMeta(info, it) }
        // A soft language word stripped from a yearless film ("Johnny English 1080p.mkv" -> "Johnny" + [en])
        // whose stripped title matched a film of a different length: retry "<title> <Language>" once (T1.16).
        if (verdict == null && name.year == null && !name.isSeries && totalDurationSec >= 60) {
            val langs = com.tmplayer.data.MediaName.languages(item.nameForParsing)
            val withLang = langs.firstOrNull()?.let { MetaMatch.withLanguageName(name.title, it) }
            if (withLang != null) {
                val retried = (lookup(MetaQuery(title = withLang, kind = MetaKind.Film, languages = langs, durationSec = totalDurationSec)) as? MetaResult.Found)?.info
                if (retried != null) {
                    val retriedExtras = providerExtras(retried)
                    verdict = MetaConfidence.basis(name.copy(title = withLang), retried, totalDurationSec, retriedExtras?.runtimeMin)?.let { MatchedMeta(retried, it) }
                }
            }
        }
        runtimeVerdicts[key] = RuntimeVerdict(verdict)
        return verdict
    }

    /**
     * What [matched] would answer, from memory only, for a tile's first frame: the title and year
     * or the episode code at once, else a verdict on the runtime reached before this run. Without
     * it a tile whose match rests on the runtime drew its own thumbnail first on every visit, and
     * the poster faded in over it a moment later, even with both decoded already.
     */
    fun peekMatched(item: MediaItem, name: com.tmplayer.data.ParsedName, info: MetaInfo): MatchedMeta? {
        chosen(item, info)?.let { return it }
        MetaConfidence.basis(name, info)?.let { return MatchedMeta(info, it) }
        if (!MetaConfidence.needsRuntime(name, info, item.durationSec)) return null
        return runtimeVerdicts[runtimeKey(item, name, info)]?.matched
    }

    /**
     * [info] as the viewer's own pick for [item], when they picked exactly this title: it needs no
     * year or runtime to back it, since the viewer's word is the backing.
     */
    private fun chosen(item: MediaItem, info: MetaInfo): MatchedMeta? {
        val pick = com.tmplayer.data.VideoCorrections.current[item.id]?.pick ?: return null
        if (info.provider != MetaProvider.Tmdb || info.id != pick.tmdbId.toString() || info.kind != pick.kind) return null
        return MatchedMeta(info, MatchBasis.Chosen)
    }

    /** [matched]'s verdicts that took the provider's runtime, a "no" included, for this run. */
    private val runtimeVerdicts = LruMap<String, RuntimeVerdict>(MEMORY_ENTRIES)

    private class RuntimeVerdict(val matched: MatchedMeta?)

    private fun runtimeKey(item: MediaItem, name: com.tmplayer.data.ParsedName, info: MetaInfo): String =
        listOf(info.provider.name, info.kind.name, info.id, item.durationSec, name.hashCode(), tmdbLanguage()).joinToString("|")

    /**
     * The detail page's extras: the provider's, with the other sites' scores from OMDb the first
     * time the page is opened ([withScores]). Matching and skip times take [providerExtras], so
     * only an opened page spends an OMDb request.
     */
    suspend fun extras(info: MetaInfo): MetaExtras? {
        val found = providerExtras(info) ?: return null
        return withScores(extrasKey(info, tmdbLanguage(), region()), info, found)
    }

    /**
     * [item]'s TMDB and IMDb ids, for a subtitle search that takes them (MSone): the match the
     * details found, and the IMDb id from its extras (kept like a detail page's). Nulls when the
     * details are off or found nothing; never throws.
     */
    suspend fun idsFor(item: MediaItem): VideoIds = runCatchingCancellable {
        val query = com.tmplayer.data.VideoCorrections.queryOf(item) ?: return VideoIds()
        val info = (lookup(query) as? MetaResult.Found)?.info ?: return VideoIds()
        val imdb = providerExtras(info)?.imdbId?.trim()?.lowercase()?.takeIf { IMDB_ID.matches(it) }
        VideoIds(tmdb = info.id.takeIf { info.provider == MetaProvider.Tmdb && it.all(Char::isDigit) }, imdb = imdb, show = info.kind == MetaKind.Show)
    }.getOrDefault(VideoIds())

    /**
     * The provider's extras alone, from memory, the disk cache or the provider. A TMDB show of one
     * season kept from before its episode groups were read is asked once more, for its split
     * ([SeasonSplit]); the scores it had are carried over, and while TMDB cannot be asked it stays.
     */
    private suspend fun providerExtras(info: MetaInfo): MetaExtras? {
        if (!store.now.enabled) return null
        val lang = tmdbLanguage()
        val key = extrasKey(info, lang, region())
        rememberedExtras(key, info)?.let { if (!wantsGroups(info, it)) return it }
        return lockFor(key).withLock {
            val kept = rememberedExtras(key, info)
            if (kept != null && !wantsGroups(info, kept)) return@withLock kept
            val fetched = fetchExtras(info, lang) ?: return@withLock kept
            val found = if (kept == null) {
                fetched.extras
            } else {
                fetched.extras.copy(
                    scores = MetaScore.merge(fetched.extras.scores, kept.scores.filter { it.source != ScoreSource.Tmdb }),
                    scoresAsked = kept.scoresAsked,
                    scoresAt = kept.scoresAt,
                    scoresFromOmdb = kept.scoresFromOmdb,
                )
            }
            // A split whose group could not be fetched is shown unsplit and not kept, so the next visit asks again.
            if (fetched.keep) {
                cache.putExtras(key, found)
                extrasMemory[key] = found
            }
            found
        }
    }

    /** [extras] are a TMDB show's of one season kept from before the groups were read, so a split was never looked for. */
    private fun wantsGroups(info: MetaInfo, extras: MetaExtras): Boolean =
        info.provider == MetaProvider.Tmdb && info.kind == MetaKind.Show && !extras.groupsRead &&
            extras.seasonList.count { it.number > 0 } == 1

    /**
     * The one score a card shows for [info] ([MetaScore.cardPick]), if this run has it: from the
     * extras in memory, else from an earlier [cachedCardScore]. Null when it has not been looked
     * for; a [CardScore] with no score when nothing is cached. Never the disk or the network.
     */
    fun peekCardScore(info: MetaInfo): CardScore? {
        if (!store.now.enabled) return CardScore(null)
        val key = extrasKey(info, tmdbLanguage(), region())
        extrasMemory[key]?.let { return CardScore(MetaScore.cardPick(it.withProviderScore(info.provider).scores)) }
        return cardScores[key]
    }

    /**
     * [peekCardScore], else the extras kept on the disk by an earlier detail page: never the
     * network, so a grid of 20,000 videos asks nobody for its cards. Reads a file; call it off the
     * main thread. The answer is kept in [cardScores], a few bytes a title, and not in the extras
     * memory, so scrolling a grid never pushes out the detail pages' answers.
     */
    fun cachedCardScore(info: MetaInfo): MetaScore? {
        peekCardScore(info)?.let { return it.score }
        val key = extrasKey(info, tmdbLanguage(), region())
        val score = cache.extras(key)?.let { MetaScore.cardPick(it.withProviderScore(info.provider).scores) }
        cardScores[key] = CardScore(score)
        return score
    }

    /**
     * [info]'s extras from memory or the disk cache, never the network: for a screen too short to
     * wait for a lookup (the opening loader). Reads a file; call it off the main thread.
     */
    fun storedExtras(info: MetaInfo): MetaExtras? {
        if (!store.now.enabled) return null
        return rememberedExtras(extrasKey(info, tmdbLanguage(), region()), info)
    }

    private val cardScores = LruMap<String, CardScore>(CARD_SCORE_ENTRIES)

    private fun rememberedExtras(key: String, info: MetaInfo): MetaExtras? {
        extrasMemory[key]?.let { return it }
        val stored = cache.extras(key)?.withProviderScore(info.provider) ?: return null
        extrasMemory[key] = stored
        return stored
    }

    // ---- the other sites' scores, from OMDb and Wikidata ---------------------------------------

    /** Asks still running, by extras key, so a page opened twice asks once. */
    private val scoreJobs = HashMap<String, Deferred<MetaExtras?>>()
    private val scoreJobsLock = PlainLock()

    /** Outlives a caller that stopped waiting, so a slow answer is still kept for next time. */
    private val scoreScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + com.tmplayer.platform.JobFailures.handler("OnlineMetadata"))

    /** Until when OMDb is left alone: the build's key was refused or the day's requests are spent. */
    @Volatile
    private var omdbPausedUntil = 0L

    /** Until when Wikidata is left alone, after it asked for a wait. */
    @Volatile
    private var wikidataPausedUntil = 0L

    /**
     * Whether [extras] should ask for the other sites' scores: never asked, asked more than
     * [SCORES_KEEP_S] ago, or answered by Wikidata alone while OMDb can now be asked (a key was
     * added, or the build's key has a new day).
     */
    private fun scoresDue(extras: MetaExtras): Boolean = when {
        !extras.scoresAsked -> true
        now() / 1000 - extras.scoresAt > SCORES_KEEP_S -> true
        !extras.scoresFromOmdb && omdbUsable() -> true
        else -> false
    }

    /**
     * [extras] with OMDb's and Wikidata's scores in front of the provider's, the first time a
     * title with an IMDb id is opened and again once they are 30 days old (answers kept from
     * before they were asked gain them then too). The page waits at most [OMDB_WAIT_MS]; an
     * answer that comes later is kept for the next visit.
     */
    private suspend fun withScores(key: String, info: MetaInfo, extras: MetaExtras): MetaExtras {
        val imdb = extras.imdbId
        if (imdb == null || !scoresDue(extras)) return extras
        if (!omdbUsable() && now() < wikidataPausedUntil) return extras
        val job = scoreJobsLock.locked {
            scoreJobs.getOrPut(key) { scoreScope.async(start = CoroutineStart.LAZY) { askScores(key, info, imdb) } }
        }
        job.start()
        return withTimeoutOrNull(OMDB_WAIT_MS) { job.await() } ?: extras
    }

    private suspend fun askScores(key: String, info: MetaInfo, imdb: String): MetaExtras? = try {
        val fromOmdb = if (omdbUsable()) askOmdb(imdb) else null
        val wanted = listOf(ScoreSource.RottenTomatoes, ScoreSource.Metacritic)
        val fromWikidata = if (fromOmdb == null || wanted.any { s -> fromOmdb.none { it.source == s } }) askWikidata(imdb) else null
        val current = rememberedExtras(key, info)
        when {
            current == null || !scoresDue(current) -> current
            // Nobody answered: offline, a server error or a pause. Asked again on the next visit.
            fromOmdb == null && fromWikidata == null -> null
            else -> {
                val wikiLogo = fromWikidata?.logoUrl ?: current.wikidataLogo
                val merged = current.copy(
                    // OMDb's first, then Wikidata's, then what was kept (the provider's own, and any
                    // site that did not answer this time).
                    scores = MetaScore.merge(fromOmdb.orEmpty(), MetaScore.merge(fromWikidata?.scores.orEmpty(), current.scores)),
                    scoresAsked = true,
                    scoresAt = now() / 1000,
                    scoresFromOmdb = fromOmdb != null,
                    wikidataLogo = wikiLogo,
                )
                cache.putExtras(key, merged)
                extrasMemory[key] = merged
                if (wikiLogo != null) {
                    val lKey = logoKey(info, tmdbLanguage())
                    val existing = logoMemory[lKey]
                    if (existing != null && existing.url == null) {
                        val upgraded = LogoAnswer(wikiLogo)
                        cache.putLogo(lKey, upgraded)
                        logoMemory[lKey] = upgraded
                    }
                }
                merged
            }
        }
    } finally {
        scoreJobsLock.locked { scoreJobs.remove(key) }
    }

    /** OMDb's scores for [imdb], or null when it did not answer (and why is noted for next time). */
    private suspend fun askOmdb(imdb: String): List<MetaScore>? {
        val s = store.now
        val key = s.omdbKey
        val own = key.isNotBlank()
        return when (val reply = omdb.scores(key, imdb)) {
            is MetaReply.Ok -> reply.value
            // A refused key of the viewer's own stays off until they change it, as Settings says;
            // the build's is left alone until the next UTC day, in case it was a blip.
            MetaReply.Refused -> {
                if (own) {
                    store.update { it.copy(omdbRefusedKey = print(key)) }
                } else {
                    omdbPausedUntil = nextDay()
                }
                null
            }
            // A spent day: nothing more is asked until the next UTC day.
            is MetaReply.Throttled -> {
                omdbPausedUntil = if (reply.retryAfterMs == OmdbApi.SPENT) nextDay() else now() + reply.retryAfterMs
                null
            }
            is MetaReply.Failed -> null
        }
    }

    /** Wikidata's Rotten Tomatoes and Metacritic scores plus P154 logo for [imdb], or null when it did not answer. */
    private suspend fun askWikidata(imdb: String): WikidataApi.Answer? {
        if (now() < wikidataPausedUntil) return null
        return when (val reply = wikidata.lookup(imdb)) {
            is MetaReply.Ok -> reply.value
            is MetaReply.Throttled -> {
                wikidataPausedUntil = now() + reply.retryAfterMs
                null
            }
            MetaReply.Refused, is MetaReply.Failed -> null
        }
    }

    private fun nextDay(): Long = (now() / DAY_MS + 1) * DAY_MS

    /** Extras as fetched, and whether they may be kept: not while a split's group could not be fetched. */
    private class FetchedExtras(val extras: MetaExtras, val keep: Boolean = true)

    /** The provider's answer, an empty one for a 404, or null when it could not be asked. */
    private suspend fun fetchExtras(info: MetaInfo, lang: String): FetchedExtras? {
        if (paused(info.provider)) return null
        val reply: MetaReply<MetaExtras>
        when (info.provider) {
            MetaProvider.Tmdb -> {
                val s = store.now
                if (!tmdbUsable(s)) return null
                val k = activeKey(s)
                val film = info.kind == MetaKind.Film
                val both = retrying { tmdb.extrasAndGroups(k, film, info.id, lang, region()) }
                return when (trouble(info.provider, both, k)) {
                    null -> {
                        val got = (both as MetaReply.Ok).value
                        if (film) FetchedExtras(got.extras) else splitShow(info, k, lang, got)
                    }
                    Outcome.Nothing -> FetchedExtras(MetaExtras())
                    else -> null
                }
            }
            MetaProvider.TvMaze -> reply = retrying { tvmaze.extras(info.id) }
            MetaProvider.AniList -> reply = retrying { anilist.extras(info.id) }
        }
        return when (trouble(info.provider, reply)) {
            null -> {
                val got = (reply as MetaReply.Ok).value
                if (info.provider == MetaProvider.TvMaze) withFullerSeasons(got) else FetchedExtras(got)
            }
            Outcome.Nothing -> FetchedExtras(MetaExtras())
            else -> null
        }
    }

    /**
     * A TVmaze show's extras with each season's episode count raised to TMDB's where TMDB lists more
     * (TVmaze 8, TMDB 12), found through the IMDb id, else the TheTVDB number, TVmaze lists. One
     * lookup and one show call per TVmaze show. TMDB off or unknown to the ids: TVmaze's numbers
     * stand. TMDB unreachable: they stand too, but are not kept, so the next visit asks again.
     */
    private suspend fun withFullerSeasons(extras: MetaExtras): FetchedExtras {
        if (extras.seasonList.isEmpty() || (extras.imdbId == null && extras.tvdbId == null)) return FetchedExtras(extras)
        val s = store.now
        if (!tmdbUsable(s)) return FetchedExtras(extras)
        if (paused(MetaProvider.Tmdb)) return FetchedExtras(extras, keep = false)
        val key = activeKey(s)
        val found = when (val ask = tmdbShowOf(key, extras.imdbId, extras.tvdbId)) {
            is TmdbShowAsk.Blocked -> return FetchedExtras(extras, keep = false)
            TmdbShowAsk.None -> return FetchedExtras(extras)
            is TmdbShowAsk.Found -> ask.show
        }
        val reply = retrying { tmdb.extras(key, false, found.id, tmdbLanguage(), region()) }
        val theirs = when (trouble(MetaProvider.Tmdb, reply, key)) {
            null -> (reply as MetaReply.Ok).value.seasonList
            Outcome.Nothing -> return FetchedExtras(extras)
            else -> return FetchedExtras(extras, keep = false)
        }
        return FetchedExtras(extras.copy(seasonList = mergeSeasons(extras.seasonList, theirs)))
    }

    private sealed interface TmdbShowAsk {
        class Found(val show: TmdbFound) : TmdbShowAsk
        data object None : TmdbShowAsk
        data object Blocked : TmdbShowAsk
    }

    /** The TMDB show an IMDb id, else a TheTVDB number, names; [TmdbShowAsk.Blocked] when TMDB could not say. */
    private suspend fun tmdbShowOf(key: String, imdb: String?, tvdb: String?): TmdbShowAsk {
        var blocked = false
        fun note(r: MetaReply<TmdbFound?>): TmdbFound? = when (r) {
            is MetaReply.Ok -> r.value?.takeIf { !it.film }
            is MetaReply.Failed -> {
                if (r.code != 404) blocked = true
                null
            }
            else -> {
                blocked = true
                null
            }
        }
        val found = imdb?.let { note(retrying { tmdb.findByImdb(key, it) }) }
            ?: tvdb?.let { note(retrying { tmdb.findByTvdb(key, it) }) }
        return when {
            found != null -> TmdbShowAsk.Found(found)
            blocked -> TmdbShowAsk.Blocked
            else -> TmdbShowAsk.None
        }
    }

    /** [mine] with each season's count the larger of the two lists' and its air date the earlier; seasons only [theirs] list are added. */
    private fun mergeSeasons(mine: List<MetaSeason>, theirs: List<MetaSeason>): List<MetaSeason> {
        val other = theirs.associateBy { it.number }
        val merged = mine.map { a ->
            val b = other[a.number] ?: return@map a
            MetaSeason(a.number, maxOf(a.episodeCount, b.episodeCount), listOfNotNull(a.airDate, b.airDate).minOrNull())
        }
        val known = mine.map { it.number }.toSet()
        return (merged + theirs.filter { it.number !in known }).sortedBy { it.number }
    }

    /**
     * A TMDB show's extras with its seasons split the way its episode group splits them, where it
     * lists one season that a group splits in several ([SeasonSplit.choose]); unchanged otherwise.
     * The group costs one call, only for such a show. A group that could not be fetched leaves the
     * extras unsplit and not to be kept, so the next visit asks again.
     */
    private suspend fun splitShow(info: MetaInfo, key: String, lang: String, got: TmdbExtras): FetchedExtras {
        val extras = got.extras.copy(groupsRead = true)
        val group = SeasonSplit.choose(extras.seasonList, got.groups) ?: return FetchedExtras(extras)
        return when (val load = loadSplit(info, key, group.id, lang, extras.seasonList)) {
            is SplitLoad.Found -> FetchedExtras(load.split.applyTo(extras))
            SplitLoad.None -> FetchedExtras(extras)
            SplitLoad.Blocked -> FetchedExtras(extras, keep = false)
        }
    }

    private sealed interface SplitLoad {
        class Found(val split: SeasonSplit.Split) : SplitLoad
        /** The group is gone (404) or splits nothing: TMDB's own seasons stand. */
        data object None : SplitLoad
        /** Throttled, refused, paused or offline: nothing learned, nothing kept. */
        data object Blocked : SplitLoad
    }

    private fun splitKey(groupId: String, lang: String): String = listOf("split", groupId, lang).joinToString("|")

    private fun splitSeasonKey(info: MetaInfo, groupId: String, season: Int, lang: String): String =
        listOf("season", info.provider.name, info.id, "split", groupId, season, lang).joinToString("|")

    /**
     * The split [groupId] makes of [listed] (the show's own seasons): from the day's cache, else one
     * call for the group, kept a day like a season. Each of its seasons goes into [seasonMemory]
     * for [peekSeason]. A failed or throttled call is never kept.
     */
    private suspend fun loadSplit(info: MetaInfo, key: String?, groupId: String, lang: String, listed: List<MetaSeason>): SplitLoad {
        val cacheKey = splitKey(groupId, lang)
        val episodes = SeasonSplit.read(cache.season(cacheKey)) ?: run {
            val k = key ?: store.now.takeIf { tmdbUsable(it) }?.let { activeKey(it) } ?: return SplitLoad.Blocked
            if (paused(MetaProvider.Tmdb)) return SplitLoad.Blocked
            val reply = retrying { tmdb.episodeGroup(k, groupId, lang) }
            when (trouble(MetaProvider.Tmdb, reply, k)) {
                null -> (reply as MetaReply.Ok).value.also { cache.putSeason(cacheKey, SeasonSplit.store(it)) }
                // A 404 is an answer: kept as an empty group, so it is not asked again within the day.
                Outcome.Nothing -> {
                    cache.putSeason(cacheKey, SeasonSplit.store(emptyList()))
                    return SplitLoad.None
                }
                else -> return SplitLoad.Blocked
            }
        }
        val split = SeasonSplit.build(groupId, episodes, listed) ?: return SplitLoad.None
        split.episodes.forEach { (n, list) -> seasonMemory[splitSeasonKey(info, groupId, n, lang)] = list }
        return SplitLoad.Found(split)
    }

    /**
     * [season] of the split [extras] name: from memory, else the group kept for the day, else one
     * call. Empty when the group is gone or splits nothing now (the counts still stand), null
     * when TMDB could not be asked: never TMDB's own season under the split's number.
     */
    private suspend fun splitSeason(info: MetaInfo, extras: MetaExtras, season: Int, lang: String): List<MetaEpisode>? {
        val group = extras.seasonGroup ?: return null
        val key = splitSeasonKey(info, group, season, lang)
        seasonMemory[key]?.let { return it }
        return lockFor(splitKey(group, lang)).withLock {
            seasonMemory[key]?.let { return@withLock it }
            when (val load = loadSplit(info, null, group, lang, extras.listedSeasons)) {
                is SplitLoad.Found -> load.split.episodes[season].orEmpty()
                SplitLoad.None -> emptyList()
                SplitLoad.Blocked -> null
            }
        }
    }

    /** The group [info]'s kept extras split its seasons by, or null: memory only when [memoryOnly], else the disk too. */
    private fun splitGroupOf(info: MetaInfo, lang: String, memoryOnly: Boolean): MetaExtras? {
        if (info.provider != MetaProvider.Tmdb || info.kind != MetaKind.Show) return null
        val key = extrasKey(info, lang, region())
        val extras = if (memoryOnly) extrasMemory[key] else rememberedExtras(key, info)
        return extras?.takeIf { it.seasonGroup != null }
    }

    // ---- a show's episode lists ----------------------------------------------------------------

    private val seasonMemory = LruMap<String, List<MetaEpisode>>(EXTRAS_MEMORY_ENTRIES)

    private fun seasonKey(info: MetaInfo, season: Int, lang: String): String = seasonKey(info.provider, info.id, season, lang)

    private fun seasonKey(provider: MetaProvider, id: String, season: Int, lang: String): String =
        listOf("season", provider.name, id, season, lang).joinToString("|")

    /** [season]'s list already in memory, for the first frame. [split] as in [season]. */
    fun peekSeason(info: MetaInfo, season: Int, split: Boolean = true): List<MetaEpisode>? {
        if (!store.now.enabled || info.kind != MetaKind.Show) return null
        if (info.provider == MetaProvider.AniList) return peekAnimeGuide(info)?.let { AnimeEpisodes.seasonEpisodes(it, season) }
        val lang = tmdbLanguage()
        val group = if (split) splitGroupOf(info, lang, memoryOnly = true)?.seasonGroup else null
        if (group != null) return seasonMemory[splitSeasonKey(info, group, season, lang)]
        return seasonMemory[seasonKey(info, season, lang)]
    }

    /**
     * Every episode of [season] of the show [info], with names, pictures and air dates, so the
     * detail page can list the ones the chat lacks and the ones still to air. TMDB asks for the
     * season; TVmaze answers every season at once, which is kept per season. AniList lists no
     * episodes, so an anime from it is answered by [animeGuide]: season 1 is the whole run counted
     * straight through. Null while off or when nobody could be asked; kept a day (see
     * [MetadataCache.season]).
     *
     * A TMDB show whose extras follow an episode group's split ([MetaExtras.seasonGroup]) answers
     * in the split's numbering, the group's episodes numbered from one in each season; [split]
     * false asks for TMDB's own season instead, for a chat numbered TMDB's way
     * ([com.tmplayer.data.EpisodeGuide.numbering]).
     */
    suspend fun season(info: MetaInfo, season: Int, split: Boolean = true): List<MetaEpisode>? {
        if (!store.now.enabled || info.kind != MetaKind.Show) return null
        if (info.provider == MetaProvider.AniList) return animeGuide(info)?.let { AnimeEpisodes.seasonEpisodes(it, season) }
        val lang = tmdbLanguage()
        if (split) splitGroupOf(info, lang, memoryOnly = false)?.let { return splitSeason(info, it, season, lang) }
        val key = seasonKey(info, season, lang)
        seasonMemory[key]?.let { return it }
        return lockFor(key).withLock {
            seasonMemory[key]?.let { return@withLock it }
            cache.season(key)?.let { stored ->
                seasonMemory[key] = stored
                return@withLock stored
            }
            if (paused(info.provider)) return@withLock null
            when (info.provider) {
                MetaProvider.Tmdb -> {
                    val s = store.now
                    if (!tmdbUsable(s)) return@withLock null
                    val k = activeKey(s)
                    val reply = retrying { tmdb.season(k, info.id, season, lang) }
                    val found = when (trouble(info.provider, reply, k)) {
                        null -> (reply as MetaReply.Ok).value
                        Outcome.Nothing -> emptyList()
                        else -> return@withLock null
                    }
                    cache.putSeason(key, found)
                    seasonMemory[key] = found
                    found
                }
                MetaProvider.TvMaze -> {
                    val reply = retrying { tvmaze.episodes(info.id) }
                    val all = when (trouble(info.provider, reply)) {
                        null -> (reply as MetaReply.Ok).value
                        Outcome.Nothing -> emptyList()
                        else -> return@withLock null
                    }
                    // One answer covers every season: keep each, so the next season is no call.
                    // A season TMDB lists longer is left out here: it is kept below once TMDB's list is in.
                    val longer = providerExtras(info)?.seasonList.orEmpty().filter { c -> c.episodeCount > all.count { it.season == c.number } }.map { it.number }.toSet()
                    all.groupBy { it.season }.forEach { (number, list) ->
                        if (number in longer) return@forEach
                        val k = seasonKey(info, number, lang)
                        cache.putSeason(k, list)
                        seasonMemory[k] = list
                    }
                    var found = all.filter { it.season == season }
                    fullerSeason(info, season, found.size, lang)?.let {
                        found = it
                        cache.putSeason(key, it)
                        seasonMemory[key] = it
                    }
                    if (found.isEmpty()) {
                        cache.putSeason(key, found)
                        seasonMemory[key] = found
                    }
                    found
                }
                MetaProvider.AniList -> null
            }
        }
    }

    /**
     * TMDB's list of [season] for a TVmaze show, when its extras say TMDB has more than the [have]
     * episodes TVmaze listed; null when not (or TMDB cannot be asked): TVmaze's stand.
     */
    private suspend fun fullerSeason(info: MetaInfo, season: Int, have: Int, lang: String): List<MetaEpisode>? {
        val count = providerExtras(info)?.seasonList?.firstOrNull { it.number == season }?.episodeCount ?: return null
        if (count <= have) return null
        val s = store.now
        if (!tmdbUsable(s) || paused(MetaProvider.Tmdb)) return null
        val extras = providerExtras(info) ?: return null
        val k = activeKey(s)
        val show = (tmdbShowOf(k, extras.imdbId, extras.tvdbId) as? TmdbShowAsk.Found)?.show ?: return null
        val reply = retrying { tmdb.season(k, show.id, season, lang) }
        if (trouble(MetaProvider.Tmdb, reply, k) != null) return null
        return (reply as MetaReply.Ok).value.takeIf { it.size > have }
    }

    // ---- a long anime's episodes (T11) ---------------------------------------------------------

    private val guideMemory = LruMap<String, AnimeEpisodes.Guide>(GUIDE_MEMORY_ENTRIES)

    private fun animeShow(info: MetaInfo): Boolean = info.kind == MetaKind.Show && info.provider == MetaProvider.AniList

    private fun guideKey(info: MetaInfo, lang: String): String = listOf("anime", info.id, lang).joinToString("|")

    /** [info]'s episode guide already in memory, for the first frame. Never touches the disk or the network. */
    fun peekAnimeGuide(info: MetaInfo): AnimeEpisodes.Guide? {
        if (!store.now.enabled || !animeShow(info)) return null
        return guideMemory[guideKey(info, tmdbLanguage())]
    }

    /**
     * The episodes of the anime [info] (an AniList match) numbered the way its files are, with a
     * title, an overview, a picture and a date wherever a source has them, and each episode's place
     * in TMDB's seasons. One answer for the show: each source is asked once (not once a row), in
     * the order TMDB's absolute episode group, TMDB's seasons, Kitsu, Jikan, AniList's streaming
     * list, and a later one only while the earlier left titles missing. Every answer is kept for a
     * day, so a guide cut short by the network resumes where it stopped. Null while off, for a film,
     * offline with nothing kept, or when no source knows the show. [hint] is another name for the
     * show (the file's), tried for TMDB beside the provider's own.
     */
    suspend fun animeGuide(info: MetaInfo, hint: String? = null): AnimeEpisodes.Guide? =
        animeAnswer(info, hint)?.guide?.takeIf { !it.isEmpty }

    private class GuideAnswer(val guide: AnimeEpisodes.Guide, val complete: Boolean)

    private suspend fun animeAnswer(info: MetaInfo, hint: String? = null): GuideAnswer? {
        if (!store.now.enabled || !animeShow(info)) return null
        val lang = tmdbLanguage()
        val key = guideKey(info, lang)
        guideMemory[key]?.let { return GuideAnswer(it, true) }
        return lockFor(key).withLock {
            guideMemory[key]?.let { return@withLock GuideAnswer(it, true) }
            val built = buildGuide(info, hint, lang) ?: return@withLock null
            // Only a guide every source answered for is kept in memory; a cut one is asked for the rest next time.
            if (built.complete) guideMemory[key] = built.guide
            built
        }
    }

    private suspend fun buildGuide(info: MetaInfo, hint: String?, lang: String): GuideAnswer? {
        var complete = true
        // AniList's own facts: how many episodes the run has, the next to air, the MyAnimeList id, the streaming list.
        val runKey = "anime|run|${info.id}"
        val run = AnimeStored.readRun(cache.season(runKey)) ?: run {
            if (paused(MetaProvider.AniList)) return null
            val reply = retrying { anilist.episodes(info.id) }
            val found = when (trouble(MetaProvider.AniList, reply)) {
                null -> (reply as MetaReply.Ok).value
                Outcome.Nothing -> AniListRun(null, null, null, emptyList(), null)
                else -> return null
            }
            cache.putSeason(runKey, AnimeStored.run(found))
            found
        }
        val expected = run.episodes ?: run.next?.let { it.episode - 1 }?.takeIf { it > 0 }
        val lists = ArrayList<AnimeEpisodes.SourceList>()
        var counts = emptyList<MetaSeason>()

        val tmdbPart = tmdbAnime(info, hint, lang, expected)
        complete = complete && tmdbPart.complete
        lists += tmdbPart.lists
        counts = tmdbPart.counts

        fun missingTitles(): Boolean {
            val sofar = AnimeEpisodes.merge(lists, counts, run.next)
            val total = expected ?: sofar.total
            if (total <= 0) return true
            val named = sofar.entries.count { it.absolute <= total && it.name.isNotBlank() }
            return total - named > maxOf(MISSING_TITLES_OK, total / 50)
        }

        val mal = run.malId
        if (mal != null && missingTitles()) {
            val part = kitsuEpisodes(mal, expected)
            complete = complete && part.complete
            part.list?.let { lists += it }
        }
        if (mal != null && missingTitles()) {
            val part = jikanEpisodes(mal, expected)
            complete = complete && part.complete
            part.list?.let { lists += it }
        }
        if (run.streaming.isNotEmpty()) lists += AnimeEpisodes.SourceList(AnimeEpisodes.Source.AniList, run.streaming)
        return GuideAnswer(AnimeEpisodes.merge(lists, counts, run.next, run.episodes ?: 0), complete)
    }

    private class AnimePart(val list: AnimeEpisodes.SourceList?, val complete: Boolean)

    private class TmdbAnimePart(val lists: List<AnimeEpisodes.SourceList>, val counts: List<MetaSeason>, val complete: Boolean)

    /**
     * TMDB's side of the guide: the show found by the provider's names (kept, a miss too), its
     * seasons with their counts, and then its "Absolute order" episode group, or failing that its
     * seasons' episodes, twenty to a call. A list too short or too long for the run ([AnimeEpisodes.plausible])
     * is another show of a similar name and is dropped with its counts.
     */
    private suspend fun tmdbAnime(info: MetaInfo, hint: String?, lang: String, expected: Int?): TmdbAnimePart {
        val none = TmdbAnimePart(emptyList(), emptyList(), true)
        val s = store.now
        if (!tmdbUsable(s) || paused(MetaProvider.Tmdb)) return TmdbAnimePart(emptyList(), emptyList(), !tmdbUsable(s))
        val key = activeKey(s)
        val idKey = "anime|tmdbid|${info.id}"
        var id = AnimeStored.readId(cache.season(idKey))
        if (id == AnimeStored.MISSING) {
            val names = listOfNotNull(hint) + info.title + info.aliases
            id = null
            var answered = true
            for (name in names.filter { it.isNotBlank() }.distinct().take(TMDB_NAMES)) {
                when (val outcome = tmdbSearch(key, MetaQuery(title = name, kind = MetaKind.Film), ENGLISH, film = false)) {
                    is SearchOutcome.Found -> {
                        id = outcome.candidate.id
                        break
                    }
                    is SearchOutcome.Stopped -> {
                        answered = false
                        break
                    }
                    SearchOutcome.None -> Unit
                }
            }
            if (!answered) return TmdbAnimePart(emptyList(), emptyList(), false)
            cache.putSeason(idKey, AnimeStored.id(id))
        }
        val tmdbId = id ?: return none

        val showKey = "anime|tmdbshow|$tmdbId|$lang"
        val show = AnimeStored.readShowGuide(cache.season(showKey)) ?: run {
            val reply = retrying { tmdb.showGuide(key, tmdbId, lang) }
            when (trouble(MetaProvider.Tmdb, reply, key)) {
                null -> (reply as MetaReply.Ok).value.also { cache.putSeason(showKey, AnimeStored.showGuide(it)) }
                Outcome.Nothing -> return none
                else -> return TmdbAnimePart(emptyList(), emptyList(), false)
            }
        }
        val layout = AnimeEpisodes.layout(show.seasons)
        val total = layout.sumOf { it.episodeCount }
        val wrong = !AnimeEpisodes.plausible(expected, AnimeEpisodes.SourceList(AnimeEpisodes.Source.TmdbSeasons, listOf(AnimeEpisodes.Piece(total.coerceAtLeast(1)))))
        if (layout.isEmpty() || wrong) return none

        var complete = true
        // The absolute order group, the one with the most episodes where TMDB has several.
        val group = show.groups.filter { it.absolute }.maxByOrNull { it.episodeCount }
        if (group != null) {
            val groupKey = "anime|tmdbgroup|${group.id}|$lang"
            val stored = AnimeStored.readGroup(cache.season(groupKey))
            val list = stored ?: run {
                val reply = retrying { tmdb.episodeGroup(key, group.id, lang) }
                when (trouble(MetaProvider.Tmdb, reply, key)) {
                    null -> {
                        val episodes = (reply as MetaReply.Ok).value
                        cache.putSeason(groupKey, AnimeStored.group(episodes))
                        AnimeEpisodes.fromGroup(episodes)
                    }
                    Outcome.Nothing -> null
                    else -> {
                        complete = false
                        null
                    }
                }
            }
            if (list != null && AnimeEpisodes.plausible(expected, list)) return TmdbAnimePart(listOf(list), layout, complete)
        }
        if (!complete) return TmdbAnimePart(emptyList(), layout, false)

        // The seasons counted in order: one call for each twenty not yet kept.
        val bySeason = HashMap<Int, List<MetaEpisode>>()
        val needed = ArrayList<Int>()
        for (s in layout) {
            val kept = cache.season(seasonKey(MetaProvider.Tmdb, tmdbId, s.number, lang))
            if (kept != null) bySeason[s.number] = kept else needed += s.number
        }
        for (chunk in needed.chunked(TmdbApi.APPEND_LIMIT)) {
            val reply = retrying { tmdb.seasons(key, tmdbId, chunk, lang) }
            when (trouble(MetaProvider.Tmdb, reply, key)) {
                null -> (reply as MetaReply.Ok).value.forEach { (number, list) ->
                    bySeason[number] = list
                    cache.putSeason(seasonKey(MetaProvider.Tmdb, tmdbId, number, lang), list)
                }
                Outcome.Nothing -> Unit
                else -> {
                    complete = false
                    break
                }
            }
        }
        val list = AnimeEpisodes.fromSeasons(bySeason, layout)
        return TmdbAnimePart(listOf(list), layout, complete)
    }

    /** Kitsu's episodes for the MyAnimeList id [mal], twenty a page, kept whole once all pages came. */
    private suspend fun kitsuEpisodes(mal: String, expected: Int?): AnimePart {
        val idKey = "anime|kitsuid|$mal"
        var id = AnimeStored.readId(cache.season(idKey))
        if (id == AnimeStored.MISSING) {
            // Kitsu has no place among the three providers a 429 pauses: a throttled or failed call only leaves this source for next time.
            val reply = retrying { kitsu.idFor(mal) }
            id = when {
                reply is MetaReply.Ok -> reply.value
                reply is MetaReply.Failed && reply.code == 404 -> null
                else -> return AnimePart(null, false)
            }
            cache.putSeason(idKey, AnimeStored.id(id))
        }
        val kitsuId = id ?: return AnimePart(null, true)
        val listKey = "anime|kitsu|$kitsuId"
        cache.season(listKey)?.let { kept ->
            val list = AnimeEpisodes.fromNumbered(AnimeEpisodes.Source.Kitsu, kept)
            return AnimePart(list.takeIf { AnimeEpisodes.plausible(expected, it) }, true)
        }
        val all = ArrayList<MetaEpisode>()
        var offset = 0
        var pages = 0
        while (pages < KitsuApi.MAX_PAGES) {
            val reply = retrying { kitsu.episodes(kitsuId, offset) }
            when (reply) {
                is MetaReply.Ok -> {
                    all += reply.value.first
                    pages++
                    offset += KitsuApi.PAGE
                    if (!reply.value.second) break
                }
                is MetaReply.Failed -> if (reply.code == 404 && pages == 0) return AnimePart(null, true) else return partial(AnimeEpisodes.Source.Kitsu, all, expected)
                else -> return partial(AnimeEpisodes.Source.Kitsu, all, expected)
            }
        }
        cache.putSeason(listKey, all)
        val list = AnimeEpisodes.fromNumbered(AnimeEpisodes.Source.Kitsu, all)
        return AnimePart(list.takeIf { AnimeEpisodes.plausible(expected, it) }, true)
    }

    /** Jikan's episodes for MyAnimeList's [mal], a hundred a page, kept whole once all pages came. */
    private suspend fun jikanEpisodes(mal: String, expected: Int?): AnimePart {
        val listKey = "anime|jikan|$mal"
        cache.season(listKey)?.let { kept ->
            val list = AnimeEpisodes.fromNumbered(AnimeEpisodes.Source.Jikan, kept)
            return AnimePart(list.takeIf { AnimeEpisodes.plausible(expected, it) }, true)
        }
        val all = ArrayList<MetaEpisode>()
        var page = 1
        while (page <= JikanApi.MAX_PAGES) {
            val reply = retrying { jikan.episodes(mal, page) }
            when (reply) {
                is MetaReply.Ok -> {
                    all += reply.value.first
                    page++
                    if (!reply.value.second) break
                }
                is MetaReply.Failed -> if (reply.code == 404 && page == 1) return AnimePart(null, true) else return partial(AnimeEpisodes.Source.Jikan, all, expected)
                else -> return partial(AnimeEpisodes.Source.Jikan, all, expected)
            }
        }
        cache.putSeason(listKey, all)
        val list = AnimeEpisodes.fromNumbered(AnimeEpisodes.Source.Jikan, all)
        return AnimePart(list.takeIf { AnimeEpisodes.plausible(expected, it) }, true)
    }

    /** What came before a page failed: used for now, kept for nothing, and the guide is marked cut short. */
    private fun partial(source: AnimeEpisodes.Source, got: List<MetaEpisode>, expected: Int?): AnimePart =
        AnimePart(got.takeIf { it.isNotEmpty() }?.let { AnimeEpisodes.fromNumbered(source, it) }, false)

    /**
     * Episode [number] of the chat's [season] of a TMDB show, where TMDB has no such episode because
     * the number runs on from the season before ([EpisodeNumbering]): the name, picture and words of
     * the episode it stands for, under the file's own season and number so [EpisodeNames.named]
     * takes it. Null with a final answer when the number is no place in TMDB's seasons; not final
     * while TMDB's seasons or that season's list could not be had.
     */
    private suspend fun placedEpisode(show: MetaInfo, season: Int, number: Int): Pair<MetaEpisode?, Boolean> {
        if (season < 1) return null to true
        val layout = providerExtras(show)?.seasonList ?: return null to false
        // Only a number past the season's own count is placed: within it TMDB had the answer.
        if (layout.firstOrNull { it.number == season }?.let { number > it.episodeCount } != true) return null to true
        val at = EpisodeNumbering.place(season, number, listOf(number), layout)?.takeIf { it != season to number } ?: return null to true
        val list = season(show, at.first) ?: return null to false
        val episode = list.firstOrNull { it.number == at.second } ?: return null to true
        return episode.copy(season = season, number = number) to true
    }

    /** The guide's name for episode [number] of a TMDB show that has no such episode, found through AniList; null when it is no anime. */
    private suspend fun absoluteFallback(query: MetaQuery, season: Int, number: Int): MetaEpisode? {
        val anime = (lookup(query.showOnly().copy(anime = true)) as? MetaResult.Found)?.info?.takeIf { animeShow(it) } ?: return null
        return animeEpisodeFor(anime, season, number, query.title).first
    }

    /**
     * Episode [number] of [season] as the guide names it, for [show] (an AniList match): its title,
     * overview and picture, carrying the file's own season and number so [EpisodeNames.named] takes
     * it. The second part says whether the answer is final (not kept while a source was cut short).
     */
    private suspend fun animeEpisodeFor(show: MetaInfo, season: Int, number: Int, hint: String): Pair<MetaEpisode?, Boolean> {
        val answer = animeAnswer(show, hint) ?: return null to false
        val guide = answer.guide
        val entry = guide.absoluteOf(season, number)?.let { guide.entry(it) }
            ?.takeIf { it.name.isNotBlank() || it.overview.isNotBlank() || it.stillUrl != null }
        val found = entry?.let { MetaEpisode(season, number, it.name, it.overview, it.stillUrl, it.airDate, it.runtimeMin, it.source?.label.orEmpty()) }
        return found to answer.complete
    }

    /**
     * [extras] with the anime's run in them, for a show AniList lists no seasons for: one season
     * counted straight through and the next episode, so the series page can list what the chats
     * lack as it does for a TMDB show. [extras] as it was for any other show, and while the guide
     * is not known.
     */
    suspend fun animeExtras(info: MetaInfo, extras: MetaExtras): MetaExtras =
        animeGuide(info)?.let { AnimeEpisodes.overlay(extras, it) } ?: extras

    /** [animeExtras] from what is in memory, for the first frame. */
    fun peekAnimeExtras(info: MetaInfo, extras: MetaExtras): MetaExtras =
        peekAnimeGuide(info)?.let { AnimeEpisodes.overlay(extras, it) } ?: extras

    /**
     * What is already known for [query], from memory or the disk, with no lookup: how "More like
     * this" learns which title a video is without asking anyone about it.
     */
    fun cachedMatch(query: MetaQuery): MetaInfo? {
        if (!store.now.enabled) return null
        return (cachedAnswer(query) as? MetaResult.Found)?.info
    }

    /**
     * [cachedMatch] with "nothing matched" kept apart from "not asked yet": the answer kept in
     * memory or on the disk, [MetaResult.Off] while lookups are off, null when it was never asked.
     * Reads the disk: run it off the main thread.
     */
    fun cachedAnswer(query: MetaQuery): MetaResult? {
        if (!store.now.enabled) return MetaResult.Off
        val lang = tmdbLanguage()
        return withOthers(query) { remembered(keyOf(it, lang)) }
    }

    /**
     * [extras]' recommendations narrowed to [items] the viewer has, by the matches already made
     * for them (no new lookups). A show is opened at its earliest episode. Run it off the main
     * thread: a title not in memory is read from the disk.
     */
    fun moreLikeThis(self: MetaInfo, extras: MetaExtras, items: Collection<MediaItem>): List<KnownTitle> {
        if (extras.similar.isEmpty() || items.isEmpty() || !store.now.enabled) return emptyList()
        val wanted = extras.similar.mapTo(HashSet()) { it.matchKey }
        val lang = tmdbLanguage()
        val asked = HashMap<String, MetaInfo?>()
        val best = LinkedHashMap<String, Pair<KnownTitle, Int>>()
        for (item in items) {
            val full = com.tmplayer.data.VideoCorrections.queryOf(item) ?: continue
            val show = full.showOnly()
            val cacheKey = show.cacheKey(lang)
            val info = if (cacheKey in asked) asked[cacheKey] else cachedMatch(show).also { asked[cacheKey] = it }
            info ?: continue
            val match = MetaRef.matchKey(info.provider, info.kind, info.id)
            if (match !in wanted) continue
            val order = (full.season ?: 0) * 10_000 + (full.episode ?: 0)
            val held = best[match]
            if (held == null || order < held.second) best[match] = KnownTitle(item, info) to order
        }
        return MetaRules.moreLikeThis(extras.similar, self, best.values.map { it.first })
    }

    // ---- pictures -----------------------------------------------------------------------------

    /**
     * The picture at [url] as a file on this device, fetched once and kept with the answers. Only
     * the three providers' own image hosts are fetched from.
     */
    suspend fun image(url: String): CachedImage? {
        cache.image(url)?.let { return it }
        if (!store.now.enabled) return null
        val host = hostOf(url) ?: return null
        if (!url.startsWith("https://") || host !in IMAGE_HOSTS) return null
        return lockFor("image|$url").withLock {
            cache.image(url)?.let { return@withLock it }
            var kept: CachedImage? = null
            // Written from the gate, before a cancellation is looked at: a picture whose card has
            // left is on the disk for the next visit.
            val keep: (HttpResponse) -> Unit = keep@{ response ->
                if (response.code !in 200..299 || response.body.isEmpty()) return@keep
                // A portal's or a filter's page in place of the picture: not a picture, never kept.
                if (response.header("content-type")?.contains("text/html", ignoreCase = true) == true) return@keep
                kept = cache.putImage(url, response.body)
            }
            try {
                net.send(HttpRequest("GET", url, mapOf("User-Agent" to userAgent), gate = imageGate, keep = keep))
            } catch (e: IOException) {
                return@withLock null
            }
            kept
        }
    }

    /** True while TMDB's pictures come through our server, where each one counts against the allowance. */
    fun picturesRouted(): Boolean = health.routes("image.tmdb.org")

    /**
     * Opens the connections to TMDB's API and picture hosts ahead of the first lookup, while the
     * app is still starting and Telegram connecting: the first secure connection of a process
     * (the TLS set up, the certificates read, the handshake) took over a second, and every poster
     * on Home waited behind it (2026-10-21). One small request to each host, whose answer does not
     * matter; the connection stays in the keep-alive pool for the lookups. Nothing while off.
     * The logo answers kept on the disk are read into memory first ([warmLogos]).
     */
    suspend fun warmUp() {
        warmLogos()
        if (!store.now.enabled) return
        listOf("https://api.themoviedb.org/3/", "https://image.tmdb.org/t/p/w92/").forEach { url ->
            val _ = runCatching { net.send(HttpRequest("HEAD", url, mapOf("User-Agent" to userAgent))) }
        }
    }

    /** Whether the picture at [url] is on this device already: a screen then shows it sharp at once, with no small copy first. */
    fun hasImage(url: String): Boolean = cache.image(url) != null

    // ---- title logos --------------------------------------------------------------------------

    private val logoMemory = LruMap<String, LogoAnswer>(MEMORY_ENTRIES)

    /** Titles whose unfiltered logo call has run this run: a title with no logo costs it once, not at every expired miss. */
    private val unfilteredAsked = LruMap<String, Boolean>(MEMORY_ENTRIES)

    /** IMDb ids whose Wikidata P154 fallback was already checked this run when TMDB had no logo. */
    private val wikidataLogoAsked = LruMap<String, Boolean>(MEMORY_ENTRIES)

    /** Until when `/tmdb/fanart` is left alone (unconfigured server secret, throttle or transient failure). */
    @Volatile
    private var fanartPausedUntil = 0L

    /** The server last said it has no fanart.tv key: a miss is written down for a day ([LogoAnswer.recent]). */
    private var fanartUnconfigured = false

    /** Short in-memory retry hold for titles whose logo lookup had no logo while fanart was unsettled. */
    private val unsetLogoUntil = LruMap<String, Long>(MEMORY_ENTRIES)

    private fun logoKey(info: MetaInfo, lang: String): String =
        listOf("logo", info.provider.name, info.kind.name, info.id, lang).joinToString("|")

    /**
     * Where a title with no logo is kept on disk. Misses made before unfiltered retries, SVG-as-PNG,
     * stacked logos, AniList bridging, Wikidata P154, fanart.tv and logos down to 0.5:1 sit under older keys and are
     * ignored; hits keep [logoKey], so they stay valid.
     */
    private fun missKey(key: String): String = "logo5" + key.removePrefix("logo")

    /** Whether [warmLogos] has run, so it reads the disk once a run. */
    private var logosWarm = false

    /**
     * Reads the logo answers kept on this device into memory, the newest first, as many as memory
     * holds: [peekLogo] reads memory only, and on the first frame after a cold start it found
     * none, so the carousel waited on the disk for a logo it had. Called once at start, off the
     * main thread; an answer learnt meanwhile is not overwritten.
     */
    fun warmLogos() {
        if (logosWarm) return
        logosWarm = true
        runCatching { cache.logos(MEMORY_ENTRIES) }.getOrNull()?.asReversed()?.forEach { (stored, answer) ->
            val key = when {
                stored.startsWith("logo5|") -> if (answer.url == null) "logo" + stored.removePrefix("logo5") else return@forEach
                answer.url == null -> return@forEach
                else -> stored
            }
            logoMemory.locked { if (this[key] == null) this[key] = answer }
        }
    }

    /**
     * What is known of [info]'s title logo without asking anyone: a [LogoAnswer] (its url may be
     * null, meaning the title has none), or null when it has not been looked up yet.
     */
    fun peekLogo(info: MetaInfo): LogoAnswer? {
        if (!store.now.enabled) return LogoAnswer(null)
        val lang = tmdbLanguage()
        if (info.provider == MetaProvider.TvMaze) {
            val ext = extrasMemory[extrasKey(info, lang, region())]
            if (ext?.imdbId == null && (ext?.tvdbId == null || !fanart.configured)) {
                return LogoAnswer(null)
            }
        }
        return logoMemory[logoKey(info, lang)]
    }

    /**
     * The address of [info]'s title logo, the film's or show's name drawn as a picture with a
     * clear ground: TMDB's `logos` (bridging AniList matches to TMDB through cached `tmdbAnime`
     * or [IdMapApi]), then fanart.tv (`hdmovielogo` / `hdtvlogo` behind TMPlayer's web proxy),
     * falling back to Wikidata's P154 logo when neither has one and the title's IMDb id is known.
     * One answer per title, kept in [MetadataCache.logo].
     */
    suspend fun logo(info: MetaInfo): String? = logoAnswer(info)?.url

    /**
     * [logo], telling a title that has none (a [LogoAnswer] with no url) from one not settled yet
     * (null: offline, paused, throttled or failed), which is worth asking again.
     */
    suspend fun logoAnswer(info: MetaInfo): LogoAnswer? {
        if (!store.now.enabled) return LogoAnswer(null)
        peekLogo(info)?.let { return it }
        val lang = tmdbLanguage()
        val key = logoKey(info, lang)
        cache.logo(key)?.takeIf { it.url != null }?.let { stored ->
            logoMemory[key] = stored
            return stored
        }
        if (storedExtras(info)?.wikidataLogo == null) {
            cache.logo(missKey(key))?.takeIf { it.url == null }?.let { stored ->
                logoMemory[key] = stored
                return stored
            }
            unsetLogoUntil[key]?.let { until ->
                if (now() < until) return null
            }
        }
        return lockFor(key).withLock {
            logoMemory[key]?.let { return@withLock it }
            if (storedExtras(info)?.wikidataLogo == null) {
                unsetLogoUntil[key]?.let { until ->
                    if (now() < until) return@withLock null
                }
            }
            val ui = lang.substringBefore('-').lowercase()
            val film = info.kind == MetaKind.Film
            var tmdbUrl: String? = null
            var resolvedTmdbId: String? = if (info.provider == MetaProvider.Tmdb) info.id else null
            var tmdbSettled = info.provider == MetaProvider.TvMaze
            if (info.provider == MetaProvider.Tmdb || info.provider == MetaProvider.AniList) {
                val s = store.now
                if (!paused(MetaProvider.Tmdb) && tmdbUsable(s)) {
                    val apiKey = activeKey(s)
                    val (tmdbId, idSettled) = if (info.provider == MetaProvider.Tmdb) {
                        info.id to true
                    } else {
                        animeTmdbLogoId(info, apiKey)
                    }
                    resolvedTmdbId = tmdbId
                    if (!idSettled) return@withLock second(info, resolvedTmdbId, ui)
                    if (tmdbId == null) {
                        tmdbSettled = true
                    } else {
                        val original = if (info.provider == MetaProvider.AniList) {
                            info.originalLanguage.ifBlank { "ja" }
                        } else {
                            info.originalLanguage
                        }
                        var reply = retrying { tmdb.logos(apiKey, film, tmdbId, MetaRules.logoLanguages(ui, original)) }
                        var picked = if (reply is MetaReply.Ok) MetaRules.logo(reply.value, lang) else null
                        // No usable logo in any of the five languages: one more call without the filter,
                        // for a title whose filtered response was empty or held only unusable marks.
                        val askedBefore = unfilteredAsked[key] == true
                        if (reply is MetaReply.Ok && picked == null && !askedBefore) {
                            reply = retrying { tmdb.logos(apiKey, film, tmdbId, emptyList()) }
                            if (reply is MetaReply.Ok) {
                                unfilteredAsked[key] = true
                                picked = MetaRules.logo(reply.value, lang)
                            }
                        }
                        when (trouble(MetaProvider.Tmdb, reply, apiKey)) {
                            null -> {
                                tmdbUrl = picked?.let { tmdb.logoUrl(it) }
                                tmdbSettled = true
                            }
                            Outcome.Nothing -> tmdbSettled = true
                            else -> return@withLock second(info, resolvedTmdbId, ui)
                        }
                    }
                } else if (info.provider == MetaProvider.AniList && fanart.configured && now() >= fanartPausedUntil) {
                    // Keyless builds (F-Droid with no user TMDB key) can still bridge AniList -> TMDB via IdMapApi for fanart.tv.
                    resolvedTmdbId = keylessAnimeTmdbId(info)
                }
            }
            var fanartSettled = true
            var resolved = if (tmdbUrl != null) {
                tmdbUrl
            } else {
                val (fanartUrl, faSettled) = fanartLogoFor(info, resolvedTmdbId, ui)
                fanartSettled = faSettled
                fanartUrl ?: wikidataLogoFor(info)
            }
            // A show's TheTVDB id and the IMDb id are in the extras, not yet here at the first
            // prefetch: they are waited for before a title is written down as having no logo.
            var complete = true
            if (resolved == null && tmdbSettled && fanartSettled && storedExtras(info) == null) {
                complete = runCatchingCancellable { providerExtras(info) }.getOrNull() != null
                if (complete) {
                    val (fanartUrl, faSettled) = fanartLogoFor(info, resolvedTmdbId, ui)
                    fanartSettled = faSettled
                    resolved = fanartUrl ?: wikidataLogoFor(info)
                }
            }
            if (resolved == null && !tmdbSettled) return@withLock null
            if (resolved == null && !fanartSettled) {
                unsetLogoUntil[key] = now() + FANART_FAIL_PAUSE_MS
                return@withLock null
            }
            unsetLogoUntil.remove(key)
            val answer = LogoAnswer(resolved, recent = resolved == null && (fanartUnconfigured || recentTitle(info)))
            if (resolved != null || (complete && info.provider != MetaProvider.TvMaze)) {
                cache.putLogo(if (answer.url == null) missKey(key) else key, answer)
            }
            logoMemory[key] = answer
            answer
        }
    }

    /** What fanart.tv or Wikidata have while TMDB cannot be asked: their logo, or not settled. */
    private suspend fun second(info: MetaInfo, tmdbId: String?, ui: String): LogoAnswer? =
        (fanartLogoFor(info, tmdbId, ui).first ?: wikidataLogoFor(info))?.let { LogoAnswer(it) }

    /** Whether [info] came out this year or the last. */
    private fun recentTitle(info: MetaInfo): Boolean {
        val year = info.year ?: return false
        return year >= 1970 + (now() / YEAR_MS).toInt() - 1
    }

    private suspend fun keylessAnimeTmdbId(info: MetaInfo): String? {
        val film = info.kind == MetaKind.Film
        val idKey = if (film) "anime|tmdbfilm|${info.id}" else "anime|tmdbid|${info.id}"
        val cached = AnimeStored.readId(cache.season(idKey))
        if (cached !== AnimeStored.MISSING) return cached
        idMaps[info.id]?.tmdb?.let { return it }
        if (now() < idMapPausedUntil) return null
        return when (val reply = idMap.forAniList(info.id)) {
            is MetaReply.Ok -> {
                idMaps[info.id] = reply.value
                reply.value.tmdb
            }
            is MetaReply.Throttled -> {
                idMapPausedUntil = now() + reply.retryAfterMs
                null
            }
            else -> null
        }
    }

    /**
     * Asks `/tmdb/fanart` for a clearlogo. The boolean is `settled`: true only when no fanart route
     * is configured on this client (`metaProxy` blank), no id exists to query, or the server
     * definitively answered; unconfigured on the server counts too and sets [fanartUnconfigured]
     * (the miss is then kept one day only). False when paused, throttled or failed, so
     * `LogoAnswer(null)` is not persisted to disk.
     */
    private suspend fun fanartLogoFor(info: MetaInfo, tmdbId: String?, ui: String): Pair<String?, Boolean> {
        if (!fanart.configured) return null to true
        if (now() < fanartPausedUntil) return null to fanartUnconfigured
        val film = info.kind == MetaKind.Film
        val tvdbId = if (film) null else storedExtras(info)?.tvdbId
        if (film && tmdbId == null) return null to true
        if (!film && tmdbId == null && tvdbId == null) return null to true
        return when (val reply = fanart.logo(film, tmdbId, tvdbId, ui)) {
            is MetaReply.Ok -> {
                fanartUnconfigured = !reply.value.configured
                if (!reply.value.configured) {
                    fanartPausedUntil = now() + FANART_UNCONFIGURED_MS
                    null to true
                } else {
                    reply.value.url to true
                }
            }
            is MetaReply.Throttled -> {
                fanartUnconfigured = false
                fanartPausedUntil = now() + reply.retryAfterMs
                null to false
            }
            MetaReply.Refused, is MetaReply.Failed -> {
                fanartUnconfigured = false
                fanartPausedUntil = now() + FANART_FAIL_PAUSE_MS
                null to false
            }
        }
    }

    /**
     * Bridges an AniList [info] to its TMDB id for clearlogo lookup, reusing `tmdbAnime`'s cached id
     * first, then in-memory [idMaps], TMDB search over the title and aliases, and [IdMapApi].
     * The boolean is false when TMDB could not be asked (throttled, refused or offline).
     */
    private suspend fun animeTmdbLogoId(info: MetaInfo, apiKey: String): Pair<String?, Boolean> {
        val film = info.kind == MetaKind.Film
        val idKey = if (film) "anime|tmdbfilm|${info.id}" else "anime|tmdbid|${info.id}"
        val cached = AnimeStored.readId(cache.season(idKey))
        if (cached !== AnimeStored.MISSING) return cached to true
        idMaps[info.id]?.let { known ->
            val mapped = known.tmdb ?: known.imdb?.let { linkedTitle(apiKey, it)?.takeIf { f -> f.film == film }?.id }
            if (mapped != null) {
                cache.putSeason(idKey, AnimeStored.id(mapped))
                return mapped to true
            }
        }
        var found: String? = null
        val names = (listOf(info.title) + info.aliases).filter { it.isNotBlank() }.distinct().take(TMDB_NAMES)
        for (name in names) {
            when (val outcome = tmdbSearch(apiKey, MetaQuery(title = name, year = if (film) info.year else null, kind = MetaKind.Film), ENGLISH, film = film)) {
                is SearchOutcome.Found -> {
                    found = outcome.candidate.id
                    break
                }
                is SearchOutcome.Stopped -> return null to false
                SearchOutcome.None -> Unit
            }
        }
        if (found == null && now() >= idMapPausedUntil) {
            var ids = idMaps[info.id]
            if (ids == null) {
                when (val reply = idMap.forAniList(info.id)) {
                    is MetaReply.Ok -> {
                        ids = reply.value
                        idMaps[info.id] = reply.value
                    }
                    is MetaReply.Throttled -> idMapPausedUntil = now() + reply.retryAfterMs
                    else -> Unit
                }
            }
            found = ids?.tmdb ?: ids?.imdb?.let { linkedTitle(apiKey, it)?.takeIf { f -> f.film == film }?.id }
        }
        cache.putSeason(idKey, AnimeStored.id(found))
        return found to true
    }

    /**
     * Wikidata's P154 logo when [info]'s kept extras already carry it (piggybacked on [askScores]),
     * or by asking Wikidata once when [info]'s kept extras know an IMDb id and TMDB had no logo.
     */
    private suspend fun wikidataLogoFor(info: MetaInfo): String? {
        val extras = storedExtras(info) ?: return null
        extras.wikidataLogo?.let { return it }
        val imdb = extras.imdbId ?: return null
        if (wikidataLogoAsked[imdb] == true || now() < wikidataPausedUntil) return null
        wikidataLogoAsked[imdb] = true
        val got = askWikidata(imdb) ?: return null
        if (got.logoUrl != null) {
            val eKey = extrasKey(info, tmdbLanguage(), region())
            val updated = extras.copy(wikidataLogo = got.logoUrl)
            cache.putExtras(eKey, updated)
            extrasMemory[eKey] = updated
        }
        return got.logoUrl
    }

    // ---- the cache ----------------------------------------------------------------------------

    fun cacheBytes(): Long = cache.bytes()

    /** What the poster and backdrop pictures take, which Free up space counts with the thumbnails. */
    fun imageBytes(): Long = cache.imageBytes()

    /** The pictures, and nothing the titles were matched with. */
    fun purgeImages() {
        cache.purgeImages()
    }

    /** Every answer and picture, from the disk and from memory. */
    fun purge() {
        cache.purge()
        com.tmplayer.data.LibraryIndex.purgeGenres()
        memory.clear()
        resolveItemMemory.clear()
        resolvePausedUntil = 0L
        extrasMemory.clear()
        seasonMemory.clear()
        guideMemory.clear()
        logoMemory.clear()
        unfilteredAsked.clear()
        wikidataLogoAsked.clear()
        fanartPausedUntil = 0L
        unsetLogoUntil.clear()
        runtimeVerdicts.clear()
    }

    companion object {
        /** Set once at start by the app. Null in a context that never set it up, such as a test. */
        @Volatile
        var current: OnlineMetadata? = null

        /** Set by a platform that calls [networkChanged] on each network change itself (Android's NetworkMonitor). */
        @Volatile
        var platformWatchesNetwork: Boolean = false

        const val ENGLISH = "en-US"
        const val REFUSED_RETRY_MS = 24L * 60 * 60 * 1000
        const val RETRY_MS = 1_000L
        /** How long a detail page waits for OMDb's scores before showing the provider's alone. */
        const val OMDB_WAIT_MS = 4_000L
        /** How long the other sites' scores are kept before a visit asks for them again: 30 days. */
        const val SCORES_KEEP_S = 30L * 24 * 60 * 60
        private const val DAY_MS = 24L * 60 * 60 * 1000
        /** Pictures fetched at once: a row's worth on screen, and few enough to leave the video its line. */
        const val IMAGE_PARALLEL = 6
        const val LOOKUP_PARALLEL = 12
        private const val MEMORY_ENTRIES = 600
        /** Files of a show tried against the kept answers ([keptShow]). */
        private const val KEPT_SHOW_FILES = 6

        /** Older show answers asked again for their season's name in one run ([claimSeasonRead]). */
        private const val SEASON_READS = 8
        /** A mean calendar year, near enough to tell this year's titles. */
        private const val YEAR_MS = 31_556_952_000L

        /** Pickers' lists kept for this run: a few dozen opened by hand, never a tile's. */
        private const val CHOICES_MEMORY_ENTRIES = 24

        /**
         * A screen or two of Home's tiles: each holds a cast list and a recommendation list, a few
         * kilobytes. [matched] reads the runtime from here for every tile whose year is missing,
         * and at 24 a scroll down Home and back read them all from the disk again.
         */
        private const val EXTRAS_MEMORY_ENTRIES = 96

        /** Cards' scores ([cachedCardScore]): a score or a "none" each, so thousands cost little. */
        private const val CARD_SCORE_ENTRIES = 4_096

        /**
         * Where posters may come from. Nothing else is fetched, whatever an answer says. TMPlayer's
         * route ([TmdbRoute]) carries TMDB's pictures on a network that blocks TMDB, kept under
         * TMDB's own address; it is listed for the picture connect timeout.
         */
        val IMAGE_HOSTS = setOf(
            "image.tmdb.org",
            "m.media-amazon.com",
            TmdbApi.ROUTE_HOST,
            "static.tvmaze.com",
            "s4.anilist.co",
            "img.anili.st",
            "media.kitsu.app",
            "media.kitsu.io",
            "img1.ak.crunchyroll.com",
            "commons.wikimedia.org",
            "upload.wikimedia.org",
            FanartApi.ASSETS_HOST,
        )

        /** At most two TMDB `alternative_titles` calls on a primary-title miss (T1.14). */
        private const val MAX_ALT_CALLS = 2
        private val TRAILING_SEASON = Regex("""^(.+?)\s+(\d{1,2})$""")
        private const val RESOLVE_COALESCE_MS = 25L
        private const val FANART_UNCONFIGURED_MS = 15L * 60_000L
        private const val FANART_FAIL_PAUSE_MS = 60_000L

        /** An episode number past this that a TMDB show lacks is tried as an anime numbered straight through. */
        private const val ABSOLUTE_FROM = 24
        private const val MIN_GUEST_LETTERS = 3

        /** Episode guides kept for this run: a few shows opened by hand, a few hundred rows each. */
        private const val GUIDE_MEMORY_ENTRIES = 8

        /** The other names an AniList match keeps (English, romaji, native, synonyms), for finding the same show elsewhere. */
        private const val ALIASES = 8

        /** A guide with this few episodes untitled is complete enough not to ask another source. */
        private const val MISSING_TITLES_OK = 2

        /** The names tried for TMDB when finding an anime's show: the file's, the provider's, then the aliases. */
        private const val TMDB_NAMES = 4

        /** Lookups are on, in a build that set the feature up. */
        val enabled: Boolean get() = current?.store?.now?.enabled == true
    }
}

private val IMDB_ID = Regex("""tt\d{5,10}""")
