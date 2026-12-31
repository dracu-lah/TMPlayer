// POST /tmdb/resolve: global edge filename resolver backed by L1 `caches.default`, L2 Cloudflare D1
// (`RESOLVE_DB`), and Zero Data Retention Cloudflare Workers AI (`@cf/ibm-granite/granite-4.0-h-micro`
// by default, configurable via `AI_MODEL`).
//
// Self-contained inside `webapp/tmdb/` so the Pages Functions sparse checkout (`functions`, `tmdb`, `shared`)
// bundles without external imports.
//
// Security and accuracy invariants:
// 1. Every input field is length-capped and PII-scrubbed again on arrival (emails, phone numbers,
//    URLs, t.me links, @usernames, hex hashes, random IDs). Camera and personal clip names (`VID_`,
//    `IMG_`, `PXL_`, `DSC_`, `WhatsApp Video`, `Screen Recording`, bare IDs) never reach D1 or AI.
// 2. Raw AI output is NEVER trusted as metadata: every AI candidate title is searched against live
//    catalog providers (TMDB, AniList, TVmaze) and verified through deterministic `MetaMatch` +
//    `MetaConfidence` (`trusted`: year, episode marker, or container runtime within 5% backed by the
//    input itself, never by a year or episode invented by the model).
// 3. Verified hits are cached 60 days and verified misses 7 days (tagged with `MATCHER_VERSION`) in
//    D1 and L1 `caches.default`. Rows with `matcher_v < MATCHER_VERSION` or `expires_at <= now` are
//    treated as stale and re-resolved.
// 4. Unbound `RESOLVE_DB` or `AI`, missing `TMDB_API_KEY`, Workers AI quota/deprecation/rate errors
//    (`3036`, `5028`, `410`, `429`, timeouts) and upstream provider outages answer `503` with
//    `Cache-Control: no-store` and `Retry-After`, never writing a negative entry to D1 or L1.

import { MATCHER_VERSION, dayOf, normalise } from './match.ts'

const DAY = 24 * 60 * 60
export const RESOLVE_FOUND_TTL = 60 * DAY
export const RESOLVE_MISS_TTL = 7 * DAY
export const DEFAULT_AI_MODEL = '@cf/ibm-granite/granite-4.0-h-micro'
export const MAX_RESOLVE_ITEMS = 8
export const MAX_RESOLVE_BODY = 16 * 1024

const MAX_RAW_NAME = 300
const MAX_RAW_CAPTION = 600
const MAX_RAW_CHAT = 200
const MAX_NAME = 255
const MAX_CAPTION = 400
const MAX_CHAT = 120
const MAX_SCRUB_HEAD = 1024
const AI_TIMEOUT_MS = 8_000
const AI_RATE_WAIT_S = 60
const AI_UNCONFIGURED_WAIT_S = 300
const AI_ERROR_WAIT_S = 30

export interface D1PreparedStatement {
    bind(...values: unknown[]): D1PreparedStatement
    all<T = Record<string, unknown>>(): Promise<{ results?: T[] }>
    first<T = Record<string, unknown>>(): Promise<T | null>
    run(): Promise<unknown>
}

export interface ResolveD1 {
    prepare(query: string): D1PreparedStatement
    batch?(statements: D1PreparedStatement[]): Promise<unknown[]>
}

export interface ResolveAi {
    run(model: string, inputs: Record<string, unknown>, options?: Record<string, unknown>): Promise<unknown>
}

export interface ResolveEnv {
    TMDB_API_KEY?: string
    RESOLVE_DB?: ResolveD1
    AI?: ResolveAi
    AI_MODEL?: string
}

export interface ResolveAskItem {
    name: string
    caption: string | null
    chat: string | null
    year: number | null
    season: number | null
    episode: number | null
    durationSec: number
    languages: string[]
    hints: string[]
    anime: boolean
}

export interface VerifiedMatch {
    match: true
    provider: 'tmdb' | 'anilist' | 'tvmaze'
    id: string
    kind: 'film' | 'show'
    title: string
    year: number | null
    /** "YYYY-MM-DD"; absent when unknown, and in answers kept before it. */
    released?: string
    poster: string | null
    backdrop: string | null
    overview: string
    originalLanguage?: string
    source?: 'anilist'
    /** Full HTTPS poster URL for non-TMDB providers (TVmaze) that native apps can load directly. */
    posterUrl?: string | null
}

export type ResolveResultItem = VerifiedMatch | { match: false }

export interface AiParsedCandidate {
    i: number
    title: string | null
    altTitle: string | null
    year: number | null
    kind: 'film' | 'show' | 'unknown'
    anime: boolean
    season: number | null
    episode: number | null
}

export type VerifyOutcome =
    | { kind: 'matched'; value: VerifiedMatch }
    | { kind: 'miss' }
    | { kind: 'blocked'; reason: string; waitS: number }

export interface ResolveDeps {
    cache?: { match(request: Request): Promise<Response | undefined>; put(request: Request, response: Response): Promise<void> }
    now: () => number
    later?: (work: Promise<unknown>) => void
    mark: string
    allow: (request: Request) => number
    verify: (item: ResolveAskItem, ai: AiParsedCandidate, env: ResolveEnv) => Promise<VerifyOutcome>
}

export const RESOLVE_JSON_SCHEMA = {
    name: 'media_title_batch',
    strict: true,
    schema: {
        type: 'object',
        properties: {
            items: {
                type: 'array',
                items: {
                    type: 'object',
                    properties: {
                        i: { type: 'integer' },
                        title: { type: ['string', 'null'] },
                        alt_title: { type: ['string', 'null'] },
                        year: { type: ['integer', 'null'] },
                        kind: { type: 'string', enum: ['film', 'show', 'unknown'] },
                        anime: { type: 'boolean' },
                        season: { type: ['integer', 'null'] },
                        episode: { type: ['integer', 'null'] },
                    },
                    required: ['i', 'title', 'alt_title', 'year', 'kind', 'anime', 'season', 'episode'],
                    additionalProperties: false,
                },
            },
        },
        required: ['items'],
        additionalProperties: false,
    },
} as const

