// The desktop Search's rows (desktop/.../SearchPalette.kt) for the web at the desktop layout: one list the
// arrow keys walk, in sections (recent searches, chats, videos, ways on, Go to). Plain data in, plain data out,
// so the order, the keys and the filters are tested without a page.
import type { ChatItem, Tile } from '../tg/types'

/** Chats offered before "Show all" (GlobalSearch.CHAT_PREVIEW), recent searches and recent chats listed on an empty search (RECENT_SHOWN, RECENT_CHATS), and a Page key's step (PAGE). */
export const CHAT_PREVIEW = 3
export const RECENT_SHOWN = 8
export const RECENT_CHATS = 5
export const PAGE = 6
/** Video rows drawn at first, and added each time the end of the list is reached: a 300 card answer is not one 300 row list. */
export const VIDEOS_FIRST = 40

/** The pages "Go to" offers: the web's places, in the desktop's order. */
export type PlaceId = 'home' | 'history' | 'favourites' | 'chats' | 'downloads' | 'settings'
export const PLACE_IDS: readonly PlaceId[] = ['home', 'history', 'favourites', 'chats', 'downloads', 'settings']
export const PLACE_PATH: Record<PlaceId, string> = { home: '/', history: '/history', favourites: '/favourites', chats: '/chats', downloads: '/downloads', settings: '/settings' }

/** A way on that is a line of the list: the one-off look at the chats not added, the picker, and Clear filters. */
export type ActionId = 'other-chats' | 'add-chats' | 'clear-filters'

export type Row =
    | { kind: 'recent'; key: string; query: string }
    | { kind: 'chat'; key: string; chat: ChatItem }
    | { kind: 'more-chats'; key: string; count: number }
    | { kind: 'video'; key: string; tile: Tile; top?: true }
    | { kind: 'action'; key: string; action: ActionId }
    | { kind: 'goto'; key: string; place: PlaceId }

export type SectionId = 'top' | 'recents' | 'chats' | 'videos' | 'actions' | 'goto'
export interface Section {
    id: SectionId
    rows: Row[]
}

/** Lower case, no accents, dots, dashes and underscores as spaces: how a name and the words are compared here. */
export function fold(text: string): string {
    return text
        .normalize('NFD')
        .replace(/[̀-ͯ]/g, '')
        .toLowerCase()
        .replace(/[._-]+/g, ' ')
        .replace(/\s+/g, ' ')
        .trim()
}

/** Whether a page's label answers the words (every word is inside it). */
export function placeMatches(label: string, words: string): boolean {
    const parts = fold(words).split(' ').filter(Boolean)
    if (!parts.length) return false
    const name = fold(label)
    return parts.every((p) => name.includes(p))
}

export interface RowsInput {
    /** What is in the box. */
    text: string
    recents: readonly string[]
    /** Empty search: the newest chats, starred first. */
    recentChats: readonly ChatItem[]
    /** The words are in: the chats whose names answer them, best first. */
    matchingChats: readonly ChatItem[]
    showAllChats: boolean
    /** The cards of the answer, after the kind and small-clip filters. */
    tiles: readonly Tile[]
    /** The strong title match ([topMatchTile]): a line of its own over the rest, and not again among the videos. */
    top?: Tile | null
    /** How many cards are drawn (VIDEOS_FIRST and what the end of the list asked for). */
    videosShown: number
    actions: readonly ActionId[]
    /** The Go to pages whose names answer the words (all of them for an empty box). */
    places: readonly PlaceId[]
}

/** The list for what is on screen now. An empty box lists recents, recent chats and Go to; words list chats, videos, ways on and Go to. */
export function buildSections(i: RowsInput): Section[] {
    const out: Section[] = []
    const add = (id: SectionId, rows: Row[]) => {
        if (rows.length) out.push({ id, rows })
    }
    const places: Row[] = i.places.map((place) => ({ kind: 'goto', key: `g-${place}`, place }))
    if (!i.text.trim()) {
        add('recents', i.recents.slice(0, RECENT_SHOWN).map((query) => ({ kind: 'recent', key: `r-${query}`, query })))
        add('chats', i.recentChats.slice(0, RECENT_CHATS).map((chat) => ({ kind: 'chat', key: `c-${chat.id}`, chat })))
        add('goto', places)
        return out
    }
    const chats: Row[] = (i.showAllChats ? i.matchingChats : i.matchingChats.slice(0, CHAT_PREVIEW)).map((chat) => ({ kind: 'chat', key: `c-${chat.id}`, chat }))
    if (chats.length && chats.length < i.matchingChats.length) chats.push({ kind: 'more-chats', key: 'more-chats', count: i.matchingChats.length })
    const top = i.top ?? null
    if (top) add('top', [{ kind: 'video', key: `v-${top.key}`, tile: top, top: true }])
    add('chats', chats)
    const rest = top ? i.tiles.filter((tile) => tile.key !== top.key) : i.tiles
    add('videos', rest.slice(0, Math.max(0, i.videosShown)).map((tile) => ({ kind: 'video', key: `v-${tile.key}`, tile })))
    add('actions', i.actions.map((action) => ({ kind: 'action', key: `a-${action}`, action })))
    add('goto', places)
    return out
}

