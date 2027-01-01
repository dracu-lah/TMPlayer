// Which of TMDB's answers is the title a video's name asks for: core's MetaMatch, MetaPick and the
// year half of MetaConfidence, ported line for line (core/.../online/MetaModels.kt, MetaConfidence.kt),
// because the poster worker runs on Cloudflare and cannot load the Kotlin module the page's
// Telegram worker does. match.test.ts holds the cases of the apps' MetaPickTest and
// MetaConfidenceTest; a change to the Kotlin rules is a change here.

/** A title as TMDB's search lists it. */
export interface Candidate {
    id: string
    /** The title and the original title. */
    names: string[]
    year: number | null
    /** The day it came out, "YYYY-MM-DD" (the title's: a film's release, a show's first episode); absent when unknown. */
    released?: string
    poster: string | null
    /** TMDB's `original_language`, ISO 639-1. */
    originalLanguage: string
    /** TMDB's genre ids, for the app's Genre chip; absent in answers kept before them. */
    genreIds?: number[]
    /** AniList's genre names, for the same. */
    genres?: string[]
    /** The overview in English (MetaInfo.overview); empty when TMDB has none. */
    overview?: string
    /** The wide picture's file (MetaInfo.backdropUrl), or null. */
    backdrop?: string | null
    /** The title's runtime in minutes when read off its own page, else null or absent. */
    runtime?: number | null
}

/** `v` when it is a real calendar day written "YYYY-MM-DD" (1801 to 2199), else undefined. */
export function dayOf(v: unknown): string | undefined {
    if (typeof v !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(v)) return undefined
    const y = Number(v.slice(0, 4))
    const ms = Date.parse(`${v}T00:00:00Z`)
    // A day a month does not have (30 February) rolls over, so it does not print back as written.
    return y > 1800 && y < 2200 && !Number.isNaN(ms) && new Date(ms).toISOString().startsWith(v) ? v : undefined
}

/** What a video's name asks (MetaQuery, as the page's rules read it: WebRules' PosterAsk). */
export interface Ask {
    title: string
    year: number | null
    kind: 'film' | 'show'
    tmdbId: number | null
    /** The name says an episode (S01E02, an air date). */
    series: boolean
    languages: string[]
    /**
     * The languages the chat's own title names (ChatLanguageHints, HX24), ISO 639-1, at most 4: a
     * weaker hint than `languages`, scored only between titles equal on words, year and language,
     * never a reason to accept one. Absent or empty for most chats.
     */
    hints?: string[]
    /** An IMDb id (`tt0111161`) the post's own words give (MetaLinks), resolved through TMDB's `find`; null for none. */
    imdbId?: string | null
    /**
     * The viewer picked this title for the video ("Choose the right poster"): its id is asked for,
     * and no year or episode has to back it, the viewer's word being the backing.
     */
    picked?: boolean
    /** The name reads like fansub anime (MetaQuery.anime): AniList is asked first for a show, after TMDB for a film. */
    anime?: boolean
    /** The video's container length in minutes (`d=`), for verifying a yearless film against TMDB's runtime. */
    durationMin?: number | null
    /** The file's explicit season number when known (season 1's year must match the premiere year, T1.19). */
    season?: number | null
}

/** MetaMatch.VERSION: part of a cached miss's key, so a miss made by older rules is asked again. Bump together. */
export const MATCHER_VERSION = 8

/** MetaMatch.DICE_THRESHOLD and MediaName.MIN_FOLDED_LETTERS. */
export const DICE_THRESHOLD = 0.88
export const MIN_FOLDED_LETTERS = 5
const MIN_DICE_CHARS = 8
const SUBTITLE_HEAD_MIN_LETTERS = 5

const DOTTED_THREE_PLUS = /(?<![\p{L}\p{N}])\p{L}(?:[.*]\p{L}){2,}\.?(?![\p{L}\p{N}])/gu
const DOTTED_PAIR = /(?<![\p{L}\p{N}])\p{L}[.*]\p{L}\.?(?![\p{L}\p{N}])/gu
const SPACED_THREE_PLUS = /\b\p{L}(?: \p{L}){2,}\b/gu
const DASH_SPLIT = /\s[-\u2013\u2014]\s/
const DIGITS = /\d+/g
const ASPIRATED = new Set(['k', 'g', 't', 'd', 'p', 'b'])
const SPELLING_DROPPED = new Set(['the', 'and'])