const SYSTEM_PROMPT =
    'Extract the canonical video or series title from noisy media filenames, captions, and optional channel titles. ' +
    'Strip release groups, resolutions (480p, 720p, 1080p, 2160p, 4K), codecs (x264, x265, HEVC, AV1), sources (WEB-DL, WEBRip, BluRay, HDRip, CAM), ' +
    'audio/subtitle tags (Dual Audio, ESub, AAC, DDP5.1), promotional words (Superhit, Full Video, Full Movie, Exclusive, Watch Online, Official), ' +
    'random video IDs, and watermarks. ' +
    'If a filename only has an episode marker (such as S01E01 or Ep 05) and chat names a series, extract the series title from chat. ' +
    'If a 60-64 character filename was truncated mid-word, complete the title only when the words and year identify a single known title; never guess or invent titles. ' +
    'For personal recordings, camera clips, lectures, tutorials, or unidentifiable text, return title: null and kind: "unknown". ' +
    'Put an alternate Romanized or English spelling in alt_title when helpful, otherwise null.'

const SCHEMA_DDL =
    'CREATE TABLE IF NOT EXISTS resolve_cache (sig TEXT PRIMARY KEY, matcher_v INTEGER NOT NULL, json TEXT NOT NULL, expires_at INTEGER NOT NULL)'

const ALLOWED_ITEM_KEYS = new Set([
    'name',
    'caption',
    'chat',
    'year',
    'season',
    'episode',
    'durationSec',
    'languages',
    'hints',
    'anime',
])

const ALLOWED_TOP_KEYS = new Set(['items', 'lang'])

