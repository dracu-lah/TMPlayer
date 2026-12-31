// Home as the last visit left it, so the page paints its rows from this browser's storage while the
// Telegram session and the worker come up (stale while revalidate, UX2 2026-12-06; the apps' HomeCache).
// What is kept is a thin copy of the rows the worker built: each card's ids, title, name, chat, date,
// length, size, the pill and the thumbnail's key (the picture itself is in the Cache API already), and
// nothing the player needs: a press opens the video's page, which asks Telegram for the real message.
//
// Stored under the profile's own key (store/kv.ts scopes it, so another profile's Home is never read),
// in this browser's IndexedDB only: never in the sync file, never sent anywhere, gone on sign out
// (clearDatabase). Versioned, capped (200 cards, 64 KB), and outside data like any stored value: a
// file cut short, a wrong version or 100 KB of noise is no snapshot. Pure, so it runs under `node --test`.
import * as z from 'zod/mini'
import type { HomePage, HomeRow, Tile, VideoItem } from '../tg/types'

/** The key it is kept under. */
export const SNAPSHOT_KEY = 'home-snapshot'
/** Bumped when the shape changes: an older or newer file is no snapshot. */
export const SNAPSHOT_VERSION = 2
/** Cards kept in all, counted down the rows in order. */
export const MAX_CARDS = 200
/** The written file's size, as text. */
export const MAX_BYTES = 64 * 1024
/** A snapshot older than this is not drawn: what it shows would be too far from today's Home. */
export const MAX_AGE_MS = 30 * 24 * 3600 * 1000

const finite = z.number().check(z.gte(-1e15), z.lte(1e15))
const text = (max: number) => z.string().check(z.maxLength(max))

const ITEM = z.object({
    key: text(300),
    size: finite,
    chatId: finite,
    messageId: finite,
    duration: finite,
    title: text(500),
    name: text(500),
    chat: text(300),
    date: finite,
    thumb: z.nullable(text(300)),
    cover: z.optional(z.nullable(text(100))),
    tile: z.optional(text(20)),
    sensitive: z.optional(z.boolean()),
})

const TILE = z.object({
    key: text(300),
    kind: z.enum(['show', 'file']),
    title: text(500),
    item: ITEM,
    seasons: finite,
    episodes: finite,
    copies: finite,
    versions: finite,
    parts: finite,
    pieces: finite,
    extra: z.nullable(text(40)),
    badge: z.optional(z.nullable(text(40))),
})

const ROW = z.object({
    key: text(300),
    kind: z.enum(['continue', 'recent', 'chat', 'releases']),
    chatId: z.nullable(finite),
    title: z.nullable(text(500)),
    starredOnly: z.boolean(),
    hasMore: z.boolean(),
    asRow: z.boolean(),
    noneChosen: z.boolean(),
    tiles: z.array(z.unknown()),
})

// `hero`: whether Home drew a carousel then, so that its room is held (or not) from the first frame. Old files have none.
const FILE = z.object({ v: z.literal(SNAPSHOT_VERSION), at: finite, selfId: z.nullable(finite), hero: z.optional(z.unknown()), rows: z.array(z.unknown()) })

type StoredTile = z.infer<typeof TILE>

const cut = (value: string, max: number) => (value.length > max ? value.slice(0, max) : value)

/** A tile as kept: only what a card draws and a press needs to find the video again. */
function thin(tile: Tile): StoredTile {
    const v = tile.item
    return {
        key: cut(tile.key, 300),
        kind: tile.kind,
        title: cut(tile.title, 500),
        item: {
            key: cut(v.key, 300),
            size: v.size,
            chatId: v.chatId,
            messageId: v.messageId,
            duration: v.duration,
            title: cut(v.title, 500),
            name: cut(v.name, 500),
            chat: cut(v.chat, 300),
            date: v.date,
            thumb: v.thumb === null ? null : cut(v.thumb, 300),
            cover: v.cover == null ? null : cut(v.cover, 100),
            ...(v.tile ? { tile: cut(v.tile, 20) } : {}),
            // Kept, or an 18+ card would come back sharp until the live page arrives (LG8).
            ...(v.sensitive ? { sensitive: true } : {}),
        },
        seasons: tile.seasons,
        episodes: tile.episodes,
        copies: tile.copies,
        versions: tile.versions,
        parts: tile.parts,
        pieces: tile.pieces,
        extra: tile.extra === null ? null : cut(tile.extra, 40),
        badge: tile.badge == null ? null : cut(tile.badge, 40),
    }
}

/**
 * [page] as the text to keep, or null when there is nothing worth keeping (no rows, or none with a
 * card). Cut to [MAX_CARDS] cards down the rows, then, if the text is still over [MAX_BYTES], to a
 * shorter row at a time until it fits. Only rows built from Telegram are kept: a named list's row is
 * built in the page from the lists it already keeps.
 */
