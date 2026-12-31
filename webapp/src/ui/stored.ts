// What store.ts reads back from the browser (IndexedDB, localStorage) is outside data: a file cut
// short, an older build's, a hand edit. Each shape is written once here as a schema (zod's mini
// build, tree-shaken), and a value that does not hold up is dropped, so the default stands and one
// bad entry never takes the others with it. Pure, so it runs under `node --test`.
//
// Recently added once had its own "Chosen chats" (recentSource, recentChats). It follows the chats
// added in Add chats now (2026-11-01), so an older build's keys are not in the schema: they are
// dropped on the way in and the next write leaves them behind.
import * as z from 'zod/mini'

const bytes = z.number().check(z.gte(0))

export type StoredTheme = 'system' | 'dark' | 'light' | 'black'
export const DEFAULT_THEME: StoredTheme = 'dark'

/**
 * T0.5: First visits default to `'dark'`; returning visitors who already have stored data in
 * IndexedDB without an explicit theme keep `'system'`.
 */
export function resolveInitialTheme(explicit: StoredTheme | undefined, hasStoredData: boolean): StoredTheme {
    if (explicit === 'dark' || explicit === 'light' || explicit === 'black' || explicit === 'system') return explicit
    return hasStoredData ? 'system' : DEFAULT_THEME
}

/** Settings' stored fields, each checked alone: a bad one is left out and its default stands. */
const SETTINGS = {
    theme: z.enum(['system', 'dark', 'light', 'black']),
    sizeMin: bytes,
    sizeMax: bytes,
    sizeChosen: z.boolean(),
    sort: z.enum(['Newest', 'Oldest', 'Name', 'Year', 'Size', 'Longest', 'LastPlayed', 'Unwatched']),
    posters: z.boolean(),
    trailersInApp: z.boolean(),
    // The apps' search_only_mine: search reads the viewer's own chats alone (on by default), and the
    // mark that says the saved value is the viewer's own.
    searchOnlyMine: z.boolean(),
    searchOnlyMineChosen: z.boolean(),
    // Milliseconds taken off a saved position when a video resumes; null is the app's default.
    rewindMs: z.nullable(z.number().check(z.gte(0), z.lte(600_000))),
    carousel: z.boolean(),
    homeContinue: z.boolean(),
    homeRecent: z.boolean(),
    homeStarred: z.boolean(),
    homeReleases: z.enum(['', 'on', 'off']),
    releasesNoted: z.boolean(),
    recentSort: z.enum(['Newest', 'Released']),
    homeHideWatched: z.boolean(),
    cardsLandscape: z.boolean(),
    // The apps' remember_searches: recent searches are kept to pick again (on by default).
    rememberSearches: z.boolean(),
    // "Animations and effects" (ui/effects.ts); '' until chosen. reduceMotion is its older form, read only.
    effects: z.enum(['', 'full', 'subtle', 'off']),
    reduceMotion: z.enum(['auto', 'on', 'off']),
    // High contrast: Automatic follows the system, On and Off are the viewer's word.
    contrast: z.enum(['auto', 'on', 'off']),
    // The apps' group_episode_versions: one row per episode with a versions chip (on by default).
    groupVersions: z.boolean(),
    // The apps' video_layout: anything but "details" is the posters.
    videoLayout: z.enum(['posters', 'details']),
    // The order of Home's rows (HomeOrder.kt) is text; anything else, or an absurd length, is no order.
    homeOrder: z.string().check(z.maxLength(100_000)),
    homeOff: z.string().check(z.maxLength(100_000)),
    homeAdded: z.string().check(z.maxLength(100_000)),
    homeChannelOrder: z.string().check(z.maxLength(100_000)),
    homeChannelsOff: z.string().check(z.maxLength(100_000)),
    homeChannelsName: z.string().check(z.maxLength(200)),
    // The apps' folder_marks: the folder marks the viewer chose (ui/folderMark.ts).
    folderMarks: z.string().check(z.maxLength(16_000)),
    // Preview pictures over the seek bar and on tiles (the apps' Trickplay switch, on by default).
    previewPictures: z.boolean(),
    // The apps' show_sensitive: 18+ pictures shown unblurred (off by default).
    showSensitive: z.boolean(),
}
type SettingsFields = { [K in keyof typeof SETTINGS]: z.infer<(typeof SETTINGS)[K]> }

const MB = 1024 * 1024
/** SizeFilter.DEFAULT_MIN: 50 MB, the clip floor. */
export const DEFAULT_MIN = 50 * MB
/** SizeFilter.OLD_DEFAULT_MIN: the default until 2026-11. It was never a choice, so a saved 400 MB reads as "not set". */
export const OLD_DEFAULT_MIN = 400 * MB