const EMAIL_RE = /[\p{L}\p{N}._%+-]+@[\p{L}\p{N}.-]+\.\p{L}{2,}/gu
const TG_LINK_RE = /(?:https?:\/\/)?(?:t\.me|telegram\.me|telegram\.dog)\/\S*/giu
const URL_RE = /\b(?:https?:\/\/|www\.)\S+/giu
const USERNAME_RE = /@[\p{L}\p{N}_]{2,}/gu
const DATE_RE = /(?:19|20)\d{2}[ .-]\d{2}[ .-]\d{2}|\d{2}[ .-]\d{2}[ .-](?:19|20)\d{2}/g
const PHONE_RE = /(?<![\p{L}\p{N}])\+?\(?\d[\d\s().-]{6,}\d(?![\p{L}\p{N}])/gu
const HEX_HASH_RE = /\b[0-9a-f]{16,}\b|\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b/gi
const CRC_BRACKET_RE = /\[[0-9a-f]{8}\]/gi
const VIDEO_EXT_RE = /\.(?:mkv|mp4|m4v|mov|webm|avi|ts|m2ts|wmv|flv|3gp|mpg|mpeg|ogv)(?:\.(?:part\d+|\d{3}|zip|rar))?$/i
const SPACES_RE = /\s+/g

const INSTAGRAM_ID_RE = /^AQ[MNOP][A-Za-z0-9_-]{40,}$/
const PERSONAL_STEM_PATTERNS: readonly RegExp[] = [
    /^(?:vid|img|mov|pxl|mvimg|dsc|dscn|dscf|mvi|dji|gopr|gx\d{2}|gh\d{2}|sam|c\d{3,4}|svid|video|movie|clip|file|document|telegram|tg|record|recording|screen[ _-]?record(?:ing)?|screenrecorder|rpreplay(?:[ _-]?final)?|whatsapp[ _-]?video|wa|snapchat|inshot|capcut|trimmed|vn\d{2,4}|aud|voice)[ _.-]*(?:\d[\d _.:-]*|(?:at[ _]\d[\d _.:-]*(?: ?[ap]m)?)|wa\d+|\(\d+\)|[0-9a-f]{6,})+$/i,
    /^(?:whatsapp[ _-]?video|screen[ _-]?record(?:ing)?|screenrecorder|rpreplay(?:[ _-]?final)?|camera|my[ _-]?video|new[ _-]?video|untitled|video|vid|movie|clip|file|recording|download)(?:[ _.-]*\(?\d+\)?)?$/i,
    /^[\d _.:-]+$/,
    /^[0-9a-f]{16,}$/i,
    /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i,
]

const GENERIC_BARE_WORDS = new Set([
    'video',
    'videos',
    'vid',
    'clip',
    'clips',
    'file',
    'files',
    'recording',
    'recordings',
    'download',
    'downloads',
    'media',
    'untitled',
])

const SERIES_MARKER_RE =
    /\bS\d{1,2}\s?E\d{1,4}\b|\b\d{1,2}x\d{2,3}\b|\b(?:ep|episode|e)\.?\s?\d{1,4}\b|\b(?:season|s)\s?\d{1,2}\b|\b(?:19|20)\d{2}[ .-]\d{2}[ .-]\d{2}\b|\s-\s\d{1,4}(?:v\d)?(?:\s|\(|\[|$)/i
const BARE_EPISODE_ONLY_RE =
    /^(?:s\d{1,2}\s*e\d{1,4}(?:\s*e?\d{1,4})?|\d{1,2}x\d{2,3}|(?:ep|episode|e|part|pt)\.?\s*\d{1,4}|(?:season|s)\.?\s*\d{1,2}(?:\s*complete)?)(?:\s+(?:480p|540p|720p|1080p|1440p|2160p|4k|hd|fhd|uhd|web|webrip|webdl|bluray|hdrip|x264|x265|hevc|avc|aac|esub|esubs|sub|dub|dual|multi))*$/i

function safeSlice(text: string, max: number): string {
    if (text.length <= max) return text
    const code = text.charCodeAt(max - 1)
    const end = code >= 0xd800 && code <= 0xdbff ? max - 1 : max
    return text.slice(0, end)
}

function countDigits(text: string): number {
    let n = 0
    for (let i = 0; i < text.length; i++) {
        const c = text.charCodeAt(i)
        if (c >= 48 && c <= 57) n++
    }
    return n
}

/** MediaText.looksLikeAnId: high-entropy mixed-case/digit token (YouTube ID, Instagram ID, random file ID). */
export function looksLikeRandomId(word: string): boolean {
    if (word.length < 11 || word.length > 128) return false
    let hasDigit = false
    let hasLetter = false
    let allHex = word.length >= 16
    const kindOf = (code: number): number => {
        if (code >= 48 && code <= 57) return 0
        if (code >= 65 && code <= 90) return 1
        if ((code >= 97 && code <= 122) || code > 127) return 2
        if (code === 43 || code === 95 || code === 45) return 3
        return -1
    }
    let prev = -2
    let changes = 0
    for (let i = 0; i < word.length; i++) {
        const code = word.charCodeAt(i)
        const k = kindOf(code)
        if (k < 0) return false
        if (k === 0) hasDigit = true
        else if (k === 1 || k === 2) hasLetter = true
        if (allHex && !((code >= 48 && code <= 57) || (code >= 65 && code <= 70) || (code >= 97 && code <= 102))) {
            allHex = false
        }
        if (i > 0 && k !== prev) changes++
        prev = k
    }
    if (!hasDigit || !hasLetter) return false
    if (allHex) return true
    return changes * 2 >= word.length
}

/** True when `fileName` is a camera, screen-recorder, messenger or random-ID file rather than a named title. */
export function isPersonalOrGenericName(fileName: string): boolean {
    const trimmed = safeSlice(fileName.trim(), MAX_SCRUB_HEAD)
    if (!trimmed) return true
    const withoutExt = trimmed.replace(VIDEO_EXT_RE, '').trim()
    const lastDot = withoutExt.lastIndexOf('.')
    const stem = (lastDot > 0 && withoutExt.length - lastDot <= 5 ? withoutExt.slice(0, lastDot) : withoutExt).trim()
    if (!stem) return true
    if (INSTAGRAM_ID_RE.test(stem)) return true
    if (!/\s/.test(stem) && stem.length >= 16 && looksLikeRandomId(stem)) return true
    const normalizedStem = stem.replace(/[._-]+/g, ' ').replace(SPACES_RE, ' ').trim()
    const lower = normalizedStem.toLowerCase()
    if (GENERIC_BARE_WORDS.has(lower)) return true
    return PERSONAL_STEM_PATTERNS.some((re) => re.test(stem) || re.test(normalizedStem))
}

/**
 * Strips emails, phone numbers (keeping YYYY-MM-DD dates), t.me/web URLs, @usernames, hex hashes,
 * CRC tags and container extensions, bounded to `maxChars` without splitting surrogate pairs.
 */
export function scrubResolveText(raw: string, maxChars = MAX_NAME): string {
    if (!raw) return ''
    let out = safeSlice(raw, MAX_SCRUB_HEAD)
        .replace(VIDEO_EXT_RE, ' ')
        .replace(EMAIL_RE, ' ')
        .replace(TG_LINK_RE, ' ')
        .replace(URL_RE, ' ')
        .replace(PHONE_RE, (m) => {
            const dates = m.match(DATE_RE)
            const withoutDates = m.replace(DATE_RE, '')
            const minDigits = withoutDates.trimStart().startsWith('+') ? 8 : 10
            if (countDigits(withoutDates) < minDigits) return m
            return dates ? ` ${dates.join(' ')} ` : ' '
        })
        .replace(USERNAME_RE, ' ')
        .replace(HEX_HASH_RE, ' ')
        .replace(CRC_BRACKET_RE, ' ')
    // Drop high-entropy random ID tokens embedded beside real words (e.g. trailing 11-char YouTube IDs).
    const tokens = out.split(/\s+/).filter(Boolean)
    const filtered = tokens.length > 1 ? tokens.filter((tok) => !looksLikeRandomId(tok.replace(/^[[(]+|[\])]+$/g, ''))) : tokens
    out = (filtered.length ? filtered : tokens).join(' ').replace(SPACES_RE, ' ').trim()
    return safeSlice(out, maxChars).trim()
}

function hasTitleLetters(text: string): boolean {
    const norm = normalise(text)
    if (!norm) return false
    if (GENERIC_BARE_WORDS.has(norm)) return false
    return /\p{L}{2,}|\b(?:19|20)\d{2}\b/u.test(norm)
}

function isBareEpisodeText(text: string): boolean {
    const norm = normalise(text)
    return Boolean(norm) && BARE_EPISODE_ONLY_RE.test(norm)
}

/** True when `item` holds no usable title clues (camera/personal clip, empty after scrub, or bare S01E01 with no channel title). */
export function shouldSkipResolveItem(item: ResolveAskItem): boolean {
    const rawName = item.name.trim()
    const rawCaption = (item.caption ?? '').trim()
    const personalName = !rawName || isPersonalOrGenericName(rawName)
    const cleanName = personalName ? '' : scrubResolveText(rawName, MAX_NAME)
    const cleanCaption = rawCaption && !isPersonalOrGenericName(rawCaption) ? scrubResolveText(rawCaption, MAX_CAPTION) : ''
    const cleanChat = item.chat ? scrubResolveText(item.chat, MAX_CHAT) : ''

    if (!cleanName && !cleanCaption) return true
    if (!cleanName && cleanCaption && isBareEpisodeText(cleanCaption) && !hasTitleLetters(cleanChat)) return true
    if (cleanName && !cleanCaption && isBareEpisodeText(cleanName) && !hasTitleLetters(cleanChat)) return true
    if (!hasTitleLetters(cleanName) && !hasTitleLetters(cleanCaption) && !hasTitleLetters(cleanChat)) return true
    return false
}

export async function sha256Hex(text: string): Promise<string> {
    const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text))
    return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, '0')).join('')
}

