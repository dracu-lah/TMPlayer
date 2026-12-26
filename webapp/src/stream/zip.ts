// A ZIP's directory, read from its tail, to find a stored (uncompressed) video inside it, so the
// video plays straight out of the archive, split into pieces or not, with seeking. A port of
// core's ZipArchive.kt (same limits, same checks); nothing here unpacks: a compressed entry is
// named as such and left alone. Pure, no imports, so a Node test can run it.
//
// Outside data: nothing here throws and nothing trusts a size. A bad archive answers null or an
// empty list. The tail read is bounded by the largest comment ZIP allows, the directory by
// MAX_DIRECTORY and MAX_ENTRIES.

/** Bytes of an archive read by range: a whole file, or its pieces joined. Answers fewer bytes only at the end, null when they cannot be had. */
export interface ZipSource {
    readonly size: number
    read(offset: number, length: number): Promise<Uint8Array | null>
}

export interface ZipEntry {
    name: string
    /** 0 is STORE (the bytes as they are); 8 is deflate, and so on: anything else cannot stream. */
    method: number
    compressedSize: number
    uncompressedSize: number
    /** Where the entry's local header starts in the joined stream. */
    headerOffset: number
    encrypted: boolean
    /** The name's length in bytes as the directory has it, to check a header found by a moved offset. */
    nameLength: number
}

/**
 * The directory read. `entries` is null when there is none to read; `broken` is one read short of what
 * it says it holds; `moved` one found away from where it says it is, its offsets corrected. `facts`
 * are counts and offsets for a report, never a name.
 */
export interface ZipDirectory {
    entries: ZipEntry[] | null
    broken: boolean
    moved: boolean
    facts: string
}

export type ZipBlocker = 'compressed' | 'encrypted'

export const MAX_ENTRIES = 20_000
export const MAX_DIRECTORY = 16 * 1024 * 1024
/** The end record and the longest comment ZIP allows: what the tail read asks for. */
export const TAIL_READ = 22 + 65_535

/** The extensions of a video (MediaText.VIDEO_EXTENSIONS). */
const VIDEO_EXTENSIONS = new Set(['mkv', 'mp4', 'm4v', 'avi', 'mov', 'webm', 'ts', 'm2ts', 'mts', 'flv', 'wmv', 'mpg', 'mpeg', '3gp', 'ogv', 'divx', 'vob', 'asf', 'rmvb', 'm2v', 'mpe', 'f4v', '3g2', 'ogm', 'rm', 'mk3d', 'tp', 'trp', 'wtv', 'mxf'])

const SIG_EOCD = 0x06054b50
const SIG_EOCD64 = 0x06064b50
const SIG_LOCATOR64 = 0x07064b50
const SIG_CENTRAL = 0x02014b50
const SIG_LOCAL = 0x04034b50
const EOCD_MIN = 22
const LOCATOR64 = 20
const EOCD64_MIN = 56
const CENTRAL_MIN = 46
const LOCAL_MIN = 30
const U32_MAX = 0xffffffff
const FOUR_GB = 0x100000000
/** How much of an entry says whether it is a video (core's ArchiveSniff.HEAD_BYTES). */
const HEAD_BYTES = 192
/** An entry without a video's name is taken for one only from this size (core's MIN_BARE_VIDEO_BYTES). */
const MIN_BARE_VIDEO_BYTES = 100 * 1024 * 1024

/** Plain archives and joined pieces of one: a local header, or an empty archive's end record, opens the stream. */
export function looksLikeZip(head: Uint8Array): boolean {
    if (head.length < 4) return false
    const sig = u32(head, 0)
    return sig === SIG_LOCAL || sig === SIG_EOCD
}

export const isStreamable = (e: ZipEntry): boolean => e.method === 0 && !e.encrypted && !e.name.endsWith('/') && e.compressedSize === e.uncompressedSize

/** The words for why a video inside cannot play, or null when it can (a directory has none). */
export function blockerOf(e: ZipEntry): ZipBlocker | null {
    if (e.name.endsWith('/')) return null
    if (e.encrypted) return 'encrypted'
    return e.method !== 0 ? 'compressed' : null
}

export function isVideoName(name: string): boolean {
    const leaf = name.slice(name.lastIndexOf('/') + 1)
    const dot = leaf.lastIndexOf('.')
    return dot >= 0 && VIDEO_EXTENSIONS.has(leaf.slice(dot + 1).toLowerCase())
}

/** The videos an archive names; samples and a Mac's "._" shadow files are none. */
export function videoCount(entries: ZipEntry[]): number {
    const real = (name: string) => {
        const leaf = name.slice(name.lastIndexOf('/') + 1)
        return !name.startsWith('__MACOSX/') && !leaf.startsWith('._') && !/(^|[^a-z])sample([^a-z]|$)/i.test(leaf.slice(0, leaf.lastIndexOf('.')))
    }
    return entries.filter((e) => isVideoName(e.name) && real(e.name)).length
}

