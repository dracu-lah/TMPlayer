// The web player's posters: a small proxy for TMDB that runs next to the page as a Cloudflare
// Pages Function (functions/tmdb/[[path]].ts), so the TMDB key lives in the Pages project's secrets
// (TMDB_API_KEY, the same name the apps' builds read) and never in the page or the repo.
//
//   GET /tmdb/poster?k=film|show&t=<title>&y=<year>&id=<tmdb id>&s=1&l=ta,hi
//        the app's lookup for one video, answered as JSON: { match: true, id, kind, title, year,
//        poster: "/abc.jpg" | null } or { match: false }. 503 when TMDB cannot be asked right now.
//        The answer also carries the title's overview (English) and its wide picture's file, which
//        MetaInfo has beside the poster: `overview`, `backdrop`.
//   GET /tmdb/search?k=film|show&t=<title>&y=<year>&l=ta,hi
//        "Choose the right poster": the titles TMDB has that the name could mean, films and shows
//        each searched with the year and without it, merged and ranked (choices.ts), at most ten:
//        { choices: [{ id, kind, title, year, language, overview, poster }] }. 503 as above when
//        nothing could be learned. Kept an hour at the edge, a failure never.
//   GET /tmdb/poster also takes p=1 with id: the viewer picked that title, so no year backs it.
//   GET /tmdb/extras?k=film|show&id=<tmdb id>[&s=1&e=3][&r=GB]
//        the detail page's second helping (MetaExtras): genres, length, rating, age rating, directors
//        or creators, cast, a trailer's YouTube id, and for a show's episode its own name and words.
//        { found: true, ... } or { found: false }; 503 as above. extras.ts holds the rules. A show TMDB lists
//        as one season that one of its episode groups splits (SeasonSplit) answers the split's seasons, with
//        TMDB's own beside (`seasonGroup`, `listedSeasons`, `listedNext`); a group that could not be read
//        answers TMDB's own seasons and is not kept.
//   GET /tmdb/season?id=<tmdb id>&s=<season>[&g=<episode group id>]
//        One season's episodes, each with its name, words, still, day and length: TMDB's own season, or
//        season s of the split the group g makes. { found: true, episodes } or { found: false }; 503 as above.
//   Anime (anilist.ts): a question with a=1 (the name reads like fansub anime, MetaQuery.anime) asks AniList
//        first for a show and TMDB first for a film, as OnlineMetadata.resolve does; AniList needs no key.
//        The answer then also says `source: "anilist"` when AniList matched; its pictures are "/al/<tail>",
//        and /tmdb/extras?...&a=1 asks AniList by that id. Each provider is paused on its own after a throttle.
//   GET /tmdb/anime?id=<anilist id>
//        An anime's episode guide (AnimeEpisodes, tmdb/animeGuide.ts): the run's episodes numbered straight
//        through ("Show - 123"), each with a title, words, a TMDB still and a date where a source has
//        them, TMDB's seasons for the layout and the next episode to air. Sources in order: TMDB's
//        "Absolute order" group or its seasons, Kitsu, Jikan, AniList's streaming list; a later one only
//        while the earlier left titles missing. { found: true, complete, total, entries, ... } or
//        { found: false }; 503 as above. A long show is many calls, so one request makes at most
//        ANIME_CALLS of them and a few seconds' worth; what came is kept at the edge per source and the
//        answer says `complete: false` (and is not kept itself) until every source has been read: the
//        page asks again and the next request carries on from there.
//   GET /tmdb/skip?id=<anilist id>&e=<episode>&len=<seconds>
//        An anime episode's skip times (SkipTimesApi.aniSkip): the opening, ending and recap AniSkip holds for the
//        MyAnimeList id of the AniList title, matched to the file's length. { segments: [{ kind, start, end }] }
//        in seconds, empty when nobody timed it; 503 as above when a source was throttled or down. Kept a day.
//   GET /tmdb/omdb/<imdb id: tt + 7 to 10 digits>
//        OMDb's scores for one title with the server's key (omdb.ts): { Response, imdbRating, imdbVotes, Ratings,
//        Metascore } as OmdbApi.read takes them, or { Response: "False", Error } for an unknown title. Edge cache,
//        then D1 (RESOLVE_DB, optional); 30 days found, 7 days unknown. 400 bad id; 503 no or refused key; 502
//        OMDb down or garbled (never kept); 429 + Retry-After until 00:00 UTC once OMDb's day is spent.
//   Who may ask: a request whose Origin is neither this server's nor web.tmplayer.org is a 403; none
//   at all (the apps) passes. poster, search, extras, anime, skip and omdb count, per address, the
//   calls no cache answers (*_LIMIT below); past that a 429, for omdb a 503, with Retry-After.
//   GET /tmdb/img/<w92|w154|w185|w300|w342|w500|w780|w1280>/<file>.<jpg|png|webp>   (and .../al/<cover|banner|character>/... for AniList's)
//        a picture's bytes from TMDB's image host, same origin so the page can keep them in the
//        Cache API as it keeps thumbnails. Kept at the edge too (caches.default), so a picture asked
//        twice is fetched from TMDB once.
//   GET /tmdb/raw/3/<path>?<params>
//        The apps' fallback route (2026-12-07): when a viewer's network does not let TMDB's own hosts
//        through (a carrier's DNS block, a connection reset during the handshake), the Android, desktop
//        and iPhone apps send the same TMDB call here (core TmdbRoute). Only the paths and parameters
//        the apps use pass (RAW_PATHS, RAW_PARAMS); the server's key is added here and nothing of the
//        client's request but those parameters goes on to TMDB (no headers, no cookies, no address).
//        Answers are kept at the edge (RAW_TTL, within TMDB's six months). Each client address has an
//        allowance (RouteLimit, per isolate) for calls no cache answers, and a far larger one for all
//        calls (APP_ASKS_LIMIT); above either a quiet 429 with Retry-After. Every answer of
//        the route and of the picture route carries X-TMPlayer-Route: 1, so the apps can tell it from
//        a page something else put in the way.
//   GET /tmdb/tvmaze/<path>, POST /tmdb/anilist
//        The apps' TVmaze and AniList calls (core MetaProxy), asked first so the edge cache answers
//        a title many viewers open (metaproxy.ts). Only the calls the apps make pass; a refusal is a 400,
//        upstream's 200 and 404 are passed on and kept, its 429 pauses that service, anything else is a
//        502; this server's own allowance or pace answers 503 with X-Meta-Proxy: busy. The apps ask the
//        API directly whenever the answer is not a marked 200 or 404.
//
// The rules are the apps' (OnlineMetadata, MetadataCache): TMDB only, English, the search asked
// as a film and then as a show for a name with no episode, with the year and then without it,
// MetaPick for the best of the answers (match.ts), a match shown only when its year or an episode
// code backs it (MetaConfidence). A found answer is kept 60 days, "nothing matched" 7 (MetaKeep),
// nothing longer than TMDB's six months; a throttle (429) pauses asking for the time TMDB says, a
// refused key is not asked with again for a day, a dropped call or a server error is tried once
// more after a second, and none of these failures is ever cached. The title is the only thing
// that leaves for TMDB: no chat, file or account.
import { GROUP_ID, applySplit, buildSplit, chooseGroup, episodeGroups, extras, logo, splitEpisode, type Extras, type SeasonStop } from './extras.ts'
import { mergeChoices } from './choices.ts'
import { best, accepts, matchesAlias, normalise, sameLanguageTitle, undottedAcronym, withLanguageName, dayOf, MATCHER_VERSION, parseHints, trusted, type Ask, type Candidate } from './match.ts'
import * as guide from '../shared/animeGuide.ts'
import * as src from './anime-sources.ts'
import * as skipSrc from './skiptimes.ts'
import { createOmdb } from './omdb.ts'
import { createMetaProxy } from './metaproxy.ts'
import { createFanart, FANART_ASSETS_HOST, FANART_TTL, FANART_UNCONFIGURED_TTL, fanartAddress, fanartLogoPath } from './fanart.ts'
import { BASE as ANILIST, DEFAULT_WAIT_MS as ANILIST_WAIT, EXTRAS_QUERY, SEARCH_QUERY, candidates as aniCandidates, extrasOf as aniExtras, imageAddress, plain as stripHtml } from './anilist.ts'
import { backedYearFor, createResolve, hasInputSeriesBacking, type AiParsedCandidate, type ResolveAi, type ResolveAskItem, type ResolveD1, type VerifyOutcome } from './resolve.ts'

export interface Env {
    /** A TMDB v3 key or v4 read token. Absent: every lookup answers 503 and the page keeps its thumbnails. */
    TMDB_API_KEY?: string
    /** OMDb's key, kept server side (omdb.ts). Absent: /tmdb/omdb answers 503. */
    OMDB_API_KEY?: string
    /** fanart.tv v3 project key, kept server side (fanart.ts). Absent: degrades to null logo / short negative skip. */
    FANART_API_KEY?: string
    /** Cloudflare D1 database for global /tmdb/resolve caching (schema.sql). Absent: /tmdb/resolve answers 503 no-store. */
    RESOLVE_DB?: ResolveD1
    /** Cloudflare Workers AI binding for /tmdb/resolve. Absent: /tmdb/resolve answers 503 no-store. */
    AI?: ResolveAi
    /** Optional Workers AI model override; defaults to `@cf/ibm-granite/granite-4.0-h-micro`. */
    AI_MODEL?: string
}

/** What the handler needs from the platform, so a test can stand in for all of it. */
export interface Deps {
    fetch: (request: Request) => Promise<Response>
    /** Cloudflare's `caches.default`. */
    cache?: { match(request: Request): Promise<Response | undefined>; put(request: Request, response: Response): Promise<void> }
    now?: () => number
    sleep?: (ms: number) => Promise<void>
    /** Run after the response is sent (Pages' `waitUntil`). */
    later?: (work: Promise<unknown>) => void
}

const API = 'https://api.themoviedb.org/3'
const IMAGES = 'https://image.tmdb.org/t/p'
const DAY = 24 * 60 * 60
/** MetaKeep.FOUND_TTL_MS and MISS_TTL_MS, in seconds. */
export const FOUND_TTL = 60 * DAY
export const MISS_TTL = 7 * DAY
/** OnlineMetadata.REFUSED_RETRY_MS, TmdbApi.DEFAULT_WAIT_MS and OnlineMetadata.RETRY_MS. */
const REFUSED_RETRY = DAY * 1000
const DEFAULT_WAIT = 10_000
const RETRY = 1_000
/** How long AniList is left alone after a server error (a 429 names its own time, up to 600 s). */
const ANILIST_BACKOFF = 30_000
/** One /tmdb/anime request makes at most this many calls (Pages allows 50 subrequests), over at most this long. */
export const ANIME_CALLS = 36
export const ANIME_TIME_MS = 15_000
/** KitsuApi.GAP_MS, JikanApi.GAP_MS and their DEFAULT_WAIT_MS: the spacing of calls and the pause after a throttle. */
const GAPS = { kitsu: 400, jikan: 1_100, aniskip: 500, idmap: 700 } as const
type Plain = keyof typeof GAPS
const PLAIN_WAIT = 30_000
/** OnlineMetadata.MISSING_TITLES_OK and TMDB_NAMES. */
const MISSING_TITLES_OK = 2
const TMDB_NAMES = 4
const SIZES = new Set(['w92', 'w154', 'w185', 'w300', 'w342', 'w500', 'w780', 'w1280'])
const FILE = /^\/[A-Za-z0-9_-]{8,64}\.(jpg|png|webp)$/
const COMMONS_FILEPATH = 'https://commons.wikimedia.org/wiki/Special:FilePath/'
const COMMONS_PREFIXES = [
    'https://commons.wikimedia.org/wiki/Special:FilePath/',
    'http://commons.wikimedia.org/wiki/Special:FilePath/',
    'https://commons.wikimedia.org/wiki/File:',
    'http://commons.wikimedia.org/wiki/File:',
]
const COMMONS_EXT = /\.(svg|png|webp)$/i
/** What the picture route passes on. */
const IMAGE_TYPES = new Set(['image/jpeg', 'image/png', 'image/webp'])

/** Allowed upstream picture hosts (OnlineMetadata.IMAGE_HOSTS subset served by the worker). */
export const IMAGE_HOSTS = new Set(['image.tmdb.org', 's4.anilist.co', 'commons.wikimedia.org', 'upload.wikimedia.org', FANART_ASSETS_HOST])

