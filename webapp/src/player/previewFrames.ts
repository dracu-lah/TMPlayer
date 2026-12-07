// What the seek bar's card and a tile's preview may show for a moment (TP2 and TP3, owner 2026-12-08):
// a TypeScript mirror of core's PreviewFrames.kt and StoryboardMap (previewFrames.test.ts reads
// StoryboardMaps.kt and fails when a storyboard number drifts), so the web card picks like the apps'
// cards. The own frames' step is the web's own: they live in memory only, a few KB each.
//
// Only real frames of the video: Telegram's storyboard tile, or one of the frames the player drew from
// its own playing element ([FrameRing]). Never the poster or any single still standing in for the
// moment. Where no real frame is of the moment, the nearest real one is shown dimmed with a small
// "≈ m:ss" hint; with no frame at all, the time alone. Nothing is downloaded for a picture beyond
// the storyboard's two small files. Pure, so it runs under `node --test`.

/** How often the player draws a frame of its own while it plays (ms): a slot is this long. */
export const OWN_STEP_MS = 3_000
/** The most frames the ring keeps, and the most bytes they take (one JPEG a few KB each). */
export const RING_MAX_FRAMES = 80
export const RING_MAX_BYTES = 2 * 1024 * 1024
/** What one tile alone stands for (StoryboardMap's LONE_TILE_MS). */
export const LONE_TILE_MS = 10_000
/** Storyboard files this large are not trusted: the map is text of a few KB, the sprite a few hundred. */
export const MAX_MAP_BYTES = 1024 * 1024
export const MAX_SPRITE_BYTES = 8 * 1024 * 1024
/** More tiles than any sheet holds: a three hour video at one a second (StoryboardMaps.MAX_TILES). */
export const MAX_TILES = 10_800

/** A real frame a source has: the moment it shows and whether it is the picture of the moment asked for. */
export interface Held {
    atMs: number
    exact: boolean
}

/** What the card shows. */
export type PreviewFace = 'exact' | 'nearest' | 'time'

export function faceOf(held: Held | null): PreviewFace {
    return !held ? 'time' : held.exact ? 'exact' : 'nearest'
}

/**
 * The moment the card looks a picture up for: inside the video, the very end one millisecond short of
 * it. With no length known only below zero is out. Null for a time that is not a number.
 */
export function clampMs(positionMs: number, durationMs: number): number | null {
    if (typeof positionMs !== 'number' || !Number.isFinite(positionMs)) return null
    const at = Math.trunc(positionMs)
    if (typeof durationMs === 'number' && Number.isFinite(durationMs) && durationMs > 0) return Math.max(0, Math.min(durationMs - 1, at))
    return Math.max(0, at)
}

/**
 * The frame to show for `positionMs` out of `held` (the moments some source has a real frame for, each
 * standing for `stepMs` from its start): the one whose step holds the moment, else the nearest, an
 * earlier one winning a tie. Null with none held or for a time that is not a number.
 */
export function pickHeld(positionMs: number, held: Iterable<number>, stepMs: number = OWN_STEP_MS): Held | null {
    if (typeof positionMs !== 'number' || !Number.isFinite(positionMs)) return null
    const step = Number.isFinite(stepMs) && stepMs > 0 ? stepMs : OWN_STEP_MS
    let best = -1
    let bestDistance = Infinity
    for (const at of held) {
        if (typeof at !== 'number' || !Number.isFinite(at) || at < 0) continue
        const distance = positionMs < at ? at - positionMs : positionMs < at + step ? 0 : positionMs - (at + step - 1)
        if (distance < bestDistance || (distance === bestDistance && at < best)) {
            best = at
            bestDistance = distance
        }
    }
    return best < 0 ? null : { atMs: best, exact: bestDistance === 0 }
}

/**
 * Of two answers for `positionMs`, the one to show: a frame of the moment over a nearest one, and of two
 * nearest ones the closer, `first` winning a tie.
 */
export function better<T extends Held>(positionMs: number, first: T | null, second: T | null): T | null {
    if (!first) return second
    if (!second) return first
    if (first.exact) return first
    if (second.exact) return second
    return Math.abs(second.atMs - positionMs) < Math.abs(first.atMs - positionMs) ? second : first
}