/** The one video to play out of an archive: the largest stored entry that is a video. */
export function bestVideo(entries: ZipEntry[]): ZipEntry | null {
    let best: ZipEntry | null = null
    for (const e of entries) if (isStreamable(e) && isVideoName(e.name) && (!best || e.uncompressedSize > best.uncompressedSize)) best = e
    if (!best) return null
    // A stored video far smaller than a compressed one beside it is that one's sample or trailer (core's SAMPLE_SHARE).
    const blocked = blockedVideo(entries)
    return blocked && blocked.uncompressedSize / SAMPLE_SHARE > best.uncompressedSize ? null : best
}

/** A stored video under this share of a compressed one beside it is that one's sample. */
export const SAMPLE_SHARE = 4

/** The largest entry that would be a video but cannot stream, to say why. */
export function blockedVideo(entries: ZipEntry[]): ZipEntry | null {
    let best: ZipEntry | null = null
    for (const e of entries) if (blockerOf(e) && isVideoName(e.name) && (!best || e.uncompressedSize > best.uncompressedSize)) best = e
    return best
}

/** A read that cannot fail the caller: null for a throw as for an answer that is not there. */
async function readOrNull(source: ZipSource, offset: number, length: number): Promise<Uint8Array | null> {
    if (!Number.isSafeInteger(offset) || !Number.isSafeInteger(length) || offset < 0 || length < 0) return null
    try {
        return await source.read(offset, length)
    } catch {
        return null
    }
}

/**
 * Every entry of the archive in `source`, or null when it is not a ZIP, is cut short or its
 * directory is unreadable.
 */
export async function zipEntries(source: ZipSource): Promise<ZipEntry[] | null> {
    return (await readZip(source)).entries
}

/** [zipEntries], with what was learnt on the way. */
export async function readZip(source: ZipSource): Promise<ZipDirectory> {
    try {
        return await readDirectory(source)
    } catch {
        return { entries: null, broken: false, moved: false, facts: `not read, size ${source.size}` }
    }
}

/**
 * The one video of a directory read: [bestVideo], or with no video named at all the largest entry
 * whose first bytes are a video's. An offset found by moving the directory is a deduction, so its
 * header must agree; where it does not, nothing plays and `found` is marked broken.
 */
export async function findVideo(source: ZipSource, found: ZipDirectory): Promise<ZipEntry | null> {
    const entries = found.entries
    if (!entries) return null
    let video = bestVideo(entries)
    if (!video && !blockedVideo(entries) && !entries.some((e) => isVideoName(e.name))) video = await unnamedVideo(source, entries)
    if (video && found.moved && !(await headerAgrees(source, video))) {
        found.broken = true
        found.facts += ', header check failed'
        return null
    }
    return video
}

async function unnamedVideo(source: ZipSource, entries: ZipEntry[]): Promise<ZipEntry | null> {
    let largest: ZipEntry | null = null
    for (const e of entries) if (isStreamable(e) && e.uncompressedSize >= MIN_BARE_VIDEO_BYTES && (!largest || e.uncompressedSize > largest.uncompressedSize)) largest = e
    if (!largest) return null
    const start = await dataOffset(source, largest)
    if (start === null) return null
    const head = await readOrNull(source, start, HEAD_BYTES)
    return head && looksLikeVideo(head) ? largest : null
}

async function headerAgrees(source: ZipSource, entry: ZipEntry): Promise<boolean> {
    const header = await readOrNull(source, entry.headerOffset, LOCAL_MIN)
    if (!header || header.length < LOCAL_MIN || u32(header, 0) !== SIG_LOCAL || u16(header, 26) !== entry.nameLength) return false
    return entry.headerOffset + LOCAL_MIN + u16(header, 26) + u16(header, 28) + entry.uncompressedSize <= source.size
}

