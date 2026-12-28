// GET /tmdb/omdb/<imdb id>: OMDb's scores for one title, asked with the server's own key so no key
// ships in an app. Order: the edge cache (this data centre), then D1 (worldwide, the RESOLVE_DB
// database), then OMDb, and a fresh answer is written back to both. KV is not used: its free tier
// allows 1,000 writes a day, which one busy day of new titles exceeded. Without the D1 binding (a
// preview deploy) the edge cache works alone. When OMDb says the day's requests are spent, a flag
// lasts until 00:00 UTC in the edge cache and every miss answers 429 with Retry-After, so nothing
// more is asked of OMDb that day.

const DAY = 24 * 60 * 60
/** Scores are kept as long as the apps keep them; an unknown title for a week; errors never. */
export const OMDB_FOUND_TTL = 30 * DAY
export const OMDB_MISS_TTL = 7 * DAY
const MAX_BODY = 64 * 1024
const MAX_RATINGS = 10
const MAX_FIELD = 64
/** An answer filled into the edge cache from D1 stays there a day, so a data centre looks at D1 again. */
const EDGE_FROM_DB_TTL = DAY
const SCHEMA_DDL = 'CREATE TABLE IF NOT EXISTS omdb_cache (id TEXT PRIMARY KEY, json TEXT NOT NULL, expires_at INTEGER NOT NULL)'
const ID = /^tt\d{7,10}$/

/** The slice of a D1 database this file uses. */
export interface OmdbD1 {
    prepare(query: string): {
        bind(...values: unknown[]): {
            first<T = unknown>(): Promise<T | null>
            run(): Promise<unknown>
        }
        run(): Promise<unknown>
    }
}

export interface OmdbEnv {
    OMDB_API_KEY?: string
    RESOLVE_DB?: OmdbD1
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

    const spentRequest = (origin: string) => new Request(`${origin}/tmdb/omdb-spent:${day(deps.now())}`)

    // The flag lives in the edge cache only (no KV, no D1 write): it is one write per data centre per day.
    async function spentToday(origin: string): Promise<boolean> {
        return (await deps.cache?.match(spentRequest(origin)).catch(() => undefined)) !== undefined
    }

    async function markSpent(origin: string): Promise<void> {
        const left = untilMidnightUtc(deps.now())
        if (deps.cache) await deps.cache.put(spentRequest(origin), answer({ spent: true }, 200, { 'Cache-Control': `public, s-maxage=${left}` })).catch(() => {})
    }

    const spentResponse = () => failure('daily limit reached', 429, { 'Retry-After': String(untilMidnightUtc(deps.now())) })

    const schemaReady = new WeakMap<OmdbD1, Promise<boolean>>()
    function ensureSchema(db: OmdbD1): Promise<boolean> {
        let p = schemaReady.get(db)
        if (!p) {
            p = db
                .prepare(SCHEMA_DDL)
                .run()
                .then(
                    () => true,
                    () => {
                        schemaReady.delete(db)
                        return false
                    },
                )
            schemaReady.set(db, p)
        }
        return p
    }

    async function readStored(db: OmdbD1, id: string): Promise<string | null> {
        try {
            if (!(await ensureSchema(db))) return null
            const row = await db.prepare('SELECT json FROM omdb_cache WHERE id = ? AND expires_at > ?').bind(id, Math.floor(deps.now() / 1000)).first<{ json: string }>()
            return typeof row?.json === 'string' ? row.json : null
        } catch {
            return null
        }
    }

    async function writeStored(db: OmdbD1, id: string, body: OmdbScores, ttl: number): Promise<void> {
        try {
            if (!(await ensureSchema(db))) return
            await db
                .prepare('INSERT OR REPLACE INTO omdb_cache (id, json, expires_at) VALUES (?, ?, ?)')
                .bind(id, JSON.stringify(body), Math.floor(deps.now() / 1000) + ttl)
                .run()
        } catch {}
    }

    function keep(cacheKey: Request, env: OmdbEnv, id: string, body: OmdbScores, ttl: number): void {
        const work: Promise<unknown>[] = []
        if (deps.cache) work.push(deps.cache.put(cacheKey, scoresResponse(body, ttl, 'hit')).catch(() => {}))
        if (env.RESOLVE_DB) work.push(writeStored(env.RESOLVE_DB, id, body, ttl))
        if (work.length) deps.later?.(Promise.all(work))
    }

    /** [allow] answers 0 when the caller may spend one of OMDb's requests, else the seconds to wait. */
    return async function omdb(url: URL, id: string, env: OmdbEnv, allow: () => number = () => 0): Promise<Response> {
        if (!validOmdbId(id)) return answer({ error: 'bad request' }, 400, { 'Cache-Control': 'no-store' })
        const cacheKey = new Request(`${url.origin}/tmdb/omdb/${id}`)
        const kept = await deps.cache?.match(cacheKey).catch(() => undefined)
        if (kept) {
            const headers = new Headers(kept.headers)
            headers.set('X-Poster-Cache', 'hit')
            return new Response(kept.body, { status: kept.status, headers })
        }
        const stored = env.RESOLVE_DB ? await readStored(env.RESOLVE_DB, id) : null
        if (stored) {
            let verdict: OmdbVerdict = { kind: 'broken' }
            try {
                verdict = readOmdb(JSON.parse(stored))
            } catch {}
            if (verdict.kind === 'scores' || verdict.kind === 'unknown') {
                const ttl = verdict.kind === 'scores' ? OMDB_FOUND_TTL : OMDB_MISS_TTL
                if (deps.cache) deps.later?.(deps.cache.put(cacheKey, scoresResponse(verdict.body, Math.min(ttl, EDGE_FROM_DB_TTL), 'hit')).catch(() => {}))
                return scoresResponse(verdict.body, ttl, 'hit')
            }
        }
        const key = env.OMDB_API_KEY
        if (!key) return failure('not configured', 503, { 'Retry-After': '3600' })
        if (await spentToday(url.origin)) return spentResponse()
        // 503, not 429: released apps read a 429 from this route as the whole day being spent.
        const wait = allow()
        if (wait > 0) return failure('too many requests', 503, { 'Retry-After': String(wait) })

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
                await markSpent(url.origin)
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
