// The order of Home's rows as Settings lists it (the apps' HomeOrder.kt, EG-F7 and EG-F23). The
// stored order is text, row keys separated by commas ("continue", "recent", "chat-<id>"); Home's own
// build applies it in the worker through WebRules (HomeLayout.order), this file only lists and moves
// the rows on the Settings page. Pure, so it runs under `node --test`. Keep it in step with HomeOrder.kt.

export const CONTINUE = 'continue'
export const RECENT = 'recent'
/** New releases (HomeOrder.RELEASES). */
export const RELEASES = 'new-releases'
export const MY_CHANNELS = 'my-channels'
export const FOLDERS = 'folders'
/** The big carousel and the tips' cards: placed by the order too, though no row the worker builds. */
export const CAROUSEL = 'carousel'
export const UNWATCHED = 'unwatched'
export const WATCH_LATER = 'watch-later'
/** Rows that start off (HomeOrder.OPTIONAL): shown only once switched on. The apps' New episodes is not on the web. */
export const OPTIONAL: readonly string[] = [UNWATCHED, WATCH_LATER]
export const HINTS = 'hints'

/** The folders it takes for a Folders row (HomeRows.FOLDERS_MIN). */
export const FOLDERS_MIN = 2
/** Channels My channels holds at most (HomeRows.CHANNELS_MAX). */
export const CHANNELS_MAX = 100
/** The longest name a row takes (HomeLayout.NAME_MAX). */
export const NAME_MAX = 40

/** Keys kept from the stored text, and the longest a key can be: the apps' HomeOrder.MAX_KEYS. */
const MAX_KEYS = 2000
const MAX_KEY_LENGTH = 32
const KEY = /^[a-z0-9-]+$/

export const chatKey = (chatId: number) => `chat-${chatId}`
/** The video row of one folder (HomeOrder.folderKey). */
export const folderKey = (folderId: number) => `folder-${folderId}`
export const folderOf = (key: string): number | null => (/^folder-[0-9]{1,10}$/.test(key) ? Number(key.slice(7)) : null)

/** Folders remembered as added to Home or named (HomeLayout.FOLDERS_MAX). */
export const FOLDERS_MAX = 100

/** The viewer's own names for folder rows, from one line each of "key, tab, name" (HomeLayout.rowNames); garbage is dropped. */
export function parseRowNames(stored: unknown): Map<string, string> {
    const out = new Map<string, string>()
    if (typeof stored !== 'string') return out
    for (const line of stored.slice(0, FOLDERS_MAX * (NAME_MAX * 4 + 40)).split('\n')) {
        if (out.size >= FOLDERS_MAX) break
        const tab = line.indexOf('\t')
        const key = line.slice(0, Math.max(tab, 0))
        const name = rowName(line.slice(tab + 1))
        if (name && folderOf(key) !== null) out.set(key, name)
    }
    return out
}

export const encodeRowNames = (names: ReadonlyMap<string, string>) => [...names].map(([key, name]) => `${key}\t${name}`).join('\n')

/**
 * Whether Home has New releases (HomeLayout.releasesOn): not said reads as on when no order is stored and
 * Recently added is on, or when the stored order names the row.
 */
export function releasesOn(said: string, order: unknown, recentlyAdded: boolean): boolean {
    if (said === 'on' || said === 'off') return said === 'on'
    const keys = parseOrder(order)
    return keys.includes(RELEASES) || (keys.length === 0 && recentlyAdded)
}

/** The keys in the stored text, in order, each once; whatever is not a key (or not text) is dropped. */
export function parseOrder(stored: unknown): string[] {
    if (typeof stored !== 'string' || stored === '') return []
    const out = new Set<string>()
    let from = 0
    // Walked by hand: a huge garbage value must not become a huge list first.
    while (from <= stored.length && out.size < MAX_KEYS) {
        let to = stored.indexOf(',', from)
        if (to < 0) to = stored.length
        const word = stored.slice(from, to).trim()
        if (word.length > 0 && word.length <= MAX_KEY_LENGTH && KEY.test(word)) out.add(word)
        from = to + 1
    }
    return [...out]
}

export function encodeOrder(order: readonly string[]): string {
    return [...new Set(order.filter((k) => k.length > 0 && k.length <= MAX_KEY_LENGTH && KEY.test(k)))].slice(0, MAX_KEYS).join(',')
}

/**
 * `defaults`, the keys in Home's own order, arranged by `stored`: the stored keys that are among them
 * first, in their stored order, then every other key right after the key that stands before it in
 * `defaults` (at the top when nothing before it is placed). A key nothing has is ignored.
 */
export function arrangeOrder(defaults: readonly string[], stored: readonly string[]): string[] {
    const keys = [...new Set(defaults)]
    // The tips' cards stay at the foot, wherever a stored order names them.
    const every = keys.includes(HINTS) ? [...keys.filter((k) => k !== HINTS), HINTS] : keys
    if (stored.length === 0 || every.length < 2) return every
    const wanted = new Set(every)
    wanted.delete(HINTS)
    const placed = new Set<string>()
    for (const k of stored) if (wanted.has(k)) placed.add(k)
    if (placed.size === every.length) return [...placed]
    const out = [...placed]
    every.forEach((key, at) => {
        if (placed.has(key)) return
        if (key === HINTS) return void out.push(key)
        let spot = 0
        for (let before = at - 1; before >= 0; before--) {
            const found = out.indexOf(every[before])
            if (found >= 0) {
                spot = found + 1
                break
            }
        }
        out.splice(spot, 0, key)
    })
    return out
}

