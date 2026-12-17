// GET /tmdb/omdb/<imdb id>: OMDb's scores for one title, asked with the server's own key so no key
// ships in an app. Order: the edge cache (this data centre), then KV (worldwide), then OMDb, and a
// fresh answer is written back to both. Without the KV binding (a preview deploy) the edge cache
// works alone. When OMDb says the day's requests are spent, a flag lasts until 00:00 UTC and every
// miss answers 429 with Retry-After, so nothing more is asked of OMDb that day.

const DAY = 24 * 60 * 60
/** Scores are kept as long as the apps keep them; an unknown title for a week; errors never. */
export const OMDB_FOUND_TTL = 30 * DAY
export const OMDB_MISS_TTL = 7 * DAY
const MAX_BODY = 64 * 1024
const MAX_RATINGS = 10
const MAX_FIELD = 64
/** KV refuses an expiry under 60 seconds. */
const KV_MIN_TTL = 60
/** An answer filled into the edge cache from KV stays there a day, so a data centre looks at KV again. */
const EDGE_FROM_KV_TTL = DAY
const ID = /^tt\d{7,10}$/

export interface OmdbKv {
    get(key: string): Promise<string | null>
    put(key: string, value: string, options?: { expirationTtl?: number }): Promise<void>
}

export interface OmdbEnv {
    OMDB_API_KEY?: string
    OMDB_CACHE?: OmdbKv
}

export interface OmdbDeps {
    fetch: (request: Request) => Promise<Response>
    cache?: { match(request: Request): Promise<Response | undefined>; put(request: Request, response: Response): Promise<void> }
    now: () => number
    later?: (work: Promise<unknown>) => void
}

/** What OmdbApi.read uses, and nothing else. */
export interface OmdbScores {
    Response: 'True' | 'False'
    Error?: string
    imdbRating?: string
    imdbVotes?: string
    Metascore?: string
    /** IMDb's poster address; the app keeps it only from an allowed image host. */
    Poster?: string
    Ratings?: { Source: string; Value: string }[]
}

export type OmdbVerdict =
    | { kind: 'scores'; body: OmdbScores }
    | { kind: 'unknown'; body: OmdbScores }
    | { kind: 'spent' }
    | { kind: 'refused' }
    | { kind: 'broken' }

const text = (v: unknown): string | undefined => (typeof v === 'string' && v.length <= MAX_FIELD ? v : undefined)

/** Reads OMDb's body into a verdict. Garbage of any shape is `broken`, never a throw. */
export function readOmdb(raw: unknown): OmdbVerdict {
    if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) return { kind: 'broken' }
    const o = raw as Record<string, unknown>
    if (o.Response === 'True') {
        const body: OmdbScores = { Response: 'True' }
        for (const k of ['imdbRating', 'imdbVotes', 'Metascore'] as const) {
            const v = text(o[k])
            if (v !== undefined) body[k] = v
        }
        if (typeof o.Poster === 'string' && o.Poster.length <= 400 && o.Poster.startsWith('https://m.media-amazon.com/')) body.Poster = o.Poster
        if (Array.isArray(o.Ratings)) {
            const ratings: { Source: string; Value: string }[] = []
            for (const r of o.Ratings.slice(0, MAX_RATINGS)) {
                const row = typeof r === 'object' && r !== null ? (r as Record<string, unknown>) : null
                const source = text(row?.Source)
                const value = text(row?.Value)
                if (source !== undefined && value !== undefined) ratings.push({ Source: source, Value: value })
            }
            body.Ratings = ratings
        }
        return { kind: 'scores', body }
    }
    if (o.Response !== 'False' || typeof o.Error !== 'string') return { kind: 'broken' }
    const why = o.Error.toLowerCase()
    if (why.includes('request limit reached')) return { kind: 'spent' }
    if (why.includes('api key')) return { kind: 'refused' }
    if (why.includes('incorrect imdb id') || why.includes('not found')) return { kind: 'unknown', body: { Response: 'False', Error: o.Error.slice(0, MAX_FIELD) } }
    return { kind: 'broken' }
}

export const validOmdbId = (id: string): boolean => ID.test(id)

const day = (ms: number) => new Date(ms).toISOString().slice(0, 10)
/** Whole seconds to the next 00:00 UTC, at least 1. */
export const untilMidnightUtc = (ms: number): number => Math.max(1, Math.ceil((Date.parse(`${day(ms)}T00:00:00Z`) + DAY * 1000 - ms) / 1000))

/** The body as text, or null when it is longer than [max]: the stream is cancelled past the cap. */
async function readCapped(response: Response, max: number): Promise<string | null> {
    const declared = Number(response.headers.get('content-length'))
    if (Number.isFinite(declared) && declared > max) {
        await response.body?.cancel().catch(() => {})
        return null
    }
    if (!response.body) return ''
    const reader = response.body.getReader()
    const decoder = new TextDecoder()
    let out = ''
    let size = 0
    for (;;) {
        const { done, value } = await reader.read()
        if (done) break
        size += value.byteLength
        if (size > max) {
            await reader.cancel().catch(() => {})
            return null
        }
        out += decoder.decode(value, { stream: true })
    }
    return out + decoder.decode()
}

const answer = (body: unknown, status: number, headers: Record<string, string> = {}) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } })

const failure = (error: string, status: number, headers: Record<string, string> = {}) => answer({ error }, status, { 'Cache-Control': 'no-store', ...headers })

export function createOmdb(deps: OmdbDeps) {
    let refusedLogged = false

    const scoresResponse = (body: OmdbScores, ttl: number, how: 'hit' | 'miss') =>
        answer(body, 200, { 'Cache-Control': `public, max-age=3600, s-maxage=${ttl}`, 'X-Poster-Cache': how })

    async function spentToday(env: OmdbEnv, origin: string): Promise<boolean> {
        const flag = `spent:${day(deps.now())}`
        if (env.OMDB_CACHE) return (await env.OMDB_CACHE.get(flag).catch(() => null)) !== null
        // No KV: the edge cache holds the flag for this data centre.
        return (await deps.cache?.match(new Request(`${origin}/tmdb/omdb-${flag}`)).catch(() => undefined)) !== undefined
    }

    async function markSpent(env: OmdbEnv, origin: string): Promise<void> {
        const left = untilMidnightUtc(deps.now())
        const flag = `spent:${day(deps.now())}`
        if (env.OMDB_CACHE) await env.OMDB_CACHE.put(flag, '1', { expirationTtl: Math.max(KV_MIN_TTL, left) }).catch(() => {})
        else if (deps.cache) await deps.cache.put(new Request(`${origin}/tmdb/omdb-${flag}`), answer({ spent: true }, 200, { 'Cache-Control': `public, s-maxage=${left}` })).catch(() => {})
    }

    const spentResponse = () => failure('daily limit reached', 429, { 'Retry-After': String(untilMidnightUtc(deps.now())) })

    function keep(cacheKey: Request, env: OmdbEnv, id: string, body: OmdbScores, ttl: number): void {
        const work: Promise<unknown>[] = []
        if (deps.cache) work.push(deps.cache.put(cacheKey, scoresResponse(body, ttl, 'hit')).catch(() => {}))
        if (env.OMDB_CACHE) work.push(env.OMDB_CACHE.put(`omdb:${id}`, JSON.stringify(body), { expirationTtl: Math.max(KV_MIN_TTL, ttl) }).catch(() => {}))
        if (work.length) deps.later?.(Promise.all(work))
    }

    return async function omdb(url: URL, id: string, env: OmdbEnv): Promise<Response> {
        if (!validOmdbId(id)) return answer({ error: 'bad request' }, 400, { 'Cache-Control': 'no-store' })
        const cacheKey = new Request(`${url.origin}/tmdb/omdb/${id}`)
        const kept = await deps.cache?.match(cacheKey).catch(() => undefined)
        if (kept) {
            const headers = new Headers(kept.headers)
            headers.set('X-Poster-Cache', 'hit')
            return new Response(kept.body, { status: kept.status, headers })
        }
        const stored = await env.OMDB_CACHE?.get(`omdb:${id}`).catch(() => null)
        if (stored) {
            let verdict: OmdbVerdict = { kind: 'broken' }
            try {
                verdict = readOmdb(JSON.parse(stored))
            } catch {}
            if (verdict.kind === 'scores' || verdict.kind === 'unknown') {
                const ttl = verdict.kind === 'scores' ? OMDB_FOUND_TTL : OMDB_MISS_TTL
                if (deps.cache) deps.later?.(deps.cache.put(cacheKey, scoresResponse(verdict.body, Math.min(ttl, EDGE_FROM_KV_TTL), 'hit')).catch(() => {}))
                return scoresResponse(verdict.body, ttl, 'hit')
            }
        }
        const key = env.OMDB_API_KEY
        if (!key) return failure('not configured', 503, { 'Retry-After': '3600' })
        if (await spentToday(env, url.origin)) return spentResponse()

        let verdict: OmdbVerdict
        try {
            const response = await deps.fetch(new Request(`https://www.omdbapi.com/?i=${id}&apikey=${encodeURIComponent(key)}`, { headers: { Accept: 'application/json', 'User-Agent': 'TMPlayer-web-proxy' } }))
            const body = await readCapped(response, MAX_BODY)
            if (body === null) return failure('bad upstream', 502)
            let parsed: unknown = null
            try {
                parsed = JSON.parse(body)
            } catch {}
            verdict = readOmdb(parsed)
            // A 5xx with no readable OMDb verdict is a failure of theirs, never kept.
            if (verdict.kind === 'broken' || (response.status >= 500 && verdict.kind !== 'spent' && verdict.kind !== 'refused')) return failure('bad upstream', 502)
        } catch {
            return failure('upstream unreachable', 502)
        }

        switch (verdict.kind) {
            case 'spent':
                await markSpent(env, url.origin)
                return spentResponse()
            case 'refused':
                if (!refusedLogged) {
                    refusedLogged = true
                    console.warn('OMDb refused the key')
                }
                return failure('not configured', 503, { 'Retry-After': '3600' })
            case 'scores':
                keep(cacheKey, env, id, verdict.body, OMDB_FOUND_TTL)
                return scoresResponse(verdict.body, OMDB_FOUND_TTL, 'miss')
            case 'unknown':
                keep(cacheKey, env, id, verdict.body, OMDB_MISS_TTL)
                return scoresResponse(verdict.body, OMDB_MISS_TTL, 'miss')
            default:
                return failure('bad upstream', 502)
        }
    }
}