/** One tile of a storyboard, in seconds as the map writes them. */
export interface Tile {
    t: number
    x: number
    y: number
}

/** A tile the card can draw: where in the sprite, and the moment it stands for. */
export interface HeldTile extends Held {
    x: number
    y: number
}

/**
 * The tile for `positionMs`: the last one starting at or before it (the first one before all of them),
 * `exact` where it stands for the moment itself: a tile stands for the time up to the next tile's start,
 * the last one for one step (the gap before it) past its own. A moment before the first tile, or past
 * that last step (a map shorter than the video), only has the nearest tile. Tiles sorted by time.
 */
export function tileFor(tiles: readonly Tile[], positionMs: number): HeldTile | null {
    if (!tiles.length || typeof positionMs !== 'number' || !Number.isFinite(positionMs)) return null
    const ms = (i: number) => Math.round(tiles[i].t * 1000)
    let lo = 0
    let hi = tiles.length - 1
    if (positionMs > ms(0)) {
        while (lo < hi) {
            const mid = (lo + hi + 1) >> 1
            if (ms(mid) <= positionMs) lo = mid
            else hi = mid - 1
        }
    }
    const tile = tiles[lo]
    const last = tiles.length - 1
    let exact: boolean
    if (positionMs < ms(0)) exact = false
    else if (positionMs < ms(last)) exact = true
    else {
        const step = tiles.length >= 2 ? ms(last) - ms(last - 1) : LONE_TILE_MS
        exact = positionMs - ms(last) < Math.max(1, step)
    }
    return { atMs: ms(lo), exact, x: tile.x, y: tile.y }
}

/**
 * The tiles that are wholly inside a sprite `imageWidth` by `imageHeight`: a map from the wrong grid, or
 * a sprite cut short or of no size, would otherwise cut pictures from outside it. At most [MAX_TILES].
 * Sorted by time.
 */
export function fitTiles(tiles: readonly Tile[], width: number, height: number, imageWidth: number, imageHeight: number): Tile[] {
    if (!(imageWidth > 0) || !(imageHeight > 0) || !(width > 0) || !(height > 0)) return []
    const kept = tiles.filter((t) => t.t >= 0 && t.x >= 0 && t.y >= 0 && t.x + width <= imageWidth && t.y + height <= imageHeight)
    kept.sort((a, b) => a.t - b.t)
    return kept.slice(0, MAX_TILES)
}

/** The pixel size of a JPEG, read from its frame header without decoding it; null for anything else (JpegSize.kt). */
export function jpegSize(bytes: Uint8Array): { width: number; height: number } | null {
    if (!(bytes instanceof Uint8Array) || bytes.length < 4 || bytes[0] !== 0xff || bytes[1] !== 0xd8) return null
    let i = 2
    while (i + 9 < bytes.length) {
        if (bytes[i] !== 0xff) return null
        const marker = bytes[i + 1]
        if (marker === 0xff) {
            i++
            continue
        }
        const length = (bytes[i + 2] << 8) | bytes[i + 3]
        if (marker >= 0xc0 && marker <= 0xcf && marker !== 0xc4 && marker !== 0xc8 && marker !== 0xcc) {
            const height = (bytes[i + 5] << 8) | bytes[i + 6]
            const width = (bytes[i + 7] << 8) | bytes[i + 8]
            return width > 0 && height > 0 ? { width, height } : null
        }
        if (length < 2) return null
        i += 2 + length
    }
    return null
}

/** The slot of a moment in the own frames: `OWN_STEP_MS` long, from zero. Null for a time that is not a number. */
export function slotOf(ms: number): number | null {
    if (typeof ms !== 'number' || !Number.isFinite(ms) || ms < 0) return null
    return Math.floor(ms / OWN_STEP_MS) * OWN_STEP_MS
}

/** One frame the player drew of its own video. */
export interface OwnFrame {
    atMs: number
    url: string
    bytes: number
}

/**
 * The frames the player drew of its own playing video, about one every [OWN_STEP_MS], kept in memory
 * only (nothing is written to disk, so a protected video is as safe as any), capped in count and bytes.
 * Past a cap the frame farthest from the one just added goes first, so the frames round where the viewer
 * is stay. `release` gives a dropped frame's object URL back.
 */