/**
 * The smallest size to filter lists by. The shared rules take exactly the default floor as not picked
 * (small episodes and long videos show), so a picked 50 MB goes one byte higher.
 */
export function filterMinOf(sizeMin: number, sizeChosen: boolean): number {
    return sizeChosen && sizeMin === DEFAULT_MIN ? sizeMin + 1 : sizeMin
}

/** A change of the size limits as it is saved: only a smallest size picked marks it chosen, as the apps store the two apart. */
export function sizePick<T extends { sizeMin?: number; sizeMax?: number }>(patch: T): T & { sizeChosen?: true } {
    return patch.sizeMin === undefined ? patch : { ...patch, sizeChosen: true }
}

/** `saved` with the keys that do not hold up, and the ones no longer known, taken out. */
export function cleanSettings(saved: unknown): Partial<SettingsFields> {
    const out: Record<string, unknown> = {}
    if (typeof saved !== 'object' || saved === null || Array.isArray(saved)) return out
    for (const [key, schema] of Object.entries(SETTINGS)) {
        const v = (saved as Record<string, unknown>)[key]
        if (v === undefined) continue
        const ok = z.safeParse(schema, v)
        if (ok.success) out[key] = ok.data
    }
    // Every save before wrote false, chosen or not: without the mark it is no choice.
    if (out.searchOnlyMine === false && out.searchOnlyMineChosen !== true) delete out.searchOnlyMine
    // The smallest size never set, told from chosen: none or a broken one, the old implicit 400 MB, and a 0 without
    // `sizeChosen` (the default of 2026-11, saved with every other setting). Its mark goes with it.
    if (out.sizeMin === undefined || out.sizeMin === OLD_DEFAULT_MIN || (out.sizeMin === 0 && !out.sizeChosen)) {
        delete out.sizeMin
        delete out.sizeChosen
    }
    return out as Partial<SettingsFields>
}

const HOME_CHAT = z.object({ chatId: z.number(), title: z.string() })

/** A starred chat's row on Home, as last drawn. */
export interface HomeChatRow {
    chatId: number
    title: string
}

/** Home's chat rows as stored: a list that does not hold up is no list, and a row that does not is skipped. */
export function cleanHomeChats(raw: unknown): HomeChatRow[] {
    if (!Array.isArray(raw)) return []
    return raw.slice(0, 5000).flatMap((r): HomeChatRow[] => {
        const ok = z.safeParse(HOME_CHAT, r)
        return ok.success ? [{ chatId: ok.data.chatId, title: ok.data.title.slice(0, 200) }] : []
    })
}

/** Anything but the two known words, and nothing stored, reads as never asked. */
export function readAddedMode(raw: unknown): 'unanswered' | 'all' | 'picked' {
    const ok = z.safeParse(z.enum(['all', 'picked']), raw)
    return ok.success ? ok.data : 'unanswered'
}

const RESUME = z.object({
    chatId: z.number(),
    messageId: z.number(),
    position: z.number(),
    length: z._default(z.number(), 0),
    time: z._default(z.number(), 0),
})
export type StoredResume = z.infer<typeof RESUME>

/** A saved place, or null when what is stored is not one. */
export function cleanResume(raw: unknown): StoredResume | null {
    const ok = z.safeParse(RESUME, raw)
    return ok.success ? ok.data : null
}

const LAST = z.object({
    key: z.string().check(z.minLength(1)),
    resume: z.optional(RESUME),
    watched: z.optional(z.number()),
})
export type StoredLast = z.infer<typeof LAST>

/** The last save kept in localStorage for a closing page, or null when it is missing or does not hold up. */
export function parseLast(text: string | null): StoredLast | null {
    if (!text) return null
    try {
        const ok = z.safeParse(LAST, JSON.parse(text))
        return ok.success ? ok.data : null
    } catch {
        return null
    }
}

/** One change noted in localStorage until IndexedDB has it: a value, or a removal. */
export type Note = { v: unknown } | { d: 1 }
const NOTE = z.union([z.object({ d: z.literal(1) }), z.object({ v: z.unknown() })])

/** The journal of changes noted at once in localStorage; an entry that is not a note is left out. */
export function parseJournal(text: string | null): Record<string, Note> {
    const out: Record<string, Note> = {}
    let raw: unknown
    try {
        raw = JSON.parse(text || '{}')
    } catch {
        return out
    }
    if (typeof raw !== 'object' || raw === null || Array.isArray(raw)) return out
    for (const [key, n] of Object.entries(raw)) {
        const ok = z.safeParse(NOTE, n)
        if (ok.success) out[key] = 'd' in ok.data ? { d: 1 } : { v: ok.data.v }
    }
    return out
}