const LATIN_EXTRA: Record<string, string> = { '\u0111': 'd', '\u0131': 'i', '\u0142': 'l', '\u00f8': 'o', '\u00df': 's' }

const GENERIC_HEADS = new Set([
    'movie', 'movies', 'video', 'videos', 'film', 'films', 'story', 'stories',
    'episode', 'season', 'chapter', 'volume', 'part', 'trailer', 'teaser', 'sample', 'promo',
])
const GENERIC_HEAD_OPENERS = new Set(['part', 'chapter', 'episode', 'ep', 'season', 'volume', 'vol', 'act', 'book'])
const NUMBER_WORDS: Record<string, string> = {
    one: '1', two: '2', three: '3', four: '4', five: '5',
    six: '6', seven: '7', eight: '8', nine: '9', ten: '10',
    eleven: '11', twelve: '12', thirteen: '13', fourteen: '14', fifteen: '15',
    sixteen: '16', seventeen: '17', eighteen: '18', nineteen: '19', twenty: '20',
    ii: '2', iii: '3', iv: '4', v: '5', vi: '6',
    vii: '7', viii: '8', ix: '9', x: '10',
    xi: '11', xii: '12', xiii: '13', xiv: '14', xv: '15',
    xvi: '16', xvii: '17', xviii: '18', xix: '19', xx: '20',
}

export const LANGUAGE_NAMES: Record<string, string> = {
    ta: 'Tamil', te: 'Telugu', hi: 'Hindi', ml: 'Malayalam', kn: 'Kannada',
    mr: 'Marathi', bn: 'Bengali', pa: 'Punjabi', en: 'English', ko: 'Korean',
    ja: 'Japanese', zh: 'Chinese', es: 'Spanish', fr: 'French', ru: 'Russian',
    de: 'German', it: 'Italian', tr: 'Turkish', ar: 'Arabic',
}

/** Lower case, accents and punctuation gone, "&" as "and", a leading article dropped. */
export function normalise(title: string): string {
    const plain = title
        .toLowerCase()
        .normalize('NFD')
        // An accent only on Latin, Greek, Cyrillic, Hebrew and Arabic letters: elsewhere a mark is a vowel.
        .replace(/(?<=[\u0000-\u08ff\u1e00-\u1fff])\p{M}+/gu, '')
        .replace(/[\u093c\u09bc\u0a3c\u0abc\u0b3c\u0cbc\u200c\u200d]/g, '')
        .normalize('NFC')
        .replace(/[\u0111\u0131\u0142\u00f8\u00df]/g, (c) => LATIN_EXTRA[c] ?? c)
    return plain
        .replaceAll('&', ' and ')
        .replace(/[^\p{L}\p{M}\p{N}]+/gu, ' ')
        .trim()
        .replace(/^(the|a|an) /, '')
}

/** MetaMatch.foldInitials: dotted/asterisked acronyms and runs of 3+ spaced single letters closed into one word. */
export function foldInitials(title: string, allowShortPair = false): string {
    const bounded = title.slice(0, 600).replaceAll('\u02BC', '')
    let collapsed = bounded.replace(DOTTED_THREE_PLUS, (m) => m.replace(/[^\p{L}]/gu, ''))
    if (collapsed.search(DOTTED_PAIR) >= 0) {
        const restWords = normalise(collapsed.replace(DOTTED_PAIR, ' ')).split(' ').filter(Boolean)
        const restHasWord = restWords.some((w) => (w.match(/\p{L}/gu)?.length ?? 0) >= 2)
        if (allowShortPair || restHasWord) {
            collapsed = collapsed.replace(DOTTED_PAIR, (m) => m.replace(/[^\p{L}]/gu, ''))
        }
    }
    return normalise(collapsed).replace(SPACED_THREE_PLUS, (m) => m.replaceAll(' ', ''))
}

/** MetaMatch.undottedAcronym: dotted acronyms closed ("A.R.M" -> "ARM") for a fallback search on a miss, or null. */
export function undottedAcronym(title: string): string | null {
    const bounded = title.trim().slice(0, 300)
    const collapsed = bounded
        .replace(DOTTED_THREE_PLUS, (m) => m.replace(/[^\p{L}]/gu, ''))
        .replace(DOTTED_PAIR, (m) => m.replace(/[^\p{L}]/gu, ''))
    return collapsed !== bounded && collapsed.trim() ? collapsed : null
}