export function snapshotOf(page: HomePage, now: number = Date.now(), hero: boolean | null = null): string | null {
    const rows = page.rows.filter((r) => r.kind !== 'list' && r.tiles.length > 0)
    if (!rows.length) return null
    let perRow = MAX_CARDS
    for (let attempt = 0; attempt < 12; attempt++) {
        let left = MAX_CARDS
        const kept = rows.flatMap((r) => {
            if (left <= 0) return []
            const take = r.tiles.slice(0, Math.min(perRow, left))
            left -= take.length
            return [
                {
                    key: cut(r.key, 300),
                    kind: r.kind,
                    chatId: r.chatId,
                    title: r.title === null ? null : cut(r.title, 500),
                    starredOnly: r.starredOnly,
                    hasMore: r.hasMore || take.length < r.tiles.length,
                    asRow: r.asRow,
                    noneChosen: r.noneChosen,
                    tiles: take.map(thin),
                },
            ]
        })
        const out = JSON.stringify({ v: SNAPSHOT_VERSION, at: now, selfId: page.selfId, ...(hero === null ? {} : { hero }), rows: kept })
        if (out.length <= MAX_BYTES) return out
        // Too big: keep fewer cards in each row and try again.
        perRow = Math.floor(perRow * 0.6)
        if (perRow < 1) return null
    }
    return null
}

/** Whether the last visit drew a carousel; null when the file does not say (no file, an old one, noise). */
export function heroOf(raw: unknown): boolean | null {
    if (typeof raw !== 'string' || raw.length === 0 || raw.length > MAX_BYTES * 4) return null
    try {
        const hero = (JSON.parse(raw) as { hero?: unknown } | null)?.hero
        return typeof hero === 'boolean' ? hero : null
    } catch {
        return null
    }
}

/** What the viewer's size limits let through, as the apps' SizeFilter.matches: a file of no known size always passes, the top is no ceiling. */
export function sizeMatches(size: number, minBytes: number, maxBytes: number): boolean {
    const CEILING = 8 * 1024 * 1024 * 1024
    if (!(size > 0)) return true
    if (size < minBytes) return false
    if (maxBytes >= CEILING) return true
    return size <= maxBytes
}

/** What the stored text may be read with: the viewer's size limits as they are now, and the clock. */
export interface ReadWith {
    minBytes: number
    maxBytes: number
    now?: number
}

/**
 * The stored text as a page to draw, or null when it is no snapshot: missing, not JSON, 64 KB of
 * noise, another version, older than [MAX_AGE_MS]. A card or row that does not hold up is skipped
 * and the rest stay; the size limits the viewer has now apply to the cards as to live ones (Hide
 * small clips raised since must not show the small clips again). The page is not `settled`: it is
 * what was, and the live page replaces it.
 */
export function pageOf(raw: unknown, using: ReadWith): HomePage | null {
    if (typeof raw !== 'string' || raw.length === 0 || raw.length > MAX_BYTES * 4) return null
    let json: unknown
    try {
        json = JSON.parse(raw)
    } catch {
        return null
    }
    const file = z.safeParse(FILE, json)
    if (!file.success) return null
    const now = using.now ?? Date.now()
    // Written in the future (the clock was set back) still reads: it is the last visit's rows all the same.
    if (now - file.data.at > MAX_AGE_MS) return null
    const rows: HomeRow[] = []
    let cards = 0
    for (const candidate of file.data.rows) {
        const row = z.safeParse(ROW, candidate)
        if (!row.success) continue
        const tiles: Tile[] = []
        for (const t of row.data.tiles) {
            const tile = z.safeParse(TILE, t)
            if (!tile.success || cards >= MAX_CARDS) continue
            if (!sizeMatches(tile.data.item.size, using.minBytes, using.maxBytes)) continue
            tiles.push(fat(tile.data))
            cards++
        }
        // A row whose cards were all taken out by the limits has nothing to show: the live page decides about it.
        if (!tiles.length) continue
        rows.push({
            key: row.data.key,
            kind: row.data.kind,
            chatId: row.data.chatId,
            title: row.data.title,
            loaded: true,
            starredOnly: row.data.starredOnly,
            tiles,
            hasMore: row.data.hasMore,
            asRow: row.data.asRow,
            noneChosen: row.data.noneChosen,
        })
    }
    if (!rows.length) return null
    return { rows, gone: [], selfId: file.data.selfId, settled: false }
}

/** A stored tile as the page's own type: what was not kept is what the live page brings (no copies, no storyboard, no poster ask). */
function fat(tile: StoredTile): Tile {
    const i = tile.item
    const item: VideoItem = {
        key: i.key,
        size: i.size,
        chatId: i.chatId,
        messageId: i.messageId,
        duration: i.duration,
        title: i.title,
        name: i.name,
        chat: i.chat,
        date: i.date,
        thumb: i.thumb,
        cover: i.cover ?? null,
        copies: [],
        storyboard: null,
        canBeSaved: true,
        poster: null,
        ...(i.tile ? { tile: i.tile } : {}),
        ...(i.sensitive ? { sensitive: true } : {}),
    }
    return {
        key: tile.key,
        kind: tile.kind,
        title: tile.title,
        item,
        seasons: tile.seasons,
        episodes: tile.episodes,
        copies: tile.copies,
        versions: tile.versions,
        parts: tile.parts,
        pieces: tile.pieces,
        extra: tile.extra,
        badge: tile.badge ?? null,
    }
}