export class FrameRing {
    private frames = new Map<number, OwnFrame>()
    private total = 0

    private readonly release: (url: string) => void
    private readonly maxFrames: number
    private readonly maxBytes: number

    constructor(release: (url: string) => void, maxFrames = RING_MAX_FRAMES, maxBytes = RING_MAX_BYTES) {
        this.release = release
        this.maxFrames = maxFrames
        this.maxBytes = maxBytes
    }

    get size() {
        return this.frames.size
    }
    get bytes() {
        return this.total
    }
    /** Whether the slot of `ms` has its frame. */
    has(ms: number): boolean {
        const s = slotOf(ms)
        return s !== null && this.frames.has(s)
    }
    /** Keeps a frame for the slot of `ms`; one already there is replaced. A frame that cannot be kept is released at once. */
    put(ms: number, url: string, bytes: number): boolean {
        const slot = slotOf(ms)
        if (slot === null || !Number.isFinite(bytes) || bytes <= 0 || bytes > this.maxBytes) {
            this.release(url)
            return false
        }
        const old = this.frames.get(slot)
        if (old) {
            this.total -= old.bytes
            this.release(old.url)
        }
        this.frames.set(slot, { atMs: slot, url, bytes })
        this.total += bytes
        while (this.frames.size > this.maxFrames || this.total > this.maxBytes) {
            let far: OwnFrame | null = null
            for (const f of this.frames.values()) {
                if (f.atMs === slot) continue
                if (!far || Math.abs(f.atMs - slot) > Math.abs(far.atMs - slot)) far = f
            }
            if (!far) break
            this.frames.delete(far.atMs)
            this.total -= far.bytes
            this.release(far.url)
        }
        return true
    }
    /** The frame for `positionMs`: its own slot's, else the nearest one. */
    pick(positionMs: number): (Held & { url: string }) | null {
        const held = pickHeld(positionMs, this.frames.keys(), OWN_STEP_MS)
        if (!held) return null
        const f = this.frames.get(held.atMs)
        return f ? { ...held, url: f.url } : null
    }
    clear() {
        for (const f of this.frames.values()) this.release(f.url)
        this.frames.clear()
        this.total = 0
    }
}

/** What a storyboard source and the ring say together for a moment. */
export type Pick = ({ source: 'tile' } & HeldTile) | ({ source: 'own'; url: string } & Held)

/** The one real frame to show for `positionMs` (a time in ms) from the storyboard's tiles and the ring; null where neither has any. */
export function pickFrame(positionMs: number, durationMs: number, tiles: readonly Tile[] | null, ring: FrameRing | null): Pick | null {
    const at = clampMs(positionMs, durationMs)
    if (at === null) return null
    const a = tiles ? tileFor(tiles, at) : null
    const b = ring ? ring.pick(at) : null
    const first = a ? ({ source: 'tile', ...a } as Pick) : null
    const second = b ? ({ source: 'own', ...b } as Pick) : null
    return better(at, first, second)
}

/** The hint under a nearest frame: "≈ m:ss", the moment the frame really is of. `clock` writes the time. */
export function nearHint(held: Held, clock: (seconds: number) => string): string {
    return `≈ ${clock(Math.max(0, held.atMs) / 1000)}`
}

// A tile's preview (TP3): Telegram's storyboard stepped through on a card the pointer rests on or the
// remote's focus stays on. Only the storyboard's two files are read, one card at a time.

/** How many storyboard frames a card steps through, and how long each shows (ms). */
export const TILE_FRAMES = 8
export const TILE_STEP_MS = 800
/** How long the mouse rests on a card, or the focus stays on it, before its preview starts (ms). */
export const HOVER_DWELL_MS = 500
export const FOCUS_DWELL_MS = 1_000
/** Storyboards kept read for cards, the least recently shown going first. */
export const SHELF_MAX = 6

/** Up to `count` tiles evenly spread over the video, each from the middle of its share, in time order. */
export function cycleTiles<T extends Tile>(tiles: readonly T[], count: number = TILE_FRAMES): T[] {
    if (!Array.isArray(tiles) || !tiles.length || typeof count !== 'number' || !(count >= 1)) return []
    const n = Math.min(Math.floor(count), tiles.length)
    const out: T[] = []
    for (let i = 0; i < n; i++) out.push(tiles[Math.floor(((i + 0.5) * tiles.length) / n)])
    return out
}

