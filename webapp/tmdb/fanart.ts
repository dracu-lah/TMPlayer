// fanart.tv v3 clearlogos (`hdmovielogo` -> `movielogo` for movies by TMDB id, `hdtvlogo` -> `clearlogo`
// for shows by TheTVDB id), kept behind `web.tmplayer.org/tmdb` so `FANART_API_KEY` stays server-side
// and every build (including F-Droid) shares the same 30-day Cloudflare edge cache. When `FANART_API_KEY`
// is absent, every caller degrades cleanly without failing `/tmdb/extras` or crashing the apps.

const DAY = 24 * 60 * 60
/** Valid fanart.tv answers (found or absent) stay 30 days at the edge. */
export const FANART_TTL = 30 * DAY
/** Short negative TTL when `FANART_API_KEY` is not yet configured on the Pages project. */
export const FANART_UNCONFIGURED_TTL = 300

export const FANART_API = 'https://webservice.fanart.tv/v3'
export const FANART_ASSETS_HOST = 'assets.fanart.tv'

const MAX_BODY = 256 * 1024
const MAX_ENTRIES = 80
const MIN_LIKES = 3
const DEFAULT_WAIT_MS = 30_000
const REFUSED_WAIT_MS = 3_600_000
const RETRY_MS = 1_000

const NUMERIC_ID = /^\d{1,10}$/
const LANG_PARAM = /^[a-zA-Z]{2,3}(-[a-zA-Z0-9]{2,4})?$/
const TAIL_RE = /^(movies|tv)\/\d{1,10}\/(hdmovielogo|movielogo|hdtvlogo|clearlogo)\/[A-Za-z0-9._-]{1,160}\.png$/i
const NON_LATIN = new Set([
    'hi', 'te', 'ta', 'ml', 'kn', 'bn', 'mr', 'pa', 'gu', 'ur', 'ne', 'si', 'ko', 'ja', 'zh', 'cn', 'th',
    'ru', 'uk', 'bg', 'sr', 'el', 'ar', 'fa', 'he', 'hy', 'ka',
])
const latin = (lang: string) => !NON_LATIN.has(lang)

export interface FanartEnv {
    FANART_API_KEY?: string
}

export interface FanartDeps {
    fetch: (request: Request) => Promise<Response>
    cache?: { match(request: Request): Promise<Response | undefined>; put(request: Request, response: Response): Promise<void> }
    now: () => number
    sleep?: (ms: number) => Promise<void>
    later?: (work: Promise<unknown>) => void
    mark?: string
}

export interface FanartLogoEntry {
    url: string
    lang: string | null
    likes: number
    hd: boolean
}

export type FanartLookup =
    | { kind: 'ok'; url: string | null }
    | { kind: 'unconfigured' }
    | { kind: 'unavailable'; waitS: number }

/** Validates and normalises a `fanart.tv` clearlogo URL on `assets.fanart.tv`, or null for anything else. */
export function cleanFanartAssetUrl(raw: unknown): string | null {
    if (typeof raw !== 'string') return null
    const trimmed = raw.trim()
    if (!trimmed || trimmed.length > 260 || trimmed.includes('..') || trimmed.includes('?') || trimmed.includes('#')) return null
    if (/[\x00-\x1f\x7f]/.test(trimmed)) return null
    const https = /^http:\/\/assets\.fanart\.tv\//i.test(trimmed) ? `https://${trimmed.slice(7)}` : trimmed
    const prefix = 'https://assets.fanart.tv/fanart/'
    if (!https.toLowerCase().startsWith(prefix)) return null
    const tail = https.slice(prefix.length)
    return TAIL_RE.test(tail) ? `${prefix}${tail}` : null
}

/** Turns a validated `assets.fanart.tv` URL into `/fa/<tail>` for `/tmdb/img/w500`, or null. */
export function fanartLogoPath(raw: unknown): string | null {
    const clean = cleanFanartAssetUrl(raw)
    return clean ? `/fa/${clean.slice('https://assets.fanart.tv/fanart/'.length)}` : null
}

