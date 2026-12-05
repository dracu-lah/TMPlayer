// "Choose your own picture" on the web (issue 37): the rules for which file is taken as a video's
// poster, mirroring the apps' CustomPoster (core/.../data/CustomPoster.kt): change both together.
// Pure, so the caps and the garbage are tested without a browser (ownPoster.test.ts). The picture is
// read from the viewer's own device, checked here by its bytes (never its name or the browser's
// `type`), cut to two by three and kept in this browser only: nothing is uploaded, and nothing is
// written to Telegram.

/** The biggest file read at all. */
export const MAX_FILE_BYTES = 15 * 1024 * 1024
/** The most pixels a picture may have (8000 by 6000), and its longest side. */
export const MAX_PIXELS = 48_000_000
export const MAX_SIDE = 16_384
/** The cut must be at least this on both sides. */
export const MIN_SIDE = 48
/** A stored poster is scaled down to this wide (never up), two wide to three tall, as a JPEG at this quality. */
export const WIDTH = 500
export const QUALITY = 0.88
/** The most pictures kept in this browser; past it none is evicted, the viewer removes one. */
export const MAX_COUNT = 500
/** What a transparent picture is laid over (the apps' GROUND_ARGB), as a CSS colour. */
export const GROUND = '#15151a'

export type Refusal = 'empty' | 'big' | 'type' | 'animated' | 'pixels' | 'damaged' | 'small' | 'read' | 'full' | 'space'

export type Probe = { ok: true; kind: 'jpeg' | 'png' | 'webp'; width: number; height: number; orientation: number } | { ok: false; why: Refusal }

export interface Crop {
    x: number
    y: number
    width: number
    height: number
    outWidth: number
    outHeight: number
}

const refuse = (why: Refusal): Probe => ({ ok: false, why })

const u16be = (b: Uint8Array, at: number) => (b[at] << 8) | b[at + 1]
const u32be = (b: Uint8Array, at: number) => b[at] * 0x1000000 + ((b[at + 1] << 16) | (b[at + 2] << 8) | b[at + 3])
const u24le = (b: Uint8Array, at: number) => b[at] | (b[at + 1] << 8) | (b[at + 2] << 16)
const ascii = (b: Uint8Array, at: number, n: number) => {
    if (at < 0 || at + n > b.length) return ''
    let s = ''
    for (let i = 0; i < n; i++) s += String.fromCharCode(b[at + i])
    return s
}

type Header = { kind: 'jpeg' | 'png' | 'webp'; width: number; height: number; orientation: number } | 'animated' | null

function exifOrientation(b: Uint8Array, start: number, end: number): number | null {
    if (start + 8 > end) return null
    const tag = ascii(b, start, 2)
    if (tag !== 'II' && tag !== 'MM') return null
    const little = tag === 'II'
    const u16 = (at: number) => (little ? b[at] | (b[at + 1] << 8) : u16be(b, at))
    const u32 = (at: number) => (little ? b[at] + b[at + 1] * 256 + b[at + 2] * 65536 + b[at + 3] * 16777216 : u32be(b, at))
    const offset = u32(start + 4)
    if (offset < 8 || offset > 0xffff) return null
    const ifd = start + offset
    if (ifd + 2 > end) return null
    const count = Math.min(u16(ifd), 64)
    for (let i = 0; i < count; i++) {
        const entry = ifd + 2 + i * 12
        if (entry + 12 > end) return null
        if (u16(entry) === 0x0112) {
            const value = u16(entry + 8)
            return value >= 1 && value <= 8 ? value : null
        }
    }
    return null
}

function readJpeg(b: Uint8Array): Header {
    let at = 2
    let orientation = 1
    for (let steps = 0; at + 4 <= b.length && steps < 512; steps++) {
        if (b[at] !== 0xff) return null
        let marker = b[at + 1]
        while (marker === 0xff && at + 2 < b.length) {
            at++
            marker = b[at + 1]
        }
        at += 2
        if (marker === 0x01 || (marker >= 0xd0 && marker <= 0xd8)) continue
        if (marker === 0xd9 || marker === 0xda) return null
        const length = u16be(b, at)
        if (length < 2) return null
        if (marker === 0xe1 && ascii(b, at + 2, 6) === 'Exif\u0000\u0000') orientation = exifOrientation(b, at + 8, Math.min(b.length, at + length)) ?? orientation
        if (marker >= 0xc0 && marker <= 0xcf && marker !== 0xc4 && marker !== 0xc8 && marker !== 0xcc) {
            if (at + 7 > b.length) return null
            return { kind: 'jpeg', width: u16be(b, at + 5), height: u16be(b, at + 3), orientation }
        }
        at += length
    }
    return null
}