/** Deterministic normalized signature `sig` for global L1 + D1 caching across users. */
export async function computeResolveSig(item: ResolveAskItem): Promise<string> {
    const cleanName = isPersonalOrGenericName(item.name) ? '' : normalise(scrubResolveText(item.name, MAX_NAME))
    const cleanCaption = item.caption && !isPersonalOrGenericName(item.caption) ? normalise(scrubResolveText(item.caption, MAX_CAPTION)) : ''
    const cleanChat = item.chat ? normalise(scrubResolveText(item.chat, MAX_CHAT)) : ''
    const series = item.season !== null || item.episode !== null
    const durationBucket = item.year === null && !series && item.durationSec >= 60 ? String(Math.round(item.durationSec / 60)) : ''
    const langs = [...new Set(item.languages)].sort().join(',')
    const hints = [...new Set(item.hints)].sort().join(',')
    const canonical = [
        'v1',
        `n:${cleanName}`,
        `c:${cleanCaption}`,
        `ch:${cleanChat}`,
        `y:${item.year ?? ''}`,
        `s:${item.season ?? ''}`,
        `e:${item.episode ?? ''}`,
        `d:${durationBucket}`,
        `l:${langs}`,
        `h:${hints}`,
        `a:${item.anime ? '1' : '0'}`,
    ].join('|')
    return sha256Hex(canonical)
}

/** Extracts 4-digit years (`1888..2100`) explicitly present in the input text or parsed `item.year`. */
export function inputYearsOf(item: ResolveAskItem): Set<number> {
    const years = new Set<number>()
    if (item.year !== null && item.year >= 1888 && item.year <= 2100) years.add(item.year)
    const combined = `${item.name} ${item.caption ?? ''} ${item.chat ?? ''}`
    const matches = combined.match(/\b(?:18[89]\d|19\d{2}|20\d{2})\b/g)
    if (matches) {
        for (const m of matches) {
            const y = Number(m)
            if (y >= 1888 && y <= 2100) years.add(y)
        }
    }
    return years
}

/**
 * Returns a year that the INPUT itself backs (never an AI-hallucinated year absent from the file/caption/chat).
 */
export function backedYearFor(item: ResolveAskItem, aiYear: number | null): number | null {
    if (item.year !== null) return item.year
    const years = inputYearsOf(item)
    if (!years.size) return null
    if (aiYear !== null && years.has(aiYear)) return aiYear
    if (aiYear !== null) {
        for (const y of years) {
            if (Math.abs(y - aiYear) <= 1) return y
        }
    }
    return years.size === 1 ? [...years][0] : null
}

/**
 * True only when the INPUT itself carries an episode/season/series marker (never an AI-invented S01E01).
 */
export function hasInputSeriesBacking(item: ResolveAskItem): boolean {
    if (item.season !== null || item.episode !== null) return true
    return SERIES_MARKER_RE.test(item.name) || (item.caption !== null && SERIES_MARKER_RE.test(item.caption))
}

async function readCappedBody(request: Request, maxBytes: number): Promise<string | null> {
    const declared = Number(request.headers.get('content-length'))
    if (Number.isFinite(declared) && declared > maxBytes) {
        await request.body?.cancel().catch(() => {})
        return null
    }
    if (!request.body) return ''
    const reader = request.body.getReader()
    const decoder = new TextDecoder()
    let out = ''
    let size = 0
    for (;;) {
        const { done, value } = await reader.read()
        if (done) break
        size += value.byteLength
        if (size > maxBytes) {
            await reader.cancel().catch(() => {})
            return null
        }
        out += decoder.decode(value, { stream: true })
    }
    return out + decoder.decode()
}

function optInt(raw: unknown, lo: number, hi: number): number | null | undefined {
    if (raw === undefined || raw === null) return null
    if (typeof raw !== 'number' || !Number.isInteger(raw) || raw < lo || raw > hi) return undefined
    return raw
}

function optLangList(raw: unknown, maxCount: number, maxLen: number): string[] | undefined {
    if (raw === undefined || raw === null) return []
    if (!Array.isArray(raw) || raw.length > maxCount) return undefined
    const out: string[] = []
    for (const v of raw) {
        if (typeof v !== 'string') return undefined
        const code = v.trim().toLowerCase()
        if (!code) continue
        if (code.length < 2 || code.length > maxLen || !/^[a-z]+$/.test(code)) return undefined
        if (!out.includes(code)) out.push(code)
    }
    return out
}