/** Resolves a `/fa/<tail>` path back to `https://assets.fanart.tv/fanart/<tail>`, or null. */
export function fanartAddress(tail: string): string | null {
    if (!tail || tail.length > 220 || tail.includes('..') || tail.includes('?') || tail.includes('#')) return null
    if (/[\x00-\x1f\x7f]/.test(tail)) return null
    return TAIL_RE.test(tail) ? `https://assets.fanart.tv/fanart/${tail}` : null
}

function normaliseLang(raw: unknown): string | null {
    if (typeof raw !== 'string') return null
    const clean = raw.trim().toLowerCase()
    if (!clean || clean === '00' || clean === 'xx' || clean === 'null') return null
    return /^[a-z]{2,3}$/.test(clean) ? clean : null
}

function parseLikes(raw: unknown): number {
    const n = typeof raw === 'number' ? raw : typeof raw === 'string' && raw.trim() ? Number(raw.trim()) : 0
    return Number.isFinite(n) && n > 0 ? Math.min(1_000_000, Math.trunc(n)) : 0
}

/** Reads `hdmovielogo` + `movielogo` (film) or `hdtvlogo` + `clearlogo` (show) from a `fanart.tv` v3 JSON object. */
export function readFanartEntries(raw: unknown, film: boolean): FanartLogoEntry[] {
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return []
    const obj = raw as Record<string, unknown>
    const pairs: [unknown, boolean][] = film
        ? [[obj.hdmovielogo, true], [obj.movielogo, false]]
        : [[obj.hdtvlogo, true], [obj.clearlogo, false]]
    const out: FanartLogoEntry[] = []
    for (const [list, hd] of pairs) {
        if (!Array.isArray(list)) continue
        for (const item of list) {
            if (out.length >= MAX_ENTRIES) break
            if (!item || typeof item !== 'object') continue
            const row = item as Record<string, unknown>
            const url = cleanFanartAssetUrl(row.url)
            if (!url) continue
            out.push({ url, lang: normaliseLang(row.lang), likes: parseLikes(row.likes), hd })
        }
    }
    return out
}

/** Picks the best clearlogo URL from `entries` using our 5-tier language ranking, HD before SD, then likes. */
export function pickFromEntries(entries: readonly FanartLogoEntry[], uiLanguage = 'en'): string | null {
    if (!entries.length) return null
    const ui = String(uiLanguage || 'en').split('-')[0].toLowerCase() || 'en'
    const langTier = (lang: string | null): number => {
        if (lang !== null && lang === ui) return 0
        if (lang === 'en') return 1
        if (lang === null) return 2
        return latin(lang) === latin(ui) ? 3 : 4
    }
    const ranked = entries
        .map((e, index) => ({ e, tier: langTier(e.lang), index }))
        .sort(
            (a, b) =>
                a.tier - b.tier ||
                (b.e.hd ? 1 : 0) - (a.e.hd ? 1 : 0) ||
                (b.e.likes >= MIN_LIKES ? 1 : 0) - (a.e.likes >= MIN_LIKES ? 1 : 0) ||
                b.e.likes - a.e.likes ||
                a.index - b.index,
        )
    return ranked[0]?.e.url ?? null
}

/** Pure selector over a `fanart.tv` v3 JSON payload, returning the best validated `https://assets.fanart.tv/...` URL or null. */
export function pickFanartLogo(raw: unknown, film: boolean, uiLanguage = 'en'): string | null {
    return pickFromEntries(readFanartEntries(raw, film), uiLanguage)
}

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