/** MetaMatch.sameInitials: at least one side writes an acronym as initials and both fold to the same words. */
export function sameInitials(a: string, b: string, backed = false): boolean {
    const fa = foldInitials(a, backed)
    if (!fa) return false
    const fb = foldInitials(b, backed)
    if (fa !== fb) return false
    return fa !== normalise(a) || fb !== normalise(b)
}

/** MetaMatch.squash: `normalise` with the spaces gone and standalone number words / roman numerals (`one..twenty`, `ii..xx`) folded to digits. */
export function squash(title: string): string {
    const norm = normalise(title.replaceAll('\u02BC', ''))
    if (!norm) return ''
    return norm
        .split(' ')
        .map((w) => NUMBER_WORDS[w] ?? w)
        .join('')
}

/** MetaMatch.sameSquashed: the same words once squashed, 7 letters and digits at least (6 when the year agrees). */
export function sameSquashed(a: string, b: string, yearAgrees: boolean): boolean {
    const x = squash(a)
    return x.length >= (yearAgrees ? 6 : 7) && x === squash(b)
}

function foldedSpelling(letters: string): string {
    let out = ''
    for (let i = 0; i < letters.length; i++) {
        const ch = letters[i]
        if (ch === 'h' && i > 0 && ASPIRATED.has(letters[i - 1])) continue
        const plain = ch === 'g' ? 'k' : ch === 'd' ? 't' : ch === 'b' ? 'p' : ch
        if (out.length > 0 && out[out.length - 1] === plain) continue
        out += plain
    }
    return out
}

/** MediaName.spellingKey: romanised ear-spelling key for Latin titles of at least 5 letters ("Manjumel Boys" == "Manjummel Boys"). */
export function spellingKey(title: string): string {
    const spoken = title
        .toLowerCase()
        .normalize('NFD')
        .replace(/\p{M}+/gu, '')
        .replace(/[\u0111\u0131\u0142\u00f8\u00df]/g, (c) => LATIN_EXTRA[c] ?? c)
        .replace(/[^\p{L}\p{N}]+/gu, ' ')
        .trim()
    if (!spoken) return ''
    const kept = spoken.split(' ').filter((w) => !SPELLING_DROPPED.has(w)).join(' ')
    const key = kept || spoken
    if (!/^[a-z0-9 ]*$/.test(key)) return key
    let letterCount = 0
    for (let i = 0; i < key.length; i++) {
        const c = key.charCodeAt(i)
        if (c >= 97 && c <= 122) letterCount++
    }
    if (letterCount < MIN_FOLDED_LETTERS) return key
    const tokens: string[] = []
    let letters = ''
    let numbers = ''
    for (let i = 0; i < key.length; i++) {
        const ch = key[i]
        if (ch >= '0' && ch <= '9') {
            if (letters) {
                tokens.push(foldedSpelling(letters))
                letters = ''
            }
            numbers += ch
        } else {
            if (numbers) {
                tokens.push(numbers)
                numbers = ''
            }
            if (ch !== ' ') letters += ch
        }
    }
    if (letters) tokens.push(foldedSpelling(letters))
    if (numbers) tokens.push(numbers)
    return tokens.join(' ')
}

function asciiLetterCount(s: string): number {
    let n = 0
    for (let i = 0; i < s.length; i++) {
        const c = s.charCodeAt(i)
        if ((c >= 65 && c <= 90) || (c >= 97 && c <= 122)) n++
    }
    return n
}

/** MetaMatch.sameSpelling: equal romanised `spellingKey` for Latin titles of at least 5 letters. */
export function sameSpelling(a: string, b: string): boolean {
    if (asciiLetterCount(a) < MIN_FOLDED_LETTERS || asciiLetterCount(b) < MIN_FOLDED_LETTERS) return false
    const ka = spellingKey(a)
    return ka.length > 0 && ka === spellingKey(b)
}

function validSubtitleHead(head: string): boolean {
    const folded = foldInitials(head, false)
    if (!folded || GENERIC_HEADS.has(folded)) return false
    const list = folded.split(' ').filter(Boolean)
    if (list.length === 2 && GENERIC_HEAD_OPENERS.has(list[0]) && (/^\d+$/.test(list[1]) || list[1] in NUMBER_WORDS)) return false
    const letters = folded.match(/\p{L}/gu)?.length ?? 0
    const wordTokens = list.filter((w) => w.length >= 2 || /^\d+$/.test(w)).length
    return letters >= SUBTITLE_HEAD_MIN_LETTERS || (list.length >= 2 && letters >= 3 && wordTokens >= 2)
}

