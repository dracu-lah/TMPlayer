// The chips over "Your videos" on Search (discovery-2026-12-22, DSC-C): what they choose, as kept in
// the address so Back returns to the same list. Pure, so it runs under node --test. The filtering
// itself is core's (the worker's shelfView).

export interface Chips {
    kind: 'all' | 'shows' | 'singles'
    unwatched: boolean
    length: 'any' | 'short' | 'long'
    /** An ISO 639 code, or '' for any. */
    language: string
}

export const NO_CHIPS: Chips = { kind: 'all', unwatched: false, length: 'any', language: '' }

export type ChipParams = {
    kind?: string
    un?: string
    len?: string
    lang?: string
}

/** The address is outside data: each part that is not one of ours reads as that chip off. */
export function chipsOf(p: ChipParams): Chips {
    return {
        kind: p.kind === 'shows' || p.kind === 'singles' ? p.kind : 'all',
        unwatched: p.un === '1',
        length: p.len === 'short' || p.len === 'long' ? p.len : 'any',
        language: typeof p.lang === 'string' && /^[a-z]{2,3}$/.test(p.lang) ? p.lang : '',
    }
}

export const chipParams = (c: Chips): ChipParams => ({
    kind: c.kind === 'all' ? undefined : c.kind,
    un: c.unwatched ? '1' : undefined,
    len: c.length === 'any' ? undefined : c.length,
    lang: c.language || undefined,
})

export const narrowed = (c: Chips) => c.kind !== 'all' || c.unwatched || c.length !== 'any' || c.language !== ''

/** Shows keeps the shows, Single videos everything else. */
export const ofKind = <T extends { kind: string }>(tiles: T[], kind: Chips['kind']): T[] =>
    kind === 'all' ? tiles : tiles.filter((tile) => (tile.kind === 'show') === (kind === 'shows'))

/** What Pick one for me may draw: never an 18+ video, whether or not they are hidden. */
export const pickPool = <T extends { item: { sensitive?: boolean } }>(tiles: T[]): T[] => tiles.filter((tile) => !tile.item.sensitive)