export function createFanart(deps: FanartDeps) {
    const sleep = deps.sleep ?? ((ms: number) => new Promise<void>((r) => setTimeout(r, ms)))
    const markHeaders: Record<string, string> = deps.mark ? { [deps.mark]: '1' } : {}
    let pausedUntil = 0
    let refusedUntil = 0

    const answer = (body: unknown, status = 200, headers: Record<string, string> = {}) =>
        new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...markHeaders, ...headers } })

    async function fetchEntries(
        origin: string,
        key: string,
        film: boolean,
        targetId: string,
    ): Promise<{ kind: 'ok'; entries: FanartLogoEntry[] } | { kind: 'unconfigured' } | { kind: 'unavailable'; waitS: number }> {
        const rawCacheKey = new Request(`${origin}/tmdb/fanart-entries?${new URLSearchParams({ v: '1', k: film ? 'movies' : 'tv', id: targetId })}`)
        const kept = await deps.cache?.match(rawCacheKey).catch(() => undefined)
        if (kept) {
            const stored = (await kept.json().catch(() => null)) as { entries?: FanartLogoEntry[] } | null
            if (stored && Array.isArray(stored.entries)) return { kind: 'ok', entries: stored.entries }
        }
        if (deps.now() < refusedUntil) return { kind: 'unconfigured' }
        if (deps.now() < pausedUntil) {
            return { kind: 'unavailable', waitS: Math.max(1, Math.ceil((pausedUntil - deps.now()) / 1000)) }
        }
        const endpoint = `${FANART_API}/${film ? 'movies' : 'tv'}/${encodeURIComponent(targetId)}?api_key=${encodeURIComponent(key)}`
        let response: Response | null = null
        for (let attempt = 0; attempt < 2; attempt++) {
            if (attempt > 0) await sleep(RETRY_MS)
            response = await deps
                .fetch(new Request(endpoint, { headers: { Accept: 'application/json', 'User-Agent': 'TMPlayer-web-posters' } }))
                .catch(() => null)
            if (response && response.status < 500) break
        }
        if (!response) return { kind: 'unavailable', waitS: 30 }
        if (response.status === 401 || response.status === 403) {
            refusedUntil = deps.now() + REFUSED_WAIT_MS
            return { kind: 'unconfigured' }
        }
        if (response.status === 429) {
            const seconds = Number(response.headers.get('retry-after'))
            const waitMs = seconds > 0 ? Math.min(600, Math.max(1, seconds)) * 1000 : DEFAULT_WAIT_MS
            pausedUntil = deps.now() + waitMs
            return { kind: 'unavailable', waitS: Math.ceil(waitMs / 1000) }
        }
        let entries: FanartLogoEntry[] = []
        if (response.status === 404) {
            entries = []
        } else if (response.ok) {
            const text = await readCapped(response, MAX_BODY)
            if (text === null) return { kind: 'unavailable', waitS: 30 }
            let parsed: unknown = null
            try {
                parsed = JSON.parse(text)
            } catch {
                return { kind: 'unavailable', waitS: 30 }
            }
            if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return { kind: 'unavailable', waitS: 30 }
            entries = readFanartEntries(parsed, film)
        } else {
            return { kind: 'unavailable', waitS: 30 }
        }
        if (deps.cache) {
            const put = deps.cache
                .put(rawCacheKey, new Response(JSON.stringify({ entries }), { status: 200, headers: { 'Content-Type': 'application/json', 'Cache-Control': `public, s-maxage=${FANART_TTL}` } }))
                .catch(() => {})
            deps.later?.(put)
        }
        return { kind: 'ok', entries }
    }

    async function lookupLogo(opts: {
        film: boolean
        tmdbId?: string | null
        tvdbId?: string | null
        uiLanguage?: string
        origin: string
        env: FanartEnv
        resolveTvdb?: (tmdbId: string) => Promise<{ tvdbId: string | null; waitS?: number }>
    }): Promise<FanartLookup> {
        const key = opts.env.FANART_API_KEY?.trim()
        if (!key) return { kind: 'unconfigured' }
        let targetId: string | null = null
        if (opts.film) {
            const id = opts.tmdbId?.trim() ?? ''
            targetId = NUMERIC_ID.test(id) && id !== '0' ? id : null
        } else {
            const tvdb = opts.tvdbId?.trim() ?? ''
            if (NUMERIC_ID.test(tvdb) && tvdb !== '0') {
                targetId = tvdb
            } else {
                const tmdb = opts.tmdbId?.trim() ?? ''
                if (NUMERIC_ID.test(tmdb) && tmdb !== '0' && opts.resolveTvdb) {
                    const bridged = await opts.resolveTvdb(tmdb)
                    if (bridged.waitS !== undefined) return { kind: 'unavailable', waitS: bridged.waitS }
                    targetId = bridged.tvdbId
                }
            }
        }
        if (!targetId) return { kind: 'ok', url: null }
        const fetched = await fetchEntries(opts.origin, key, opts.film, targetId)
        if (fetched.kind !== 'ok') return fetched
        return { kind: 'ok', url: pickFromEntries(fetched.entries, opts.uiLanguage ?? 'en') }
    }

    async function route(
        request: Request,
        url: URL,
        env: FanartEnv,
        allow: (req: Request) => number,
        resolveTvdb: (tmdbId: string) => Promise<{ tvdbId: string | null; waitS?: number }>,
    ): Promise<Response> {
        const p = url.searchParams
        const kind = p.get('k')
        if (kind !== 'film' && kind !== 'show') return answer({ error: 'bad request' }, 400, { 'Cache-Control': 'no-store' })
        const rawId = p.get('id')
        const rawTvdb = p.get('tvdb')
        const rawLang = p.get('lang')
        const validId = (v: string | null): string | null | undefined => {
            if (v === null || v === '') return null
            return NUMERIC_ID.test(v) && Number(v) >= 1 && Number(v) <= 999_999_999 ? v : undefined
        }
        const id = validId(rawId)
        const tvdb = validId(rawTvdb)
        if (id === undefined || tvdb === undefined) return answer({ error: 'bad request' }, 400, { 'Cache-Control': 'no-store' })
        if (kind === 'film' && id === null) return answer({ error: 'bad request' }, 400, { 'Cache-Control': 'no-store' })
        if (kind === 'show' && id === null && tvdb === null) return answer({ error: 'bad request' }, 400, { 'Cache-Control': 'no-store' })
        if (rawLang !== null && rawLang !== '' && !LANG_PARAM.test(rawLang)) return answer({ error: 'bad request' }, 400, { 'Cache-Control': 'no-store' })
        const ui = (rawLang ?? 'en').split('-')[0].toLowerCase() || 'en'

        if (!env.FANART_API_KEY?.trim()) {
            return answer(
                { url: null, configured: false },
                200,
                { 'Cache-Control': `public, max-age=${FANART_UNCONFIGURED_TTL}, s-maxage=${FANART_UNCONFIGURED_TTL}`, 'X-Poster-Cache': 'miss' },
            )
        }

        const cacheKey = new Request(
            `${url.origin}/tmdb/fanart?${new URLSearchParams({ v: '1', k: kind, ...(id ? { id } : {}), ...(kind === 'show' && tvdb ? { tvdb } : {}), lang: ui })}`,
        )
        const kept = await deps.cache?.match(cacheKey).catch(() => undefined)
        if (kept) {
            const headers = new Headers(kept.headers)
            headers.set('X-Poster-Cache', 'hit')
            if (deps.mark) headers.set(deps.mark, '1')
            return new Response(kept.body, { status: kept.status, headers })
        }

        const wait = allow(request)
        if (wait > 0) return answer({ error: 'too many requests' }, 429, { 'Cache-Control': 'no-store', 'Retry-After': String(wait) })

        const outcome = await lookupLogo({
            film: kind === 'film',
            tmdbId: id,
            tvdbId: kind === 'show' ? tvdb : null,
            uiLanguage: ui,
            origin: url.origin,
            env,
            resolveTvdb,
        })
        if (outcome.kind === 'unconfigured') {
            return answer({ url: null, configured: false }, 200, { 'Cache-Control': 'no-store', 'X-Poster-Cache': 'miss' })
        }
        if (outcome.kind === 'unavailable') {
            return answer({ error: 'unavailable' }, 503, { 'Cache-Control': 'no-store', 'Retry-After': String(Math.max(1, Math.ceil(outcome.waitS))) })
        }
        const response = answer(
            { url: outcome.url, configured: true },
            200,
            { 'Cache-Control': `public, max-age=3600, s-maxage=${FANART_TTL}`, 'X-Poster-Cache': 'miss' },
        )
        if (deps.cache) {
            const put = deps.cache.put(cacheKey, response.clone()).catch(() => {})
            deps.later?.(put)
        }
        return response
    }

    return { lookupLogo, route }
}