/** MetaMatch.subtitleHeads: valid candidate heads before `:` or ` - `. */
export function subtitleHeads(title: string): string[] {
    const trimmed = title.trim().slice(0, 300)
    if (!trimmed) return []
    let colonAt = -1
    for (let i = 1; i < trimmed.length - 1; i++) {
        if (trimmed[i] === ':' && !(/\d/.test(trimmed[i - 1]) && /\d/.test(trimmed[i + 1]))) {
            if (trimmed.slice(0, i).trim() && trimmed.slice(i + 1).trim()) {
                colonAt = i
                break
            }
        }
    }
    const dash = DASH_SPLIT.exec(trimmed)
    const dashAt = dash && trimmed.slice(0, dash.index).trim() && trimmed.slice(dash.index + dash[0].length).trim() ? dash.index : -1
    const firstCandidates = [colonAt, dashAt].filter((i) => i > 0)
    if (!firstCandidates.length) return []
    const firstAt = Math.min(...firstCandidates)
    const raw = [trimmed.slice(0, firstAt).trim()]
    if (colonAt > 0 && dashAt > colonAt) raw.push(trimmed.slice(0, dashAt).trim())
    const out: string[] = []
    for (const h of raw) {
        if (validSubtitleHead(h) && !out.includes(h)) out.push(h)
    }
    return out
}

/** MetaMatch.sameHead: one title equals the other's head before its subtitle (gated on year or show code by the caller). */
export function sameHead(a: string, b: string, yearAgrees: boolean): boolean {
    const matchesHeadOf = (whole: string, other: string): boolean => {
        const target = normalise(other)
        if (!target) return false
        return subtitleHeads(whole).some((h) => normalise(h) === target || sameInitials(h, other, true) || sameSquashed(h, other, yearAgrees) || sameSpelling(h, other))
    }
    return matchesHeadOf(b, a) || matchesHeadOf(a, b)
}

function numberTokens(folded: string): string[] {
    const out: string[] = []
    for (const word of folded.split(' ')) {
        if (!word) continue
        if (word in NUMBER_WORDS) {
            out.push(NUMBER_WORDS[word])
        } else {
            const matches = word.match(DIGITS)
            if (matches) out.push(...matches)
        }
    }
    return out
}

/** MetaMatch.sorensenDice: multiset character bigram similarity (0 to 1) over squashed titles of >= 8 chars whose numbers agree. */
export function sorensenDice(a: string, b: string): number {
    const fa = foldInitials(a.slice(0, 300))
    const fb = foldInitials(b.slice(0, 300))
    if (!fa || !fb) return 0
    const na = numberTokens(fa)
    const nb = numberTokens(fb)
    if (na.length !== nb.length || na.some((v, i) => v !== nb[i])) return 0
    const sa = fa.replaceAll(' ', '')
    const sb = fb.replaceAll(' ', '')
    if (sa.length < MIN_DICE_CHARS || sb.length < MIN_DICE_CHARS) return 0
    if (sa === sb) return 1
    const counts = new Map<string, number>()
    for (let i = 0; i < sa.length - 1; i++) {
        const bg = sa.slice(i, i + 2)
        counts.set(bg, (counts.get(bg) ?? 0) + 1)
    }
    let shared = 0
    for (let i = 0; i < sb.length - 1; i++) {
        const bg = sb.slice(i, i + 2)
        const left = counts.get(bg) ?? 0
        if (left > 0) {
            shared++
            counts.set(bg, left - 1)
        }
    }
    return (2 * shared) / (sa.length - 1 + (sb.length - 1))
}

/** MetaMatch.withLanguageName: "`<title> <Language>`" for ISO 639-1 `code`, or null. */
export function withLanguageName(title: string, code: string): string | null {
    const word = LANGUAGE_NAMES[code.toLowerCase()]
    if (!word) return null
    const clean = title.trim()
    if (!clean) return null
    const norm = normalise(clean)
    const lower = word.toLowerCase()
    if (norm === lower || norm.endsWith(` ${lower}`)) return null
    return `${clean} ${word}`
}

/** MetaMatch.sameLanguageTitle: candidate is "`<wanted> <Language>`" for one of `languages`. */
export function sameLanguageTitle(wanted: string, languages: readonly string[], candidateName: string, yearAgrees: boolean): boolean {
    return languages.some((code) => {
        const titled = withLanguageName(wanted, code)
        if (!titled) return false
        return normalise(candidateName) === normalise(titled) || sameSquashed(titled, candidateName, yearAgrees)
    })
}

