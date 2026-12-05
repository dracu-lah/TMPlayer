// Screenshots on a report (T3), the web twin of core's FeedbackShots and the inbox's shots.ts
// (workers/log-inbox): up to three pictures, each at most 2 MB, never sent as the viewer picked
// them. The browser decodes the picture and a canvas writes a new one, which drops EXIF, XMP and the
// location (the browser's own decoder, as the apps use theirs); `check` is the last lock, run on what
// was written, so a picture that still carries metadata, or is not a picture, never goes.
//
// Pure rules here (the types told from the bytes, the structure walk, the ladder of tries) so
// `node --test` can pin them; the DOM part (`prepareShot`) takes its decoder and encoder as a
// parameter and has the browser's as its default. Nothing here touches the network: sending is
// ui/feedback.ts.

export const MAX_SHOTS = 3
/** The inbox's cap for one picture, after the downscale. */
export const MAX_SHOT_BYTES = 2 * 1024 * 1024
/** The longest side after the downscale. */
export const MAX_SIDE = 1920
/** A chosen file bigger than this is not read at all. */
export const MAX_SOURCE_BYTES = 25 * 1024 * 1024
/** A chosen picture with more pixels than this is not decoded (a small file can ask for gigabytes). */
export const MAX_PIXELS = 100_000_000

export type ShotType = 'png' | 'jpeg' | 'webp'

/** One picture as it will be sent: bytes the browser wrote, never the file the viewer chose. */
export interface Shot {
    bytes: Uint8Array
    type: ShotType
}

export const mimeOf = (type: ShotType): string => `image/${type}`

export type Inspection = 'ok' | 'metadata' | 'malformed'
export type Refusal = 'not_an_image' | 'too_large' | 'has_metadata'

function ascii(b: Uint8Array, at: number, text: string): boolean {
    if (at < 0 || at + text.length > b.length) return false
    for (let i = 0; i < text.length; i++) if (b[at + i] !== text.charCodeAt(i)) return false
    return true
}

const u32be = (b: Uint8Array, at: number) => ((b[at] << 24) | (b[at + 1] << 16) | (b[at + 2] << 8) | b[at + 3]) >>> 0
const u32le = (b: Uint8Array, at: number) => ((b[at + 3] << 24) | (b[at + 2] << 16) | (b[at + 1] << 8) | b[at]) >>> 0

/** The type the bytes are (by signature), or null when they are none of PNG, JPEG and WebP. */
export function sniff(b: Uint8Array): ShotType | null {
    if (b.length >= 8 && b[0] === 0x89 && ascii(b, 1, 'PNG') && b[4] === 0x0d && b[5] === 0x0a && b[6] === 0x1a && b[7] === 0x0a) return 'png'
    if (b.length >= 4 && b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) return 'jpeg'
    if (b.length >= 12 && ascii(b, 0, 'RIFF') && ascii(b, 8, 'WEBP')) return 'webp'
    return null
}

function inspectPng(b: Uint8Array): Inspection {
    let at = 8
    let first = true
    while (at + 12 <= b.length) {
        const length = u32be(b, at)
        const type = String.fromCharCode(b[at + 4], b[at + 5], b[at + 6], b[at + 7])
        if (first && type !== 'IHDR') return 'malformed'
        first = false
        const data = at + 8
        if (length > b.length - data - 4) return 'malformed'
        if (type === 'eXIf') return 'metadata'
        if (type === 'iTXt' && ascii(b, data, 'XML:com.adobe.xmp')) return 'metadata'
        if (type === 'IEND') return 'ok'
        at = data + length + 4
    }
    return 'malformed'
}

function inspectJpeg(b: Uint8Array): Inspection {
    let at = 2
    while (at < b.length) {
        if (b[at] !== 0xff) return 'malformed'
        while (at < b.length && b[at] === 0xff) at++
        if (at >= b.length) return 'malformed'
        const marker = b[at++]
        if (marker === 0xd9) return 'ok'
        if (marker === 0x01 || (marker >= 0xd0 && marker <= 0xd8)) continue
        if (at + 2 > b.length) return 'malformed'
        const length = (b[at] << 8) | b[at + 1]
        if (length < 2 || at + length > b.length) return 'malformed'
        const data = at + 2
        if (marker === 0xe1 && (ascii(b, data, 'Exif\0') || ascii(b, data, 'http://ns.adobe.com/xap/'))) return 'metadata'
        if (marker === 0xed) return 'metadata'
        if (marker === 0xda) return 'ok'
        at += length
    }
    return 'malformed'
}