/** Validates and parses the incoming `POST /tmdb/resolve` JSON payload, returning null on any malformed garbage. */
export function parseResolveRequest(rawText: string): ResolveAskItem[] | null {
    if (!rawText || rawText.length > MAX_RESOLVE_BODY) return null
    let parsed: unknown
    try {
        parsed = JSON.parse(rawText)
    } catch {
        return null
    }
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) return null
    const top = parsed as Record<string, unknown>
    for (const k of Object.keys(top)) {
        if (!ALLOWED_TOP_KEYS.has(k)) return null
    }
    if (top.lang !== undefined && top.lang !== null) {
        if (typeof top.lang !== 'string' || top.lang.length > 16 || (top.lang !== '' && !/^[a-zA-Z]{2,3}(?:-[a-zA-Z0-9]{2,4})?$/.test(top.lang))) {
            return null
        }
    }
    if (!Array.isArray(top.items) || top.items.length < 1 || top.items.length > MAX_RESOLVE_ITEMS) return null

    const out: ResolveAskItem[] = []
    for (const entry of top.items) {
        if (!entry || typeof entry !== 'object' || Array.isArray(entry)) return null
        const o = entry as Record<string, unknown>
        for (const k of Object.keys(o)) {
            if (!ALLOWED_ITEM_KEYS.has(k)) return null
        }
        if (typeof o.name !== 'string' || o.name.length > MAX_RAW_NAME) return null
        if (o.caption !== undefined && o.caption !== null && (typeof o.caption !== 'string' || o.caption.length > MAX_RAW_CAPTION)) return null
        if (o.chat !== undefined && o.chat !== null && (typeof o.chat !== 'string' || o.chat.length > MAX_RAW_CHAT)) return null
        if (!o.name.trim() && !(typeof o.caption === 'string' && o.caption.trim())) return null

        const year = optInt(o.year, 1880, 2100)
        const season = optInt(o.season, 0, 9999)
        const episode = optInt(o.episode, 0, 99_999)
        const durationSec = o.durationSec === undefined || o.durationSec === null ? 0 : optInt(o.durationSec, 0, 86_400)
        if (year === undefined || season === undefined || episode === undefined || durationSec === undefined || durationSec === null) return null

        const languages = optLangList(o.languages, 8, 3)
        const hints = optLangList(o.hints, 4, 2)
        if (!languages || !hints) return null
        if (o.anime !== undefined && typeof o.anime !== 'boolean') return null

        out.push({
            name: o.name,
            caption: typeof o.caption === 'string' && o.caption.trim() ? o.caption : null,
            chat: typeof o.chat === 'string' && o.chat.trim() ? o.chat : null,
            year,
            season,
            episode,
            durationSec,
            languages,
            hints,
            anime: o.anime === true,
        })
    }
    return out
}

function validateStoredResult(raw: unknown): ResolveResultItem | null {
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null
    const o = raw as Record<string, unknown>
    if (o.match === false) return { match: false }
    if (o.match !== true) return null
    if (o.provider !== 'tmdb' && o.provider !== 'anilist' && o.provider !== 'tvmaze') return null
    if (typeof o.id !== 'string' || !/^\d{1,10}$/.test(o.id)) return null
    if (o.kind !== 'film' && o.kind !== 'show') return null
    if (typeof o.title !== 'string' || !o.title.trim() || o.title.length > 300) return null
    const year = o.year === null || o.year === undefined ? null : typeof o.year === 'number' && Number.isInteger(o.year) && o.year >= 1880 && o.year <= 2100 ? o.year : undefined
    if (year === undefined) return null
    const released = dayOf(o.released)
    const poster = o.poster === null || o.poster === undefined ? null : typeof o.poster === 'string' && o.poster.length <= 300 ? o.poster : undefined
    const backdrop = o.backdrop === null || o.backdrop === undefined ? null : typeof o.backdrop === 'string' && o.backdrop.length <= 300 ? o.backdrop : undefined
    const posterUrl = o.posterUrl === null || o.posterUrl === undefined ? undefined : typeof o.posterUrl === 'string' && o.posterUrl.length <= 400 ? o.posterUrl : null
    if (poster === undefined || backdrop === undefined) return null
    const overview = typeof o.overview === 'string' ? o.overview.slice(0, 2000) : ''
    const originalLanguage = typeof o.originalLanguage === 'string' && /^[a-z]{2,3}$/.test(o.originalLanguage) ? o.originalLanguage : undefined
    return {
        match: true,
        provider: o.provider,
        id: o.id,
        kind: o.kind,
        title: o.title,
        year,
        ...(released ? { released } : {}),
        poster,
        backdrop,
        overview,
        ...(originalLanguage ? { originalLanguage } : {}),
        ...(o.provider === 'anilist' ? { source: 'anilist' as const } : {}),
        ...(posterUrl ? { posterUrl } : {}),
    }
}

/** Parses Workers AI structured output across `{ response: object | string }` and `{ choices }` envelopes. */
export function parseAiOutput(raw: unknown, count: number): Map<number, AiParsedCandidate> | null {
    if (!raw || typeof raw !== 'object') return null
    const envObj = raw as Record<string, unknown>
    if (Array.isArray(envObj.errors) && envObj.errors.length > 0) return null

    let payload: unknown = envObj.response
    if (payload === undefined && Array.isArray(envObj.choices) && envObj.choices[0] && typeof envObj.choices[0] === 'object') {
        const msg = (envObj.choices[0] as Record<string, unknown>).message
        if (msg && typeof msg === 'object') payload = (msg as Record<string, unknown>).content
    }
    if (payload === undefined && Array.isArray(envObj.items)) {
        payload = envObj
    }
    if (typeof payload === 'string') {
        const trimmed = payload.trim().replace(/^```(?:json)?\s*/i, '').replace(/\s*```$/, '')
        try {
            payload = JSON.parse(trimmed)
        } catch {
            return null
        }
    }
    if (!payload || typeof payload !== 'object' || Array.isArray(payload)) return null
    const items = (payload as Record<string, unknown>).items
    if (!Array.isArray(items)) return null

    const out = new Map<number, AiParsedCandidate>()
    for (const entry of items.slice(0, MAX_RESOLVE_ITEMS * 2)) {
        if (!entry || typeof entry !== 'object' || Array.isArray(entry)) continue
        const o = entry as Record<string, unknown>
        if (typeof o.i !== 'number' || !Number.isInteger(o.i) || o.i < 0 || o.i >= count) continue
        const cleanTitle = typeof o.title === 'string' ? o.title.trim().slice(0, 200) || null : null
        const cleanAlt = typeof o.alt_title === 'string' ? o.alt_title.trim().slice(0, 200) || null : null
        const year = typeof o.year === 'number' && Number.isInteger(o.year) && o.year >= 1888 && o.year <= 2100 ? o.year : null
        const kind = o.kind === 'film' || o.kind === 'show' ? o.kind : 'unknown'
        const season = typeof o.season === 'number' && Number.isInteger(o.season) && o.season >= 0 && o.season <= 9999 ? o.season : null
        const episode = typeof o.episode === 'number' && Number.isInteger(o.episode) && o.episode >= 0 && o.episode <= 99_999 ? o.episode : null
        out.set(o.i, {
            i: o.i,
            title: cleanTitle,
            altTitle: cleanAlt && cleanAlt.toLowerCase() !== cleanTitle?.toLowerCase() ? cleanAlt : null,
            year,
            kind,
            anime: o.anime === true,
            season,
            episode,
        })
    }
    return out
}