/** MetaMatch.matchesAlias: exact, initialism or squashed match against an alternative title, gated on year agreement or show code. */
export function matchesAlias(
    wanted: string,
    wantedYear: number | null,
    alias: string,
    year: number | null,
    show = false,
    hasCode = show,
): boolean {
    const target = normalise(wanted)
    if (!target || !alias.trim()) return false
    const yearAgrees = wantedYear !== null && year !== null && Math.abs(wantedYear - year) <= 1
    const laterSeason = show && hasCode && wantedYear !== null && year !== null && wantedYear > year
    if (wantedYear !== null && year !== null && !yearAgrees && !laterSeason) return false
    const backed = yearAgrees || (show && hasCode)
    return normalise(alias) === target || sameInitials(wanted, alias, backed) || sameSquashed(wanted, alias, yearAgrees)
}

const words = (title: string) => new Set(normalise(title).split(' ').filter(Boolean))

/** Share of words the two titles have in common, 0 to 1. */
export function overlap(a: string, b: string): number {
    const x = words(a)
    const y = words(b)
    if (!x.size || !y.size) return 0
    let common = 0
    for (const w of x) if (y.has(w)) common++
    return common / (x.size + y.size - common)
}

/**
 * True when one of `names` is `wanted`: the same words, or most of them with the year agreeing
 * (within a year). For a show, a file's later year does not rule out the same words (a season's
 * year, not the premiere's).
 */
export function accepts(
    wanted: string,
    wantedYear: number | null,
    names: string[],
    year: number | null,
    show: boolean,
    hasCode = show,
    runtimeBacked = false,
    languages: readonly string[] = [],
): boolean {
    const target = normalise(wanted)
    if (!target) return false
    const yearAgrees = wantedYear !== null && year !== null && Math.abs(wantedYear - year) <= 1
    const laterSeason = show && hasCode && wantedYear !== null && year !== null && wantedYear > year
    if (wantedYear !== null && year !== null && !yearAgrees && !laterSeason) return false
    const headBacked = yearAgrees || (show && hasCode)
    const fuzzyBacked = headBacked || runtimeBacked
    return names
        .filter((n) => n.trim())
        .some(
            (name) =>
                normalise(name) === target ||
                sameInitials(wanted, name, headBacked) ||
                sameSquashed(wanted, name, yearAgrees) ||
                (show && hasCode && sameLanguageTitle(wanted, languages, name, yearAgrees)) ||
                (fuzzyBacked && (sameSpelling(wanted, name) || sorensenDice(wanted, name) >= DICE_THRESHOLD)) ||
                (headBacked && sameHead(wanted, name, yearAgrees)) ||
                (yearAgrees && overlap(wanted, name) >= 0.6),
        )
}

// MetaPick's weights: the hint is 1 and every other step is 2 or more, so it decides only between
// titles equal on words, year and language.
const EXACT_WORDS = 16
const SPELLING_WORDS = 14
const HEAD_WORDS = 10
const SAME_YEAR = 8
const LANGUAGE = 4
const NAMED_LANGUAGE = 2
const NEAR_YEAR = 2
const HINT = 1

/** Higher is closer: the same words, then the year, then the language the file lists, then the chat's. */
export function score(ask: Ask, c: Candidate, show = ask.series, runtimeBacked = false): number {
    const target = normalise(ask.title)
    let s = 0
    const yearAgrees = ask.year !== null && c.year !== null && Math.abs(ask.year - c.year) <= 1
    const hasCode = show && ask.series
    const headBacked = yearAgrees || hasCode
    const fuzzyBacked = headBacked || runtimeBacked
    const cleanNames = c.names.filter((n) => n.trim())
    const languageNamed = hasCode && cleanNames.some((n) => sameLanguageTitle(ask.title, ask.languages, n, yearAgrees))
    const exact = cleanNames.some((n) => normalise(n) === target || sameInitials(ask.title, n, headBacked) || sameSquashed(ask.title, n, yearAgrees))
    const spellingOrFuzzy = !exact && fuzzyBacked && cleanNames.some((n) => sameSpelling(ask.title, n) || sorensenDice(ask.title, n) >= DICE_THRESHOLD)
    const head = !exact && !spellingOrFuzzy && headBacked && cleanNames.some((n) => sameHead(ask.title, n, yearAgrees))
    if (languageNamed) s += EXACT_WORDS + NAMED_LANGUAGE
    else if (exact) s += EXACT_WORDS
    else if (spellingOrFuzzy) s += SPELLING_WORDS
    else if (head) s += HEAD_WORDS
    if (ask.year !== null && c.year !== null) {
        if (ask.year === c.year) s += SAME_YEAR
        else if (Math.abs(ask.year - c.year) <= 1) s += NEAR_YEAR
    }
    const original = c.originalLanguage.toLowerCase()
    if (original) {
        if (ask.languages.includes(original)) s += LANGUAGE
        if (ask.hints?.includes(original)) s += HINT
    }
    return s
}