async function readDirectory(source: ZipSource): Promise<ZipDirectory> {
    const total = source.size
    const failed = (why: string): ZipDirectory => ({ entries: null, broken: false, moved: false, facts: `${why}, size ${total}` })
    if (!Number.isSafeInteger(total) || total < EOCD_MIN) return failed('too short')
    const tailLength = Math.min(total, TAIL_READ)
    const tailStart = total - tailLength
    const tail = await readOrNull(source, tailStart, tailLength)
    if (!tail || tail.length < EOCD_MIN) return failed('tail not read')

    const at = findEocd(tail)
    if (at === null) return failed('no end record')
    let entryCount = u16(tail, at + 10)
    let directorySize = u32(tail, at + 12)
    let directoryOffset = u32(tail, at + 16)
    let directoryDisk = u16(tail, at + 6)
    // Where the record that ends the directory really is: the directory lies right before it.
    let directoryEnd = tailStart + at

    const needsZip64 = entryCount === 0xffff || directorySize === U32_MAX || directoryOffset === U32_MAX || directoryDisk === 0xffff
    if (needsZip64) {
        // The ZIP64 locator sits right before the end record, and points at the ZIP64 end record.
        const locator = tailStart + at - LOCATOR64
        if (locator < 0) return failed('no zip64 locator')
        const loc = await readOrNull(source, locator, LOCATOR64)
        if (!loc || loc.length < LOCATOR64 || u32(loc, 0) !== SIG_LOCATOR64) return failed('no zip64 locator')
        // Raw pieces joined into one stream say disk 0 throughout; a real multi-disk archive is not read.
        if (u32(loc, 4) !== 0) return failed('several disks')
        const isRecord = (r: Uint8Array | null): r is Uint8Array => !!r && r.length >= EOCD64_MIN && u32(r, 0) === SIG_EOCD64
        let recordAt = u64(loc, 8)
        let record = recordAt >= 0 && recordAt < total ? await readOrNull(source, recordAt, EOCD64_MIN) : null
        if (!isRecord(record) && locator >= EOCD64_MIN) {
            // Moved with everything else: it ends where the locator starts.
            recordAt = locator - EOCD64_MIN
            record = await readOrNull(source, recordAt, EOCD64_MIN)
        }
        if (!isRecord(record)) return failed('no zip64 end record')
        directoryEnd = recordAt
        directoryDisk = u32(record, 20)
        entryCount = u64(record, 32)
        directorySize = u64(record, 40)
        directoryOffset = u64(record, 48)
    }
    if (entryCount < 0 || directorySize < 0 || directoryOffset < 0) return failed('bad directory numbers')
    if (entryCount > MAX_ENTRIES || directorySize > MAX_DIRECTORY) return failed(`too large: entries ${entryCount}, directory ${directorySize} bytes`)
    const zip64 = needsZip64 ? 'yes' : 'no'
    if (entryCount === 0) return { entries: [], broken: false, moved: false, facts: `entries 0 of 0, size ${total}, zip64 ${zip64}` }
    if (directoryDisk !== 0) return failed('several disks')

    const directoryFrom = async (start: number): Promise<Uint8Array | null> => {
        if (start < 0 || start >= total || start + directorySize > total) return null
        const bytes = await readOrNull(source, start, directorySize)
        return bytes && bytes.length >= directorySize ? bytes : null
    }
    const startsAsDirectory = (b: Uint8Array | null) => !!b && b.length >= CENTRAL_MIN && u32(b, 0) === SIG_CENTRAL
    let directory = await directoryFrom(directoryOffset)
    let delta = 0
    if (!startsAsDirectory(directory)) {
        const real = directoryEnd - directorySize
        if (real >= 0 && real !== directoryOffset) {
            const there = await directoryFrom(real)
            if (startsAsDirectory(there)) {
                directory = there
                delta = real - directoryOffset
            }
        }
    }
    if (!directory) return failed(`directory not where stated, zip64 ${zip64}`)
    const wrapped = !needsZip64 && delta > 0 && delta % FOUR_GB === 0
    let previous = 0
    let wraps = 0

    const text = new TextDecoder('utf-8')
    const found: ZipEntry[] = []
    let cursor = 0
    while (cursor + CENTRAL_MIN <= directory.length && found.length < entryCount) {
        if (u32(directory, cursor) !== SIG_CENTRAL) break
        const flags = u16(directory, cursor + 8)
        const method = u16(directory, cursor + 10)
        let compressed = u32(directory, cursor + 20)
        let uncompressed = u32(directory, cursor + 24)
        const nameLength = u16(directory, cursor + 28)
        const extraLength = u16(directory, cursor + 30)
        const commentLength = u16(directory, cursor + 32)
        let offset = u32(directory, cursor + 42)
        let disk = u16(directory, cursor + 34)
        const next = cursor + CENTRAL_MIN + nameLength + extraLength + commentLength
        if (next > directory.length) break
        const nameStart = cursor + CENTRAL_MIN
        const name = text.decode(directory.subarray(nameStart, nameStart + nameLength))

        // The ZIP64 extra holds, in this order, only the fields the base record set to all ones.
        let extra = nameStart + nameLength
        const extraEnd = extra + extraLength
        while (extra + 4 <= extraEnd) {
            const id = u16(directory, extra)
            const length = u16(directory, extra + 2)
            const body = extra + 4
            if (body + length > extraEnd) break
            if (id === 0x0001) {
                let p = body
                const next64 = (): number => {
                    if (p + 8 > body + length) return -1
                    const v = u64(directory, p)
                    p += 8
                    return v
                }
                if (uncompressed === U32_MAX) uncompressed = next64()
                if (compressed === U32_MAX) compressed = next64()
                if (offset === U32_MAX) offset = next64()
                if (disk === 0xffff && p + 4 <= body + length) disk = u32(directory, p)
            }
            extra = body + length
        }
        let headerAt = offset
        if (headerAt >= 0) {
            if (wrapped) {
                // Offsets cut to 32 bits: they run upwards, so each step back is one more 4 GB.
                if (headerAt < previous) wraps += FOUR_GB
                previous = headerAt
                headerAt += wraps
            } else headerAt += delta
        }
        // An entry on another disk (a real multi-disk archive) is left out: its offset is not in this stream.
        if (compressed >= 0 && uncompressed >= 0 && offset >= 0 && headerAt >= 0 && headerAt < total && disk === 0) {
            found.push({ name, method, compressedSize: compressed, uncompressedSize: uncompressed, headerOffset: headerAt, encrypted: (flags & 1) !== 0, nameLength })
        }
        cursor = next
    }
    const moved = delta !== 0
    const files = found.filter((e) => !e.name.endsWith('/'))
    const count = (which: (e: ZipEntry) => boolean) => files.filter(which).length
    const facts = `entries ${found.length} of ${entryCount}, stored ${count((e) => e.method === 0)}, packed ${count((e) => e.method !== 0)}, ` +
        `locked ${count((e) => e.encrypted)}, video names ${count((e) => isVideoName(e.name))}, archives inside ${count((e) => /\.(zip|rar|7z|r\d\d|z\d\d|\d{3})$/i.test(e.name))}, ` +
        (moved ? `directory moved by ${delta}${wrapped ? ' (offsets wrapped)' : ''}` : 'directory in place') + `, zip64 ${zip64}, size ${total}`
    return { entries: found, broken: found.length < entryCount, moved, facts }
}