const dayIso = (ms: number) => new Date(ms).toISOString().slice(0, 10)
const untilMidnightUtcSec = (ms: number): number =>
    Math.max(60, Math.ceil((Date.parse(`${dayIso(ms)}T00:00:00Z`) + DAY * 1000 - ms) / 1000))

/** Classifies Workers AI thrown errors (`3036` daily Neurons cap, `5028`/`410` retired model, `429` throttle, timeout). */
export function classifyAiError(err: unknown, nowMs: number): { reason: string; waitS: number; pauseMs: number } {
    const parts: string[] = []
    if (err instanceof Error) {
        parts.push(err.name, err.message)
    } else if (typeof err === 'string') {
        parts.push(err)
    }
    if (err && typeof err === 'object') {
        const o = err as Record<string, unknown>
        for (const k of ['code', 'status', 'statusCode', 'message', 'error']) {
            if (o[k] !== undefined && o[k] !== null) parts.push(String(o[k]))
        }
        if (Array.isArray(o.errors)) {
            for (const item of o.errors) {
                if (item && typeof item === 'object') {
                    const eo = item as Record<string, unknown>
                    if (eo.code !== undefined) parts.push(String(eo.code))
                    if (eo.message !== undefined) parts.push(String(eo.message))
                }
            }
        }
    }
    const text = parts.join(' ').toLowerCase()
    if (/\b3036\b/.test(text) || text.includes('neuron') || text.includes('daily free') || text.includes('daily quota') || text.includes('allocation')) {
        const waitS = Math.min(3600, untilMidnightUtcSec(nowMs))
        return { reason: 'ai quota', waitS, pauseMs: Math.min(300_000, waitS * 1000) }
    }
    if (/\b5028\b/.test(text) || /\b410\b/.test(text) || text.includes('deprecat') || text.includes('retired')) {
        return { reason: 'ai model unavailable', waitS: AI_UNCONFIGURED_WAIT_S, pauseMs: AI_UNCONFIGURED_WAIT_S * 1000 }
    }
    if (/\b429\b/.test(text) || /\b3040\b/.test(text) || /\b3043\b/.test(text) || text.includes('rate limit') || text.includes('too many')) {
        return { reason: 'ai throttled', waitS: AI_RATE_WAIT_S, pauseMs: AI_RATE_WAIT_S * 1000 }
    }
    if (text.includes('timeout') || text.includes('timed out') || text.includes('aborterror')) {
        return { reason: 'ai timeout', waitS: AI_ERROR_WAIT_S, pauseMs: 0 }
    }
    return { reason: 'ai unavailable', waitS: AI_ERROR_WAIT_S, pauseMs: 0 }
}

interface StoredEdgeEnvelope {
    matcher_v: number
    expires_at: number
    result: ResolveResultItem
}