function encodeCommonsFile(file: string): string {
    return encodeURIComponent(file).replace(/[!'()*]/g, (c) => `%${c.charCodeAt(0).toString(16).toUpperCase()}`)
}

function cleanCommonsFile(decoded: string): string | null {
    const withoutNs = /^file:/i.test(decoded) ? decoded.slice(5) : decoded
    const file = withoutNs.trim().replace(/ /g, '_')
    if (file.length < 5 || file.length > 240 || file.startsWith('.')) return null
    if (file.includes('/') || file.includes('\\') || file.includes('..') || /[\x00-\x1f\x7f]/.test(file)) return null
    if (!COMMONS_EXT.test(file) || !file.slice(0, file.lastIndexOf('.')).trim()) return null
    return file
}

/** Turns a Wikidata P154 Commons URI or filename into a `/wm/<encoded>` path for `/tmdb/img/w500`, or null. */
export function commonsLogoPath(raw: unknown): string | null {
    if (typeof raw !== 'string') return null
    const trimmed = raw.trim()
    if (!trimmed || trimmed.length > 512) return null
    let extracted: string
    if (trimmed.includes('://') || /^http/i.test(trimmed)) {
        const lower = trimmed.toLowerCase()
        const prefix = COMMONS_PREFIXES.find((p) => lower.startsWith(p.toLowerCase()))
        if (!prefix) return null
        const tail = trimmed.slice(prefix.length).split('?')[0].split('#')[0]
        try {
            extracted = decodeURIComponent(tail)
        } catch {
            return null
        }
    } else {
        if (trimmed.includes('?') || trimmed.includes('#') || (trimmed.includes(':') && !/^file:/i.test(trimmed))) return null
        extracted = trimmed
    }
    const file = cleanCommonsFile(extracted)
    return file ? `/wm/${encodeCommonsFile(file)}` : null
}

/** Resolves a `/wm/<tail>` path back to a rasterized 500 px Wikimedia Commons `Special:FilePath` URL, or null. */
export function commonsAddress(tail: string): string | null {
    if (!tail || tail.length > 512 || tail.includes('?') || tail.includes('#')) return null
    let decoded: string
    try {
        decoded = decodeURIComponent(tail)
    } catch {
        return null
    }
    const file = cleanCommonsFile(decoded)
    return file ? `${COMMONS_FILEPATH}${encodeCommonsFile(file)}?width=500` : null
}

/** Marks an answer of the route and the picture route as this server's own (core TmdbRoute checks it). */
export const ROUTE_HEADER = 'X-TMPlayer-Route'

/** The TMDB calls the apps make (core TmdbApi), and nothing else. */
const RAW_PATHS: readonly RegExp[] = [
    /^search\/(movie|tv)$/,
    /^(movie|tv)\/\d{1,9}$/,
    /^(movie|tv)\/\d{1,9}\/(images|videos|external_ids|watch\/providers|alternative_titles)$/,
    /^tv\/\d{1,9}\/season\/\d{1,4}$/,
    /^tv\/\d{1,9}\/season\/\d{1,4}\/episode\/\d{1,5}$/,
    /^find\/(tt\d{5,10}|\d{1,10})$/,
    /^tv\/episode_group\/[A-Za-z0-9]{1,64}$/,
]
const LANGUAGES = /^([a-z]{2,3}|null)(,([a-z]{2,3}|null)){0,7}$/
const APPENDS = new Set(['images', 'credits', 'aggregate_credits', 'videos', 'release_dates', 'content_ratings', 'recommendations', 'similar', 'external_ids', 'episode_groups', 'alternative_titles'])
/** The parameters the apps send, each with what its value may be; any other is left out. */
const RAW_PARAMS: Record<string, (v: string) => boolean> = {
    query: (v) => v.trim().length > 0 && v.length <= 200,
    year: (v) => /^\d{4}$/.test(v),
    first_air_date_year: (v) => /^\d{4}$/.test(v),
    language: (v) => /^[a-z]{2,3}(-([A-Z]{2}|\d{3}))?$/.test(v),
    include_adult: (v) => v === 'false',
    external_source: (v) => v === 'imdb_id' || v === 'tvdb_id',
    include_image_language: (v) => LANGUAGES.test(v),
    include_video_language: (v) => LANGUAGES.test(v),
    // TMDB takes at most 20 pieces (TmdbApi.APPEND_LIMIT).
    append_to_response: (v) => {
        const pieces = v.split(',')
        return pieces.length <= 20 && pieces.every((p) => APPENDS.has(p) || /^season\/\d{1,4}$/.test(p))
    },
}
/** A query string longer than any the apps make. */
const MAX_RAW_QUERY = 1_024
/** An answer bigger than any the apps ask for (a show with 20 seasons appended is about 1 MB). */
const MAX_RAW_BYTES = 4 * 1024 * 1024
/** How long the edge keeps each kind of answer, in seconds; TMDB allows six months at most. */
export function rawTtl(path: string, status: number): number {
    if (status === 404) return DAY
    if (path.endsWith('/watch/providers')) return DAY
    if (path.startsWith('search/')) return 7 * DAY
    if (path.startsWith('tv/episode_group/')) return 7 * DAY
    if (/^tv\/\d+$/.test(path)) return DAY // a running show's next episode and seasons change
    if (path.includes('/season/')) return 3 * DAY
    return 30 * DAY
}

/**
 * A client address's allowance: [capacity] calls at once, coming back at [perSecond]. Per isolate,
 * so it holds back one client hammering the route, not a crowd; at most [maxClients] addresses are
 * kept, after which the table starts over.
 */
export class RouteLimit {
    private readonly clients = new Map<string, { tokens: number; at: number }>()
    private readonly capacity: number
    private readonly perSecond: number
    private readonly maxClients: number

    constructor(capacity: number, perSecond: number, maxClients = 10_000) {
        this.capacity = capacity
        this.perSecond = perSecond
        this.maxClients = maxClients
    }

    /** 0 when [who] may go on now, else the seconds until it may. */
    take(who: string, nowMs: number): number {
        let entry = this.clients.get(who)
        if (!entry) {
            if (this.clients.size >= this.maxClients) this.clients.clear()
            entry = { tokens: this.capacity, at: nowMs }
            this.clients.set(who, entry)
        }
        entry.tokens = Math.min(this.capacity, entry.tokens + (Math.max(0, nowMs - entry.at) / 1000) * this.perSecond)
        entry.at = nowMs
        if (entry.tokens >= 1) {
            entry.tokens -= 1
            return 0
        }
        return Math.max(1, Math.ceil((1 - entry.tokens) / this.perSecond))
    }
}

/** A blocked viewer opening Home is some 40 to 200 calls (the network plan, 2026-12-07). */
export const RAW_LIMIT = { capacity: 200, perSecond: 4 }
/**
 * Every call of the apps' raw and picture routes per client address, kept answers
 * included: those use up no other allowance, so this is what holds back a flood of them.
 */
export const APP_ASKS_LIMIT = { capacity: 2000, perSecond: 20 }
export const IMAGE_LIMIT = { capacity: 400, perSecond: 4 }
/** The apps' TVmaze and AniList calls (metaproxy.ts): a Home full of new shows is about 100. */
export const META_LIMIT = { capacity: 200, perSecond: 2 }
/** Batch-8 /tmdb/resolve requests per client address (60 batches = up to 480 items burst). */
export const RESOLVE_LIMIT = { capacity: 60, perSecond: 1 }

// The page's own routes. Only a call no cache answers is counted, so a household or a mobile network
// behind one address reloading Home pays once for each title, and there is room for several people.
/** A poster for every card of a large Home, several times over. */
export const POSTER_LIMIT = { capacity: 600, perSecond: 2 }
/** "Choose the right poster", opened by hand. */
export const SEARCH_LIMIT = { capacity: 60, perSecond: 0.5 }
/** A detail page each. */
export const EXTRAS_LIMIT = { capacity: 300, perSecond: 1 }
/** One anime's guide is up to [ANIME_CALLS] calls. */
export const ANIME_LIMIT = { capacity: 60, perSecond: 0.2 }
/** An anime episode played. */
export const SKIP_LIMIT = { capacity: 120, perSecond: 0.5 }
/** OMDb's day is the smallest allowance we hold. */
export const OMDB_LIMIT = { capacity: 100, perSecond: 0.2 }

/** The one site besides the server itself whose pages may ask. */
const WEB_ORIGIN = 'https://web.tmplayer.org'

/**
 * Whether a page that is not ours is asking. The apps send no Origin (released ones cannot be
 * changed), so none passes. A browser names our page as the server's own origin, on web.tmplayer.org,
 * a preview, `pnpm dev` or a TV pointed at a computer. "null" passes only when the browser itself
 * says the page is same origin. A caller outside a browser writes what it likes: the allowances are
 * what hold it.
 */
function foreignPage(request: Request, url: URL): boolean {
    const site = request.headers.get('sec-fetch-site')
    if (site === 'cross-site') return true
    const origin = request.headers.get('origin')
    if (origin === null || origin === url.origin || origin === WEB_ORIGIN) return false
    return !(origin === 'null' && site === 'same-origin')
}

/** Who is asking, for the allowance: Cloudflare's client address, an IPv6 one by its /64. */
export function clientOf(request: Request): string {
    const ip = (request.headers.get('cf-connecting-ip') ?? '').trim().toLowerCase()
    if (!ip.includes(':')) return ip || 'unknown'
    const [head, tail = ''] = ip.split('::')
    const left = head ? head.split(':') : []
    const right = ip.includes('::') && tail ? tail.split(':') : []
    const groups = ip.includes('::') ? [...left, ...Array(Math.max(0, 8 - left.length - right.length)).fill('0'), ...right] : left
    return groups.slice(0, 4).map((g) => g.replace(/^0+(?=.)/, '')).join(':') + '::/64'
}

const json = (body: unknown, status = 200, headers: Record<string, string> = {}) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } })

/** An answer of the route that is not TMDB's: marked, and kept by nobody. */
const routeJson = (body: unknown, status: number, headers: Record<string, string> = {}) =>
    json(body, status, { 'Cache-Control': 'no-store', [ROUTE_HEADER]: '1', ...headers })

const unavailable = (why: string, retryAfterS = 30) =>
    json({ error: why }, 503, { 'Cache-Control': 'no-store', 'Retry-After': String(Math.max(1, Math.ceil(retryAfterS))) })

type Reply = { kind: 'ok'; json: any } | { kind: 'refused' } | { kind: 'throttled'; waitMs: number } | { kind: 'missing' } | { kind: 'failed' }

