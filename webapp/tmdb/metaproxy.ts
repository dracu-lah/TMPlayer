// The apps' TVmaze and AniList lookups (core MetaProxy.kt), answered from the edge cache
// (caches.default, per data centre, free) so a title many viewers open costs those APIs one call.
// Pictures are not carried. No KV: the free plan writes 1,000 keys a day. Jikan is not carried
// either: its limit is per address (3 a second, 60 a minute), which Cloudflare's shared addresses
// would spend for everyone, and an anime's episode pages are rarely asked twice in one data centre.
//
//   GET  /tmdb/tvmaze/<path>   singlesearch/shows?q=, shows/<id>, shows/<id>/episodes,
//                              shows/<id>/episodebynumber?season=&number=
//   POST /tmdb/anilist         one of the three GraphQL queries AniListApi sends, kept by a hash
//                              of the body rebuilt from its checked parts
//
// Never an open proxy: only the calls the apps make, with the parameters they send; anything else
// is a 400 (never a 404, which is upstream's "no such title" and the apps keep it). Upstream's 200
// and 404 are passed on as they came (JSON only) and kept; its 429 pauses that service in this
// isolate and is passed on as a 429, kept never; anything else is a 502, kept never. This server's
// own allowance or pace answers 503 with X-Meta-Proxy: busy, so the app goes direct for that call
// alone. Every answer carries the route's mark, so the apps can tell it from a page something put
// in the way. The apps call the API directly whenever this answers anything but a marked 200 or 404.

const DAY = 24 * 60 * 60
const HOUR = 60 * 60

export type Service = 'tvmaze' | 'anilist'

const UPSTREAM: Record<Service, string> = {
    tvmaze: 'https://api.tvmaze.com',
    anilist: 'https://graphql.anilist.co',
}

/** AniListApi's queries (core MetaApis.kt), word for word; metaproxy.test.ts reads them from the Kotlin. */
export const ANILIST_SEARCH =
    'query ($search: String) { Page(perPage: 5) { media(search: $search, type: ANIME, isAdult: false) { ' +
    'id format seasonYear startDate { year month day } title { romaji english native } synonyms ' +
    'description(asHtml: false) coverImage { large } bannerImage genres } } }'
/** The same search as apps before the release day send it, and as apps before the Genre chip do. */
export const ANILIST_SEARCH_NO_DAY = ANILIST_SEARCH.replace('startDate { year month day }', 'startDate { year }')
const ANILIST_SEARCH_NO_GENRES = ANILIST_SEARCH_NO_DAY.replace(' genres } } }', ' } } }')
export const ANILIST_EPISODES =
    'query ($id: Int) { Media(id: $id, type: ANIME) { idMal episodes nextAiringEpisode { episode airingAt } ' +
    'startDate { year month day } streamingEpisodes { title thumbnail } } }'
export const ANILIST_EXTRAS =
    'query ($id: Int) { Media(id: $id, type: ANIME) { idMal genres averageScore duration trailer { id site } ' +
    'characters(sort: [ROLE, RELEVANCE], perPage: 10) { edges { node { name { full } image { medium } } ' +
    'voiceActors(language: JAPANESE) { name { full } } } } ' +
    'recommendations(perPage: 20, sort: RATING_DESC) { nodes { mediaRecommendation { id format isAdult title { romaji english } } } } } }'

/** How long the edge keeps a 200 of each call, in seconds; a 404 is kept a day. */
export const META_TTL = {
    search: DAY,
    /** A show with its next episode and seasons: a running show changes week to week. */
    show: DAY,
    episodes: 3 * DAY,
    episode: 7 * DAY,
    anilistExtras: 7 * DAY,
    /** The next episode to air and its time. */
    anilistEpisodes: 6 * HOUR,
    missing: DAY,
} as const

/** How long upstream gets to answer; the app's own read wait (MetaProxy.READ_MS) is 5 s. */
export const UPSTREAM_TIMEOUT_MS = 4_000
/** Marks a refusal of this server's own (allowance, pace), so the app goes direct for that call only (MetaProxy.BUSY_HEADER). */
export const BUSY_HEADER = 'X-Meta-Proxy'