function readPng(b: Uint8Array): Header {
    if (ascii(b, 12, 4) !== 'IHDR' || u32be(b, 8) !== 13) return null
    const width = u32be(b, 16)
    const height = u32be(b, 20)
    if (!(width >= 1) || !(height >= 1)) return null
    let at = 8
    for (let steps = 0; at + 8 <= b.length && steps < 64; steps++) {
        const type = ascii(b, at + 4, 4)
        if (type === 'acTL') return 'animated'
        if (type === 'IDAT' || type === 'IEND') break
        at += 12 + u32be(b, at)
    }
    return { kind: 'png', width, height, orientation: 1 }
}

function readWebp(b: Uint8Array): Header {
    const chunk = ascii(b, 12, 4)
    if (chunk === 'VP8X') {
        if (b.length < 30) return null
        if (b[20] & 0x02) return 'animated'
        return { kind: 'webp', width: u24le(b, 24) + 1, height: u24le(b, 27) + 1, orientation: 1 }
    }
    if (chunk === 'VP8L') {
        if (b.length < 25 || b[20] !== 0x2f) return null
        const bits = (b[21] | (b[22] << 8) | (b[23] << 16) | (b[24] << 24)) >>> 0
        return { kind: 'webp', width: (bits & 0x3fff) + 1, height: ((bits >>> 14) & 0x3fff) + 1, orientation: 1 }
    }
    if (chunk === 'VP8 ') {
        if (b.length < 30 || b[23] !== 0x9d || b[24] !== 0x01 || b[25] !== 0x2a) return null
        return { kind: 'webp', width: (b[26] | (b[27] << 8)) & 0x3fff, height: (b[28] | (b[29] << 8)) & 0x3fff, orientation: 1 }
    }
    return null
}

/**
 * Reads `bytes`' type, size and animation from the header alone. `length` is the file's size when
 * `bytes` is only its beginning. Never throws: anything it cannot make sense of is refused.
 */
export function probe(bytes: Uint8Array, length: number = bytes.length): Probe {
    if (!(length > 0) || bytes.length === 0) return refuse('empty')
    if (length > MAX_FILE_BYTES) return refuse('big')
    let header: Header
    if (bytes.length >= 4 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) header = readJpeg(bytes)
    else if (bytes.length >= 8 && [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a].every((v, i) => bytes[i] === v)) header = readPng(bytes)
    else if (bytes.length >= 16 && ascii(bytes, 0, 4) === 'RIFF' && ascii(bytes, 8, 4) === 'WEBP') header = readWebp(bytes)
    else return refuse('type')
    if (header === null) return refuse('damaged')
    if (header === 'animated') return refuse('animated')
    const turned = header.orientation >= 5 && header.orientation <= 8
    const width = turned ? header.height : header.width
    const height = turned ? header.width : header.height
    if (!(width >= 1) || !(height >= 1)) return refuse('damaged')
    if (width > MAX_SIDE || height > MAX_SIDE || width * height > MAX_PIXELS) return refuse('pixels')
    if (cropFor(width, height) === null) return refuse('small')
    return { ok: true, kind: header.kind, width, height, orientation: header.orientation }
}

/** The centre of an upright `width` by `height` picture cut to two by three, and its size: `WIDTH` wide or its own where smaller. Null under `MIN_SIDE`. */
export function cropFor(width: number, height: number): Crop | null {
    if (!(width >= 1) || !(height >= 1) || !Number.isFinite(width) || !Number.isFinite(height)) return null
    const wide = width * 3 > height * 2
    const cutWidth = wide ? Math.floor((height * 2) / 3) : width
    const cutHeight = wide ? height : Math.floor((width * 3) / 2)
    if (cutWidth < MIN_SIDE || cutHeight < MIN_SIDE) return null
    const outWidth = Math.min(cutWidth, WIDTH)
    const outHeight = outWidth === cutWidth ? cutHeight : Math.floor((outWidth * 3) / 2)
    return { x: Math.floor((width - cutWidth) / 2), y: Math.floor((height - cutHeight) / 2), width: cutWidth, height: cutHeight, outWidth, outHeight }
}

/** The stored key of a video's picture: the page's `chat:message`. */
export const VIDEO = /^-?\d{1,20}:\d{1,12}$/

/** Whether `count` pictures plus `adding` new ones fit under `MAX_COUNT`. */
export const fits = (count: number, adding: number): boolean => count + adding <= MAX_COUNT

/**
 * Writes every key in `keys` with `put`, all or none: when one write fails (a full disk after the
 * second of three copies), the keys of this call that were not there before (`had`) are removed
 * with `drop` and the failure is passed on, so no blob is left that the index does not list.
 * Returns the keys written.
 */
export async function putAll(keys: readonly string[], had: ReadonlySet<string>, put: (key: string) => Promise<void>, drop: (key: string) => Promise<void>): Promise<string[]> {
    const written: string[] = []
    try {
        for (const key of keys) {
            written.push(key)
            await put(key)
        }
        return written
    } catch (e) {
        // The key being written may be half there too, so it is dropped with the finished ones.
        await Promise.all(written.filter((key) => !had.has(key)).map((key) => drop(key).catch(() => {})))
        throw e
    }
}
