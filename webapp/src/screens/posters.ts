import { noMatchOf, pickOf, POSTERS, settings } from '../store'
import { fastNow } from '../ui/fastState'
import { isPick, withPick, type PickedAsk } from '../pick'
import { touch } from '../cacheBounds'
import type { PosterAsk } from '../rules'
import { episodeFor, overlay, readAnswer, type Guide } from '../../shared/animeGuide'
import { readSkips } from '../player/skipOnline'
import type { SkipSegment } from '../player/chapters'
import { fresh, storable } from './answerRules'

// Posters, as the apps show them: TMDB's poster for a video's cleaned title (the question the app's
// rules ask, tg/media.ts `poster`), looked up by the /tmdb worker (tmdb/handler.ts), which holds
// the key. Only for cards on screen, a few at a time like thumbnails, and kept in the Cache API
// for as long as the apps keep an answer (MetaKeep): 60 days found, 7 days "nothing matched".
// When a file name does not match directly (or only has an episode code in a channel or supergroup),
// up to 8 pending misses per chat are batched to `POST /tmdb/resolve` with PII-scrubbed words.
// A failure of any kind, a throttle or a TMDB/AI outage included, leaves the card its thumbnail and
// is never kept; after one the page stops asking for a while.
//
// The detail page asks for more of the same title (overview, genres, cast, trailer: MetaInfo and
// MetaExtras), by the id the poster answer gave, and under the same rules.

/** MetaApis.POSTER_SIZE: the size a card draws; a small card takes the lighter w185. */
export type PosterSize = 'w185' | 'w342'
/** The wide picture: w300 to show at once on the carousel and a video's page, w780 to replace it. */
export type BackdropSize = 'w300' | 'w780'
const PARALLEL = 8
const IMAGE_PARALLEL = 4
/** Extra lanes for what the viewer is looking at (the carousel, a video's page), past the cards' queue. */
const PRIORITY_LANES = 2
const RESOLVE_BATCH_MAX = 8
const RESOLVE_COALESCE_MS = 20

/** Telegram Bot API / mtcute channel & supergroup ID ceiling (-100...); positive IDs are 1:1 user/bot/self chats. */
const CHANNEL_ID_BASE = -1_000_000_000_000
const SECRET_CHAT_CEILING = -1_990_000_000_000

/** Asks the carousel and a video's page make: past the cards' queue, ahead of it when the lanes are full. */
export interface Want {
    priority?: boolean
}

export interface ResolvePayloadItem {
    name: string
    caption?: string | null
    chat?: string | null
    year?: number | null
    season?: number | null
    episode?: number | null
    durationSec?: number
    languages?: string[]
    hints?: string[]
    anime?: boolean
}

interface ResolveMeta {
    chatKey: number
    payload: ResolvePayloadItem
    resolveOnly: boolean
}

/** `long`: the video is a minute or more, the least its length can back another name with (MetaQuery.usesDuration). */
type DatedAsk = PickedAsk & { durationMin?: number; long?: boolean; resolveSig?: string }

const withDuration = new WeakMap<PosterAsk, Map<number, DatedAsk>>()
const resolveMetaByAsk = new WeakMap<PosterAsk, ResolveMeta>()
const fallbackAsks = new Map<string, DatedAsk>()
const FALLBACK_CACHE_MAX = 2_048