/** A name longer than any the apps search for (MetaQuery cleans titles well under this). */
const MAX_SEARCH = 200
/** An AniList body bigger than any the apps send (the longest query is about 500 characters). */
export const MAX_ANILIST_BODY = 4 * 1024
/** A query string longer than any the apps make. */
const MAX_QUERY = 1_024
/** An answer bigger than any the apps ask for (a long show's episode list is about 1 MB). */
export const MAX_META_BYTES = 4 * 1024 * 1024
const ID = /^[1-9]\d{0,8}$/
const EMBEDS = new Set(['cast', 'seasons', 'nextepisode'])
/** The pause after an upstream 429 without Retry-After: TvMazeApi and AniListApi's DEFAULT_WAIT_MS. */
const DEFAULT_WAIT_S: Record<Service, number> = { tvmaze: 10, anilist: 60 }
/**
 * Upstream calls one isolate makes, per service: [capacity] at once, back at [perSecond]. Under the
 * published limits (TVmaze 20 in 10 s, AniList 30 to 90 a
 * minute), since every isolate shares Cloudflare's addresses. Above it the viewer asks directly.
 */
export const UPSTREAM_PACE: Record<Service, { capacity: number; perSecond: number }> = {
    tvmaze: { capacity: 10, perSecond: 1.5 },
    anilist: { capacity: 5, perSecond: 0.5 },
}

/** One checked call: where it goes, the cache key's tail, and how long a 200 is kept. */
export interface MetaCall {
    service: Service
    address: string
    key: string
    ttl: number
    body?: string
}

type Checked = MetaCall | { refused: string }

const refuse = (why: string): Checked => ({ refused: why })

/** The parameters of [search], each name at most once and only those in [allowed]; null when any other is there. */
function only(search: URLSearchParams, allowed: string[]): Map<string, string> | null {
    const seen = new Map<string, string>()
    for (const [name, value] of search) {
        if (!allowed.includes(name) || seen.has(name)) return null
        seen.set(name, value)
    }
    return seen
}

/** A TVmaze call the apps make (TvMazeApi), or why it is refused. */
export function tvmazeCall(path: string, search: URLSearchParams): Checked {
    const base = UPSTREAM.tvmaze
    if (path === 'singlesearch/shows') {
        const p = only(search, ['q', 'embed'])
        const q = p?.get('q')
        if (q === undefined || q.trim() === '' || q.length > MAX_SEARCH) return refuse('bad search')
        const embed = p?.get('embed')
        if (embed !== undefined && embed !== 'akas') return refuse('bad search')
        const query = new URLSearchParams(embed === undefined ? { q } : { q, embed }).toString()
        return { service: 'tvmaze', address: `${base}/${path}?${query}`, key: `${path}?${query}`, ttl: META_TTL.search }
    }
    const show = /^shows\/(\d+)(\/episodes|\/episodebynumber)?$/.exec(path)
    if (!show || !ID.test(show[1])) return refuse('unknown path')
    if (show[2] === '/episodes') {
        if ([...search].length > 0) return refuse('bad parameters')
        return { service: 'tvmaze', address: `${base}/${path}`, key: path, ttl: META_TTL.episodes }
    }
    if (show[2] === '/episodebynumber') {
        const p = only(search, ['season', 'number'])
        const season = p?.get('season') ?? ''
        const number = p?.get('number') ?? ''
        if (!/^[1-9]\d{0,3}$/.test(season) || !/^[1-9]\d{0,4}$/.test(number)) return refuse('bad parameters')
        const query = `season=${season}&number=${number}`
        return { service: 'tvmaze', address: `${base}/${path}?${query}`, key: `${path}?${query}`, ttl: META_TTL.episode }
    }
    const embeds: string[] = []
    for (const [name, value] of search) {
        if (name !== 'embed[]' || !EMBEDS.has(value) || embeds.includes(value)) return refuse('bad parameters')
        embeds.push(value)
    }
    const query = embeds.sort().map((e) => `embed%5B%5D=${e}`).join('&')
    const tail = query ? `${path}?${query}` : path
    return { service: 'tvmaze', address: `${base}/${tail}`, key: tail, ttl: META_TTL.show }
}