export function createResolve(deps: ResolveDeps) {
    const schemaReady = new WeakMap<ResolveD1, Promise<boolean>>()
    let aiPausedUntil = 0
    let aiPauseReason = 'ai unavailable'

    const jsonResponse = (body: unknown, status = 200, headers: Record<string, string> = {}) =>
        new Response(JSON.stringify(body), {
            status,
            headers: {
                'Content-Type': 'application/json',
                'Cache-Control': 'no-store',
                [deps.mark]: '1',
                ...headers,
            },
        })

    const unavailable = (reason: string, waitS: number) =>
        jsonResponse({ error: reason }, 503, { 'Retry-After': String(Math.max(1, Math.ceil(waitS))) })

    const l1Request = (origin: string, sig: string) =>
        new Request(`${origin}/tmdb/resolve-cache?v=${MATCHER_VERSION}&sig=${sig}`)

    async function ensureSchema(db: ResolveD1): Promise<boolean> {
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

    async function readL1(origin: string, sig: string, nowSec: number): Promise<ResolveResultItem | null> {
        if (!deps.cache) return null
        const hit = await deps.cache.match(l1Request(origin, sig)).catch(() => undefined)
        if (!hit) return null
        const body = (await hit.json().catch(() => null)) as StoredEdgeEnvelope | null
        if (!body || typeof body !== 'object') return null
        if (typeof body.matcher_v !== 'number' || body.matcher_v < MATCHER_VERSION) return null
        if (typeof body.expires_at !== 'number' || body.expires_at <= nowSec) return null
        return validateStoredResult(body.result)
    }

    function writeL1Work(origin: string, sig: string, result: ResolveResultItem, expiresAtSec: number, nowSec: number): Promise<void> | null {
        if (!deps.cache) return null
        const ttl = Math.max(1, expiresAtSec - nowSec)
        const envelope: StoredEdgeEnvelope = { matcher_v: MATCHER_VERSION, expires_at: expiresAtSec, result }
        const response = new Response(JSON.stringify(envelope), {
            status: 200,
            headers: {
                'Content-Type': 'application/json',
                'Cache-Control': `public, s-maxage=${ttl}`,
            },
        })
        return deps.cache.put(l1Request(origin, sig), response).catch(() => {})
    }

    async function readD1Batch(
        db: ResolveD1,
        sigs: readonly string[],
        nowSec: number,
        origin: string,
    ): Promise<{ hits: Map<string, ResolveResultItem>; ok: boolean }> {
        const hits = new Map<string, ResolveResultItem>()
        if (!sigs.length) return { hits, ok: true }
        if (!(await ensureSchema(db))) return { hits, ok: false }
        const placeholders = sigs.map(() => '?').join(', ')
        try {
            const stmt = db
                .prepare(`SELECT sig, matcher_v, json, expires_at FROM resolve_cache WHERE sig IN (${placeholders})`)
                .bind(...sigs)
            const out = await stmt.all<{ sig?: unknown; matcher_v?: unknown; json?: unknown; expires_at?: unknown }>()
            const rows = Array.isArray(out?.results) ? out.results : []
            const backfills: Promise<void>[] = []
            for (const row of rows) {
                if (!row || typeof row !== 'object') continue
                const sig = typeof row.sig === 'string' ? row.sig : ''
                const matcherV = Number(row.matcher_v)
                const expiresAt = Number(row.expires_at)
                if (!sig || !Number.isFinite(matcherV) || matcherV < MATCHER_VERSION) continue
                if (!Number.isFinite(expiresAt) || expiresAt <= nowSec) continue
                if (typeof row.json !== 'string') continue
                let parsedJson: unknown = null
                try {
                    parsedJson = JSON.parse(row.json)
                } catch {
                    continue
                }
                const valid = validateStoredResult(parsedJson)
                if (!valid) continue
                hits.set(sig, valid)
                const putL1 = writeL1Work(origin, sig, valid, Math.trunc(expiresAt), nowSec)
                if (putL1) backfills.push(putL1)
            }
            if (backfills.length) deps.later?.(Promise.all(backfills))
            return { hits, ok: true }
        } catch {
            return { hits, ok: false }
        }
    }

    function storeVerifiedBatch(
        db: ResolveD1,
        origin: string,
        entries: readonly { sig: string; result: ResolveResultItem }[],
        nowSec: number,
    ): void {
        if (!entries.length) return
        const work: Promise<unknown>[] = []
        const stmts: D1PreparedStatement[] = []
        for (const { sig, result } of entries) {
            const ttl = result.match ? RESOLVE_FOUND_TTL : RESOLVE_MISS_TTL
            const expiresAt = nowSec + ttl
            const putL1 = writeL1Work(origin, sig, result, expiresAt, nowSec)
            if (putL1) work.push(putL1)
            stmts.push(
                db
                    .prepare('INSERT OR REPLACE INTO resolve_cache (sig, matcher_v, json, expires_at) VALUES (?, ?, ?, ?)')
                    .bind(sig, MATCHER_VERSION, JSON.stringify(result), expiresAt),
            )
        }
        if (stmts.length) {
            if (typeof db.batch === 'function') {
                work.push(db.batch(stmts).catch(() => {}))
            } else {
                work.push(Promise.all(stmts.map((s) => s.run().catch(() => {}))))
            }
        }
        if (work.length) {
            const all = Promise.all(work)
            if (deps.later) deps.later(all)
            else void all
        }
    }

    async function runAiWithTimeout(ai: ResolveAi, model: string, uncached: readonly ResolveAskItem[]): Promise<unknown> {
        const promptItems = uncached.map((item, index) => {
            const cleanName = isPersonalOrGenericName(item.name) ? '' : scrubResolveText(item.name, MAX_NAME)
            const cleanCaption = item.caption && !isPersonalOrGenericName(item.caption) ? scrubResolveText(item.caption, MAX_CAPTION) : ''
            const cleanChat = item.chat ? scrubResolveText(item.chat, MAX_CHAT) : ''
            return {
                i: index,
                ...(cleanName ? { file: cleanName } : {}),
                ...(cleanCaption ? { caption: cleanCaption } : {}),
                ...(cleanChat ? { chat: cleanChat } : {}),
                ...(item.year !== null ? { year: item.year } : {}),
                ...(item.season !== null ? { season: item.season } : {}),
                ...(item.episode !== null ? { episode: item.episode } : {}),
                ...(item.languages.length ? { lang: item.languages } : {}),
            }
        })
        const maxTokens = Math.min(1024, 140 * uncached.length + 64)
        const aiCall = ai.run(model, {
            messages: [
                { role: 'system', content: SYSTEM_PROMPT },
                { role: 'user', content: JSON.stringify(promptItems) },
            ],
            response_format: {
                type: 'json_schema',
                json_schema: RESOLVE_JSON_SCHEMA,
            },
            max_tokens: maxTokens,
            temperature: 0,
        })
        let timer: ReturnType<typeof setTimeout> | undefined
        const timeoutPromise = new Promise<never>((_, reject) => {
            timer = setTimeout(() => reject(new Error('AI timeout')), AI_TIMEOUT_MS)
        })
        try {
            return await Promise.race([aiCall, timeoutPromise])
        } finally {
            if (timer !== undefined) clearTimeout(timer)
        }
    }

    async function route(request: Request, url: URL, env: ResolveEnv): Promise<Response> {
        if (request.method !== 'POST') {
            return jsonResponse({ error: 'method not allowed' }, 405, { Allow: 'POST' })
        }
        if (url.search) {
            return jsonResponse({ error: 'bad request' }, 400)
        }
        const rawBody = await readCappedBody(request, MAX_RESOLVE_BODY)
        if (rawBody === null) {
            return jsonResponse({ error: 'bad request' }, 400)
        }
        const items = parseResolveRequest(rawBody)
        if (!items) {
            return jsonResponse({ error: 'bad request' }, 400)
        }

        const wait = deps.allow(request)
        if (wait > 0) {
            return unavailable('throttled', wait)
        }

        const db = env.RESOLVE_DB
        const ai = env.AI
        if (!db || !ai) {
            return unavailable('not configured', AI_UNCONFIGURED_WAIT_S)
        }

        const nowMs = deps.now()
        const nowSec = Math.floor(nowMs / 1000)

        // Deduplicate items by normalized `sig` and skip personal/camera/empty clips before any D1 or AI work.
        const slotSigs: (string | null)[] = Array(items.length).fill(null)
        const uniqueItems = new Map<string, ResolveAskItem>()
        for (let idx = 0; idx < items.length; idx++) {
            const item = items[idx]
            if (shouldSkipResolveItem(item)) continue
            const sig = await computeResolveSig(item)
            slotSigs[idx] = sig
            if (!uniqueItems.has(sig)) uniqueItems.set(sig, item)
        }

        const resolvedBySig = new Map<string, ResolveResultItem>()
        let l1Hits = 0
        let d1Hits = 0

        // L1: Cloudflare edge Cache API (`caches.default`).
        const l1MissSigs: string[] = []
        for (const sig of uniqueItems.keys()) {
            const hit = await readL1(url.origin, sig, nowSec)
            if (hit) {
                resolvedBySig.set(sig, hit)
                l1Hits++
            } else {
                l1MissSigs.push(sig)
            }
        }

        // L2: Cloudflare D1 (`RESOLVE_DB`), ignoring stale `matcher_v < MATCHER_VERSION` or expired `expires_at`.
        const uncachedSigs: string[] = []
        if (l1MissSigs.length > 0) {
            const d1 = await readD1Batch(db, l1MissSigs, nowSec, url.origin)
            if (!d1.ok) {
                return unavailable('d1 unavailable', AI_ERROR_WAIT_S)
            }
            for (const sig of l1MissSigs) {
                const hit = d1.hits.get(sig)
                if (hit) {
                    resolvedBySig.set(sig, hit)
                    d1Hits++
                } else {
                    uncachedSigs.push(sig)
                }
            }
        }

        // Global miss: invoke Workers AI in a single batch prompt and verify every candidate against catalog providers.
        if (uncachedSigs.length > 0) {
            if (!env.TMDB_API_KEY?.trim()) {
                return unavailable('no key', AI_UNCONFIGURED_WAIT_S)
            }
            if (deps.now() < aiPausedUntil) {
                return unavailable(aiPauseReason, (aiPausedUntil - deps.now()) / 1000)
            }

            const uncachedItems = uncachedSigs.map((sig) => uniqueItems.get(sig)!)
            const model = env.AI_MODEL?.trim() || DEFAULT_AI_MODEL
            let rawAiOutput: unknown
            try {
                rawAiOutput = await runAiWithTimeout(ai, model, uncachedItems)
            } catch (err) {
                const classified = classifyAiError(err, deps.now())
                if (classified.pauseMs > 0) {
                    aiPausedUntil = deps.now() + classified.pauseMs
                    aiPauseReason = classified.reason
                }
                return unavailable(classified.reason, classified.waitS)
            }

            // Workers AI can occasionally return `{ errors: [{ code: 3036 | 5028, ... }] }` without throwing.
            if (rawAiOutput && typeof rawAiOutput === 'object' && Array.isArray((rawAiOutput as Record<string, unknown>).errors) && (rawAiOutput as { errors: unknown[] }).errors.length > 0) {
                const classified = classifyAiError(rawAiOutput, deps.now())
                if (classified.pauseMs > 0) {
                    aiPausedUntil = deps.now() + classified.pauseMs
                    aiPauseReason = classified.reason
                }
                return unavailable(classified.reason, classified.waitS)
            }

            const parsedAi = parseAiOutput(rawAiOutput, uncachedItems.length)
            if (!parsedAi) {
                return unavailable('bad ai response', AI_ERROR_WAIT_S)
            }

            const toStore: { sig: string; result: ResolveResultItem }[] = []
            for (let i = 0; i < uncachedSigs.length; i++) {
                const sig = uncachedSigs[i]
                const item = uncachedItems[i]
                const candidate = parsedAi.get(i)
                if (!candidate || (!candidate.title && !candidate.altTitle) || candidate.kind === 'unknown') {
                    const miss: ResolveResultItem = { match: false }
                    resolvedBySig.set(sig, miss)
                    toStore.push({ sig, result: miss })
                    continue
                }
                const verified = await deps.verify(item, candidate, env)
                if (verified.kind === 'blocked') {
                    return unavailable(verified.reason, verified.waitS)
                }
                const result: ResolveResultItem = verified.kind === 'matched' ? verified.value : { match: false }
                resolvedBySig.set(sig, result)
                toStore.push({ sig, result })
            }

            storeVerifiedBatch(db, url.origin, toStore, Math.floor(deps.now() / 1000))
        }

        const results: ResolveResultItem[] = items.map((_, idx) => {
            const sig = slotSigs[idx]
            if (!sig) return { match: false }
            return resolvedBySig.get(sig) ?? { match: false }
        })

        const cacheStatus = uncachedSigs.length === 0 ? 'hit' : l1Hits + d1Hits > 0 ? 'partial' : 'miss'
        return jsonResponse({ results }, 200, { 'X-Resolve-Cache': cacheStatus })
    }

    return { route }
}