/**
 * Where the bytes of `entry` begin in the joined stream, read from its local header (whose name
 * and extra field lengths can differ from the directory's), or null when the header is missing,
 * wrong or would put the bytes outside the archive.
 */
export async function dataOffset(source: ZipSource, entry: ZipEntry): Promise<number | null> {
    if (!isStreamable(entry)) return null
    const header = await readOrNull(source, entry.headerOffset, LOCAL_MIN)
    if (!header || header.length < LOCAL_MIN || u32(header, 0) !== SIG_LOCAL) return null
    const start = entry.headerOffset + LOCAL_MIN + u16(header, 26) + u16(header, 28)
    if (!Number.isSafeInteger(start) || start < 0 || start + entry.uncompressedSize > source.size) return null
    return start
}

/**
 * Whether the tail of `source` is readable and holds no ZIP end record: a set of raw pieces whose last
 * pieces are not in hand yet (core's ZipVerdict EndMissing). False when the tail cannot be read at all.
 */
export async function endIsMissing(source: ZipSource): Promise<boolean> {
    const total = source.size
    if (!Number.isSafeInteger(total) || total < EOCD_MIN) return false
    const tail = await readOrNull(source, total - Math.min(total, TAIL_READ), Math.min(total, TAIL_READ))
    if (!tail || tail.length < EOCD_MIN) return false
    return findEocd(tail) === null
}

/** The end record's place in the tail: the last one whose comment ends exactly at the end of the file. */
function findEocd(tail: Uint8Array): number | null {
    for (let at = tail.length - EOCD_MIN; at >= 0; at--) {
        if (tail[at] === 0x50 && u32(tail, at) === SIG_EOCD) {
            const comment = u16(tail, at + 20)
            // Bytes that only look like an end record do not end where the file does.
            if (at + EOCD_MIN + comment === tail.length) return at
        }
    }
    return null
}

/**
 * Whether `head` (a file's first bytes, 192 of them) is a video container itself: Matroska or WebM
 * (EBML), MP4 or MOV (`ftyp` at 4), MPEG-TS (0x47 at 0 and again at 188). Core's ArchiveSniff.videoHead.
 */
export function looksLikeVideo(head: Uint8Array): boolean {
    if (head.length >= 4 && head[0] === 0x1a && head[1] === 0x45 && head[2] === 0xdf && head[3] === 0xa3) return true
    if (head.length >= 8 && head[4] === 0x66 && head[5] === 0x74 && head[6] === 0x79 && head[7] === 0x70) return true
    return head.length > 188 && head[0] === 0x47 && head[188] === 0x47
}

const u16 = (b: Uint8Array, at: number): number => b[at] | (b[at + 1] << 8)
const u32 = (b: Uint8Array, at: number): number => (u16(b, at) | (u16(b, at + 2) << 16)) >>> 0

/** A 64-bit field, or -1 when it does not fit a safe integer (an archive that large is not one to trust). */
function u64(b: Uint8Array, at: number): number {
    const high = u32(b, at + 4)
    if (high >= 0x200000) return -1
    return u32(b, at) + high * 0x100000000
}
