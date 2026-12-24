// The chips over "Your videos" on Search (discovery-2026-12-22, DSC-C): what they choose, as kept in
// the address so Back returns to the same list. Pure, so it runs under node --test. The filtering
// itself is core's (the worker's shelfView).

export interface Chips {
    kind: 'all' | 'shows' | 'singles'
    unwatched: boolean
    length: 'any' | 'short' | 'long'
    /** An ISO 639 code, or '' for any. */
    language: string
    /** The year in the name, or 0 for any. */
    year: number
    /** A genre's bit (core's Genre), or -1 for any. */
    genre: number
}

export const NO_CHIPS: Chips = { kind: 'all', unwatched: false, length: 'any', language: '', year: 0, genre: -1 }

export type ChipParams = {
    kind?: string
    un?: string
    len?: string
    lang?: string
    yr?: string
    gen?: string
}

/** The address is outside data: each part that is not one of ours reads as that chip off. */
export function chipsOf(p: ChipParams): Chips {
    return {
        kind: p.kind === 'shows' || p.kind === 'singles' ? p.kind : 'all',
        unwatched: p.un === '1',
        length: p.len === 'short' || p.len === 'long' ? p.len : 'any',
        language: typeof p.lang === 'string' && /^[a-z]{2,3}$/.test(p.lang) ? p.lang : '',
        year: typeof p.yr === 'string' && /^(19|20)\d\d$/.test(p.yr) ? Number(p.yr) : 0,
        genre: typeof p.gen === 'string' && /^\d{1,2}$/.test(p.gen) && Number(p.gen) < 64 ? Number(p.gen) : -1,
    }
}

export const chipParams = (c: Chips): ChipParams => ({
    kind: c.kind === 'all' ? undefined : c.kind,
    un: c.unwatched ? '1' : undefined,
    len: c.length === 'any' ? undefined : c.length,
    lang: c.language || undefined,
    yr: c.year ? String(c.year) : undefined,
    gen: c.genre < 0 ? undefined : String(c.genre),
})

export const narrowed = (c: Chips) => c.kind !== 'all' || c.unwatched || c.length !== 'any' || c.language !== '' || c.year !== 0 || c.genre >= 0

/** Shows keeps the shows, Single videos everything else. */
export const ofKind = <T extends { kind: string }>(tiles: T[], kind: Chips['kind']): T[] =>
    kind === 'all' ? tiles : tiles.filter((tile) => (tile.kind === 'show') === (kind === 'shows'))

/** What Pick one for me may draw: never an 18+ video, whether or not they are hidden. */
export const pickPool = <T extends { item: { sensitive?: boolean } }>(tiles: T[]): T[] => tiles.filter((tile) => !tile.item.sensitive)

/** Genre ids or words kept of one answer: a film or show has a few, the rest is not ours. */
const GENRES_KEPT = 12

/**
 * The genres of a kept poster answer (webapp/tmdb: TMDB's `genreIds`, AniList's and TVmaze's
 * `genres` words), as the rules read them. The answer is outside data: anything else is left out.
 */
export function genresIn(answer: unknown): { ids: number[]; names: string[] } {
    const a = (answer && typeof answer === 'object' ? answer : {}) as { match?: unknown; genreIds?: unknown; genres?: unknown }
    const list = (v: unknown): unknown[] => (a.match === true && Array.isArray(v) ? v : [])
    return {
        ids: list(a.genreIds).filter((n): n is number => Number.isInteger(n) && (n as number) > 0).slice(0, GENRES_KEPT),
        names: list(a.genres).filter((g): g is string => typeof g === 'string' && g.length <= 40).slice(0, GENRES_KEPT),
    }
}