function inspectWebp(b: Uint8Array): Inspection {
    let at = 12
    let any = false
    while (at + 8 <= b.length) {
        const size = u32le(b, at + 4)
        const data = at + 8
        if (size > b.length - data) return 'malformed'
        if (ascii(b, at, 'EXIF') || ascii(b, at, 'XMP ')) return 'metadata'
        any = true
        at = data + size + (size & 1)
    }
    return any ? 'ok' : 'malformed'
}

/**
 * Walks the file's own structure, bounded by its length, for what a picture must not carry: EXIF,
 * XMP or IPTC (JPEG APP1 or APP13, PNG `eXIf` or XMP `iTXt`, WebP `EXIF` or `XMP `). The same walk
 * as the inbox's. Never throws.
 */
export function inspect(b: Uint8Array, type: ShotType): Inspection {
    try {
        return type === 'png' ? inspectPng(b) : type === 'jpeg' ? inspectJpeg(b) : inspectWebp(b)
    } catch {
        return 'malformed'
    }
}

/** The reason [b] cannot go as a screenshot, or null when it can: a PNG, JPEG or WebP, at most 2 MB, with no metadata. */
export function check(b: Uint8Array): Refusal | null {
    if (b.length > MAX_SHOT_BYTES) return 'too_large'
    const type = sniff(b)
    if (type === null) return 'not_an_image'
    const seen = inspect(b, type)
    return seen === 'ok' ? null : seen === 'metadata' ? 'has_metadata' : 'not_an_image'
}

/** The [Shot] for [b] when [check] passes. */
export function accept(b: Uint8Array): Shot | null {
    if (check(b) !== null) return null
    const type = sniff(b)
    return type === null ? null : { bytes: b, type }
}

/** One try at writing the picture: scaled so the longest side is at most [maxSide], as [format] ([quality] 0 to 1 for JPEG). */
export interface Attempt {
    maxSide: number
    format: 'png' | 'jpeg'
    quality: number
}

/**
 * The tries in order, the first whose result passes [check] wins. A screenshot is tried as PNG first
 * (lossless, so text stays sharp); a photo (a JPEG or WebP source) skips straight to JPEG, since a
 * PNG of a photo is several megabytes.
 */
export function ladder(photo: boolean): Attempt[] {
    return [
        ...(photo ? [] : [{ maxSide: MAX_SIDE, format: 'png', quality: 1 } as Attempt]),
        { maxSide: MAX_SIDE, format: 'jpeg', quality: 0.9 },
        { maxSide: MAX_SIDE, format: 'jpeg', quality: 0.8 },
        { maxSide: 1440, format: 'jpeg', quality: 0.8 },
        { maxSide: 1080, format: 'jpeg', quality: 0.7 },
        { maxSide: 720, format: 'jpeg', quality: 0.6 },
    ]
}

/** The size to draw at: scaled down (never up) so the longest side is at most [maxSide], each at least 1. */
export function scaled(width: number, height: number, maxSide: number): [number, number] {
    if (!(width > 0) || !(height > 0)) return [1, 1]
    const longest = Math.max(width, height)
    if (longest <= maxSide) return [width, height]
    const factor = maxSide / longest
    return [Math.max(1, Math.floor(width * factor)), Math.max(1, Math.floor(height * factor))]
}

/** Whether a picture of this size may be decoded at all. */
export const decodable = (width: number, height: number): boolean => width > 0 && height > 0 && width * height <= MAX_PIXELS

/**
 * The first picture [encode] writes (given each [Attempt] of [ladder] in turn, null where it
 * cannot) that [accept] takes, or null when none fits.
 */
export async function fit(photo: boolean, encode: (a: Attempt) => Promise<Uint8Array | null>): Promise<Shot | null> {
    for (const attempt of ladder(photo)) {
        let bytes: Uint8Array | null = null
        try {
            bytes = await encode(attempt)
        } catch {
            bytes = null
        }
        const shot = bytes ? accept(bytes) : null
        if (shot) return shot
    }
    return null
}

// ---- The browser's decoder and encoder --------------------------------------------------------