export function createHandler(deps: Deps) {
    const now = deps.now ?? Date.now
    const sleep = deps.sleep ?? ((ms: number) => new Promise<void>((r) => setTimeout(r, ms)))
    // Per isolate, like OnlineMetadata's: asking stops until these pass.
    let pausedUntil = 0
    let refusedAt = 0
    const omdb = createOmdb({ fetch: deps.fetch, cache: deps.cache, now, later: deps.later })
    const fanartLimit = new RouteLimit(META_LIMIT.capacity, META_LIMIT.perSecond)
    const fanart = createFanart({ fetch: deps.fetch, cache: deps.cache, now, sleep, later: deps.later, mark: ROUTE_HEADER })
    const appAsksLimit = new RouteLimit(APP_ASKS_LIMIT.capacity, APP_ASKS_LIMIT.perSecond)
    const metaLimit = new RouteLimit(META_LIMIT.capacity, META_LIMIT.perSecond)
    const meta = createMetaProxy({
        fetch: deps.fetch,
        cache: deps.cache,
        now,
        later: deps.later,
        mark: ROUTE_HEADER,
        allow: (request) => metaLimit.take(clientOf(request), now()),
    })

    async function call(key: string, path: string, params: string): Promise<Reply> {
        const bearer = key.length > 40
        const url = `${API}/${path}?${params}${bearer ? '' : `&api_key=${encodeURIComponent(key)}`}`
        const headers: Record<string, string> = { Accept: 'application/json', 'User-Agent': 'TMPlayer-web-posters' }
        if (bearer) headers.Authorization = `Bearer ${key}`
        let response: Response
        try {
            response = await deps.fetch(new Request(url, { headers }))
        } catch {
            return { kind: 'failed' }
        }
        if (response.status === 401 || response.status === 403) return { kind: 'refused' }
        if (response.status === 429) {
            const seconds = Number(response.headers.get('retry-after'))
            return { kind: 'throttled', waitMs: seconds > 0 ? Math.min(600, Math.max(1, seconds)) * 1000 : DEFAULT_WAIT }
        }
        if (response.status === 404) return { kind: 'missing' }
        if (!response.ok) return { kind: 'failed' }
        try {
            return { kind: 'ok', json: await response.json() }
        } catch {
            return { kind: 'failed' }
        }
    }

    /** One more try after a second for a dropped connection or a server error, then give up. */
    async function retrying(key: string, path: string, params: string): Promise<Reply> {
        const first = await call(key, path, params)
        if (first.kind !== 'failed') return first
        await sleep(RETRY)
        return call(key, path, params)
    }

    // AniList (anilist.ts): no key, and a pause of its own after a throttle.
    let aniPausedUntil = 0

    async function aniCall(query: string, variables: Record<string, unknown>): Promise<Reply> {
        let response: Response
        try {
            response = await deps.fetch(
                new Request(ANILIST, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json', Accept: 'application/json', 'User-Agent': 'TMPlayer-web-posters' },
                    body: JSON.stringify({ query, variables }),
                }),
            )
        } catch {
            return { kind: 'failed' }
        }
        if (response.status === 429) {
            const seconds = Number(response.headers.get('retry-after'))
            const waitMs = seconds > 0 ? Math.min(600, Math.max(1, seconds)) * 1000 : ANILIST_WAIT
            aniPausedUntil = now() + waitMs
            return { kind: 'throttled', waitMs }
        }
        if (response.status === 404) return { kind: 'missing' }
        if (!response.ok) {
            // An outage is not asked again at once: AniList is left alone for a short while (the retry below does not double it).
            aniPausedUntil = now() + ANILIST_BACKOFF
            return { kind: 'failed' }
        }
        try {
            return { kind: 'ok', json: await response.json() }
        } catch {
            return { kind: 'failed' }
        }
    }

    /** One more try after a second for a dropped connection or a server error, then give up. */
    async function aniRetrying(query: string, variables: Record<string, unknown>): Promise<Reply> {
        const first = await aniCall(query, variables)
        // A server error paused AniList (aniCall): no second ask into an outage. A dropped connection is tried once more.
        if (first.kind !== 'failed' || now() < aniPausedUntil) return first
        await sleep(RETRY)
        return aniCall(query, variables)
    }

    const yearOf = (date: unknown) => {
        const y = Number(String(date ?? '').slice(0, 4))
        return y > 1800 ? y : null
    }

    function candidate(film: boolean, o: any): Candidate {
        const hasRuntime = film ? 'runtime' in o : 'episode_run_time' in o || 'last_episode_to_air' in o
        const usual = Array.isArray(o.episode_run_time) ? o.episode_run_time.map(Number).find((n: number) => n > 0) : null
        const rawRuntime = film ? Number(o.runtime) : (usual ?? Number(o.last_episode_to_air?.runtime))
        const runtime = hasRuntime ? (Number.isFinite(rawRuntime) && rawRuntime > 0 ? Math.trunc(rawRuntime) : null) : undefined
        const released = dayOf(film ? o.release_date : o.first_air_date)
        return {
            id: String(o.id),
            ...(released ? { released } : {}),
            names: film ? [o.title ?? '', o.original_title ?? ''] : [o.name ?? '', o.original_name ?? ''],
            year: yearOf(film ? o.release_date : o.first_air_date),
            poster: typeof o.poster_path === 'string' && o.poster_path.startsWith('/') ? o.poster_path : null,
            originalLanguage: o.original_language ?? '',
            ...(Array.isArray(o.genre_ids) || Array.isArray(o.genres)
                ? { genreIds: (o.genre_ids ?? o.genres.map((g: any) => g?.id)).filter((n: unknown) => Number.isInteger(n)) }
                : {}),
            overview: typeof o.overview === 'string' ? o.overview.trim() : '',
            backdrop: typeof o.backdrop_path === 'string' && FILE.test(o.backdrop_path) ? o.backdrop_path : null,
            ...(runtime !== undefined ? { runtime } : {}),
        }
    }

    /** [linked]: found by an IMDb id in the post's words, which backs the match on its own (MetaInfo.linked). */
    type Found = { film: boolean; candidate: Candidate; linked?: boolean; source?: 'anilist' }
    type Outcome = { kind: 'found'; found: Found } | { kind: 'none' } | { kind: 'blocked'; reason: string; waitS: number }

    function stopped(reply: Reply): Outcome {
        if (reply.kind === 'throttled') {
            pausedUntil = now() + reply.waitMs
            return { kind: 'blocked', reason: 'throttled', waitS: reply.waitMs / 1000 }
        }
        if (reply.kind === 'refused') {
            refusedAt = now()
            return { kind: 'blocked', reason: 'refused', waitS: REFUSED_RETRY / 1000 }
        }
        return { kind: 'blocked', reason: 'unavailable', waitS: 30 }
    }

    /**
     * The title an IMDb id names (OnlineMetadata.linkedTitle): one `find`, and null for an id TMDB
     * does not know or a call that failed, which leaves the title guess to run.
     */
    async function linked(key: string, imdbId: string): Promise<{ film: boolean; id: number } | null> {
        const reply = await retrying(key, `find/${imdbId}`, 'external_source=imdb_id')
        if (reply.kind !== 'ok') return null
        const json = (reply as { json: any }).json
        const id = (list: unknown) => (Array.isArray(list) && Number.isInteger(list[0]?.id) && list[0].id > 0 ? (list[0].id as number) : null)
        const film = id(json?.movie_results)
        if (film !== null) return { film: true, id: film }
        const show = id(json?.tv_results)
        return show !== null ? { film: false, id: show } : null
    }

    async function linkedTvdb(key: string, tvdbId: string): Promise<number | null> {
        const reply = await retrying(key, `find/${encodeURIComponent(tvdbId)}`, 'external_source=tvdb_id')
        if (reply.kind !== 'ok') return null
        const list = (reply as { json: any }).json?.tv_results
        return Array.isArray(list) && Number.isInteger(list[0]?.id) && list[0].id > 0 ? (list[0].id as number) : null
    }

    type AltBudget = { remaining: number; seen: Set<string> }
    const MAX_ALT_CALLS = 2

    function readAltTitles(json: any): string[] {
        const raw = [...(Array.isArray(json?.titles) ? json.titles : []), ...(Array.isArray(json?.results) ? json.results : [])]
        const out: string[] = []
        for (const item of raw) {
            if (out.length >= 100) break
            const t = typeof item?.title === 'string' ? item.title.trim().slice(0, 200) : ''
            if (t && !out.includes(t)) out.push(t)
        }
        return out
    }

    /** OnlineMetadata.tmdbLookup, in English. */
    async function lookup(key: string | null, ask: Ask, altBudget: AltBudget = { remaining: MAX_ALT_CALLS, seen: new Set() }, allowLanguageExpand = true): Promise<Outcome> {
        const noKey: Outcome = { kind: 'blocked', reason: 'no key', waitS: 300 }
        const byImdb = key && ask.tmdbId === null && ask.imdbId ? await linked(key, ask.imdbId) : null
        if (byImdb && key) {
            const reply = await retrying(key, `${byImdb.film ? 'movie' : 'tv'}/${byImdb.id}`, 'language=en-US')
            if (reply.kind !== 'ok' && reply.kind !== 'missing') return stopped(reply)
            if (reply.kind === 'ok') {
                const c = candidate(byImdb.film, reply.json)
                // A link the file's own year or episode contradicts is another title's: the guess runs.
                const contradicted = (byImdb.film && ask.series) || (ask.year !== null && c.year !== null && Math.abs(ask.year - c.year) > 1 && !(!byImdb.film && ask.year > c.year))
                if (!contradicted) return { kind: 'found', found: { film: byImdb.film, candidate: c, linked: true } }
            }
        }
        if (ask.tmdbId !== null) {
            if (!key) return noKey
            const film = ask.kind === 'film'
            const reply = await retrying(key, `${film ? 'movie' : 'tv'}/${ask.tmdbId}`, 'language=en-US')
            if (reply.kind === 'missing') return { kind: 'none' }
            if (reply.kind !== 'ok') return stopped(reply)
            return { kind: 'found', found: { film, candidate: candidate(film, reply.json) } }
        }
        // OnlineMetadata.resolve's order for a name that reads like fansub anime: a show asks AniList
        // first and TMDB after it, a film TMDB first. The web has no TVmaze to ask third.
        if (ask.anime) {
            let blocked: Outcome | null = null
            const steps: ((k: string | null, a: Ask) => Promise<Outcome>)[] =
                ask.kind === 'film'
                    ? [(k, a) => tmdbSearch(k, a, altBudget, allowLanguageExpand), aniLookup]
                    : [aniLookup, (k, a) => tmdbSearch(k, a, altBudget, allowLanguageExpand)]
            for (const step of steps) {
                const outcome = await step(key, ask)
                if (outcome.kind === 'found') return outcome
                if (outcome.kind === 'blocked') blocked = outcome
            }
            return blocked ?? { kind: 'none' }
        }
        return tmdbSearch(key, ask, altBudget, allowLanguageExpand)
    }

    /** OnlineMetadata.anilistLookup: AniList's titles of the kind asked, the first the name accepts. */
    async function aniLookup(_key: string | null, ask: Ask): Promise<Outcome> {
        if (now() < aniPausedUntil) return { kind: 'blocked', reason: 'throttled', waitS: (aniPausedUntil - now()) / 1000 }
        const reply = await aniRetrying(SEARCH_QUERY, { search: ask.title })
        if (reply.kind === 'throttled') return { kind: 'blocked', reason: 'throttled', waitS: reply.waitMs / 1000 }
        if (reply.kind === 'failed' || reply.kind === 'refused') return { kind: 'blocked', reason: 'unavailable', waitS: 30 }
        if (reply.kind === 'missing') return { kind: 'none' }
        const film = ask.kind === 'film'
        const found = aniCandidates((reply as { json: unknown }).json)
            .filter((c) => (c.format === 'MOVIE') === film)
            .find((c) => accepts(ask.title, ask.year, c.names, c.year, !film, !film && ask.series, false, ask.languages))
        return found ? { kind: 'found', found: { film, candidate: found, source: 'anilist' } } : { kind: 'none' }
    }

    /** The TMDB half of OnlineMetadata.tmdbLookup: the name searched, and the pause and refusal that stop asking. */
    async function tmdbSearch(
        key: string | null,
        ask: Ask,
        altBudget: AltBudget = { remaining: MAX_ALT_CALLS, seen: new Set() },
        allowLanguageExpand = true,
    ): Promise<Outcome> {
        if (!key) return { kind: 'blocked', reason: 'no key', waitS: 300 }
        if (now() < pausedUntil) return { kind: 'blocked', reason: 'throttled', waitS: (pausedUntil - now()) / 1000 }
        if (refusedAt && now() - refusedAt < REFUSED_RETRY) return { kind: 'blocked', reason: 'refused', waitS: (REFUSED_RETRY - (now() - refusedAt)) / 1000 }
        const kinds = ask.kind === 'film' ? [true, false] : [false]
        const searchKind = async (queryAsk: Ask, film: boolean, expandLang: boolean): Promise<Outcome> => {
            const runtimeBacked = film && usesDuration(queryAsk)
            const pickFrom = (candidates: Candidate[]) => best(queryAsk, candidates, !film, false) ?? (runtimeBacked ? best(queryAsk, candidates, false, true) : null)
            const searchTitle = async (title: string, year: number | null) => {
                const params = `query=${encodeURIComponent(title)}&include_adult=false&language=en-US` + (year !== null ? `&${film ? 'year' : 'first_air_date_year'}=${year}` : '')
                return retrying(key, `search/${film ? 'movie' : 'tv'}`, params)
            }
            const list = (reply: Reply): Candidate[] => ((reply as { json: any }).json.results ?? []).map((o: any) => candidate(film, o))
            const first = await searchTitle(queryAsk.title, queryAsk.year)
            if (first.kind !== 'ok') return stopped(first)
            const firstList = list(first)
            let pick = pickFrom(firstList)

            // Language-named shows ("Bigg Boss" + [ta] -> "Bigg Boss Tamil", T1.16).
            if (
                expandLang &&
                !film &&
                queryAsk.series &&
                queryAsk.languages.length > 0 &&
                pick &&
                pick.originalLanguage &&
                !queryAsk.languages.includes(pick.originalLanguage.toLowerCase()) &&
                !pick.names.some((n) => sameLanguageTitle(queryAsk.title, queryAsk.languages, n, false))
            ) {
                const langTitle = withLanguageName(queryAsk.title, queryAsk.languages[0])
                if (langTitle) {
                    const extra = await searchTitle(langTitle, queryAsk.year)
                    if (extra.kind !== 'ok') return stopped(extra)
                    const seenIds = new Set(firstList.map((c) => c.id))
                    const merged = [...firstList, ...list(extra).filter((c) => !seenIds.has(c.id))]
                    pick = pickFrom(merged)
                }
            }

            // A year one off (a festival date, a late release) is filtered out by TMDB's own year,
            // so ask once more without it and let the match allow the difference.
            let secondList: Candidate[] = []
            if (!pick && queryAsk.year !== null) {
                const again = await searchTitle(queryAsk.title, null)
                if (again.kind !== 'ok') return stopped(again)
                secondList = list(again)
                pick = pickFrom(secondList)
            }

            // Page 1 had results, none accepted on primary names: top-2 alternative_titles check (T1.14).
            if (!pick && altBudget.remaining > 0) {
                const hasCode = !film && queryAsk.series
                const seenIds = new Set<string>()
                const combined = [...firstList, ...secondList].filter((c) => (seenIds.has(c.id) ? false : (seenIds.add(c.id), true)))
                for (const c of combined) {
                    if (altBudget.remaining <= 0) break
                    const yearAgrees = queryAsk.year !== null && c.year !== null && Math.abs(queryAsk.year - c.year) <= 1
                    const laterSeason = hasCode && queryAsk.year !== null && c.year !== null && queryAsk.year > c.year
                    if (queryAsk.year !== null && c.year !== null && !yearAgrees && !laterSeason) continue
                    const eligible = film ? yearAgrees || runtimeBacked : hasCode || yearAgrees
                    if (!eligible) continue
                    const seenKey = `${film ? 'm' : 't'}:${c.id}`
                    if (altBudget.seen.has(seenKey)) continue
                    altBudget.seen.add(seenKey)
                    altBudget.remaining--
                    const altReply = await retrying(key, `${film ? 'movie' : 'tv'}/${c.id}/alternative_titles`, '')
                    if (altReply.kind === 'missing') continue
                    if (altReply.kind !== 'ok') return stopped(altReply)
                    const aliases = readAltTitles(altReply.json)
                    if (aliases.some((alias) => matchesAlias(queryAsk.title, queryAsk.year, alias, c.year, !film, hasCode))) {
                        pick = c
                        break
                    }
                }
            }

            return pick ? { kind: 'found', found: { film, candidate: pick } } : { kind: 'none' }
        }

        // A name with no episode code is asked as a film first and, once no film matches, as a
        // show (a season posted whole as "Scam 1992 Complete"); trusted() still has to back it.
        for (const film of kinds) {
            const outcome = await searchKind(ask, film, allowLanguageExpand)
            if (outcome.kind !== 'none') return outcome
        }
        // Dotted initialisms ("A.R.M", "S.W.A.T") that TMDB indexes closed ("ARM", "SWAT"), tried once on a miss (T1.3).
        const undotted = undottedAcronym(ask.title)
        if (undotted) {
            for (const film of kinds) {
                const outcome = await searchKind({ ...ask, title: undotted }, film, allowLanguageExpand)
                if (outcome.kind !== 'none') return outcome
            }
        }
        return { kind: 'none' }
    }

    function parse(url: URL): Ask | null {
        const p = url.searchParams
        const title = (p.get('t') ?? '').trim()
        const kind = p.get('k')
        if (!title || title.length > 200 || (kind !== 'film' && kind !== 'show')) return null
        const num = (name: string, lo: number, hi: number) => {
            const raw = p.get(name)
            if (raw === null || raw === '') return null
            const n = Number(raw)
            return Number.isInteger(n) && n >= lo && n <= hi ? n : NaN
        }
        const year = num('y', 1800, 2100)
        const id = num('id', 1, 999_999_999)
        if (Number.isNaN(year) || Number.isNaN(id)) return null
        const languages = (p.get('l') ?? '').split(',').filter((l) => /^[a-z]{2,3}$/.test(l)).slice(0, 8)
        const hints = parseHints(p.get('h'))
        // A pick names its title by id; "picked" without one is no question.
        const picked = p.get('p') === '1'
        if (picked && id === null) return null
        const anime = p.get('a') === '1'
        const imdb = p.get('i')
        const imdbId = id === null && imdb && /^tt\d{7,9}$/.test(imdb) ? imdb : null
        const rawD = p.get('d')
        const parsedD = rawD !== null && /^\d{1,5}$/.test(rawD) ? Number(rawD) : 0
        const durationMin = parsedD >= 1 && parsedD <= 10_000 ? parsedD : null
        return { title, year, kind, tmdbId: id, series: p.get('s') === '1', languages, ...(hints.length ? { hints } : {}), ...(imdbId ? { imdbId } : {}), ...(picked ? { picked } : {}), ...(anime ? { anime } : {}), ...(durationMin ? { durationMin } : {}) }
    }

    /** True when `d=` can change the poster verdict (a yearless film ask with no id, link or pick). */
    function usesDuration(ask: Ask): boolean {
        return !ask.picked && ask.year === null && !ask.series && ask.tmdbId === null && !ask.imdbId && !!ask.durationMin
    }

    /** What the cache files an answer under: the cleaned title, as MetaQuery.cacheKey does, never the raw one. */
    function cacheRequest(origin: string, ask: Ask, miss = false): Request {
        const q = new URLSearchParams({ k: ask.kind, t: normalise(ask.title), y: String(ask.year ?? ''), id: String(ask.tmdbId ?? ''), s: ask.series ? '1' : '0', l: ask.languages.join(','), p: ask.picked ? '1' : '0', ...(ask.hints?.length && ask.tmdbId === null ? { h: [...ask.hints].sort().join(',') } : {}), ...(ask.imdbId ? { i: ask.imdbId } : {}), ...(ask.anime ? { a: '1' } : {}), ...(usesDuration(ask) ? { d: String(ask.durationMin) } : {}), ...(miss ? { m: String(MATCHER_VERSION) } : {}) })
        return new Request(`${origin}/tmdb/poster?${q}`)
    }

    async function poster(request: Request, url: URL, env: Env): Promise<Response> {
        const ask = parse(url)
        if (!ask) return json({ error: 'bad request' }, 400)
        const key = env.TMDB_API_KEY?.trim() || null
        if (!key && !ask.anime) return unavailable('no key', 300)
        // A found answer is kept under the plain key; a miss under a key that carries the matcher's version, so one made by older rules is asked again.
        const foundKey = cacheRequest(url.origin, ask)
        const missKey = cacheRequest(url.origin, ask, true)
        const kept = (await deps.cache?.match(foundKey).catch(() => undefined)) ?? (await deps.cache?.match(missKey).catch(() => undefined))
        if (kept) {
            const headers = new Headers(kept.headers)
            headers.set('X-Poster-Cache', 'hit')
            return new Response(kept.body, { status: kept.status, headers })
        }
        if (!ask.anime && now() < pausedUntil) return unavailable('throttled', (pausedUntil - now()) / 1000)
        if (!ask.anime && refusedAt && now() - refusedAt < REFUSED_RETRY) return unavailable('refused', (REFUSED_RETRY - (now() - refusedAt)) / 1000)
        const over = held(posterLimit, request)
        if (over) return over

        const verifyFound = async (
            foundOutcome: Extract<Outcome, { kind: 'found' }>,
            forAsk: Ask,
        ): Promise<{ kind: 'ok'; ok: boolean; body?: object } | { kind: 'error'; response: Response }> => {
            const { film, candidate: c, linked: byLink, source } = foundOutcome.found
            const kind = film ? 'film' : 'show'
            let ok = Boolean(byLink) || trusted(forAsk, { kind, year: c.year, runtime: c.runtime })
            if (!ok && (forAsk.year === null || c.year === null) && forAsk.durationMin && c.runtime === undefined) {
                if (!source && key) {
                    const detail = await retrying(key, `${film ? 'movie' : 'tv'}/${c.id}`, 'language=en-US')
                    if (detail.kind !== 'ok' && detail.kind !== 'missing') {
                        const out = stopped(detail)
                        return { kind: 'error', response: unavailable(out.kind === 'blocked' ? out.reason : 'unavailable', out.kind === 'blocked' ? out.waitS : 30) }
                    }
                    if (detail.kind === 'ok') {
                        const det = candidate(film, detail.json)
                        ok = trusted(forAsk, { kind, year: c.year, runtime: det.runtime ?? null })
                    }
                } else if (source === 'anilist') {
                    if (now() < aniPausedUntil) return { kind: 'error', response: unavailable('throttled', (aniPausedUntil - now()) / 1000) }
                    const detail = await aniRetrying(EXTRAS_QUERY, { id: Number(c.id) })
                    if (detail.kind === 'throttled') return { kind: 'error', response: unavailable('throttled', detail.waitMs / 1000) }
                    if (detail.kind === 'failed' || detail.kind === 'refused') return { kind: 'error', response: unavailable('unavailable') }
                    if (detail.kind === 'ok') {
                        ok = trusted(forAsk, { kind, year: c.year, runtime: aniExtras(detail.json)?.runtime ?? null })
                    }
                }
            }
            if (!ok) return { kind: 'ok', ok: false }
            return {
                kind: 'ok',
                ok: true,
                body: {
                    match: true,
                    id: c.id,
                    kind,
                    title: c.names.find((n) => n.trim()) ?? forAsk.title,
                    year: c.year,
                    ...(c.released ? { released: c.released } : {}),
                    poster: c.poster,
                    backdrop: c.backdrop ?? null,
                    overview: c.overview ?? '',
                    ...(c.genreIds?.length ? { genreIds: c.genreIds } : {}),
                    ...(c.genres?.length ? { genres: c.genres } : {}),
                    ...(source ? { source } : {}),
                },
            }
        }

        const altBudget: AltBudget = { remaining: MAX_ALT_CALLS, seen: new Set() }
        const outcome = await lookup(key, ask, altBudget, true)
        if (outcome.kind === 'blocked') return unavailable(outcome.reason, outcome.waitS)
        if (!(outcome.kind === 'found' && outcome.found.source)) refusedAt = 0
        let body: object = { match: false }
        let ttl = MISS_TTL
        let matched = false
        if (outcome.kind === 'found') {
            const verified = await verifyFound(outcome, ask)
            if (verified.kind === 'error') return verified.response
            if (verified.ok && verified.body) {
                body = verified.body
                ttl = FOUND_TTL
                matched = true
            }
        }
        // Soft language word stripped from the end of a title ("Johnny English" -> "Johnny" + [en],
        // "Bigg Boss Tamil" -> "Bigg Boss" + [ta]): retry "<title> <Language>" on miss or failed confidence (T1.16).
        if (!matched && ask.tmdbId === null && !ask.imdbId && !ask.picked && ask.languages.length > 0) {
            const withLang = withLanguageName(ask.title, ask.languages[0])
            if (withLang) {
                const retryAsk: Ask = { ...ask, title: withLang }
                const retried = await lookup(key, retryAsk, altBudget, false)
                if (retried.kind === 'blocked') return unavailable(retried.reason, retried.waitS)
                if (!(retried.kind === 'found' && retried.found.source)) refusedAt = 0
                if (retried.kind === 'found') {
                    const verified = await verifyFound(retried, retryAsk)
                    if (verified.kind === 'error') return verified.response
                    if (verified.ok && verified.body) {
                        body = verified.body
                        ttl = FOUND_TTL
                    }
                }
            }
        }
        const response = json(body, 200, { 'Cache-Control': `public, max-age=3600, s-maxage=${ttl}`, 'X-Poster-Cache': 'miss' })
        if (deps.cache) {
            const put = deps.cache.put(ttl === FOUND_TTL ? foundKey : missKey, response.clone()).catch(() => {})
            deps.later?.(put)
        }
        return response
    }

    /**
     * The titles a name could mean (OnlineMetadata.candidates): films and shows, each with the year
     * and without it, the kind the file looks like first so a throttle part way still leaves its titles.
     */
    async function search(request: Request, url: URL, env: Env): Promise<Response> {
        const ask = parse(url)
        if (!ask) return json({ error: 'bad request' }, 400)
        const key = env.TMDB_API_KEY?.trim()
        if (!key) return unavailable('no key', 300)
        // The search is for the name: a forced id in the question is not part of it.
        const question: Ask = { ...ask, tmdbId: null }
        const q = new URLSearchParams({ v: '1', k: question.kind, t: normalise(question.title), y: String(question.year ?? ''), l: question.languages.join(',') })
        const cacheKey = new Request(`${url.origin}/tmdb/search?${q}`)
        const kept = await deps.cache?.match(cacheKey).catch(() => undefined)
        if (kept) {
            const headers = new Headers(kept.headers)
            headers.set('X-Poster-Cache', 'hit')
            return new Response(kept.body, { status: kept.status, headers })
        }
        if (now() < pausedUntil) return unavailable('throttled', (pausedUntil - now()) / 1000)
        if (refusedAt && now() - refusedAt < REFUSED_RETRY) return unavailable('refused', (REFUSED_RETRY - (now() - refusedAt)) / 1000)
        const over = held(searchLimit, request)
        if (over) return over
        const lists: { film: boolean; candidates: Candidate[] }[] = []
        let blocked: Outcome | null = null
        const years = question.year === null ? [null] : [question.year, null]
        for (const film of question.kind === 'film' ? [true, false] : [false, true]) {
            for (const year of years) {
                // Once TMDB says to wait or turns the key down, nothing more is asked this time; nor
                // after an outage that has answered nothing yet (not four tries into a dead line).
                if (blocked && blocked.kind === 'blocked' && (blocked.reason !== 'unavailable' || !lists.length)) continue
                const params = `query=${encodeURIComponent(question.title)}&include_adult=false&language=en-US` + (year !== null ? `&${film ? 'year' : 'first_air_date_year'}=${year}` : '')
                const reply = await retrying(key, `search/${film ? 'movie' : 'tv'}`, params)
                if (reply.kind === 'ok') lists.push({ film, candidates: ((reply.json.results ?? []) as any[]).map((o) => candidate(film, o)) })
                else blocked = stopped(reply)
            }
        }
        // Nothing learned and something in the way: say so, so the page offers Try again; never "no titles".
        if (!lists.length && blocked && blocked.kind === 'blocked') return unavailable(blocked.reason, blocked.waitS)
        if (!blocked) refusedAt = 0
        const response = json({ choices: mergeChoices(question, lists) }, 200, { 'Cache-Control': 'public, max-age=60, s-maxage=3600', 'X-Poster-Cache': 'miss' })
        // A partial answer (one search was throttled) is shown but not kept, so a later try fills it in.
        if (deps.cache && !blocked) {
            const put = deps.cache.put(cacheKey, response.clone()).catch(() => {})
            deps.later?.(put)
        }
        return response
    }

    /** What the cache files an extras answer under. */
    function extrasRequest(origin: string, q: { film: boolean; id: number; season: number | null; episode: number | null; region: string; fanart: boolean }): Request {
        // v4: unfiltered multi-language, SVG-as-PNG and stacked logos (v3: season split, v2: title logo); f=1 once fanart.tv is configured.
        const p = new URLSearchParams({ v: '4', k: q.film ? 'film' : 'show', id: String(q.id), s: String(q.season ?? ''), e: String(q.episode ?? ''), r: q.region, ...(q.fanart ? { f: '1' } : {}) })
        return new Request(`${origin}/tmdb/extras?${p}`)
    }

    /** Resolves a TMDB show id to its TheTVDB id via `tv/{id}/external_ids`, cached 30 days at the edge. */
    async function resolveShowTvdb(origin: string, key: string | null, tmdbId: string): Promise<{ tvdbId: string | null; waitS?: number }> {
        const cacheKey = new Request(`${origin}/tmdb/tvdb-map?${new URLSearchParams({ v: '1', id: tmdbId })}`)
        const kept = await deps.cache?.match(cacheKey).catch(() => undefined)
        if (kept) {
            const stored = (await kept.json().catch(() => null)) as { tvdb?: string | null } | null
            if (stored && 'tvdb' in stored) return { tvdbId: stored.tvdb ?? null }
        }
        if (!key) return { tvdbId: null }
        if (now() < pausedUntil) return { tvdbId: null, waitS: Math.max(1, Math.ceil((pausedUntil - now()) / 1000)) }
        if (refusedAt && now() - refusedAt < REFUSED_RETRY) return { tvdbId: null, waitS: Math.max(1, Math.ceil((REFUSED_RETRY - (now() - refusedAt)) / 1000)) }
        const reply = await retrying(key, `tv/${encodeURIComponent(tmdbId)}/external_ids`, '')
        if (reply.kind === 'missing') {
            if (deps.cache) deps.later?.(deps.cache.put(cacheKey, json({ tvdb: null }, 200, { 'Cache-Control': `public, s-maxage=${FANART_TTL}` })).catch(() => {}))
            return { tvdbId: null }
        }
        if (reply.kind !== 'ok') {
            const out = stopped(reply)
            return { tvdbId: null, waitS: out.kind === 'blocked' ? out.waitS : 30 }
        }
        const tvdbId = numericIdOf(reply.json?.tvdb_id)
        if (deps.cache) deps.later?.(deps.cache.put(cacheKey, json({ tvdb: tvdbId }, 200, { 'Cache-Control': `public, s-maxage=${FANART_TTL}` })).catch(() => {}))
        return { tvdbId }
    }

    function numericIdOf(v: unknown): string | null {
        if (typeof v === 'number') return Number.isInteger(v) && v >= 1 && v <= 999_999_999 ? String(v) : null
        if (typeof v === 'string') {
            const s = v.trim()
            return /^\d{1,9}$/.test(s) && s !== '0' ? s : null
        }
        return null
    }

    function imdbIdOf(v: unknown): string | null {
        if (typeof v !== 'string') return null
        const s = v.trim()
        return /^tt\d{5,10}$/.test(s) ? s : null
    }

    /**
     * Bridges an AniList `id` to its TMDB id for clearlogo lookup: reuses `tmdbSide`'s cached id
     * first, then `idmap` (`themoviedb` or `imdb`), and finally `animeRun` title search on TMDB.
     */
    async function aniTmdbLogoId(origin: string, id: number, film: boolean, key: string): Promise<{ id: string | null; complete: boolean }> {
        const sid = String(id)
        const partName = film ? 'tmdbfilm' : 'tmdbid'
        const stored = await readPart<{ id: string | null }>(origin, partName, sid)
        if (stored && ('id' in stored)) return { id: stored.id, complete: true }

        let idmap = await readPart<{ mal: string | null; tmdb?: string | null; imdb?: string | null }>(origin, 'idmap', sid)
        if (!idmap || (!('tmdb' in idmap) && !('imdb' in idmap))) {
            const mapReply = await plain('idmap', `${skipSrc.IDMAP}/ids?source=anilist&id=${id}`, 'application/json')
            if (mapReply.kind === 'ok' || mapReply.kind === 'missing') {
                const raw = mapReply.kind === 'ok' && mapReply.json && typeof mapReply.json === 'object' ? mapReply.json : null
                idmap = {
                    mal: skipSrc.malOfIdMap(raw),
                    tmdb: numericIdOf(raw?.themoviedb),
                    imdb: imdbIdOf(raw?.imdb),
                }
                await savePart(origin, 'idmap', sid, idmap)
            }
        }
        let found: string | null = idmap?.tmdb ?? null
        if (!found && idmap?.imdb) {
            const byImdb = await linked(key, idmap.imdb)
            if (byImdb && byImdb.film === film) found = String(byImdb.id)
        }
        if (!found) {
            const run = await animeRun(origin, id)
            if (run instanceof Response) return { id: null, complete: false }
            if (!('none' in run)) {
                for (const name of run.names.filter(Boolean).slice(0, TMDB_NAMES)) {
                    const reply = await retrying(key, `search/${film ? 'movie' : 'tv'}`, `query=${encodeURIComponent(name)}&include_adult=false&language=en-US`)
                    if (reply.kind === 'missing') continue
                    if (reply.kind !== 'ok') {
                        stopped(reply)
                        return { id: null, complete: false }
                    }
                    const results: unknown[] = Array.isArray(reply.json?.results) ? reply.json.results.slice(0, 40) : []
                    const list = results.filter((o) => o && typeof o === 'object').map((o) => candidate(film, o))
                    const pick = best({ title: name, year: null, kind: film ? 'film' : 'show', tmdbId: null, series: false, languages: [] }, list, !film)
                    if (pick) {
                        found = pick.id
                        break
                    }
                }
            }
        }
        await savePart(origin, partName, sid, { id: found })
        return { id: found, complete: true }
    }

    /**
     * AniListApi.extras: genres, episode length, score, main characters with their voice, trailer,
     * plus TMDB's clearlogo bridged via cached `tmdbid` / `IdMapApi` when `TMDB_API_KEY` is present.
     */
    async function aniDetails(request: Request, url: URL, id: number, film: boolean, env: Env): Promise<Response> {
        const key = env.TMDB_API_KEY?.trim() || null
        const fanartConfigured = Boolean(env.FANART_API_KEY?.trim())
        const cacheKey = new Request(
            `${url.origin}/tmdb/extras?${new URLSearchParams({ v: '3', a: '1', k: film ? 'film' : 'show', id: String(id), ...(key ? { t: '1' } : {}), ...(fanartConfigured ? { f: '1' } : {}) })}`,
        )
        const kept = await deps.cache?.match(cacheKey).catch(() => undefined)
        if (kept) {
            const headers = new Headers(kept.headers)
            headers.set('X-Poster-Cache', 'hit')
            return new Response(kept.body, { status: kept.status, headers })
        }
        if (now() < aniPausedUntil) return unavailable('throttled', (aniPausedUntil - now()) / 1000)
        const over = held(extrasLimit, request)
        if (over) return over
        const reply = await aniRetrying(EXTRAS_QUERY, { id })
        if (reply.kind === 'throttled') return unavailable('throttled', reply.waitMs / 1000)
        if (reply.kind === 'failed' || reply.kind === 'refused') return unavailable('unavailable')
        const found = reply.kind === 'ok' ? aniExtras(reply.json) : null
        let logoSettled = true
        let bridgedId: string | null = null
        if (found && key) {
            const tmdbBlocked = now() < pausedUntil || (refusedAt !== 0 && now() - refusedAt < REFUSED_RETRY)
            if (tmdbBlocked) {
                logoSettled = false
            } else {
                const bridged = await aniTmdbLogoId(url.origin, id, film, key)
                if (!bridged.complete) {
                    logoSettled = false
                } else if (bridged.id && /^\d{1,9}$/.test(bridged.id)) {
                    bridgedId = bridged.id
                    const imgReply = await retrying(key, `${film ? 'movie' : 'tv'}/${bridged.id}/images`, '')
                    if (imgReply.kind === 'ok') {
                        found.logo = logo(Array.isArray(imgReply.json?.logos) ? imgReply.json.logos : [])
                    } else if (imgReply.kind !== 'missing') {
                        stopped(imgReply)
                        logoSettled = false
                    }
                }
            }
        }
        if (found && !found.logo && fanartConfigured && bridgedId) {
            const fa = await fanart.lookupLogo({
                film,
                tmdbId: bridgedId,
                origin: url.origin,
                env,
                resolveTvdb: (tid) => resolveShowTvdb(url.origin, key, tid),
            })
            if (fa.kind === 'ok') {
                if (fa.url) found.logo = fanartLogoPath(fa.url)
            } else {
                logoSettled = false
            }
        }
        const maxAge = found && !found.logo && bridgedId && !fanartConfigured ? FANART_UNCONFIGURED_TTL : 3600
        const headers: Record<string, string> = logoSettled
            ? { 'Cache-Control': `public, max-age=${maxAge}, s-maxage=${found ? FOUND_TTL : MISS_TTL}`, 'X-Poster-Cache': 'miss' }
            : { 'Cache-Control': 'no-store', 'X-Poster-Cache': 'miss' }
        const response = json(found ?? { found: false }, 200, headers)
        if (deps.cache && logoSettled) deps.later?.(deps.cache.put(cacheKey, response.clone()).catch(() => {}))
        return response
    }

    /** One episode group's episodes, kept a day with the anime guide's (part "tmdbgroup"); "stopped" for a throttle, a refusal or a dropped call. */
    async function groupEpisodes(key: string, origin: string, id: string, rememberMissing = false): Promise<{ kind: 'ok'; episodes: guide.GroupEpisode[] } | { kind: 'missing' } | { kind: 'stopped' }> {
        const kept = await readPart<guide.GroupEpisode[]>(origin, 'tmdbgroup', id)
        if (Array.isArray(kept)) return { kind: 'ok', episodes: kept }
        const reply = await retrying(key, `tv/episode_group/${encodeURIComponent(id)}`, 'language=en-US')
        if (reply.kind === 'ok') {
            const episodes = src.groupOf(reply.json)
            await savePart(origin, 'tmdbgroup', id, episodes)
            return { kind: 'ok', episodes }
        }
        if (reply.kind === 'missing') {
            // A group TMDB lacks is kept as an empty one (for the season endpoint), so another season of it asks nothing.
            if (rememberMissing) await savePart(origin, 'tmdbgroup', id, [])
            return { kind: 'missing' }
        }
        return { kind: 'stopped' }
    }

    /** One season's episodes (TMDB's own, or season `s` of the split group `g` makes), as the series page lists them. */
    /** Uncached /tmdb/season asks that reach TMDB, per minute: one visitor's, and all together (this isolate's). */
    const SEASON_PER_IP = 30
    const SEASON_ALL = 120
    const seasonAsks = { all: [] as number[], byIp: new Map<string, number[]>() }

    /** Counts one uncached ask; the wait in seconds when the visitor or everyone is over the minute's budget, else 0. */
    function seasonBudget(ip: string): number {
        const t = now()
        const recent = (list: number[]) => list.filter((x) => t - x < 60_000)
        seasonAsks.all = recent(seasonAsks.all)
        if (seasonAsks.byIp.size > 2000) seasonAsks.byIp.clear()
        const mine = recent(seasonAsks.byIp.get(ip) ?? [])
        if (mine.length >= SEASON_PER_IP || seasonAsks.all.length >= SEASON_ALL) {
            seasonAsks.byIp.set(ip, mine)
            return Math.max(1, Math.ceil((60_000 - (t - ((mine.length >= SEASON_PER_IP ? mine : seasonAsks.all)[0] ?? t))) / 1000))
        }
        mine.push(t)
        seasonAsks.byIp.set(ip, mine)
        seasonAsks.all.push(t)
        return 0
    }

    async function seasonAnswer(request: Request, url: URL, env: Env): Promise<Response> {
        const p = url.searchParams
        const num = (name: string, lo: number, hi: number) => {
            const n = Number(p.get(name))
            return p.get(name) !== null && p.get(name) !== '' && Number.isInteger(n) && n >= lo && n <= hi ? n : NaN
        }
        const id = num('id', 1, 999_999_999)
        const g = p.get('g')
        // A group's seasons are as many as it holds; TMDB's own seasons of a show stay within 60.
        const s = num('s', 0, g !== null ? guide.MAX_SEASONS : 60)
        if (Number.isNaN(id) || Number.isNaN(s) || (g !== null && !GROUP_ID.test(g))) return json({ error: 'bad request' }, 400)
        const key = env.TMDB_API_KEY?.trim()
        if (!key) return unavailable('no key', 300)
        // A group's season does not depend on the show: its key leaves the id out, so a made up id adds nothing.
        const cacheKey = new Request(`${url.origin}/tmdb/season?${new URLSearchParams(g !== null ? { v: '2', s: String(s), g } : { v: '2', id: String(id), s: String(s) })}`)
        const kept = await deps.cache?.match(cacheKey).catch(() => undefined)
        if (kept) {
            const headers = new Headers(kept.headers)
            headers.set('X-Poster-Cache', 'hit')
            return new Response(kept.body, { status: kept.status, headers })
        }
        if (now() < pausedUntil) return unavailable('throttled', (pausedUntil - now()) / 1000)
        if (refusedAt && now() - refusedAt < REFUSED_RETRY) return unavailable('refused', (REFUSED_RETRY - (now() - refusedAt)) / 1000)
        // What is not kept reaches TMDB: a visitor and everyone together have a budget, so varying the question cannot spend the key.
        const wait = seasonBudget(request.headers.get('cf-connecting-ip') ?? request.headers.get('x-forwarded-for') ?? '')
        if (wait > 0) return json({ error: 'throttled' }, 429, { 'Cache-Control': 'no-store', 'Retry-After': String(wait) })
        const stop = (r: Reply) => {
            const out = stopped(r)
            return unavailable(out.kind === 'blocked' ? out.reason : 'unavailable', out.kind === 'blocked' ? out.waitS : 30)
        }
        let episodes: guide.ListedEpisode[] | null = null
        if (g !== null) {
            const read = await groupEpisodes(key, url.origin, g, true)
            if (read.kind === 'stopped') return unavailable('unavailable')
            // The split of this group alone: the page's extras answer already judged it against the show's own count.
            episodes = read.kind === 'ok' ? (buildSplit(g, read.episodes, [])?.episodes.get(s) ?? null) : null
        } else {
            const reply = await retrying(key, `tv/${id}/season/${s}`, 'language=en-US')
            if (reply.kind === 'ok') episodes = src.seasonOf(reply.json)
            else if (reply.kind !== 'missing') return stop(reply)
        }
        refusedAt = 0
        // A season airs on: its names and days come in, so it is kept a day, not the weeks of a title's page. "Not found" for an hour.
        const response = json(episodes ? { found: true, episodes } : { found: false }, 200, { 'Cache-Control': `public, max-age=3600, s-maxage=${episodes ? DAY : 3600}`, 'X-Poster-Cache': 'miss' })
        if (deps.cache) {
            const put = deps.cache.put(cacheKey, response.clone()).catch(() => {})
            deps.later?.(put)
        }
        return response
    }

    async function details(request: Request, url: URL, env: Env): Promise<Response> {
        const p = url.searchParams
        const kind = p.get('k')
        const num = (name: string, lo: number, hi: number) => {
            const raw = p.get(name)
            if (raw === null || raw === '') return null
            const n = Number(raw)
            return Number.isInteger(n) && n >= lo && n <= hi ? n : NaN
        }
        const id = num('id', 1, 999_999_999)
        const season = num('s', 0, 9999)
        const episode = num('e', 1, 99_999)
        const region = (p.get('r') ?? 'US').toUpperCase()
        if ((kind !== 'film' && kind !== 'show') || id === null || Number.isNaN(id) || Number.isNaN(season) || Number.isNaN(episode) || !/^[A-Z]{2}$/.test(region)) return json({ error: 'bad request' }, 400)
        // A title AniList matched (the poster answer's `source`): its own page, bridged to TMDB for logos when a key is present.
        if (p.get('a') === '1') return aniDetails(request, url, id, kind === 'film', env)
        const key = env.TMDB_API_KEY?.trim()
        if (!key) return unavailable('no key', 300)
        const film = kind === 'film'
        const fanartConfigured = Boolean(env.FANART_API_KEY?.trim())
        const cacheKey = extrasRequest(url.origin, { film, id, season: film ? null : season, episode: film ? null : episode, region, fanart: fanartConfigured })
        const kept = await deps.cache?.match(cacheKey).catch(() => undefined)
        if (kept) {
            const headers = new Headers(kept.headers)
            headers.set('X-Poster-Cache', 'hit')
            return new Response(kept.body, { status: kept.status, headers })
        }
        if (now() < pausedUntil) return unavailable('throttled', (pausedUntil - now()) / 1000)
        if (refusedAt && now() - refusedAt < REFUSED_RETRY) return unavailable('refused', (REFUSED_RETRY - (now() - refusedAt)) / 1000)
        const over = held(extrasLimit, request)
        if (over) return over
        // MetaApis.extras: the title's own page (TMDB defaults to en-US) with credits, videos, age ratings and unfiltered images appended.
        const append = film ? 'credits,videos,release_dates,images' : 'aggregate_credits,videos,content_ratings,external_ids,images,episode_groups'
        const reply = await retrying(key, `${film ? 'movie' : 'tv'}/${id}`, `include_video_language=en,null&append_to_response=${append}`)
        const blocked = (r: Reply) => {
            const out = stopped(r)
            return unavailable(out.kind === 'blocked' ? out.reason : 'unavailable', out.kind === 'blocked' ? out.waitS : 30)
        }
        let body: { found: false } | Extras = { found: false }
        let ttl = MISS_TTL
        let logoSettled = true
        if (reply.kind === 'ok') {
            let found = extras(reply.json, film, region)
            if (!found.logo) {
                const tvdbId = film ? null : numericIdOf(reply.json?.external_ids?.tvdb_id)
                if (film || tvdbId) {
                    if (fanartConfigured) {
                        const fa = await fanart.lookupLogo({
                            film,
                            tmdbId: film ? String(id) : null,
                            tvdbId,
                            origin: url.origin,
                            env,
                        })
                        if (fa.kind === 'ok') {
                            if (fa.url) found.logo = fanartLogoPath(fa.url)
                        } else {
                            logoSettled = false
                        }
                    }
                }
            }
            body = found
            ttl = FOUND_TTL
            // A show TMDB lists as one season that an episode group splits (SeasonSplit): one more call, its answer kept a day.
            let split: ReturnType<typeof buildSplit> = null
            let cut = false
            const chosen = film ? null : chooseGroup(found.seasonList, episodeGroups(reply.json))
            if (chosen) {
                const read = await groupEpisodes(key, url.origin, chosen.id)
                if (read.kind === 'ok') split = buildSplit(chosen.id, read.episodes, found.seasonList)
                else if (read.kind === 'stopped') cut = true
            }
            if (split) found = body = applySplit(found, split)
            if (!film && season !== null && episode !== null) {
                // The episode's own name and words (MetaApis.episodes), only for the one the page is about; the split has its own.
                const own = split ? splitEpisode(split, season, episode) : undefined
                const one = own ? null : await retrying(key, `tv/${id}/season/${season}/episode/${episode}`, 'language=en-US')
                if (own) found.episode = own
                else if (one?.kind === 'ok') {
                    const still = typeof one.json.still_path === 'string' && FILE.test(one.json.still_path) ? one.json.still_path : null
                    found.episode = { name: String(one.json.name ?? '').trim(), overview: String(one.json.overview ?? '').trim(), still }
                } else if (one && one.kind !== 'missing') return blocked(one)
            }
            // The group could not be read (throttled, dropped): TMDB's own seasons stand for now, and nothing is kept.
            if (cut) {
                refusedAt = 0
                // Without `groupsRead`: this answer did not know the groups, so a page that kept it would ask again (and never keep it, no-store).
                const { groupsRead: _unread, ...unsettled } = body as Extras
                return json(unsettled, 200, { 'Cache-Control': 'no-store', 'X-Poster-Cache': 'miss' })
            }
        } else if (reply.kind !== 'missing') {
            return blocked(reply)
        }
        refusedAt = 0
        if (!logoSettled) {
            return json(body, 200, { 'Cache-Control': 'no-store', 'X-Poster-Cache': 'miss' })
        }
        const maxAge = 'logo' in body && !body.logo && !fanartConfigured ? FANART_UNCONFIGURED_TTL : 3600
        const response = json(body, 200, { 'Cache-Control': `public, max-age=${maxAge}, s-maxage=${ttl}`, 'X-Poster-Cache': 'miss' })
        if (deps.cache) {
            const put = deps.cache.put(cacheKey, response.clone()).catch(() => {})
            deps.later?.(put)
        }
        return response
    }

    // ---- an anime's episode guide (tmdb/animeGuide.ts), kept per source so a long show carries on ----

    const plainPaused: Record<Plain, number> = { kitsu: 0, jikan: 0, aniskip: 0, idmap: 0 }
    const plainLast: Record<Plain, number> = { kitsu: 0, jikan: 0, aniskip: 0, idmap: 0 }

    /** A GET to Kitsu, Jikan, AniSkip or the id map (no key): spaced by their gap, paused on its own after a throttle, one more try after a dropped call. */
    async function plain(provider: Plain, url: string, accept: string): Promise<Reply> {
        if (now() < plainPaused[provider]) return { kind: 'throttled', waitMs: plainPaused[provider] - now() }
        const once = async (): Promise<Reply> => {
            const wait = plainLast[provider] + GAPS[provider] - now()
            if (wait > 0) await sleep(wait)
            plainLast[provider] = now()
            let response: Response
            try {
                response = await deps.fetch(new Request(url, { headers: { Accept: accept, 'User-Agent': 'TMPlayer-web-posters' } }))
            } catch {
                return { kind: 'failed' }
            }
            if (response.status === 429) {
                const seconds = Number(response.headers.get('retry-after'))
                const waitMs = seconds > 0 ? Math.min(600, Math.max(1, seconds)) * 1000 : PLAIN_WAIT
                plainPaused[provider] = now() + waitMs
                return { kind: 'throttled', waitMs }
            }
            if (response.status === 404) return { kind: 'missing' }
            if (!response.ok) return { kind: 'failed' }
            try {
                return { kind: 'ok', json: await response.json() }
            } catch {
                return { kind: 'failed' }
            }
        }
        const first = await once()
        if (first.kind !== 'failed') return first
        await sleep(RETRY)
        return once()
    }

    /** What the cache files one source's progress under: kept a day, so a guide cut short resumes where it stopped. */
    const partRequest = (origin: string, part: string, id: string) => new Request(`${origin}/tmdb/anime-part?${new URLSearchParams({ v: '1', part, id })}`)

    async function readPart<T>(origin: string, part: string, id: string): Promise<T | null> {
        const hit = await deps.cache?.match(partRequest(origin, part, id)).catch(() => undefined)
        if (!hit) return null
        return ((await hit.json().catch(() => null)) as T | null) ?? null
    }

    async function savePart(origin: string, part: string, id: string, value: unknown): Promise<void> {
        if (!deps.cache) return
        await deps.cache.put(partRequest(origin, part, id), json(value, 200, { 'Cache-Control': `public, s-maxage=${DAY}` })).catch(() => {})
    }

    /** A source read page by page, kept as far as it got (a long show is dozens of calls, more than one request makes). */
    interface Progress {
        items: guide.ListedEpisode[]
        next: number
        done: boolean
    }

    /** AniList's facts for the run `id` (its length, next episode, MyAnimeList id, streaming list), kept a day; an error answer when AniList cannot be asked. */
    async function animeRun(origin: string, id: number): Promise<src.Run | { none: true } | Response> {
        const kept = await readPart<src.Run | { none: true }>(origin, 'run', String(id))
        if (kept && typeof kept === 'object') return kept
        if (now() < aniPausedUntil) return unavailable('throttled', (aniPausedUntil - now()) / 1000)
        const reply = await aniRetrying(src.EPISODES_QUERY, { id })
        if (reply.kind === 'throttled') return unavailable('throttled', reply.waitMs / 1000)
        if (reply.kind === 'failed' || reply.kind === 'refused') return unavailable('unavailable')
        const run = (reply.kind === 'ok' ? src.runOf(reply.json) : null) ?? { none: true as const }
        await savePart(origin, 'run', String(id), run)
        return run
    }

    /**
     * An anime episode's skip times (SkipTimesApi.aniSkip by MyAnimeList id, OnlineMetadata.animeSkips): the
     * title's MyAnimeList id from AniList, else the id map's (arm.haglund.dev), then AniSkip's opening, ending
     * and recap for the episode, matched to the file's length `len` (0 takes any). anime-skip.com is not read
     * (it wants a client id). The answer, an empty one too, is kept a day; a source that was throttled or down
     * makes it a 503 that is not kept, so "nobody timed this" is never remembered by mistake.
     */
    async function skip(request: Request, url: URL): Promise<Response> {
        const p = url.searchParams
        const num = (name: string, lo: number, hi: number) => {
            const raw = p.get(name)
            return raw !== null && /^\d{1,9}$/.test(raw) && Number(raw) >= lo && Number(raw) <= hi ? Number(raw) : NaN
        }
        const id = num('id', 1, 999_999_999)
        const episode = num('e', 1, guide.MAX_NUMBER)
        const len = p.get('len') === null ? 0 : num('len', 0, 86_400)
        if (Number.isNaN(id) || Number.isNaN(episode) || Number.isNaN(len)) return json({ error: 'bad request' }, 400)
        const cacheKey = new Request(`${url.origin}/tmdb/skip?${new URLSearchParams({ v: '1', id: String(id), e: String(episode), len: String(len) })}`)
        const hit = await deps.cache?.match(cacheKey).catch(() => undefined)
        if (hit) {
            const headers = new Headers(hit.headers)
            headers.set('X-Poster-Cache', 'hit')
            return new Response(hit.body, { status: hit.status, headers })
        }
        const over = held(skipLimit, request)
        if (over) return over
        const run = await animeRun(url.origin, id)
        if (run instanceof Response) return run
        let complete = true
        let mal = 'none' in run ? null : run.malId
        if (!mal && !('none' in run)) {
            const ids = await readPart<{ mal: string | null }>(url.origin, 'idmap', String(id))
            if (ids) {
                mal = typeof ids.mal === 'string' ? ids.mal : null
            } else {
                const reply = await plain('idmap', `${skipSrc.IDMAP}/ids?source=anilist&id=${id}`, 'application/json')
                if (reply.kind === 'ok') mal = skipSrc.malOfIdMap(reply.json)
                if (reply.kind === 'ok' || reply.kind === 'missing') await savePart(url.origin, 'idmap', String(id), { mal })
                else complete = false
            }
        }
        let segments: skipSrc.Segment[] = []
        if (mal && /^\d{1,9}$/.test(mal)) {
            const types = ['op', 'ed', 'mixed-op', 'mixed-ed', 'recap'].map((t) => `&types=${t}`).join('')
            const reply = await plain('aniskip', `${skipSrc.ANISKIP}/skip-times/${mal}/${episode}?episodeLength=${len}${types}`, 'application/json')
            if (reply.kind === 'ok') segments = skipSrc.aniSkipOf(reply.json)
            else if (reply.kind !== 'missing') complete = false
        }
        if (!complete && !segments.length) return unavailable('unavailable')
        // A source that failed beside one that answered: shown, not kept, so the rest is asked again.
        const response = json({ segments }, 200, complete ? { 'Cache-Control': `public, max-age=3600, s-maxage=${DAY}`, 'X-Poster-Cache': 'miss' } : { 'Cache-Control': 'no-store', 'X-Poster-Cache': 'miss' })
        if (deps.cache && complete) {
            const put = deps.cache.put(cacheKey, response.clone()).catch(() => {})
            deps.later?.(put)
        }
        return response
    }

    /** One show's guide, as the apps' OnlineMetadata.buildGuide builds it, within this request's calls. */
    async function anime(request: Request, url: URL, env: Env): Promise<Response> {
        const raw = url.searchParams.get('id')
        const id = raw !== null && /^\d{1,9}$/.test(raw) ? Number(raw) : NaN
        if (!Number.isInteger(id) || id < 1) return json({ error: 'bad request' }, 400)
        const finalKey = new Request(`${url.origin}/tmdb/anime?${new URLSearchParams({ v: '1', id: String(id) })}`)
        const kept = await deps.cache?.match(finalKey).catch(() => undefined)
        if (kept) {
            const headers = new Headers(kept.headers)
            headers.set('X-Poster-Cache', 'hit')
            return new Response(kept.body, { status: kept.status, headers })
        }
        const over = held(animeLimit, request)
        if (over) return over
        const budget = { calls: 0, until: now() + ANIME_TIME_MS }
        /** Whether one more call may be made now: false once this request has made its share, and the guide is cut short. */
        const spend = () => {
            if (budget.calls >= ANIME_CALLS || now() > budget.until) return false
            budget.calls++
            return true
        }
        let complete = true
        const origin = url.origin
        const sid = String(id)

        // AniList's own facts: the run's length, the next to air, the MyAnimeList id, the streaming list.
        spend()
        const run = await animeRun(origin, id)
        if (run instanceof Response) return run
        if ('none' in run) {
            const response = json({ found: false }, 200, { 'Cache-Control': `public, max-age=3600, s-maxage=${DAY}`, 'X-Poster-Cache': 'miss' })
            if (deps.cache) {
                const put = deps.cache.put(finalKey, response.clone()).catch(() => {})
                deps.later?.(put)
            }
            return response
        }
        const facts = run
        const expected = facts.episodes ?? (facts.next && facts.next.episode > 1 ? facts.next.episode - 1 : null)
        const lists: guide.SourceList[] = []
        let counts: SeasonStop[] = []

        // TMDB: the show found by the provider's names, its seasons with their counts, then its "Absolute order" group or its seasons' episodes.
        const key = env.TMDB_API_KEY?.trim() || null
        const tmdbBlocked = !key || now() < pausedUntil || (refusedAt !== 0 && now() - refusedAt < REFUSED_RETRY)
        if (key && tmdbBlocked) complete = false
        if (key && !tmdbBlocked) {
            const part = await tmdbSide(origin, sid, key, facts.names, expected, spend)
            complete = complete && part.complete
            lists.push(...part.lists)
            counts = part.counts
        }

        const missingTitles = () => {
            const sofar = guide.merge(lists, counts, facts.next)
            const total = expected ?? sofar.total
            if (total <= 0) return true
            const named = sofar.entries.filter((e) => e.absolute <= total && e.name.trim()).length
            return total - named > Math.max(MISSING_TITLES_OK, Math.floor(total / 50))
        }

        if (facts.malId && missingTitles()) {
            const part = await kitsuSide(origin, facts.malId, expected, spend)
            complete = complete && part.complete
            if (part.list) lists.push(part.list)
        }
        if (facts.malId && missingTitles()) {
            const part = await jikanSide(origin, facts.malId, expected, spend)
            complete = complete && part.complete
            if (part.list) lists.push(part.list)
        }
        if (facts.streaming.length) lists.push({ source: 'anilist', pieces: facts.streaming })

        const built = guide.merge(lists, counts, facts.next, facts.episodes ?? 0)
        const answer = built.isEmpty ? { found: false } : guide.toAnswer(built, complete)
        // A guide cut short is shown but not kept, so a later request carries on; a whole one is kept a day (the apps' GUIDE_TTL).
        const response = json(answer, 200, complete ? { 'Cache-Control': `public, max-age=300, s-maxage=${DAY}`, 'X-Poster-Cache': 'miss' } : { 'Cache-Control': 'no-store', 'X-Poster-Cache': 'miss' })
        if (deps.cache && complete) {
            const put = deps.cache.put(finalKey, response.clone()).catch(() => {})
            deps.later?.(put)
        }
        return response
    }

    type TmdbPart = { lists: guide.SourceList[]; counts: SeasonStop[]; complete: boolean }

    /** OnlineMetadata.tmdbAnime: TMDB's lists and season counts for the show, within the calls left. */
    async function tmdbSide(origin: string, sid: string, key: string, names: string[], expected: number | null, spend: () => boolean): Promise<TmdbPart> {
        const none: TmdbPart = { lists: [], counts: [], complete: true }
        const cut: TmdbPart = { lists: [], counts: [], complete: false }
        let stored = await readPart<{ id: string | null }>(origin, 'tmdbid', sid)
        if (!stored) {
            let found: string | null = null
            for (const name of names.filter(Boolean).slice(0, TMDB_NAMES)) {
                if (!spend()) return cut
                const reply = await retrying(key, 'search/tv', `query=${encodeURIComponent(name)}&include_adult=false&language=en-US`)
                if (reply.kind === 'missing') continue
                if (reply.kind !== 'ok') {
                    stopped(reply)
                    return cut
                }
                const results: unknown[] = Array.isArray(reply.json?.results) ? reply.json.results.slice(0, 40) : []
                const list = results.filter((o) => o && typeof o === 'object').map((o) => candidate(false, o))
                const pick = best({ title: name, year: null, kind: 'show', tmdbId: null, series: false, languages: [] }, list, true)
                if (pick) {
                    found = pick.id
                    break
                }
            }
            stored = { id: found }
            await savePart(origin, 'tmdbid', sid, stored)
        }
        const tmdbId = stored.id
        if (!tmdbId || !/^\d{1,9}$/.test(tmdbId)) return none

        let show = await readPart<src.ShowGuide>(origin, 'tmdbshow', tmdbId)
        if (!show) {
            if (!spend()) return cut
            const reply = await retrying(key, `tv/${tmdbId}`, 'language=en-US&append_to_response=episode_groups')
            if (reply.kind === 'missing') return none
            if (reply.kind !== 'ok') {
                stopped(reply)
                return cut
            }
            show = src.showGuideOf(reply.json)
            await savePart(origin, 'tmdbshow', tmdbId, show)
        }
        const layout = guide.layout(show.seasons)
        const total = layout.reduce((n, s) => n + s.episodes, 0)
        const wrong = !guide.plausible(expected, { source: 'seasons', pieces: [{ absolute: Math.max(total, 1) }] })
        if (!layout.length || wrong) return none

        // The absolute order group, the one with the most episodes where TMDB has several.
        const group = show.groups.filter((g) => g.type === 2).reduce<(typeof show.groups)[number] | null>((a, g) => (!a || g.episodes > a.episodes ? g : a), null)
        if (group) {
            let episodes = await readPart<guide.GroupEpisode[]>(origin, 'tmdbgroup', group.id)
            if (!episodes) {
                if (!spend()) return { lists: [], counts: layout, complete: false }
                const reply = await retrying(key, `tv/episode_group/${encodeURIComponent(group.id)}`, 'language=en-US')
                if (reply.kind === 'ok') {
                    episodes = src.groupOf(reply.json)
                    await savePart(origin, 'tmdbgroup', group.id, episodes)
                } else if (reply.kind !== 'missing') {
                    stopped(reply)
                    return { lists: [], counts: layout, complete: false }
                }
            }
            const list = episodes ? guide.fromGroup(episodes) : null
            if (list && guide.plausible(expected, list)) return { lists: [list], counts: layout, complete: true }
        }

        // The seasons counted in order: one call for each twenty not yet kept.
        const kept = await readPart<{ seasons: Record<string, guide.ListedEpisode[]> }>(origin, 'tmdbseasons', tmdbId)
        const bySeason = new Map<number, guide.ListedEpisode[]>(Object.entries(kept?.seasons ?? {}).map(([n, list]) => [Number(n), list]))
        const needed = layout.map((s) => s.number).filter((n) => !bySeason.has(n))
        let complete = true
        for (let i = 0; i < needed.length; i += src.APPEND_LIMIT) {
            const chunk = needed.slice(i, i + src.APPEND_LIMIT)
            if (!spend()) {
                complete = false
                break
            }
            const reply = await retrying(key, `tv/${tmdbId}`, `language=en-US&append_to_response=${chunk.map((n) => `season/${n}`).join(',')}`)
            if (reply.kind === 'ok') {
                for (const [n, list] of src.seasonsOf(reply.json, chunk)) bySeason.set(n, list)
            } else if (reply.kind !== 'missing') {
                stopped(reply)
                complete = false
                break
            }
        }
        // What came is kept, a chunk at a time, so a show of many seasons carries on where it stopped.
        if (needed.length) await savePart(origin, 'tmdbseasons', tmdbId, { seasons: Object.fromEntries(bySeason) })
        return { lists: [guide.fromSeasons(bySeason, layout)], counts: layout, complete }
    }

    type Listing = { list: guide.SourceList | null; complete: boolean }

    /** KitsuApi: the anime by its MyAnimeList id, then its episodes twenty a page, kept as far as they got. */
    async function kitsuSide(origin: string, mal: string, expected: number | null, spend: () => boolean): Promise<Listing> {
        let stored = await readPart<{ id: string | null }>(origin, 'kitsuid', mal)
        if (!stored) {
            if (!spend()) return { list: null, complete: false }
            const reply = await plain('kitsu', `${src.KITSU}/mappings?filter%5BexternalSite%5D=myanimelist%2Fanime&filter%5BexternalId%5D=${encodeURIComponent(mal)}&include=item`, 'application/vnd.api+json')
            if (reply.kind === 'ok') stored = { id: src.kitsuIdOf(reply.json) }
            else if (reply.kind === 'missing') stored = { id: null }
            else return { list: null, complete: false }
            await savePart(origin, 'kitsuid', mal, stored)
        }
        const kitsuId = stored.id
        if (!kitsuId || !/^\d{1,12}$/.test(kitsuId)) return { list: null, complete: true }
        return paged('kitsu', origin, kitsuId, expected, spend, (offset) => `${src.KITSU}/anime/${kitsuId}/episodes?page%5Blimit%5D=${src.KITSU_PAGE}&page%5Boffset%5D=${offset}&sort=number`, 'application/vnd.api+json', src.kitsuPageOf, src.KITSU_PAGE, src.KITSU_MAX_PAGES, 0)
    }

    /** JikanApi: the episodes of the MyAnimeList id, a hundred a page, kept as far as they got. */
    function jikanSide(origin: string, mal: string, expected: number | null, spend: () => boolean): Promise<Listing> {
        return paged('jikan', origin, mal, expected, spend, (page) => `${src.JIKAN}/anime/${encodeURIComponent(mal)}/episodes?page=${page}`, 'application/json', src.jikanPageOf, 1, src.JIKAN_MAX_PAGES, 1)
    }

    /** A list read a page at a time from `start` (a page number or an offset), `step` further each page, carrying on from what an earlier request kept. */
    async function paged(
        provider: 'kitsu' | 'jikan',
        origin: string,
        id: string,
        expected: number | null,
        spend: () => boolean,
        address: (cursor: number) => string,
        accept: string,
        read: (json: unknown) => src.Page,
        step: number,
        maxPages: number,
        start: number,
    ): Promise<Listing> {
        const kept = await readPart<Progress>(origin, provider, id)
        const sound = kept && Array.isArray(kept.items) && Number.isInteger(kept.next) && kept.next >= start && kept.next < 1_000_000
        const progress: Progress = sound ? { items: kept.items.slice(0, guide.MAX_EPISODES), next: kept.next, done: kept.done === true } : { items: [], next: start, done: false }
        const wasDone = progress.done
        let pages = 0
        let first = progress.items.length === 0
        let finished = progress.done
        let cut = false
        while (!finished && pages < maxPages) {
            if (!spend()) {
                cut = true
                break
            }
            const reply = await plain(provider, address(progress.next), accept)
            if (reply.kind === 'ok') {
                const page = read(reply.json)
                progress.items.push(...page.list)
                progress.next += step
                pages++
                if (!page.more || progress.items.length >= guide.MAX_EPISODES) finished = true
            } else if (reply.kind === 'missing' && first) {
                finished = true
            } else {
                cut = true
                break
            }
            first = false
        }
        // A list read to its end is kept whole; a cut one is kept as far as it got, to carry on from.
        progress.done = finished
        if (pages > 0 || finished !== wasDone) await savePart(origin, provider, id, progress)
        const list = progress.items.length ? guide.fromNumbered(provider, progress.items) : null
        // A whole list must fit the run (a wrong show of a similar name is left out); a cut one is used as it is, for now.
        const usable = list && (!finished || guide.plausible(expected, list)) ? list : null
        return { list: usable, complete: finished && !cut }
    }

    const imageLimit = new RouteLimit(IMAGE_LIMIT.capacity, IMAGE_LIMIT.perSecond)
    const rawLimit = new RouteLimit(RAW_LIMIT.capacity, RAW_LIMIT.perSecond)
    const resolveLimit = new RouteLimit(RESOLVE_LIMIT.capacity, RESOLVE_LIMIT.perSecond)
    const posterLimit = new RouteLimit(POSTER_LIMIT.capacity, POSTER_LIMIT.perSecond)
    const searchLimit = new RouteLimit(SEARCH_LIMIT.capacity, SEARCH_LIMIT.perSecond)
    const extrasLimit = new RouteLimit(EXTRAS_LIMIT.capacity, EXTRAS_LIMIT.perSecond)
    const animeLimit = new RouteLimit(ANIME_LIMIT.capacity, ANIME_LIMIT.perSecond)
    const skipLimit = new RouteLimit(SKIP_LIMIT.capacity, SKIP_LIMIT.perSecond)
    const omdbLimit = new RouteLimit(OMDB_LIMIT.capacity, OMDB_LIMIT.perSecond)
    let tvmazePausedUntil = 0

    async function verifyTvmazeShow(
        key: string | null,
        candidateTitle: string,
        confidenceAsk: Ask,
    ): Promise<VerifyOutcome> {
        if (now() < tvmazePausedUntil) {
            return { kind: 'blocked', reason: 'throttled', waitS: Math.max(1, Math.ceil((tvmazePausedUntil - now()) / 1000)) }
        }
        let response: Response | null = null
        try {
            response = await deps.fetch(
                new Request(`https://api.tvmaze.com/singlesearch/shows?q=${encodeURIComponent(candidateTitle)}&embed=akas`, {
                    headers: { Accept: 'application/json', 'User-Agent': 'TMPlayer-web-posters' },
                }),
            )
        } catch {
            return { kind: 'blocked', reason: 'unavailable', waitS: 30 }
        }
        if (response.status === 404) return { kind: 'miss' }
        if (response.status === 429) {
            const seconds = Number(response.headers.get('retry-after'))
            const waitS = seconds > 0 ? Math.min(600, Math.max(1, seconds)) : 10
            tvmazePausedUntil = now() + waitS * 1000
            return { kind: 'blocked', reason: 'throttled', waitS }
        }
        if (!response.ok) return { kind: 'blocked', reason: 'unavailable', waitS: 30 }
        let parsedBody: unknown = null
        try {
            parsedBody = await response.json()
        } catch {
            return { kind: 'blocked', reason: 'unavailable', waitS: 30 }
        }
        if (!parsedBody || typeof parsedBody !== 'object' || Array.isArray(parsedBody)) return { kind: 'miss' }
        const body = parsedBody as Record<string, unknown>
        if (typeof body.id !== 'number' || !Number.isInteger(body.id) || body.id <= 0) return { kind: 'miss' }
        const embedded = body._embedded && typeof body._embedded === 'object' ? (body._embedded as Record<string, unknown>) : null
        const akas = Array.isArray(embedded?.akas)
            ? embedded.akas
                  .map((a) => (a && typeof a === 'object' && typeof (a as Record<string, unknown>).name === 'string' ? ((a as Record<string, unknown>).name as string).trim() : ''))
                  .filter(Boolean)
            : []
        const primaryName = typeof body.name === 'string' ? body.name.trim() : ''
        const names = [primaryName, ...akas].filter(Boolean)
        if (!names.length) return { kind: 'miss' }
        const year = yearOf(body.premiered)
        const released = dayOf(body.premiered)
        const rawRuntime = Number(body.averageRuntime ?? body.runtime)
        const runtime = Number.isFinite(rawRuntime) && rawRuntime > 0 ? Math.trunc(rawRuntime) : null
        if (!accepts(candidateTitle, confidenceAsk.year, names, year, true, confidenceAsk.series, false, confidenceAsk.languages)) {
            return { kind: 'miss' }
        }
        if (!trusted(confidenceAsk, { kind: 'show', year, runtime })) {
            return { kind: 'miss' }
        }
        const externals = body.externals && typeof body.externals === 'object' ? (body.externals as Record<string, unknown>) : null
        if (key && now() >= pausedUntil && (!refusedAt || now() - refusedAt >= REFUSED_RETRY)) {
            const extImdb = imdbIdOf(externals?.imdb)
            const extTvdb = numericIdOf(externals?.thetvdb)
            let bridgedTmdbId: number | null = null
            if (extImdb) {
                const byImdb = await linked(key, extImdb)
                if (byImdb && !byImdb.film) bridgedTmdbId = byImdb.id
            }
            if (bridgedTmdbId === null && extTvdb) {
                bridgedTmdbId = await linkedTvdb(key, extTvdb)
            }
            if (bridgedTmdbId !== null) {
                const detail = await retrying(key, `tv/${bridgedTmdbId}`, 'language=en-US')
                if (detail.kind === 'ok') {
                    const c = candidate(false, detail.json)
                    const bridgedDay = c.released ?? released
                    return {
                        kind: 'matched',
                        value: {
                            match: true,
                            provider: 'tmdb',
                            id: c.id,
                            kind: 'show',
                            title: c.names.find((n) => n.trim()) ?? primaryName,
                            year: c.year ?? year,
                            ...(bridgedDay ? { released: bridgedDay } : {}),
                            poster: c.poster,
                            backdrop: c.backdrop ?? null,
                            overview: c.overview ?? '',
                            ...(c.originalLanguage ? { originalLanguage: c.originalLanguage } : {}),
                            ...(c.genreIds?.length ? { genreIds: c.genreIds } : {}),
                            ...(c.genres?.length ? { genres: c.genres } : {}),
                        },
                    }
                }
            }
        }
        const image = body.image && typeof body.image === 'object' ? (body.image as Record<string, unknown>) : null
        const rawImg = typeof image?.original === 'string' ? image.original : typeof image?.medium === 'string' ? image.medium : ''
        const posterUrl = /^https:\/\/static\.tvmaze\.com\/uploads\/images\/[A-Za-z0-9/_.-]+\.(?:jpg|jpeg|png|webp)$/i.test(rawImg) ? rawImg : null
        const overview = typeof body.summary === 'string' ? stripHtml(body.summary).slice(0, 2000) : ''
        return {
            kind: 'matched',
            value: {
                match: true,
                provider: 'tvmaze',
                id: String(body.id),
                kind: 'show',
                title: primaryName,
                year,
                ...(released ? { released } : {}),
                poster: null,
                posterUrl,
                backdrop: null,
                overview,
                ...(Array.isArray(body.genres) ? { genres: body.genres.filter((g) => typeof g === 'string').slice(0, 12) } : {}),
            },
        }
    }

    async function verifyAiCandidate(item: ResolveAskItem, ai: AiParsedCandidate, env: Env): Promise<VerifyOutcome> {
        const backedYear = backedYearFor(item, ai.year)
        const backedSeries = hasInputSeriesBacking(item)
        const durationMin = item.durationSec >= 60 ? Math.round(item.durationSec / 60) : null
        // Without a year, episode marker or container runtime in the INPUT itself, nothing can pass MetaConfidence.
        if (backedYear === null && !backedSeries && !durationMin) {
            return { kind: 'miss' }
        }
        const key = env.TMDB_API_KEY?.trim() || null
        const isAnime = item.anime || ai.anime
        const wantKind: 'film' | 'show' = backedSeries || ai.kind === 'show' ? 'show' : 'film'
        const titles = [ai.title, ai.altTitle].filter((t): t is string => Boolean(t && t.trim()))
        const altBudget: AltBudget = { remaining: MAX_ALT_CALLS, seen: new Set() }

        for (const candidateTitle of titles) {
            const searchAsk: Ask = {
                title: candidateTitle,
                year: backedYear,
                kind: wantKind,
                tmdbId: null,
                series: backedSeries,
                languages: item.languages,
                ...(item.hints.length ? { hints: item.hints } : {}),
                ...(isAnime ? { anime: true } : {}),
                ...(durationMin ? { durationMin } : {}),
            }
            const outcome = await lookup(key, searchAsk, altBudget, true)
            if (outcome.kind === 'blocked') {
                return { kind: 'blocked', reason: outcome.reason, waitS: outcome.waitS }
            }
            if (outcome.kind === 'found') {
                const { film, candidate: c, source } = outcome.found
                const kind = film ? 'film' : 'show'
                let ok = trusted(searchAsk, { kind, year: c.year, runtime: c.runtime })
                if (!ok && (searchAsk.year === null || c.year === null) && durationMin && c.runtime === undefined) {
                    if (!source && key) {
                        const detail = await retrying(key, `${film ? 'movie' : 'tv'}/${c.id}`, 'language=en-US')
                        if (detail.kind !== 'ok' && detail.kind !== 'missing') {
                            const out = stopped(detail)
                            return { kind: 'blocked', reason: out.kind === 'blocked' ? out.reason : 'unavailable', waitS: out.kind === 'blocked' ? out.waitS : 30 }
                        }
                        if (detail.kind === 'ok') {
                            const det = candidate(film, detail.json)
                            ok = trusted(searchAsk, { kind, year: c.year, runtime: det.runtime ?? null })
                        }
                    } else if (source === 'anilist') {
                        if (now() < aniPausedUntil) {
                            return { kind: 'blocked', reason: 'throttled', waitS: Math.max(1, Math.ceil((aniPausedUntil - now()) / 1000)) }
                        }
                        const detail = await aniRetrying(EXTRAS_QUERY, { id: Number(c.id) })
                        if (detail.kind === 'throttled') return { kind: 'blocked', reason: 'throttled', waitS: detail.waitMs / 1000 }
                        if (detail.kind === 'failed' || detail.kind === 'refused') return { kind: 'blocked', reason: 'unavailable', waitS: 30 }
                        if (detail.kind === 'ok') {
                            ok = trusted(searchAsk, { kind, year: c.year, runtime: aniExtras(detail.json)?.runtime ?? null })
                        }
                    }
                }
                if (ok) {
                    if (!source) refusedAt = 0
                    return {
                        kind: 'matched',
                        value: {
                            match: true,
                            provider: source === 'anilist' ? 'anilist' : 'tmdb',
                            id: c.id,
                            kind,
                            title: c.names.find((n) => n.trim()) ?? candidateTitle,
                            year: c.year,
                            ...(c.released ? { released: c.released } : {}),
                            poster: c.poster,
                            backdrop: c.backdrop ?? null,
                            overview: c.overview ?? '',
                            ...(c.originalLanguage ? { originalLanguage: c.originalLanguage } : {}),
                            ...(c.genreIds?.length ? { genreIds: c.genreIds } : {}),
                            ...(c.genres?.length ? { genres: c.genres } : {}),
                            ...(source === 'anilist' ? { source: 'anilist' } : {}),
                        },
                    }
                }
            }
            if (wantKind === 'show' || backedSeries) {
                const tvmazeOutcome = await verifyTvmazeShow(key, candidateTitle, { ...searchAsk, kind: 'show' })
                if (tvmazeOutcome.kind !== 'miss') return tvmazeOutcome
            }
        }
        return { kind: 'miss' }
    }

    const resolver = createResolve({
        cache: deps.cache,
        now,
        later: deps.later,
        mark: ROUTE_HEADER,
        allow: (req) => resolveLimit.take(clientOf(req), now()),
        verify: (item, ai, env) => verifyAiCandidate(item, ai, env),
    })

    /** Above a client's allowance: a quiet 429 that says when to come back, which the apps wait out. */
    const tooMany = (waitS: number) => routeJson({ error: 'too many requests' }, 429, { 'Retry-After': String(waitS) })

    /** The 429 for a caller past [limit], else null. */
    const held = (limit: RouteLimit, request: Request): Response | null => {
        const wait = limit.take(clientOf(request), now())
        return wait > 0 ? tooMany(wait) : null
    }

    async function image(request: Request, url: URL): Promise<Response> {
        const [, , , size, ...rest] = url.pathname.split('/')
        const file = '/' + rest.join('/')
        // "/al/<tail>" is an AniList picture; "/wm/<tail>" (at w500) is a Wikimedia Commons P154 logo; "/fa/<tail>" (at w500) is a fanart.tv clearlogo.
        const aniAddress = rest[0] === 'al' ? imageAddress(rest.slice(1).join('/')) : null
        const wmAddress = rest[0] === 'wm' && size === 'w500' ? commonsAddress(rest.slice(1).join('/')) : null
        const faAddress = rest[0] === 'fa' && size === 'w500' ? fanartAddress(rest.slice(1).join('/')) : null
        const externalAddress = aniAddress ?? wmAddress ?? faAddress
        if (!SIZES.has(size) || (rest[0] === 'al' || rest[0] === 'wm' || rest[0] === 'fa' ? !externalAddress : !FILE.test(file))) {
            return new Response('Not found', { status: 404 })
        }
        const flooded = held(appAsksLimit, request)
        if (flooded) return flooded
        const cacheKey = new Request(`${url.origin}/tmdb/img/${size}${file}`)
        const kept = await deps.cache?.match(cacheKey).catch(() => undefined)
        if (kept) return kept
        const over = held(imageLimit, request)
        if (over) return over
        let upstream: Response
        try {
            const target = externalAddress ?? `${IMAGES}/${size}${file}`
            if (!IMAGE_HOSTS.has(new URL(target).hostname)) return new Response('Not found', { status: 404 })
            upstream = await deps.fetch(
                new Request(target, wmAddress ? { headers: { 'User-Agent': 'TMPlayer-web-posters (+https://tmplayer.org)' } } : undefined),
            )
        } catch {
            return unavailable('unavailable')
        }
        if (upstream.status === 404) return new Response('Not found', { status: 404, headers: { 'Cache-Control': 'public, max-age=3600', [ROUTE_HEADER]: '1' } })
        if (!upstream.ok) return unavailable('unavailable')
        const type = (upstream.headers.get('content-type') ?? 'image/jpeg').split(';')[0].trim().toLowerCase()
        if (!IMAGE_TYPES.has(type)) return unavailable('unavailable')
        // A poster file never changes under its name: the browser and the edge keep it for TMDB's six months.
        const response = new Response(upstream.body, {
            headers: {
                'Content-Type': type,
                'Cache-Control': 'public, max-age=15552000, immutable',
                'X-Content-Type-Options': 'nosniff',
                [ROUTE_HEADER]: '1',
            },
        })
        if (deps.cache) {
            const put = deps.cache.put(cacheKey, response.clone()).catch(() => {})
            deps.later?.(put)
        }
        return response
    }

    /**
     * The apps' fallback route: one TMDB call on their behalf, allowlisted, with the server's key,
     * kept at the edge. Every answer is marked ([ROUTE_HEADER]); TMDB's refusal of the server's key
     * is this server's trouble, not the app's key, so it is a 503 and never a 401.
     */
    async function raw(request: Request, url: URL, env: Env): Promise<Response> {
        if (request.method !== 'GET') return new Response('Method not allowed', { status: 405, headers: { Allow: 'GET' } })
        const path = url.pathname.slice('/tmdb/raw/3/'.length)
        if (!RAW_PATHS.some((p) => p.test(path))) return new Response('Not found', { status: 404 })
        if (url.search.length > MAX_RAW_QUERY) return new Response('Query too long', { status: 414 })
        // The allowlisted parameters, sorted so the same call is kept once; a bad value is refused, an unknown name left out.
        const params = new URLSearchParams()
        for (const [name, value] of [...url.searchParams].sort(([a], [b]) => (a < b ? -1 : a > b ? 1 : 0))) {
            const check = RAW_PARAMS[name]
            if (!check || params.has(name)) continue
            if (!check(value)) return new Response('Bad request', { status: 400 })
            params.set(name, value)
        }
        if (path.startsWith('search/') && !params.has('query')) return new Response('Bad request', { status: 400 })
        // find: an IMDb id with imdb_id, a TVDB number with tvdb_id (TmdbApi.findByImdb, findByTvdb).
        if (path.startsWith('find/') && params.get('external_source') !== (path.startsWith('find/tt') ? 'imdb_id' : 'tvdb_id')) {
            return new Response('Bad request', { status: 400 })
        }
        const flooded = held(appAsksLimit, request)
        if (flooded) return flooded
        const cacheKey = new Request(`${url.origin}/tmdb/raw/3/${path}?v=1&${params}`)
        const kept = await deps.cache?.match(cacheKey).catch(() => undefined)
        if (kept) return kept
        const key = env.TMDB_API_KEY?.trim()
        if (!key) return routeJson({ error: 'no key' }, 503, { 'Retry-After': '300' })
        if (now() < pausedUntil) return routeJson({ error: 'throttled' }, 429, { 'Retry-After': String(Math.max(1, Math.ceil((pausedUntil - now()) / 1000))) })
        if (refusedAt && now() - refusedAt < REFUSED_RETRY) return routeJson({ error: 'unavailable' }, 503, { 'Retry-After': '3600' })
        const over = held(rawLimit, request)
        if (over) return over
        const bearer = key.length > 40
        const query = params.toString()
        const address = `${API}/${path}?${query}${bearer ? '' : `${query ? '&' : ''}api_key=${encodeURIComponent(key)}`}`
        const headers: Record<string, string> = { Accept: 'application/json', 'User-Agent': 'TMPlayer-route' }
        if (bearer) headers.Authorization = `Bearer ${key}`
        let upstream: Response | null = null
        for (let attempt = 0; attempt < 2 && (upstream === null || upstream.status >= 500); attempt++) {
            if (attempt > 0) await sleep(RETRY)
            upstream = await deps.fetch(new Request(address, { headers })).catch(() => null)
        }
        if (upstream === null) return routeJson({ error: 'unavailable' }, 503, { 'Retry-After': '30' })
        if (upstream.status === 429) {
            const seconds = Number(upstream.headers.get('retry-after'))
            const waitMs = seconds > 0 ? Math.min(600, Math.max(1, seconds)) * 1000 : DEFAULT_WAIT
            pausedUntil = now() + waitMs
            return routeJson({ error: 'throttled' }, 429, { 'Retry-After': String(waitMs / 1000) })
        }
        if (upstream.status === 401 || upstream.status === 403) {
            refusedAt = now()
            return routeJson({ error: 'unavailable' }, 503, { 'Retry-After': '3600' })
        }
        if (upstream.status !== 200 && upstream.status !== 404) return routeJson({ error: 'unavailable' }, 503, { 'Retry-After': '30' })
        const declared = Number(upstream.headers.get('content-length'))
        if (declared > MAX_RAW_BYTES) return routeJson({ error: 'unavailable' }, 503, { 'Retry-After': '30' })
        const body = await upstream.text().catch(() => null)
        // Only TMDB's own JSON is passed on and kept: an empty, cut or oversized body is not.
        let parsed = false
        if (body !== null && body.length <= MAX_RAW_BYTES) {
            try {
                const value: unknown = JSON.parse(body)
                parsed = value !== null && typeof value === 'object'
            } catch {
                parsed = false
            }
        }
        if (!parsed) return routeJson({ error: 'unavailable' }, 503, { 'Retry-After': '30' })
        const response = new Response(body, {
            status: upstream.status,
            headers: { 'Content-Type': 'application/json', 'Cache-Control': `public, max-age=${rawTtl(path, upstream.status)}`, [ROUTE_HEADER]: '1' },
        })
        if (deps.cache) {
            const put = deps.cache.put(cacheKey, response.clone()).catch(() => {})
            deps.later?.(put)
        }
        return response
    }

    return async function handle(request: Request, env: Env): Promise<Response> {
        const url = new URL(request.url)
        // The key's quota is the apps' to spend: another site's page may not use this proxy.
        if (foreignPage(request, url)) return new Response('Forbidden', { status: 403, headers: { 'Cache-Control': 'no-store' } })
        // The apps' route has its own rules (GET only).
        if (url.pathname.startsWith('/tmdb/raw/3/')) return raw(request, url, env)
        // So are the apps' TVmaze and AniList calls (AniList's is a POST).
        const metaAnswer = meta.route(request, url)
        if (metaAnswer) return metaAnswer
        if (url.pathname === '/tmdb/resolve') return resolver.route(request, url, env)
        if (request.method !== 'GET' && request.method !== 'HEAD') return new Response('Method not allowed', { status: 405, headers: { Allow: 'GET, HEAD' } })
        if (url.pathname === '/tmdb/poster') return poster(request, url, env)
        if (url.pathname === '/tmdb/search') return search(request, url, env)
        if (url.pathname === '/tmdb/extras') return details(request, url, env)
        if (url.pathname === '/tmdb/fanart') {
            return fanart.route(
                request,
                url,
                env,
                (req) => fanartLimit.take(clientOf(req), now()),
                (tid) => resolveShowTvdb(url.origin, env.TMDB_API_KEY?.trim() || null, tid),
            )
        }
        if (url.pathname === '/tmdb/season') return seasonAnswer(request, url, env)
        if (url.pathname === '/tmdb/anime') return anime(request, url, env)
        if (url.pathname === '/tmdb/skip') return skip(request, url)
        if (url.pathname.startsWith('/tmdb/omdb/')) return omdb(url, url.pathname.slice('/tmdb/omdb/'.length), env, () => omdbLimit.take(clientOf(request), now()))
        if (url.pathname.startsWith('/tmdb/img/')) return image(request, url)
        return new Response('Not found', { status: 404 })
    }
}