async function sha256(text: string): Promise<string> {
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text))
    return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('')
}

/** An AniList body the apps send (AniListApi), rebuilt from its checked parts, or why it is refused. */
export async function anilistCall(raw: string): Promise<Checked> {
    let parsed: unknown
    try {
        parsed = JSON.parse(raw)
    } catch {
        return refuse('not json')
    }
    if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) return refuse('not an object')
    const o = parsed as Record<string, unknown>
    if (Object.keys(o).some((k) => k !== 'query' && k !== 'variables')) return refuse('unknown field')
    const vars = o.variables
    if (typeof vars !== 'object' || vars === null || Array.isArray(vars)) return refuse('bad variables')
    const v = vars as Record<string, unknown>
    let variables: Record<string, string | number>
    let ttl: number
    if (o.query === ANILIST_SEARCH || o.query === ANILIST_SEARCH_NO_DAY || o.query === ANILIST_SEARCH_NO_GENRES) {
        const search = v.search
        if (Object.keys(v).length !== 1 || typeof search !== 'string' || search.trim() === '' || search.length > MAX_SEARCH) return refuse('bad variables')
        variables = { search }
        ttl = META_TTL.search
    } else if (o.query === ANILIST_EPISODES || o.query === ANILIST_EXTRAS) {
        const id = v.id
        if (Object.keys(v).length !== 1 || typeof id !== 'number' || !Number.isInteger(id) || id < 1 || id > 999_999_999) return refuse('bad variables')
        variables = { id }
        ttl = o.query === ANILIST_EPISODES ? META_TTL.anilistEpisodes : META_TTL.anilistExtras
    } else {
        return refuse('unknown query')
    }
    const body = JSON.stringify({ query: o.query, variables })
    return { service: 'anilist', address: UPSTREAM.anilist, key: await sha256(body), ttl, body }
}

export interface MetaDeps {
    fetch: (request: Request) => Promise<Response>
    cache?: { match(request: Request): Promise<Response | undefined>; put(request: Request, response: Response): Promise<void> }
    now: () => number
    later?: (work: Promise<unknown>) => void
    /** The route's mark (handler.ts ROUTE_HEADER). */
    mark: string
    /** The asking address's allowance: 0 when it may go on, else the seconds to wait. */
    allow: (request: Request) => number
}

/** A token bucket per service, shared by every client of this isolate. */
function upstreamPace(): (service: Service, nowMs: number) => boolean {
    const buckets = new Map<Service, { tokens: number; at: number }>()
    return (service, nowMs) => {
        const { capacity, perSecond } = UPSTREAM_PACE[service]
        const b = buckets.get(service) ?? { tokens: capacity, at: nowMs }
        b.tokens = Math.min(capacity, b.tokens + (Math.max(0, nowMs - b.at) / 1000) * perSecond)
        b.at = nowMs
        buckets.set(service, b)
        if (b.tokens < 1) return false
        b.tokens -= 1
        return true
    }
}