/** `order` with `key` moved `by` places (negative is up), stopping at either end; the same list when nothing moves. */
export function moveKey(order: readonly string[], key: string, by: number): string[] {
    const from = order.indexOf(key)
    if (from < 0) return [...order]
    const to = Math.min(Math.max(from + by, 0), order.length - 1)
    if (to === from) return [...order]
    const next = [...order]
    next.splice(from, 1)
    next.splice(to, 0, key)
    return next
}

/** `next` with every key of `previous` it does not name kept after it: a chat unstarred for a while keeps its place (HomeOrder.merge). */
export function mergeOrder(previous: readonly string[], next: readonly string[]): string[] {
    const named = new Set(next)
    return [...next, ...previous.filter((k) => !named.has(k))]
}

/** A typed or stored row name, trimmed to one short line; '' when nothing is left (HomeLayout.rowName). */
export function rowName(typed: unknown): string {
    if (typeof typed !== 'string') return ''
    return typed.slice(0, NAME_MAX * 4).replace(/\p{Cc}/gu, '').trim().slice(0, NAME_MAX).trim()
}

/** What My channels reads of a chat. */
export interface ChannelFacts {
    id: number
    kind: string
    archived?: boolean
    sensitive?: boolean
    owned?: boolean
}

/**
 * The channels My channels can show (HomeRows.myChannels): the channels, and the starred groups, that were added and are not
 * archived, an 18+ one only where 18+ is shown unblurred; the ones this account created first, then
 * the one with the newest video known, then the chat list's order.
 */
export function myChannels<C extends ChannelFacts>(chats: readonly C[], added: (id: number) => boolean, showSensitive: boolean, newest: ReadonlyMap<number, number> = new Map(), starred: (id: number) => boolean = () => false): C[] {
    const byId = new Map(chats.filter((c) => (c.kind === 'channel' || (c.kind === 'group' && starred(c.id))) && !c.archived && (showSensitive || !c.sensitive) && added(c.id)).map((c) => [c.id, c]))
    return [...byId.values()].sort((a, b) => Number(!!b.owned) - Number(!!a.owned) || (newest.get(b.id) ?? 0) - (newest.get(a.id) ?? 0)).slice(0, CHANNELS_MAX)
}

/** `listed` in the order first drawn, a channel not in it at the end: news never moves a tile. */
export function steadyChannels<C extends { id: number }>(listed: readonly C[], first: readonly number[]): C[] {
    const place = new Map(first.map((id, i) => [id, i]))
    return [...listed].sort((a, b) => (place.get(a.id) ?? place.size) - (place.get(b.id) ?? place.size))
}

/** The channels in the viewer's order, the ones left out still among them (the editor's list). */
export function orderedChannels<C extends { id: number }>(channels: readonly C[], order: readonly string[]): C[] {
    const byKey = new Map(channels.map((c) => [chatKey(c.id), c]))
    return arrangeOrder([...byKey.keys()], order).flatMap((k) => byKey.get(k) ?? [])
}

/** One row in Settings' list: a starred chat's row has its name. */
export interface OrderEntry {
    key: string
    chatTitle: string | null
    /** A named list's row (HX43): the list's name. */
    listName?: string
    /** A folder's video row: the folder's name in Telegram. */
    folderName?: string
}

/**
 * What Edit Home lists (HomeOrder.editorRows): the carousel, Continue watching, Recently added, My
 * channels, Folders where there is a row of them, the folders added to Home, the rows that start off, each starred chat, the lists on Home
 * and the tips' cards.
 */
export function editorRows(chats: readonly { chatId: number; title: string }[], stored: readonly string[], lists: readonly { id: string; name: string }[] = [], folders = false, added: readonly { id: number; title: string }[] = []): OrderEntry[] {
    const fixed = (key: string): OrderEntry => ({ key, chatTitle: null })
    const defaults: OrderEntry[] = [
        ...[CAROUSEL, CONTINUE, RELEASES, RECENT, MY_CHANNELS].map(fixed),
        ...(folders ? [fixed(FOLDERS)] : []),
        ...added.map((f) => ({ key: folderKey(f.id), chatTitle: null, folderName: f.title })),
        ...OPTIONAL.map(fixed),
        ...chats.map((c) => ({ key: chatKey(c.chatId), chatTitle: c.title })),
        // The named lists on Home (HX43), after the chats, as Home builds them.
        ...lists.map((l) => ({ key: `list-${l.id}`, chatTitle: null, listName: l.name })),
        fixed(HINTS),
    ]
    const byKey = new Map(defaults.map((e) => [e.key, e]))
    return arrangeOrder(defaults.map((e) => e.key), stored).flatMap((k) => byKey.get(k) ?? [])
}