export const flatten = (sections: readonly Section[]): Row[] => sections.flatMap((s) => s.rows)

/**
 * The key the highlight lands on after `by` steps from `current`: it stops at the first and the last line
 * (the desktop's coerceIn), starts from either end when nothing is highlighted, and falls to the first line
 * when its own line has gone.
 */
export function moveKey(keys: readonly string[], current: string | null, by: number): string | null {
    if (!keys.length) return null
    const step = Number.isFinite(by) ? Math.trunc(by) : 0
    const at = current === null ? -1 : keys.indexOf(current)
    const from = at >= 0 ? at : step > 0 ? -1 : keys.length
    return keys[Math.min(keys.length - 1, Math.max(0, from + step))]
}

/** The highlight kept where it is while the list changes around it, and the first line once its own line is gone. */
export function keepKey(keys: readonly string[], current: string | null): string | null {
    if (current !== null && keys.includes(current)) return current
    return keys[0] ?? null
}

/** The kind tabs (All, Shows, Films, Videos, Chats) and Hide small clips: device-local, screening an answer without asking Telegram again. */
export type KindFilter = 'all' | 'shows' | 'films' | 'videos' | 'chats'
export const KIND_FILTERS: readonly KindFilter[] = ['all', 'shows', 'films', 'videos', 'chats']
export interface Filters {
    kind: KindFilter
    hideSmall: boolean
}
export const DEFAULT_FILTERS: Filters = { kind: 'all', hideSmall: false }
/** SizeFilter.CLIP_MIN: 50 MB. */
export const CLIP_MIN = 50 * 1024 * 1024
const FILM_MIN_SEC = 40 * 60

export const filtersAreDefault = (f: Filters) => f.kind === 'all' && !f.hideSmall

/** The stored filters read back; anything that is not what was written reads as the defaults. */
export function readFilters(raw: unknown): Filters {
    try {
        const v = (typeof raw === 'string' ? JSON.parse(raw) : raw) as Partial<Filters> | null
        // Chats alone is for this search: a palette opened later with every video hidden would read as empty.
        const kind: KindFilter = KIND_FILTERS.find((k) => k === v?.kind && k !== 'chats') ?? 'all'
        return { kind, hideSmall: v?.hideSmall === true }
    } catch {
        return DEFAULT_FILTERS
    }
}

/** Whether a tile counts under the Films tab (T3.51/T3.54): a non-show video with a year, feature length, or non-clip size. */
export function isFilmTile(tile: Tile): boolean {
    if (tile.kind !== 'file') return false
    if (/\b(19\d\d|20\d\d)\b/.test(tile.title)) return true
    if (tile.item.duration >= FILM_MIN_SEC) return true
    return tile.item.duration <= 0 && (tile.item.size <= 0 || tile.item.size >= CLIP_MIN)
}

/** The cards the filters keep. A show has no size of its own, so Hide small clips never drops one. */
export function filterTiles(tiles: readonly Tile[], f: Filters): Tile[] {
    if (f.kind === 'chats') return []
    return tiles.filter((tile) => {
        if (f.kind === 'videos' && tile.kind !== 'file') return false
        if (f.kind === 'shows' && tile.kind !== 'show') return false
        if (f.kind === 'films' && !isFilmTile(tile)) return false
        if (f.hideSmall && tile.kind === 'file' && tile.item.size < CLIP_MIN) return false
        return true
    })
}

/** Strong top-result match (T3.49/T3.54): first tile when there are at least 2 tiles and its folded title matches or starts with the folded query. */
export function topMatchTile(tiles: readonly Tile[], query: string): Tile | null {
    if (tiles.length < 2) return null
    const q = fold(query)
    if (q.length < 2) return null
    const first = tiles[0]
    return fold(first.title).startsWith(q) ? first : null
}

/** The words after a chat's name, as the desktop's row says them: its kind. */
export const kindKey = (kind: ChatItem['kind']): 'browse.filter_channels' | 'browse.filter_groups' | 'browse.filter_people' =>
    kind === 'channel' ? 'browse.filter_channels' : kind === 'group' ? 'browse.filter_groups' : 'browse.filter_people'