/** The one tile shown where motion is reduced: the middle of the video. */
export function stillTile<T extends Tile>(tiles: readonly T[]): T | null {
    return Array.isArray(tiles) && tiles.length ? tiles[Math.floor(tiles.length / 2)] : null
}

/** Where a tile of a sprite sits as a CSS background that covers a box, cut to the box's shape round its middle. */
export interface Placed {
    size: [number, number]
    at: [number, number]
}

/** The background size and position that show `tile` (`width` by `height` in the sprite) covering a `boxWidth` by `boxHeight` box; null for sizes of nothing. */
export function coverTile(tile: Tile, width: number, height: number, spriteWidth: number, spriteHeight: number, boxWidth: number, boxHeight: number): Placed | null {
    const sizes = [width, height, spriteWidth, spriteHeight, boxWidth, boxHeight]
    if (!tile || !sizes.every((n) => typeof n === 'number' && Number.isFinite(n) && n > 0)) return null
    const scale = Math.max(boxWidth / width, boxHeight / height)
    return {
        size: [spriteWidth * scale, spriteHeight * scale],
        at: [(boxWidth - width * scale) / 2 - tile.x * scale, (boxHeight - height * scale) / 2 - tile.y * scale],
    }
}

/**
 * The storyboards read for cards: kept by key, at most `max`, the least recently used given back by
 * `release`. One read at a time, and only for the card that wants one now: a card asking replaces the
 * last one's wish, so cards passed over are never read. A storyboard that could not be read is not
 * asked again (the last 100 remembered). `load` reads one; it is the only thing that fetches.
 */
export class Shelf<A, T> {
    private kept = new Map<string, T>()
    private failed = new Set<string>()
    private loading: string | null = null
    private wish: { key: string; arg: A; done: (value: T) => void } | null = null

    private readonly load: (arg: A) => Promise<T>
    private readonly release: (value: T) => void
    private readonly max: number

    constructor(load: (arg: A) => Promise<T>, release: (value: T) => void, max = SHELF_MAX) {
        this.load = load
        this.release = release
        this.max = Math.max(1, max)
    }

    get size() {
        return this.kept.size
    }
    /** Whether a read is under way. */
    get busy() {
        return this.loading !== null
    }

    /** Asks for `key`: `done` gets it at once when kept, else once read, unless another wish came first. Returns the way to take the wish back. */
    want(key: string, arg: A, done: (value: T) => void): () => void {
        const have = this.kept.get(key)
        if (have !== undefined) {
            this.kept.delete(key)
            this.kept.set(key, have)
            done(have)
            return () => {}
        }
        if (this.failed.has(key)) return () => {}
        const wish = { key, arg, done }
        this.wish = wish
        this.pump()
        return () => {
            if (this.wish === wish) this.wish = null
        }
    }

    private pump() {
        const wish = this.wish
        if (this.loading !== null || !wish || this.kept.has(wish.key) || this.failed.has(wish.key)) return
        const key = wish.key
        this.loading = key
        let read: Promise<T>
        try {
            read = this.load(wish.arg)
        } catch (e) {
            read = Promise.reject(e)
        }
        read.then(
            (value) => {
                this.keep(key, value)
                const now = this.wish
                if (now && now.key === key) {
                    this.wish = null
                    now.done(value)
                }
            },
            (e) => {
                console.warn('[preview] storyboard', e)
                if (this.failed.size >= 100) this.failed.clear()
                this.failed.add(key)
                if (this.wish?.key === key) this.wish = null
            },
        ).finally(() => {
            this.loading = null
            this.pump()
        })
    }

    private keep(key: string, value: T) {
        const old = this.kept.get(key)
        if (old !== undefined) this.release(old)
        this.kept.delete(key)
        this.kept.set(key, value)
        while (this.kept.size > this.max) {
            const [oldest, gone] = this.kept.entries().next().value as [string, T]
            this.kept.delete(oldest)
            this.release(gone)
        }
    }

    /** Every storyboard given back (signing out). */
    clear() {
        for (const v of this.kept.values()) this.release(v)
        this.kept.clear()
        this.failed.clear()
        this.wish = null
    }
}