/** The best of `candidates` that passes `accepts`; the provider's own order breaks a tie. */
export function best(ask: Ask, candidates: Candidate[], show: boolean, runtimeBacked = false): Candidate | null {
    const hasCode = show && ask.series
    let pick: Candidate | null = null
    let top = -1
    for (const c of candidates) {
        if (!accepts(ask.title, ask.year, c.names, c.year, show, hasCode, runtimeBacked, ask.languages)) continue
        const s = score(ask, c, show, runtimeBacked)
        if (s > top) {
            top = s
            pick = c
        }
    }
    return pick
}

/** MetaConfidence.RUNTIME_SHARE (5%) and RUNTIME_SLACK_SEC (5 minutes). */
export const RUNTIME_SHARE = 0.05
export const RUNTIME_SLACK_SEC = 5 * 60
/** MetaConfidence.TOO_LONG_EXTRA_SEC (30 minutes): over 2x runtime + 30 min is not that film (T1.19). */
export const TOO_LONG_EXTRA_MIN = 30

/** MetaConfidence.tooLongForFilm: whether `durationMin` is over 2x `runtimeMin` + 30 min. */
export function tooLongForFilm(durationMin: number | null | undefined, runtimeMin: number | null | undefined): boolean {
    if (!durationMin || !Number.isFinite(durationMin) || durationMin <= 0) return false
    if (!runtimeMin || !Number.isFinite(runtimeMin) || runtimeMin <= 0) return false
    return durationMin > runtimeMin * 2 + TOO_LONG_EXTRA_MIN
}

/** MetaConfidence.runtimeAgrees: whether a file of `durationMin` minutes matches a title of `runtimeMin` minutes. */
export function runtimeAgrees(durationMin: number | null | undefined, runtimeMin: number | null | undefined): boolean {
    if (!durationMin || !Number.isFinite(durationMin) || durationMin <= 0) return false
    if (!runtimeMin || !Number.isFinite(runtimeMin) || runtimeMin <= 0) return false
    const durationSec = Math.round(durationMin * 60)
    const runtimeSec = Math.round(runtimeMin * 60)
    const slack = Math.max(RUNTIME_SLACK_SEC, Math.round(runtimeSec * RUNTIME_SHARE))
    return Math.abs(durationSec - runtimeSec) <= slack
}

/**
 * Whether a match may stand for the video, on top of `accepts` (MetaConfidence.basis): the year
 * agrees, a later season's year on a show (never season 1, whose year is the premiere year), a
 * container length agreeing with the runtime when neither side contradicts on year, or a show for
 * a file that names its episode. Films over 2x runtime + 30 min are rejected.
 */
export function trusted(ask: Ask, found: { kind: 'film' | 'show'; year: number | null; runtime?: number | null }): boolean {
    if (ask.picked) return true
    if (found.kind === 'film' && tooLongForFilm(ask.durationMin, found.runtime)) return false
    if (ask.year !== null && found.year !== null) {
        const agrees = Math.abs(ask.year - found.year) <= 1
        const laterSeason = found.kind === 'show' && ask.series && ask.season !== 1 && ask.year > found.year
        return agrees || laterSeason
    }
    if (runtimeAgrees(ask.durationMin, found.runtime)) return true
    return found.kind === 'show' && ask.series
}

const MAX_HINTS = 4
const HINTS_RAW = 32

/**
 * The chat's language hints from the `h=` of a poster ask: ISO 639-1 codes (two lower case letters),
 * the first four distinct ones. Anything else (garbage, three letter codes, a huge string) is dropped,
 * and a string longer than a few codes is cut before it is read.
 */
export function parseHints(raw: string | null | undefined): string[] {
    if (!raw) return []
    const out: string[] = []
    for (const part of raw.slice(0, HINTS_RAW).split(',')) {
        const code = part.toLowerCase()
        if (/^[a-z]{2}$/.test(code) && !out.includes(code)) out.push(code)
        if (out.length === MAX_HINTS) break
    }
    return out
}