const SCRUB_HEAD_MAX = 1024
const EMAIL_RE = /[\p{L}\p{N}._%+-]+@[\p{L}\p{N}.-]+\.\p{L}{2,}/gu
const TG_LINK_RE = /(?:https?:\/\/)?(?:t\.me|telegram\.me|telegram\.dog)\/\S*/giu
const WEB_URL_RE = /\b(?:https?:\/\/|www\.)\S+/giu
const HANDLE_RE = /@[\p{L}\p{N}_]{2,}/gu
const DATE_TOKEN_RE = /(?:19|20)\d{2}[ .-]\d{2}[ .-]\d{2}|\d{2}[ .-]\d{2}[ .-](?:19|20)\d{2}/g
const PHONE_TOKEN_RE = /(?<![\p{L}\p{N}])\+?\(?\d[\d\s().-]{6,}\d(?![\p{L}\p{N}])/gu
const HEX_OR_UUID_RE = /\b[0-9a-f]{16,}\b|\b[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\b/gi
const CRC_TAG_RE = /\[[0-9a-f]{8}\]/gi
const EXT_RE = /\.(?:mkv|mp4|m4v|mov|webm|avi|ts|m2ts|wmv|flv|3gp|mpg|mpeg|ogv)(?:\.(?:part\d+|\d{3}|zip|rar))?$/i
const SPACE_RUN_RE = /\s+/g
const IG_ID_RE = /^AQ[MNOP][A-Za-z0-9_-]{40,}$/
const PERSONAL_CLIP_PATTERNS: readonly RegExp[] = [
    /^(?:vid|img|mov|pxl|mvimg|dsc|dscn|dscf|mvi|dji|gopr|gx\d{2}|gh\d{2}|sam|c\d{3,4}|svid|video|movie|clip|file|document|telegram|tg|record|recording|screen[ _-]?record(?:ing)?|screenrecorder|rpreplay(?:[ _-]?final)?|whatsapp[ _-]?video|wa|snapchat|inshot|capcut|trimmed|vn\d{2,4}|aud|voice)[ _.-]*(?:\d[\d _.:-]*|(?:at[ _]\d[\d _.:-]*(?: ?[ap]m)?)|wa\d+|\(\d+\)|[0-9a-f]{6,})+$/i,
    /^(?:whatsapp[ _-]?video|screen[ _-]?record(?:ing)?|screenrecorder|rpreplay(?:[ _-]?final)?|camera|my[ _-]?video|new[ _-]?video|untitled|video|vid|movie|clip|file|recording|download)(?:[ _.-]*\(?\d+\)?)?$/i,
    /^[\d _.:-]+$/,
    /^[0-9a-f]{16,}$/i,
    /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i,
]
const BARE_GENERIC_WORDS = new Set([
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
const EP_CODE_RE =
    /\bS(\d{1,2})\s?E(\d{1,4})\b|\b(\d{1,2})x(\d{2,3})\b|\b(?:ep|episode|e)\.?\s?(\d{1,4})\b|\s-\s(\d{1,4})(?:v\d)?(?:\s|\(|\[|$)/i
const SEASON_ONLY_RE = /\b(?:season|s)\.?\s?(\d{1,2})\b/i
const YEAR_TOKEN_RE = /\b(19\d{2}|20\d{2})\b/
const BARE_SERIES_WORDS_RE =
    /^(?:s\d{1,2}\s*e\d{1,4}(?:\s*e?\d{1,4})?|\d{1,2}x\d{2,3}|(?:ep|episode|e|part|pt)\.?\s*\d{1,4}|(?:season|s)\.?\s*\d{1,2}(?:\s*complete)?)(?:\s+(?:480p|540p|720p|1080p|1440p|2160p|4k|hd|fhd|uhd|web|webrip|webdl|bluray|hdrip|x264|x265|hevc|avc|aac|esub|esubs|sub|dub|dual|multi))*$/i

function safeHead(text: string, max: number): string {
    if (text.length <= max) return text
    const code = text.charCodeAt(max - 1)
    return text.slice(0, code >= 0xd800 && code <= 0xdbff ? max - 1 : max)
}

function looksLikeIdToken(word: string): boolean {
    if (word.length < 11 || word.length > 128) return false
    let hasDigit = false
    let hasLetter = false
    let allHex = word.length >= 16
    let prev = -2
    let changes = 0
    for (let i = 0; i < word.length; i++) {
        const c = word.charCodeAt(i)
        const k = c >= 48 && c <= 57 ? 0 : c >= 65 && c <= 90 ? 1 : (c >= 97 && c <= 122) || c > 127 ? 2 : c === 43 || c === 95 || c === 45 ? 3 : -1
        if (k < 0) return false
        if (k === 0) hasDigit = true
        else if (k === 1 || k === 2) hasLetter = true
        if (allHex && !((c >= 48 && c <= 57) || (c >= 65 && c <= 70) || (c >= 97 && c <= 102))) allHex = false
        if (i > 0 && k !== prev) changes++
        prev = k
    }
    if (!hasDigit || !hasLetter) return false
    return allHex || changes * 2 >= word.length
}

/** True for camera, screen-recorder, messenger or random-ID filenames (`VID_`, `IMG_`, `PXL_`, `DSC_`, `WhatsApp Video`, `Screen Recording`, etc.). */
export function isPersonalClip(rawName: string | null | undefined): boolean {
    const trimmed = safeHead((rawName ?? '').trim(), SCRUB_HEAD_MAX)
    if (!trimmed) return true
    const withoutExt = trimmed.replace(EXT_RE, '').trim()
    const dot = withoutExt.lastIndexOf('.')
    const stem = (dot > 0 && withoutExt.length - dot <= 5 ? withoutExt.slice(0, dot) : withoutExt).trim()
    if (!stem) return true
    if (IG_ID_RE.test(stem)) return true
    if (!/\s/.test(stem) && stem.length >= 16 && looksLikeIdToken(stem)) return true
    const words = stem.replace(/[._-]+/g, ' ').replace(SPACE_RUN_RE, ' ').trim()
    if (BARE_GENERIC_WORDS.has(words.toLowerCase())) return true
    return PERSONAL_CLIP_PATTERNS.some((re) => re.test(stem) || re.test(words))
}

/** Scrubs emails, phone numbers (preserving dates), @handles, URLs, hashes and embedded IDs (`TitleReport.scrub` parity). */
export function scrubResolveText(raw: string | null | undefined, maxChars = 255): string {
    if (!raw) return ''
    let out = safeHead(raw, SCRUB_HEAD_MAX)
        .replace(EXT_RE, ' ')
        .replace(EMAIL_RE, ' ')
        .replace(TG_LINK_RE, ' ')
        .replace(WEB_URL_RE, ' ')
        .replace(PHONE_TOKEN_RE, (m) => {
            const dates = m.match(DATE_TOKEN_RE)
            const rest = m.replace(DATE_TOKEN_RE, '')
            let digits = 0
            for (let i = 0; i < rest.length; i++) {
                const c = rest.charCodeAt(i)
                if (c >= 48 && c <= 57) digits++
            }
            if (digits < (rest.trimStart().startsWith('+') ? 8 : 10)) return m
            return dates ? ` ${dates.join(' ')} ` : ' '
        })
        .replace(HANDLE_RE, ' ')
        .replace(HEX_OR_UUID_RE, ' ')
        .replace(CRC_TAG_RE, ' ')
    const parts = out.split(/\s+/).filter(Boolean)
    const kept = parts.length > 1 ? parts.filter((tok) => !looksLikeIdToken(tok.replace(/^[[(]+|[\])]+$/g, ''))) : parts
    out = (kept.length ? kept : parts).join(' ').replace(SPACE_RUN_RE, ' ').trim()
    return safeHead(out, maxChars).trim()
}

/**
 * Returns the PII-scrubbed channel/supergroup/topic title ONLY for negative `-100...` channel/supergroup IDs,
 * NEVER for 1:1 private people/user/bot/Saved Messages chats (`chatId >= 0`) or secret chats.
 */
export function scrubChannelTitle(chatId: number, chatTitle: string | null | undefined): string | null {
    if (!Number.isFinite(chatId) || chatId >= CHANNEL_ID_BASE || chatId <= SECRET_CHAT_CEILING) return null
    const clean = scrubResolveText(chatTitle, 100)
    return clean && /\p{L}{2,}/u.test(clean) ? clean : null
}

function fnvHex(text: string): string {
    let a = 0x811c9dc5
    let b = 0x01000193
    for (let i = 0; i < text.length; i++) {
        const c = text.charCodeAt(i)
        a = Math.imul(a ^ (c & 0xff), 0x01000193)
        b = Math.imul(b ^ ((c >>> 8) & 0xff), 0x85ebca6b) ^ (b >>> 13)
    }
    return (a >>> 0).toString(16).padStart(8, '0') + (b >>> 0).toString(16).padStart(8, '0')
}

function durationMinutes(durationSec: number | undefined): number | null {
    if (typeof durationSec !== 'number' || !Number.isFinite(durationSec) || durationSec < 30) return null
    const min = Math.round(durationSec / 60)
    return min >= 1 && min <= 10_000 ? min : null
}

function parseEpisodeCode(code: string | null | undefined, rawText: string): { season: number | null; episode: number | null } {
    if (code) {
        const m = /^S(\d{1,4})E(\d{1,5})$/i.exec(code.trim())
        if (m) return { season: Number(m[1]), episode: Number(m[2]) }
    }
    const found = EP_CODE_RE.exec(rawText)
    if (found) {
        if (found[1] && found[2]) return { season: Number(found[1]), episode: Number(found[2]) }
        if (found[3] && found[4]) return { season: Number(found[3]), episode: Number(found[4]) }
        const ep = Number(found[5] ?? found[6])
        if (Number.isInteger(ep) && ep >= 0 && ep <= 99_999) {
            const sMatch = SEASON_ONLY_RE.exec(rawText)
            return { season: sMatch ? Number(sMatch[1]) : 1, episode: ep }
        }
    }
    const seasonOnly = SEASON_ONLY_RE.exec(rawText)
    return { season: seasonOnly ? Number(seasonOnly[1]) : null, episode: null }
}

interface AskableItem {
    chatId: number
    messageId: number
    poster: PosterAsk | null
    title: string
    duration?: number
    fileName?: string
    chat?: string
}

const PROMO_WORDS = new Set([
    'superhit', 'blockbuster', 'exclusive', 'official', 'full', 'watch', 'online', 'presents',
    'present', 'uncut', 'unrated', 'dubbed', 'subbed', 'noisy', 'release', 'promo', 'special',
    'collection', 'complete', 'latest', 'hd', 'hq', 'camrip', 'pre', 'clean', 'print',
])
const CLUTTER_RE = /@[\p{L}\p{N}_]{2,}|(?:https?:\/\/|www\.|t\.me\/|telegram\.me\/)\S+|\[[^\]]+\]|\{[^}]+\}|\|/iu
const GLUED_ALNUM_RE = /\p{L}+\d+|\d+\p{L}+/u

function isLowParseConfidenceWeb(rawFile: string, rawDisplay: string, askTitle: string, askYear: number | null | undefined): boolean {
    const stem = rawFile.replace(EXT_RE, '').trim()
    if ((stem.length >= 58 && stem.length <= 66) || stem.endsWith('...') || stem.endsWith('\u2026')) return true
    if (CLUTTER_RE.test(rawFile) || CLUTTER_RE.test(rawDisplay)) return true
    if (rawFile.split(/[\s._-]+/).some((w) => looksLikeIdToken(w))) return true
    if (askTitle.split(/\s+/).some((w) => looksLikeIdToken(w) || GLUED_ALNUM_RE.test(w))) return true
    const words = askTitle.toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim().split(/\s+/).filter(Boolean)
    if (words.some((w) => PROMO_WORDS.has(w))) return true
    if ((!askYear && words.length > 5) || words.length >= 5) return true
    return false
}

function buildResolveMetaForAsk(item: AskableItem, ask: DatedAsk): ResolveMeta | null {
    if (ask.picked || ask.tmdbId || ask.imdbId) return null
    const rawFile = (item.fileName ?? '').trim()
    const rawDisplay = (item.title ?? '').trim()
    const filePersonal = !rawFile || isPersonalClip(rawFile)
    const displayPersonal = !rawDisplay || isPersonalClip(rawDisplay)
    if (filePersonal && displayPersonal) return null

    const cleanName = !filePersonal ? scrubResolveText(rawFile, 255) : scrubResolveText(rawDisplay, 255)
    const cleanCaption =
        !filePersonal && !displayPersonal && rawDisplay.toLowerCase() !== rawFile.replace(EXT_RE, '').trim().toLowerCase()
            ? scrubResolveText(rawDisplay, 300)
            : null
    if (!cleanName && !cleanCaption) return null

    const cleanChat = scrubChannelTitle(item.chatId, item.chat)
    if (!cleanChat && !isLowParseConfidenceWeb(rawFile || rawDisplay, rawDisplay, ask.title, ask.year)) {
        return null
    }
    const { season, episode } = parseEpisodeCode(ask.episode, `${rawFile} ${rawDisplay}`)
    const durSec = typeof item.duration === 'number' && Number.isFinite(item.duration) && item.duration > 0 ? Math.min(86_400, Math.round(item.duration)) : 0
    return {
        chatKey: Number.isFinite(item.chatId) ? item.chatId : 0,
        resolveOnly: false,
        payload: {
            name: cleanName || cleanCaption || ask.title,
            ...(cleanCaption && cleanCaption !== cleanName ? { caption: cleanCaption } : {}),
            ...(cleanChat ? { chat: cleanChat } : {}),
            ...(ask.year ? { year: ask.year } : {}),
            ...(season !== null ? { season } : {}),
            ...(episode !== null ? { episode } : {}),
            ...(durSec >= 60 ? { durationSec: durSec } : {}),
            ...(ask.languages.length ? { languages: [...ask.languages].slice(0, 8) } : {}),
            ...(ask.hints.length ? { hints: [...ask.hints].slice(0, 4) } : {}),
            ...(ask.anime ? { anime: true } : {}),
        },
    }
}

function buildFallbackAsk(item: AskableItem): DatedAsk | null {
    const rawFile = (item.fileName ?? '').trim()
    const rawDisplay = (item.title ?? '').trim()
    const filePersonal = !rawFile || isPersonalClip(rawFile)
    const displayPersonal = !rawDisplay || isPersonalClip(rawDisplay)
    if (filePersonal && displayPersonal) return null

    const cleanName = !filePersonal ? scrubResolveText(rawFile, 255) : ''
    const cleanDisplay = !displayPersonal ? scrubResolveText(rawDisplay, 300) : ''
    const primary = cleanName || cleanDisplay
    if (!primary) return null
    const secondary = cleanName && cleanDisplay && cleanDisplay.toLowerCase() !== cleanName.toLowerCase() ? cleanDisplay : null

    const cleanChat = scrubChannelTitle(item.chatId, item.chat)
    const normPrimary = primary.toLowerCase().replace(/[^\p{L}\p{N}]+/gu, ' ').trim()
    const bareSeries = BARE_SERIES_WORDS_RE.test(normPrimary)
    // Bare `S01E01.mkv` without a channel/supergroup title (e.g. 1:1 private chat) cannot identify a show.
    if (bareSeries && !cleanChat) return null
    // Require letters (not just bare numbers/resolutions like "1080p.mkv").
    const hasWords = /\p{L}{2,}/u.test(bareSeries ? (cleanChat ?? '') : primary)
    if (!hasWords) return null

    // "_" parts words in a file name, and \b counts it as a letter (MediaText.separated).
    const combined = `${rawFile} ${rawDisplay}`.replaceAll('_', ' ')
    const { season, episode } = parseEpisodeCode(null, combined)
    const series = bareSeries || season !== null || episode !== null
    const yearMatch = !series ? YEAR_TOKEN_RE.exec(combined) : null
    const year = yearMatch ? Number(yearMatch[1]) : null
    const durSec = typeof item.duration === 'number' && Number.isFinite(item.duration) && item.duration > 0 ? Math.min(86_400, Math.round(item.duration)) : 0
    // Without year, episode marker or container duration >= 60s, MetaConfidence can never accept a match.
    if (year === null && !series && durSec < 60) return null

    const sig = fnvHex(`${primary}|${secondary ?? ''}|${cleanChat ?? ''}|${year ?? ''}|${season ?? ''}|${episode ?? ''}|${year === null && !series ? Math.round(durSec / 60) : ''}`)
    const cacheId = `${item.chatId}:${item.messageId}:${sig}`
    const existing = fallbackAsks.get(cacheId)
    if (existing) return existing

    if (fallbackAsks.size >= FALLBACK_CACHE_MAX) fallbackAsks.clear()
    const durationMin = durationMinutes(item.duration)
    const fallbackTitle = bareSeries && cleanChat ? cleanChat : primary
    const created: DatedAsk = {
        title: fallbackTitle,
        year,
        kind: series ? 'show' : 'film',
        tmdbId: null,
        imdbId: null,
        series,
        anime: /^\s*\[[^\]]{2,40}\]/.test(rawFile) || /\s-\s\d{1,4}(?:v\d)?(?:\s|\(|\[|$)/.test(rawFile),
        languages: [],
        hints: [],
        others: [],
        episode: series && episode !== null ? `S${String(season ?? 1).padStart(2, '0')}E${String(episode).padStart(2, '0')}` : null,
        ...(durationMin && year === null && !series ? { durationMin } : {}),
        resolveSig: sig,
    }
    resolveMetaByAsk.set(created, {
        chatKey: Number.isFinite(item.chatId) ? item.chatId : 0,
        resolveOnly: true,
        payload: {
            name: primary,
            ...(secondary ? { caption: secondary } : {}),
            ...(cleanChat ? { chat: cleanChat } : {}),
            ...(year !== null ? { year } : {}),
            ...(season !== null ? { season } : {}),
            ...(episode !== null ? { episode } : {}),
            ...(durSec >= 60 ? { durationSec: durSec } : {}),
            ...(created.anime ? { anime: true } : {}),
        },
    })
    fallbackAsks.set(cacheId, created)
    return created
}

/**
 * The poster question for `item`: the one its name asks (item.poster), or, where the viewer chose
 * a title for it ("Choose the right poster"), that title by its id, or a resolve-only fallback ask
 * for a bare episode in a channel/supergroup or noisy low-confidence file. Read in an effect or a
 * memo it tracks the picks, so a card, the hero and the video's page redraw at once with the pick.
 * Null when the name asks nothing (including personal/camera clips and 1:1 bare episodes) and nothing was picked.
 */
export function askOf(item: AskableItem): PickedAsk | null {
    // "No match" (the apps' Wrong match) beats everything: nothing is asked, the file's own name and picture stay.
    if (noMatchOf(item.chatId, item.messageId)) return null
    const pick = pickOf(item.chatId, item.messageId)
    if (pick) return withPick(item.poster, pick, item.title)
    const poster = item.poster
    if (!poster) return buildFallbackAsk(item)
    let out: DatedAsk = poster
    const long = (item.duration ?? 0) >= 60
    const yearless = !poster.year || (long && !!poster.others?.some((o) => !o.year))
    if (yearless && !poster.series && !poster.tmdbId && !poster.imdbId) {
        const durationMin = durationMinutes(item.duration)
        if (durationMin) {
            let byMin = withDuration.get(poster)
            if (!byMin) {
                byMin = new Map()
                withDuration.set(poster, byMin)
            }
            // 45 seconds and 60 are both one minute: only the second may ask by length alone.
            const at = long ? durationMin : -durationMin
            let wrapped = byMin.get(at)
            if (!wrapped) {
                wrapped = { ...poster, durationMin, long }
                byMin.set(at, wrapped)
            }
            out = wrapped
        }
    }
    const meta = buildResolveMetaForAsk(item, out)
    if (meta) resolveMetaByAsk.set(out, meta)
    return out
}

/**
 * The chat language hints as `h=`: ISO 639-1 codes only, the first four, sorted so one set is one key.
 * The rules hand them over; a pick (asked by id) and old kept asks have none. Null for none.
 */
export function hintsParam(hints: readonly string[] | null | undefined): string | null {
    if (!Array.isArray(hints)) return null
    const codes = [...new Set(hints.filter((h): h is string => typeof h === 'string' && /^[a-z]{2}$/.test(h)))].slice(0, 4).sort()
    return codes.length ? codes.join(',') : null
}

/** The question as the worker takes it. */
function query(a: DatedAsk): string {
    if (a.resolveSig) {
        const rq = new URLSearchParams({ r: a.resolveSig, k: a.kind })
        if (a.durationMin && !a.year && !a.series) rq.set('d', String(Math.round(a.durationMin)))
        return rq.toString()
    }
    const q = new URLSearchParams({ k: a.kind, t: a.title })
    if (a.picked && a.tmdbId) q.set('p', '1')
    if (a.year) q.set('y', String(a.year))
    if (a.tmdbId) q.set('id', String(a.tmdbId))
    else if (a.imdbId) q.set('i', a.imdbId)
    if (a.series) q.set('s', '1')
    if (a.anime) q.set('a', '1')
    if (a.languages.length) q.set('l', a.languages.join(','))
    // The chat title's languages (HX24): sent only when there are some, so the keys of chats with none stay as they were.
    const hints = hintsParam(a.hints)
    if (hints) q.set('h', hints)
    if (!a.picked && !a.year && !a.series && !a.tmdbId && !a.imdbId && a.durationMin && a.durationMin >= 1 && a.durationMin <= 10_000) {
        q.set('d', String(Math.round(a.durationMin)))
    }
    return q.toString()
}

/**
 * What this session keeps an ask's picture under: its question, and its other names when it has some, so two
 * videos of one file name and different captions are not drawn with one answer.
 */
function sharedKey(a: DatedAsk): string {
    const q = query(a)
    return a.others?.length ? `${q}|${JSON.stringify(a.others)}${a.long ? '|l' : ''}` : q
}

/**
 * The ask's other names (MetaQuery.others) as asks of their own: a film each, asked only after a miss, and only
 * with a year or a length to back it, never on a title alone.
 */
function otherAsks(a: DatedAsk): DatedAsk[] {
    if (a.picked || a.tmdbId || a.resolveSig) return []
    return (a.others ?? []).filter((o) => o.year || a.long).map((o) => ({
        title: o.title,
        year: o.year ?? null,
        kind: 'film',
        tmdbId: null,
        imdbId: null,
        series: false,
        anime: false,
        languages: a.languages,
        hints: a.hints,
        others: [],
        episode: null,
        ...(a.durationMin && !o.year ? { durationMin: a.durationMin } : {}),
    }))
}

/** Stable string key for a poster ask, empty when there is none. */
export function posterKey(a: PosterAsk | null | undefined): string {
    return a ? sharedKey(a as DatedAsk) : ''
}

export type BatchResolveOutcome<T> = { status: 'ok'; answer: T } | { status: 'unavailable' }

/**
 * Per-chat micro-batch coalescer for `POST /tmdb/resolve` (max 8 items per batch): opening a chat
 * with 8 noisy/unmatched files coalesces them into 1 batch POST and pauses cleanly on `503 Retry-After`.
 */
export function createResolveBatcher<T extends { match: boolean }>(deps: {
    fetch: (input: string, init: RequestInit) => Promise<Response>
    now: () => number
    schedule: (fn: () => void, ms: number) => unknown
    cancel?: (timer: unknown) => void
    isEnabled: () => boolean
}) {
    interface Waiter {
        itemKey: string
        payload: ResolvePayloadItem
        done: (out: BatchResolveOutcome<T>) => void
    }
    interface Bucket {
        timer: unknown | null
        items: Waiter[]
    }

    const buckets = new Map<number, Bucket>()
    let resolvePausedUntil = 0

    async function sendChunk(chunk: Waiter[]): Promise<void> {
        if (!chunk.length) return
        if (!deps.isEnabled() || deps.now() < resolvePausedUntil) {
            for (const w of chunk) w.done({ status: 'unavailable' })
            return
        }
        // Deduplicate identical payloads inside the <=8 chunk.
        const uniquePayloads: ResolvePayloadItem[] = []
        const keyToIndex = new Map<string, number>()
        for (const w of chunk) {
            if (!keyToIndex.has(w.itemKey)) {
                keyToIndex.set(w.itemKey, uniquePayloads.length)
                uniquePayloads.push(w.payload)
            }
        }
        let response: Response
        try {
            response = await deps.fetch('/tmdb/resolve', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
                body: JSON.stringify({ items: uniquePayloads }),
            })
        } catch {
            resolvePausedUntil = deps.now() + 15_000
            for (const w of chunk) w.done({ status: 'unavailable' })
            return
        }
        if (response.status === 503 || response.status === 429) {
            const waitS = Math.min(3600, Math.max(5, Number(response.headers.get('retry-after')) || 30))
            resolvePausedUntil = deps.now() + waitS * 1000
            for (const w of chunk) w.done({ status: 'unavailable' })
            return
        }
        if (!response.ok) {
            for (const w of chunk) w.done({ status: 'unavailable' })
            return
        }
        const body = (await response.json().catch(() => null)) as { results?: unknown[] } | null
        if (!body || !Array.isArray(body.results) || body.results.length !== uniquePayloads.length) {
            for (const w of chunk) w.done({ status: 'unavailable' })
            return
        }
        for (const w of chunk) {
            const idx = keyToIndex.get(w.itemKey)!
            const raw = body.results[idx]
            if (raw && typeof raw === 'object' && typeof (raw as { match?: unknown }).match === 'boolean') {
                w.done({ status: 'ok', answer: raw as T })
            } else {
                w.done({ status: 'unavailable' })
            }
        }
    }

    function drainBucket(chatKey: number): void {
        const bucket = buckets.get(chatKey)
        if (!bucket) return
        bucket.timer = null
        while (bucket.items.length > 0) {
            const chunk = bucket.items.splice(0, RESOLVE_BATCH_MAX)
            void sendChunk(chunk)
        }
        if (bucket.items.length === 0) buckets.delete(chatKey)
    }

    return {
        isPaused: () => deps.now() < resolvePausedUntil,
        enqueue(chatKey: number, payload: ResolvePayloadItem): Promise<BatchResolveOutcome<T>> {
            if (!deps.isEnabled() || deps.now() < resolvePausedUntil) {
                return Promise.resolve({ status: 'unavailable' })
            }
            const itemKey = JSON.stringify(payload)
            return new Promise<BatchResolveOutcome<T>>((done) => {
                let bucket = buckets.get(chatKey)
                if (!bucket) {
                    bucket = { timer: null, items: [] }
                    buckets.set(chatKey, bucket)
                }
                bucket.items.push({ itemKey, payload, done })
                if (bucket.items.length >= RESOLVE_BATCH_MAX) {
                    const chunk = bucket.items.splice(0, RESOLVE_BATCH_MAX)
                    if (bucket.items.length === 0) {
                        if (bucket.timer !== null) {
                            deps.cancel?.(bucket.timer)
                            bucket.timer = null
                        }
                        buckets.delete(chatKey)
                    }
                    void sendChunk(chunk)
                    return
                }
                if (bucket.timer === null) {
                    bucket.timer = deps.schedule(() => drainBucket(chatKey), RESOLVE_COALESCE_MS)
                }
            })
        },
    }
}

/** True when a poster answer came from TVmaze rather than TMDB or AniList (so `/tmdb/extras` must not query TMDB with its ID). */
export function isTvmazeAnswer(found: { provider?: string; source?: string } | null | undefined): boolean {
    return found?.provider === 'tvmaze' || found?.source === 'tvmaze'
}

/** Builds `/tmdb/extras` URL for TMDB or AniList matches, or null when `found` is unmatched or from TVmaze. */
export function extrasUrlFor(
    found: { match?: boolean; id?: string; kind?: 'film' | 'show'; provider?: string; source?: string } | null | undefined,
    episode: { season: number; episode: number } | null,
    regionCode: string,
): string | null {
    if (!found?.match || !found.id || !found.kind || isTvmazeAnswer(found)) return null
    const q = new URLSearchParams({ k: found.kind, id: found.id, r: regionCode })
    if (found.source === 'anilist' || found.provider === 'anilist') q.set('a', '1')
    if (found.kind === 'show' && episode) {
        q.set('s', String(episode.season))
        q.set('e', String(episode.episode))
    }
    return `/tmdb/extras?${q}`
}

/** One title the picker lists, as /tmdb/search answers it (tmdb/choices.ts). */
export interface Choice {
    id: number
    kind: 'film' | 'show'
    title: string
    year: number | null
    language: string
    overview: string
    poster: string | null
}

/** Why the picker has no list to show: TMDB could not be asked or answered nothing usable (Try again). */
export class ChoicesError extends Error {}

/**
 * The titles TMDB has that `a`'s name could mean, for "Choose the right poster". Not kept: asked
 * when the picker opens, by the cleaned title, never per card. Rejects with a ChoicesError.
 */
export async function loadChoices(a: Pick<PosterAsk, 'kind' | 'title' | 'year' | 'languages'>): Promise<Choice[]> {
    if (Date.now() < pausedUntil) throw new ChoicesError('paused')
    const q = new URLSearchParams({ k: a.kind, t: a.title })
    if (a.year) q.set('y', String(a.year))
    if (a.languages.length) q.set('l', a.languages.join(','))
    let response: Response
    try {
        response = await fetch(`/tmdb/search?${q}`)
    } catch {
        throw new ChoicesError('offline')
    }
    if (response.status === 503 || response.status === 429) {
        // The picker's own Try again is the viewer's choice; the page-wide pause is for the cards.
        pause(Math.max(5, Number(response.headers.get('retry-after')) || 0) * 1000)
        throw new ChoicesError('unavailable')
    }
    if (!response.ok) throw new ChoicesError(`status ${response.status}`)
    const body = (await response.json().catch(() => null)) as { choices?: unknown } | null
    if (!body || !Array.isArray(body.choices)) throw new ChoicesError('bad answer')
    return (body.choices as Choice[]).filter((c) => c && isPick({ id: c.id, kind: c.kind }) && typeof c.title === 'string')
}

/** The worker's poster answer: the title it matched, and what MetaInfo keeps of it. */
export interface Answer {
    match: boolean
    provider?: 'tmdb' | 'anilist' | 'tvmaze'
    id?: string
    kind?: 'film' | 'show'
    title?: string
    year?: number | null
    /** The day the title came out, "YYYY-MM-DD"; absent when unknown. */
    released?: string
    poster?: string | null
    /** The wide picture's file; answers kept before it was added have none. */
    backdrop?: string | null
    /** The overview, in English. */
    overview?: string
    /** TMDB's genre ids, and AniList's and TVmaze's genre words; answers kept before them have neither. */
    genreIds?: number[]
    genres?: string[]
    /** Set to "anilist" when AniList matched the title, or "tvmaze" for an unbridged TVmaze show. */
    source?: 'anilist' | 'tvmaze'
}

/** The detail page's second helping (MetaExtras), as the worker's /tmdb/extras answers. */
export interface Extras {
    found: boolean
    genres?: string[]
    runtime?: number | null
    seasons?: number | null
    rating?: number | null
    certification?: string | null
    directors?: string[]
    creators?: string[]
    cast?: { name: string; role: string; photo: string | null }[]
    trailer?: string | null
    ended?: boolean
    imdb?: string | null
    /** The title logo's file; null for none. Answers kept before it was added lack the field. */
    logo?: string | null
    /** A show's seasons and the next episode to air (T9); answers kept before it was added lack both. */
    seasonList?: { number: number; episodes: number; airDate: string | null }[]
    next?: { season: number; episode: number; airDate: string } | null
    episode?: { name: string; overview: string; still: string | null }
    /** The TMDB episode group whose split `seasonList` and `next` follow (a show TMDB lists as one season), with TMDB's own beside it. */
    seasonGroup?: string | null
    listedSeasons?: { number: number; episodes: number; airDate: string | null }[]
    listedNext?: { season: number; episode: number; airDate: string } | null
    /** The answer was made knowing the show's episode groups; one kept before lacks it and is asked again. */
    groupsRead?: boolean
}

let pausedUntil = 0
const pause = (ms: number) => (pausedUntil = Date.now() + ms)

async function open(): Promise<Cache | undefined> {
    return globalThis.caches?.open(POSTERS).catch(() => undefined)
}

const inflight = new Map<string, Promise<unknown>>()

/** The worker's answer at `url`: the same lookup made twice at once is made once. */
function ask<T extends { match?: boolean; found?: boolean }>(url: string): Promise<T> {
    let p = inflight.get(url) as Promise<T> | undefined
    if (!p) {
        p = fetchAnswer<T>(url).finally(() => inflight.delete(url))
        inflight.set(url, p)
    }
    return p
}

/** The answer at `url` only if the Cache API holds a fresh one: never the network. */
async function kept<T extends { match?: boolean; found?: boolean }>(url: string): Promise<T | null> {
    const cache = await open()
    const hit = await cache?.match(url).catch(() => undefined)
    if (!hit) return null
    const body = (await hit.clone().json().catch(() => null)) as T | null
    return body && typeof body === 'object' && fresh(url, body, Number(hit.headers.get('x-saved'))) ? body : null
}

/** The worker's answer at `url`, from the Cache API while fresh, else asked and kept. Failures are not kept. */
async function fetchAnswer<T extends { match?: boolean; found?: boolean }>(url: string): Promise<T> {
    const cache = await open()
    const hit = await cache?.match(url).catch(() => undefined)
    if (hit) {
        touch(POSTERS, url)
        const saved = Number(hit.headers.get('x-saved'))
        const body = (await hit.clone().json().catch(() => null)) as T | null
        if (body && fresh(url, body, saved)) return body
    }
    if (Date.now() < pausedUntil) throw new Error('paused')
    let response: Response
    try {
        response = await fetch(url)
    } catch (e) {
        pause(15_000)
        throw e
    }
    if (response.status === 503 || response.status === 429) {
        pause(Math.max(30, Number(response.headers.get('retry-after')) || 0) * 1000)
        throw new Error(`posters unavailable (${response.status})`)
    }
    if (!response.ok) throw new Error(`posters ${response.status}`)
    const text = await response.text()
    const body = JSON.parse(text) as T
    // An answer the worker marks no-store is a stopgap (a split it could not read): shown, never kept.
    if (!storable(response.headers.get('cache-control'))) return body
    cache?.put(url, new Response(text, { headers: { 'Content-Type': 'application/json', 'x-saved': String(Date.now()) } })).then(() => touch(POSTERS, url, text.length), () => {})
    return body
}

const resolveBatcher = createResolveBatcher<Answer>({
    fetch: (input, init) => fetch(input, init),
    now: () => Date.now(),
    schedule: (fn, ms) => globalThis.setTimeout(fn, ms),
    cancel: (t) => globalThis.clearTimeout(t as ReturnType<typeof setTimeout>),
    isEnabled: () => settings().posters,
})

const unsettledPosterUrls = new Set<string>()

function fallbackMetaFromAsk(a: DatedAsk): ResolveMeta | null {
    if (a.picked || a.tmdbId || a.imdbId || isPersonalClip(a.title)) return null
    if (!a.resolveSig && !isLowParseConfidenceWeb(a.title, a.title, a.title, a.year)) return null
    const clean = scrubResolveText(a.title, 255)
    if (!clean) return null
    const { season, episode } = parseEpisodeCode(a.episode, a.title)
    return {
        chatKey: 0,
        resolveOnly: Boolean(a.resolveSig),
        payload: {
            name: clean,
            ...(a.year ? { year: a.year } : {}),
            ...(season !== null ? { season } : {}),
            ...(episode !== null ? { episode } : {}),
            ...(a.durationMin && !a.year && !a.series ? { durationSec: Math.round(a.durationMin * 60) } : {}),
            ...(a.languages.length ? { languages: [...a.languages].slice(0, 8) } : {}),
            ...(a.hints.length ? { hints: [...a.hints].slice(0, 4) } : {}),
            ...(a.anime ? { anime: true } : {}),
        },
    }
}

async function storeCachedAnswer(cache: Cache | undefined, url: string, value: unknown): Promise<void> {
    if (!cache) return
    const text = JSON.stringify(value)
    await cache
        .put(url, new Response(text, { headers: { 'Content-Type': 'application/json', 'x-saved': String(Date.now()) } }))
        .then(
            () => touch(POSTERS, url, text.length),
            () => {},
        )
}

/** The poster answer for `a`, falling back to per-chat batch-8 `POST /tmdb/resolve` on deterministic miss. */
export function answer(a: PosterAsk): Promise<Answer> {
    if (!settings().posters) return Promise.resolve({ match: false })
    const dated = a as DatedAsk
    const url = `/tmdb/poster?${query(dated)}`
    const key = `/tmdb/poster?${sharedKey(dated)}`
    let p = inflight.get(key) as Promise<Answer> | undefined
    if (!p) {
        p = firstMatch(dated, url).finally(() => inflight.delete(key))
        inflight.set(key, p)
    }
    return p
}

/** True when `found` is the very title and year `other` states, "&", "and" and "e" taken as one (core's `says`). */
function says(found: Answer, other: DatedAsk): boolean {
    const words = (t: string) =>
        t.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '').split(/[^\p{L}\p{N}]+/u).filter((w) => w && w !== 'and' && w !== 'e').join(' ')
    return !!found.year && !!other.year && Math.abs(found.year - other.year) <= 1 && words(found.title ?? '') === words(other.title)
}

/**
 * The other names to ask after `first`: all of them after a miss. After a match, only a caption that states a year,
 * for a name that states none, where the match is not that very title (core's `withOthers`).
 */
function othersAfter(a: DatedAsk, first: Answer): DatedAsk[] {
    const others = otherAsks(a)
    if (!first.match) return others
    const dated = a.year ? undefined : others.find((o) => o.year)
    return dated && !says(first, dated) ? [dated] : []
}

/** The answer for `a`, then for its other names ([othersAfter]). */
async function firstMatch(a: DatedAsk, url: string): Promise<Answer> {
    const first = await fetchPosterAnswer(a, url)
    if (unsettledPosterUrls.has(url)) return first
    for (const other of othersAfter(a, first)) {
        try {
            const found = await fetchPosterAnswer(other, `/tmdb/poster?${query(other)}`, true)
            if (found.match) return found
        } catch {
            // The first answer stands; unsettled, so this session asks again.
            unsettledPosterUrls.add(url)
            break
        }
    }
    return first
}

/** `plain`: another name of a video, asked of the worker's poster search only, never of `/tmdb/resolve`. */
async function fetchPosterAnswer(a: DatedAsk, url: string, plain = false): Promise<Answer> {
    unsettledPosterUrls.delete(url)
    const cache = await open()
    const hit = await cache?.match(url).catch(() => undefined)
    if (hit) {
        touch(POSTERS, url)
        const saved = Number(hit.headers.get('x-saved'))
        const body = (await hit.clone().json().catch(() => null)) as Answer | null
        if (body && fresh(url, body, saved)) return body
    }

    const meta = plain ? null : (resolveMetaByAsk.get(a) ?? fallbackMetaFromAsk(a))
    if (meta?.resolveOnly) {
        const outcome = await resolveBatcher.enqueue(meta.chatKey, meta.payload)
        if (outcome.status === 'unavailable') {
            unsettledPosterUrls.add(url)
            return { match: false }
        }
        void storeCachedAnswer(cache, url, outcome.answer)
        return outcome.answer
    }

    if (Date.now() < pausedUntil) throw new Error('paused')
    let response: Response
    try {
        response = await fetch(url)
    } catch (e) {
        pause(15_000)
        throw e
    }
    if (response.status === 503 || response.status === 429) {
        pause(Math.max(30, Number(response.headers.get('retry-after')) || 0) * 1000)
        throw new Error(`posters unavailable (${response.status})`)
    }
    if (!response.ok) throw new Error(`posters ${response.status}`)
    const text = await response.text()
    const body = JSON.parse(text) as Answer
    const mayStore = storable(response.headers.get('cache-control'))

    if (!body.match && meta) {
        const outcome = await resolveBatcher.enqueue(meta.chatKey, meta.payload)
        if (outcome.status === 'ok') {
            if (mayStore) void storeCachedAnswer(cache, url, outcome.answer)
            return outcome.answer
        }
        // `/tmdb/resolve` returned 503 / Retry-After or was paused: never persist a permanent 7-day miss.
        unsettledPosterUrls.add(url)
        return body
    }

    if (mayStore) {
        cache?.put(url, new Response(text, { headers: { 'Content-Type': 'application/json', 'x-saved': String(Date.now()) } })).then(
            () => touch(POSTERS, url, text.length),
            () => {},
        )
    }
    return body
}

let imageActive = 0
const imageWaiting: (() => void)[] = []

async function withImageSlot<T>(work: () => Promise<T>): Promise<T> {
    await new Promise<void>((go) => (imageActive < IMAGE_PARALLEL ? (imageActive++, go()) : imageWaiting.push(go)))
    try {
        return await work()
    } finally {
        const next = imageWaiting.shift()
        if (next) next()
        else imageActive--
    }
}

/** A picture's bytes, from the Cache API or the worker (and then kept there). */
async function picture(path: string, size: string): Promise<Blob> {
    const url = `/tmdb/img/${size}${path}`
    const cache = await open()
    const hit = await cache?.match(url).catch(() => undefined)
    if (hit) {
        touch(POSTERS, url)
        return hit.blob()
    }
    return withImageSlot(async () => {
        const response = await fetch(url)
        if (!response.ok) throw new Error(`poster picture ${response.status}`)
        const copy = response.clone()
        const blob = await response.blob()
        cache?.put(url, copy).then(() => touch(POSTERS, url, blob.size), () => {})
        return blob
    })
}

const known = new Map<string, Promise<string | null>>()
const resolvedPosters = new Map<string, string | null>()
let active = 0
const waiting: (() => void)[] = []

/**
 * Runs `work` once the page is within its few lookups at a time; a lookup already made is shared.
 * On a first sign in a Home of cards fills the queue at once, so a `priority` one (the carousel's
 * picture, a video's page) takes one of its own lanes, or goes to the front of the queue.
 */
function once<T>(key: string, store: Map<string, Promise<T>>, work: () => Promise<T>, priority = false): Promise<T> {
    let p = store.get(key)
    if (!p) {
        const limit = priority ? PARALLEL + PRIORITY_LANES : PARALLEL
        p = new Promise<void>((go) => (active < limit ? (active++, go()) : priority ? waiting.unshift(go) : waiting.push(go)))
            .then(work)
            .catch((e) => {
                store.delete(key)
                throw e
            })
            .finally(() => {
                const next = waiting.shift()
                if (next) next()
                else active--
            })
        store.set(key, p)
    }
    return p
}

/**
 * An address for `a`'s poster to draw, or null when TMDB has no title the video's name backs.
 * Rejects when the lookup could not be made; the card then keeps its thumbnail.
 */
export function loadPoster(a: PosterAsk, size: PosterSize = 'w342', want: Want = {}): Promise<string | null> {
    if (!settings().posters) return Promise.resolve(null)
    if (fastNow()) size = 'w185'
    const q = query(a)
    const key = `${size}:${sharedKey(a as DatedAsk)}`
    return once(key, known, async () => {
        const found = await answer(a)
        const url = !found.match || !found.poster ? null : URL.createObjectURL(await picture(found.poster, size))
        if (unsettledPosterUrls.has(`/tmdb/poster?${q}`)) {
            known.delete(key)
        } else {
            resolvedPosters.set(key, url)
        }
        return url
    }, want.priority)
}

/** Synchronous hit for a poster already resolved this session; undefined when not yet resolved. */
export function peekPoster(a: PosterAsk | null | undefined, size?: PosterSize): string | null | undefined {
    if (!a) return undefined
    const q = sharedKey(a)
    if (size) return resolvedPosters.get(`${fastNow() ? 'w185' : size}:${q}`)
    return resolvedPosters.get(`w342:${q}`) ?? resolvedPosters.get(`w185:${q}`)
}

/** The poster size for a card `width` CSS pixels wide: w185 unless the screen's pixels need more (2x at most). */
export function posterSizeFor(width: number): PosterSize {
    return fastNow() || width * Math.min(2, globalThis.devicePixelRatio || 1) <= 260 ? 'w185' : 'w342'
}

const wide = new Map<string, Promise<string | null>>()
const resolvedBackdrops = new Map<string, string | null>()

/** An address for `a`'s wide picture (MetaInfo.backdropUrl) at `size`, or null when it has none. */
export function loadBackdrop(a: PosterAsk, size: BackdropSize = 'w780', want: Want = {}): Promise<string | null> {
    if (!settings().posters) return Promise.resolve(null)
    if (fastNow()) size = 'w300'
    const q = query(a)
    const key = `${size}:${sharedKey(a as DatedAsk)}`
    return once(key, wide, async () => {
        const found = await answer(a)
        const url = !found.match || !found.backdrop ? null : URL.createObjectURL(await picture(found.backdrop, size))
        if (unsettledPosterUrls.has(`/tmdb/poster?${q}`)) {
            wide.delete(key)
        } else {
            resolvedBackdrops.set(key, url)
        }
        return url
    }, want.priority)
}

/** Synchronous hit for a backdrop already resolved this session; undefined when not yet resolved. */
export function peekBackdrop(a: PosterAsk | null | undefined, size: BackdropSize = 'w780'): string | null | undefined {
    if (!a) return undefined
    return resolvedBackdrops.get(`${fastNow() ? 'w300' : size}:${sharedKey(a)}`)
}

/**
 * The wide picture light first: `show` gets the w300 copy as soon as it is in, then the w780 one,
 * which never gives way to the light one arriving late. For the carousel and a video's page, past
 * the cards' queue. Returns a stop for a page that leaves before either arrives.
 */
export function loadBackdropLightFirst(a: PosterAsk, show: (url: string) => void): () => void {
    let live = true
    let full = false
    loadBackdrop(a, 'w300', { priority: true }).then((u) => live && !full && u && show(u), () => {})
    loadBackdrop(a, 'w780', { priority: true }).then((u) => {
        if (!live || !u) return
        full = true
        show(u)
    }, () => {})
    return () => (live = false)
}

const faces = new Map<string, Promise<string | null>>()

/** An address for one file of TMDB's (a face in the cast row, an episode's still) at `size`, or null when it is gone. */
export function loadFile(path: string, size: 'w185' | 'w780'): Promise<string | null> {
    const at = fastNow() && size === 'w780' ? 'w300' : size
    return once(`${at}${path}`, faces, async () => URL.createObjectURL(await picture(path, at)).toString())
}

/** The detail page's extras for the title `found` the poster answer matched, with the episode's own words for a show's episode. */
export async function loadExtras(found: Answer, episode: { season: number; episode: number } | null): Promise<Extras> {
    const url = extrasUrlFor(found, episode, region())
    if (!url) return { found: false }
    const extras = await ask<Extras>(url)
    // An episode's answer holds its show's facts too: kept under the show's own key as well, so
    // the show's card finds its score without a lookup of its own.
    if (episode && extras.found) {
        const titleUrl = extrasUrlFor(found, null, region())
        if (titleUrl) void keepTitleCopy(titleUrl, extras)
    }
    return extras
}

async function keepTitleCopy(url: string, extras: Extras): Promise<void> {
    const cache = await open()
    if (!cache || (await kept<Extras>(url))) return
    const { episode: _episode, ...title } = extras
    const text = JSON.stringify(title)
    await cache.put(url, new Response(text, { headers: { 'Content-Type': 'application/json', 'x-saved': String(Date.now()) } })).then(() => touch(POSTERS, url, text.length), () => {})
}

/**
 * The extras a page has already kept for `found`, for a screen too short to wait for them (the
 * opening loader): the episode's own, else the title's. Never the network; null when none are kept.
 */
export async function keptExtras(found: Answer, episode: { season: number; episode: number } | null): Promise<Extras | null> {
    const titleUrl = extrasUrlFor(found, null, region())
    if (!titleUrl) return null
    const epUrl = episode ? extrasUrlFor(found, episode, region()) : null
    const own = epUrl ? await kept<Extras>(epUrl) : null
    const body = own ?? (await kept<Extras>(titleUrl))
    return body?.found ? body : null
}

/** The poster answer for `a` only if this browser already keeps it: never the network. */
export async function keptAnswer(a: PosterAsk): Promise<Answer | null> {
    const first = await kept<Answer>(`/tmdb/poster?${query(a)}`)
    if (!first) return first
    for (const other of othersAfter(a as DatedAsk, first)) {
        const found = await kept<Answer>(`/tmdb/poster?${query(other)}`)
        if (!found) return null
        if (found.match) return found
    }
    return first
}

/**
 * A card's one score (the apps' card score): TMDB's rating, the only site's the web is told, and
 * only when this browser already keeps the title's answers. Never the network, so a grid of
 * thousands of videos asks nobody for its cards; null for none, and the card shows nothing.
 */
export async function keptRating(a: PosterAsk): Promise<number | null> {
    const found = await keptAnswer(a)
    // A card's mark is TMDB's: an AniList score is shown on the title's page, with its own name.
    if (!found?.match || found.source === 'anilist' || isTvmazeAnswer(found)) return null
    const rating = (await keptExtras(found, null))?.rating
    return typeof rating === 'number' && rating > 0 && rating <= 10 ? rating : null
}

/** What a detail row says of a title that this browser keeps already (raw: the row cleans it, ui/detailRow.ts). */
export interface KeptDetails {
    year: unknown
    overview: unknown
    genres: unknown
    runtime: unknown
    certification: unknown
    rating: unknown
}

/**
 * The year, story, genres, runtime, certification and score for a detail row, only from what this
 * browser already keeps (the poster answer a card asks anyway, and the extras a page fetched): never
 * the network, so a list of thousands of videos asks nobody for its rows. Null when nothing is kept.
 */
export async function keptDetails(a: PickedAsk): Promise<KeptDetails | null> {
    const found = await keptAnswer(a)
    if (!found?.match) return null
    const extras = await keptExtras(found, null)
    // An AniList score is shown on the title's page with its own name, not as a TMDB mark.
    const rating = found.source === 'anilist' || isTvmazeAnswer(found) ? null : extras?.rating
    return { year: found.year, overview: found.overview, genres: extras?.genres, runtime: extras?.runtime, certification: extras?.certification, rating }
}

/** An address for the title logo `extras` names only if this browser already keeps its file: never the network. */
export async function keptLogo(extras: Extras): Promise<string | null> {
    if (!extras.logo) return null
    const hit = await (await open())?.match(`/tmdb/img/w500${extras.logo}`).catch(() => undefined)
    return hit ? URL.createObjectURL(await hit.blob()) : null
}

const logos = new Map<string, Promise<string | null>>()

/** An address for the title logo `extras` names, or null for none. Rejects when it could not be had. */
export function loadLogo(extras: Extras): Promise<string | null> {
    const path = extras.logo
    if (!path) return Promise.resolve(null)
    return once(`logo${path}`, logos, async () => URL.createObjectURL(await picture(path, 'w500')), true)
}

/** How often and how long after an incomplete anime guide the page asks again (the worker makes only a share of a long show's calls a request). */
const GUIDE_RETRIES = 6
const GUIDE_RETRY_MS = 6_000

/**
 * An anime's episode guide (/tmdb/anime, the apps' AnimeEpisodes), for the title AniList matched.
 * `show` is called with each answer, the first as soon as it is in; a guide the worker could only
 * read part of is asked for again a few times, a few seconds apart, until it is whole. Nothing is
 * kept in the Cache API: the worker keeps the whole answer a day, and a half one must not be kept.
 * A failure of any kind leaves the page without the guide. Returns a stop for a page that is left.
 */
export function followAnimeGuide(id: string, show: (guide: AnimeGuide) => void): () => void {
    let live = true
    let timer = 0
    const next = async (attempt: number): Promise<void> => {
        if (!live) return
        let again = false
        try {
            const response = await fetch(`/tmdb/anime?id=${encodeURIComponent(id)}`)
            if (response.ok) {
                const read = readAnswer(await response.json())
                if (read && live) {
                    show(read.guide)
                    again = !read.complete
                }
            }
        } catch {
            // No guide this time: the page lists what the chats hold, as before.
        }
        if (again && live && attempt < GUIDE_RETRIES) timer = window.setTimeout(() => void next(attempt + 1), GUIDE_RETRY_MS)
    }
    void next(1)
    return () => {
        live = false
        window.clearTimeout(timer)
    }
}

const skips = new Map<string, Promise<SkipSegment[]>>()

/**
 * The skip times AniSkip holds for episode `episode` of the AniList title `id`, for a file `length`
 * seconds long (`/tmdb/skip`, the apps' SkipTimesApi.aniSkip). Empty when nobody timed it or the
 * worker could not be reached: the player then offers only what the file's chapters name. Asked
 * once per episode and length for this page's life; the worker keeps the answer a day.
 */
export function loadAnimeSkips(id: string, episode: number, length: number): Promise<SkipSegment[]> {
    const q = new URLSearchParams({ id, e: String(episode), len: String(Math.max(0, Math.round(length))) })
    const key = q.toString()
    let p = skips.get(key)
    if (!p) {
        p = fetch(`/tmdb/skip?${key}`).then(
            async (r) => (r.ok ? readSkips(await r.json().catch(() => null)) : (skips.delete(key), [])),
            () => (skips.delete(key), []),
        )
        skips.set(key, p)
    }
    return p
}

/** An anime's guide as the page reads it (animeGuide.ts' Guide). */
export type AnimeGuide = Guide

/** `extras` with the anime's run in them (its one season and next episode) and, for the episode the page is about, the guide's own title and words. */
export function withAnimeGuide(extras: Extras | null, guide: AnimeGuide | null, episode: { season: number; episode: number } | null): Extras | null {
    if (!guide) return extras
    const base: Extras = extras ?? { found: true }
    const laid = overlay(base, guide)
    if (laid.episode || !episode) return laid
    const own = episodeFor(guide, episode.season, episode.episode)
    return own ? { ...laid, episode: own } : laid
}

/** The viewer's region for the age rating: the browser's, else the US (MetaRules.region). */
function region(): string {
    const tag = (navigator.language || 'en-US').replace('_', '-').split('-').slice(1).find((p) => /^[A-Za-z]{2}$/.test(p))
    return (tag ?? 'US').toUpperCase()
}