/** The handler for the three routes; `route` answers null for any other path. */
export function createMetaProxy(deps: MetaDeps) {
    const pausedUntil: Record<Service, number> = { tvmaze: 0, anilist: 0 }
    const pace = upstreamPace()
    const answer = (body: unknown, status: number, headers: Record<string, string> = {}) =>
        new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store', [deps.mark]: '1', ...headers } })
    const unavailable = () => answer({ error: 'unavailable' }, 502)
    const retryAfter = (seconds: number) => String(Math.max(1, Math.ceil(seconds)))
    /** Upstream throttled this service: the app skips the route for that service a while. */
    const throttled = (seconds: number) => answer({ error: 'throttled' }, 429, { 'Retry-After': retryAfter(seconds) })
    /** This server's own allowance or pace said no: the app asks upstream for this call only. */
    const busy = (seconds: number) => answer({ error: 'busy' }, 503, { 'Retry-After': retryAfter(seconds), [BUSY_HEADER]: 'busy' })

    async function check(request: Request, url: URL): Promise<Checked> {
        if (url.pathname === '/tmdb/anilist') {
            if (url.search) return refuse('no query string')
            if (Number(request.headers.get('content-length')) > MAX_ANILIST_BODY) return refuse('too big')
            const raw = await request.text().catch(() => null)
            if (raw === null || raw.length > MAX_ANILIST_BODY) return refuse('too big')
            return anilistCall(raw)
        }
        if (url.search.length > MAX_QUERY) return refuse('query too long')
        return tvmazeCall(url.pathname.slice('/tmdb/tvmaze/'.length), url.searchParams)
    }

    async function ask(call: MetaCall): Promise<Response> {
        const headers: Record<string, string> = { Accept: 'application/json', 'User-Agent': 'TMPlayer-proxy (+https://tmplayer.org)' }
        if (call.body !== undefined) headers['Content-Type'] = 'application/json'
        const method = call.body === undefined ? 'GET' : 'POST'
        const upstream = await deps
            .fetch(new Request(call.address, { method, headers, body: call.body, signal: AbortSignal.timeout(UPSTREAM_TIMEOUT_MS) }))
            .catch(() => null)
        if (upstream === null) return unavailable()
        if (upstream.status === 429) {
            const said = Number(upstream.headers.get('retry-after'))
            const seconds = Math.min(600, Math.max(1, said > 0 ? said : DEFAULT_WAIT_S[call.service]))
            pausedUntil[call.service] = deps.now() + seconds * 1000
            return throttled(seconds)
        }
        if (upstream.status !== 200 && upstream.status !== 404) return unavailable()
        if (Number(upstream.headers.get('content-length')) > MAX_META_BYTES) return unavailable()
        const body = await upstream.text().catch(() => null)
        if (body === null || body.length > MAX_META_BYTES) return unavailable()
        let value: unknown = null
        try {
            value = JSON.parse(body)
        } catch {
            // garbage: value stays null
        }
        if (value === null || typeof value !== 'object') {
            // A 404's body is never read by the apps; only a 200's must be upstream's JSON.
            if (upstream.status === 200) return unavailable()
            return answer({}, 404, { 'Cache-Control': `public, max-age=${META_TTL.missing}` })
        }
        // AniList can answer 200 with `errors` beside part of the data: passed on, never kept.
        const partial = call.service === 'anilist' && Array.isArray((value as Record<string, unknown>).errors)
        const ttl = upstream.status === 404 ? META_TTL.missing : call.ttl
        return new Response(body, {
            status: upstream.status,
            headers: { 'Content-Type': 'application/json', 'Cache-Control': partial ? 'no-store' : `public, max-age=${ttl}`, [deps.mark]: '1' },
        })
    }

    async function serve(request: Request, url: URL): Promise<Response> {
        const wanted = url.pathname === '/tmdb/anilist' ? 'POST' : 'GET'
        if (request.method !== wanted) return answer({ error: 'method not allowed' }, 405, { Allow: wanted })
        const call = await check(request, url)
        if ('refused' in call) return answer({ error: 'bad request' }, 400)
        const wait = deps.allow(request)
        if (wait > 0) return busy(wait)
        const cacheKey = new Request(`${url.origin}/tmdb/meta-cache/v1/${call.service}/${call.key}`)
        const kept = await deps.cache?.match(cacheKey).catch(() => undefined)
        if (kept) {
            const headers = new Headers(kept.headers)
            headers.set('X-Poster-Cache', 'hit')
            return new Response(kept.body, { status: kept.status, headers })
        }
        const now = deps.now()
        if (now < pausedUntil[call.service]) return throttled((pausedUntil[call.service] - now) / 1000)
        if (!pace(call.service, now)) return busy(1)
        const response = await ask(call)
        if (deps.cache && response.headers.get('Cache-Control')?.startsWith('public')) {
            const put = deps.cache.put(cacheKey, response.clone()).catch(() => {})
            deps.later?.(put)
        }
        return response
    }

    return {
        /** The answer for a meta route, or null when [url] is not one. */
        route(request: Request, url: URL): Promise<Response> | null {
            const p = url.pathname
            if (p === '/tmdb/anilist' || p.startsWith('/tmdb/tvmaze/')) return serve(request, url)
            return null
        },
    }
}