/** A picture the browser decoded, ready to be drawn again at any size. */
export interface Raster {
    width: number
    height: number
    /** Draws it at [width] by [height] (on white for JPEG) and writes it as [format]; null when the browser cannot. */
    write(width: number, height: number, format: 'png' | 'jpeg', quality: number): Promise<Uint8Array | null>
    close(): void
}

/** What the page decodes with; the browser's own by default, a fake in tests. */
export interface Decoder {
    decode(file: Blob): Promise<Raster | null>
}

/** createImageBitmap and a canvas: the browser decodes (turning a photo upright by its EXIF orientation) and writes the new file. */
export const browserDecoder: Decoder = {
    async decode(file) {
        if (typeof createImageBitmap !== 'function') return null
        const bitmap = await createImageBitmap(file, { imageOrientation: 'from-image' }).catch(() => null)
        if (!bitmap) return null
        return {
            width: bitmap.width,
            height: bitmap.height,
            async write(width, height, format, quality) {
                const canvas = typeof OffscreenCanvas === 'function' ? new OffscreenCanvas(width, height) : Object.assign(document.createElement('canvas'), { width, height })
                const g = canvas.getContext('2d') as CanvasRenderingContext2D | OffscreenCanvasRenderingContext2D | null
                if (!g) return null
                // JPEG has no transparency: what was clear is drawn on white, never black.
                if (format === 'jpeg') {
                    g.fillStyle = '#fff'
                    g.fillRect(0, 0, width, height)
                }
                g.drawImage(bitmap, 0, 0, width, height)
                const mime = `image/${format}`
                const blob: Blob | null =
                    canvas instanceof OffscreenCanvas
                        ? await canvas.convertToBlob({ type: mime, quality }).catch(() => null)
                        : await new Promise<Blob | null>((done) => (canvas as HTMLCanvasElement).toBlob(done, mime, quality))
                // A browser that cannot write the type answers with another (Safari has no WebP encoder): the bytes decide.
                return blob ? new Uint8Array(await blob.arrayBuffer()) : null
            },
            close: () => bitmap.close(),
        }
    },
}

/**
 * The picture [file] holds as a [Shot] that is safe to send, or null when it is not a picture, is too
 * large to read, or still does not fit after shrinking. Never throws.
 */
export async function prepareShot(file: Blob, decoder: Decoder = browserDecoder): Promise<Shot | null> {
    try {
        if (file.size === 0 || file.size > MAX_SOURCE_BYTES) return null
        const raster = await decoder.decode(file)
        if (!raster) return null
        try {
            if (!decodable(raster.width, raster.height)) return null
            // A photo (JPEG, WebP) skips the lossless try; a PNG or anything else is tried lossless first.
            const photo = file.type === 'image/jpeg' || file.type === 'image/webp'
            return await fit(photo, (a) => {
                const [w, h] = scaled(raster.width, raster.height, a.maxSide)
                return raster.write(w, h, a.format, a.quality)
            })
        } finally {
            raster.close()
        }
    } catch {
        return null
    }
}

/** Why the last pick did not add everything, said under the pictures. */
export type ShotNote = 'unreadable' | 'too_large' | 'too_many'

/**
 * [list] with [picked] added in order (a null is a file that could not be read): the same picture
 * twice is one, over [MAX_SHOTS] is refused with a note, and a picture that does not pass [check]
 * again (it came from somewhere but a decoder) is never taken.
 */
export function addShots(list: readonly Shot[], picked: readonly (Shot | null)[]): { list: Shot[]; note: ShotNote | null } {
    const out = [...list]
    let note: ShotNote | null = null
    for (const item of picked) {
        if (item === null) note = 'unreadable'
        else if (check(item.bytes) === 'too_large') note = 'too_large'
        else if (check(item.bytes) !== null) note = 'unreadable'
        else if (out.some((s) => s.type === item.type && s.bytes.length === item.bytes.length && s.bytes.every((v, i) => v === item.bytes[i]))) continue
        else if (out.length >= MAX_SHOTS) note = 'too_many'
        else out.push(item)
    }
    return { list: out, note }
}

/** Pictures kept for the page's life, by draft id: a tab that is closed loses them (a draft's words are kept, its pictures are not). */
const memory = new Map<string, Shot[]>()
export const shotMemory = {
    get: (id: string): Shot[] => memory.get(id) ?? [],
    set: (id: string, shots: Shot[]) => void (shots.length === 0 ? memory.delete(id) : memory.set(id, shots)),
    clear: () => memory.clear(),
}
