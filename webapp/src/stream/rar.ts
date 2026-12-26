// A RAR's block headers (version 4 and 5), read from the start to find a stored (uncompressed,
// unlocked) video inside, so it plays straight out of the archive like one kept in a ZIP. A port of
// core's RarArchive.kt (same limits, same checks), written from the published format description,
// reading headers only: no code of UnRAR or any RAR library is used, and nothing here unpacks. A
// compressed or locked entry is named as such and left alone, and a stored video cut over a set's
// volumes is followed through them (followVolumes). Pure, nothing imported beyond zip.ts, so a Node test can run it.
//
// Outside data: nothing here throws and nothing trusts a size. A bad archive answers null.

import { isVideoName, type ZipEntry, type ZipSource } from './zip.ts'

/** More blocks than this (every file, comment and recovery record counts) is named, not opened. */
export const MAX_BLOCKS = 200
/** The largest header read: RAR 5.0 allows 2 MB, RAR 4 64 KB. A bigger claim is not a header. */
export const MAX_HEADER = 1024 * 1024

const SIG4 = [0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x00]
const SIG5 = [0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x01, 0x00]

/** An entry of a RAR: a ZipEntry whose bytes begin at `dataStart`, and which may come from the volume before or carry on in the next. */
export interface RarEntry extends ZipEntry {
    dataStart: number
    split: boolean
    splitBefore: boolean
    splitAfter: boolean
}

/** What a walk found: the entries, or why there are none. */
export type RarWalk =
    | { kind: 'entries'; entries: RarEntry[]; volume?: number }
    | { kind: 'huge' }
    | { kind: 'locked' }
    | { kind: 'unreadable' }

/** Which RAR the first bytes of a stream are: 4 (also 1.5 to 3.x), 5, or 0 for not a RAR. */
export function rarVersion(head: Uint8Array): 0 | 4 | 5 {
    const starts = (sig: number[]) => head.length >= sig.length && sig.every((b, i) => head[i] === b)
    if (starts(SIG5)) return 5
    if (starts(SIG4)) return 4
    return 0
}

export const looksLikeRar = (head: Uint8Array): boolean => rarVersion(head) !== 0

const u16 = (b: Uint8Array, at: number) => b[at] | (b[at + 1] << 8)
const u32 = (b: Uint8Array, at: number) => (u16(b, at) | (u16(b, at + 2) << 16)) >>> 0

async function readOrNull(source: ZipSource, offset: number, length: number): Promise<Uint8Array | null> {
    if (!Number.isSafeInteger(offset) || !Number.isSafeInteger(length) || offset < 0 || length < 0) return null
    try {
        return await source.read(offset, length)
    } catch {
        return null
    }
}

/** RAR 5's variable length number: seven bits a byte, low group first, the top bit says more follow. */
function vint(bytes: Uint8Array, at: number): { value: number; length: number } | null {
    let value = 0
    let factor = 1
    for (let i = 0; i < 8 && at + i < bytes.length; i++) {
        const b = bytes[at + i]
        value += (b & 0x7f) * factor
        if ((b & 0x80) === 0) return Number.isSafeInteger(value) ? { value, length: i + 1 } : null
        factor *= 128
    }
    return null
}

/** Which volume of its set a RAR5 file's first bytes say it is, counted from 1, or null (core's RarArchive.volumeNumber). */
export function rarVolumeNumber(head: Uint8Array): number | null {
    if (rarVersion(head) !== 5) return null
    // Past the signature and the checksum: the header's size, its type, flags, the optional sizes, the archive's flags.
    let at = SIG5.length + 4
    const next = (): number | null => {
        const v = vint(head, at)
        if (!v) return null
        at += v.length
        return v.value
    }
    if (next() === null || next() !== T5_MAIN) return null
    const flags = next()
    if (flags === null) return null
    if ((flags & H5_EXTRA) !== 0 && next() === null) return null
    if ((flags & H5_DATA) !== 0 && next() === null) return null
    const archive = next()
    if (archive === null || (archive & MAIN5_VOLUME) === 0) return null
    if ((archive & MAIN5_VOLUME_NUMBER) === 0) return 1
    const number = next()
    return number !== null && number >= 1 && number < MAX_VOLUMES ? number + 1 : null
}

/** The entries of the archive in `source`, or why there are none. Never throws. */
export async function rarWalk(source: ZipSource): Promise<RarWalk> {
    try {
        const head = await readOrNull(source, 0, SIG5.length)
        if (!head) return { kind: 'unreadable' }
        const version = rarVersion(head)
        if (version === 5) return await walk5(source, SIG5.length)
        if (version === 4) return await walk4(source, SIG4.length)
        return { kind: 'unreadable' }
    } catch {
        return { kind: 'unreadable' }
    }
}

const UNREADABLE: RarWalk = { kind: 'unreadable' }

// ---- RAR 1.5 to 4.x -----------------------------------------------------------------------

const HEAD4_BASE = 7
const T4_MAIN = 0x73
const T4_FILE = 0x74
const T4_END = 0x7b
const F4_LONG = 0x8000
const F4_MAIN_PASSWORD = 0x0080
const F4_SPLIT_BEFORE = 0x01
const F4_SPLIT_AFTER = 0x02
const F4_PASSWORD = 0x04
const F4_DIRECTORY = 0xe0
const F4_LARGE = 0x100
const F4_UNICODE = 0x200
const M4_STORE = 0x30

async function walk4(source: ZipSource, start: number): Promise<RarWalk> {
    const total = source.size
    let pos = start
    const found: RarEntry[] = []
    let blocks = 0
    while (pos + HEAD4_BASE <= total) {
        if (blocks++ >= MAX_BLOCKS) return { kind: 'huge' }
        const base = await readOrNull(source, pos, HEAD4_BASE)
        if (!base || base.length < HEAD4_BASE) return UNREADABLE
        const type = base[2]
        const flags = u16(base, 3)
        const size = u16(base, 5)
        if (size < HEAD4_BASE || pos + size > total) return UNREADABLE
        if (type === T4_MAIN && (flags & F4_MAIN_PASSWORD) !== 0) return { kind: 'locked' }
        if (type === T4_END) return { kind: 'entries', entries: found }
        if (type === T4_FILE) {
            const header = await readOrNull(source, pos, size)
            if (!header || header.length < size || size < 32) return UNREADABLE
            let packed = u32(header, 7)
            let unpacked = u32(header, 11)
            const method = header[25]
            const nameLength = u16(header, 26)
            let at = 32
            if ((flags & F4_LARGE) !== 0) {
                if (size < 40) return UNREADABLE
                packed += u32(header, 32) * 0x1_0000_0000
                unpacked += u32(header, 36) * 0x1_0000_0000
                at = 40
            }
            if (!Number.isSafeInteger(packed) || !Number.isSafeInteger(unpacked) || at + nameLength > size) return UNREADABLE
            let nameBytes = header.subarray(at, at + nameLength)
            // A unicode name is the plain one, a zero, then an encoding of the rest: the plain one names the file.
            if ((flags & F4_UNICODE) !== 0) {
                const zero = nameBytes.indexOf(0)
                if (zero >= 0) nameBytes = nameBytes.subarray(0, zero)
            }
            const name = new TextDecoder().decode(nameBytes).replace(/\\/g, '/')
            const dataStart = pos + size
            if (dataStart + packed > total && (flags & F4_SPLIT_AFTER) === 0) return UNREADABLE
            const directory = (flags & F4_DIRECTORY) === F4_DIRECTORY
            found.push({
                name: directory && !name.endsWith('/') ? `${name}/` : name,
                method: method === M4_STORE ? 0 : Math.max(1, method - M4_STORE + 1),
                compressedSize: packed,
                uncompressedSize: unpacked,
                headerOffset: pos,
                encrypted: (flags & F4_PASSWORD) !== 0,
                nameLength,
                dataStart,
                split: (flags & (F4_SPLIT_BEFORE | F4_SPLIT_AFTER)) !== 0,
                splitBefore: (flags & F4_SPLIT_BEFORE) !== 0,
                splitAfter: (flags & F4_SPLIT_AFTER) !== 0,
            })
            pos = dataStart + packed
            continue
        }
        // Any other block with its data after it (a comment, a recovery record) carries its size too.
        let add = 0
        if ((flags & F4_LONG) !== 0) {
            const full = await readOrNull(source, pos, 11)
            if (!full || full.length < 11) return UNREADABLE
            add = u32(full, 7)
        }
        pos += size + add
    }
    return { kind: 'entries', entries: found }
}

// ---- RAR 5.0 ------------------------------------------------------------------------------

const MAIN5_VOLUME = 0x1
const MAIN5_VOLUME_NUMBER = 0x2
const T5_MAIN = 1
const T5_FILE = 2
const T5_ENCRYPTION = 4
const T5_END = 5
const H5_EXTRA = 0x1
const H5_DATA = 0x2
const H5_SPLIT_BEFORE = 0x8
const H5_SPLIT_AFTER = 0x10
const FILE5_DIRECTORY = 0x1
const FILE5_TIME = 0x2
const FILE5_CRC = 0x4
const FILE5_UNKNOWN_SIZE = 0x8
const EXTRA5_ENCRYPTION = 1

async function walk5(source: ZipSource, start: number): Promise<RarWalk> {
    const total = source.size
    let pos = start
    const found: RarEntry[] = []
    let blocks = 0
    let volume: number | undefined
    while (pos + 6 <= total) {
        if (blocks++ >= MAX_BLOCKS) return { kind: 'huge' }
        // The checksum, then the size of the rest of the header as a variable length number.
        const lead = await readOrNull(source, pos, 4 + 5)
        if (!lead || lead.length < 6) return UNREADABLE
        const sized = vint(lead, 4)
        if (!sized || sized.value <= 0 || sized.value > MAX_HEADER) return UNREADABLE
        const headerSize = sized.value
        const bodyStart = pos + 4 + sized.length
        if (bodyStart + headerSize > total) return UNREADABLE
        const body = await readOrNull(source, bodyStart, headerSize)
        if (!body || body.length < headerSize) return UNREADABLE

        let at = 0
        const next = (): number | null => {
            const v = vint(body, at)
            if (!v) return null
            at += v.length
            return v.value
        }
        const type = next()
        const flags = next()
        if (type === null || flags === null) return UNREADABLE
        const extraSize = (flags & H5_EXTRA) !== 0 ? next() : 0
        const dataSize = (flags & H5_DATA) !== 0 ? next() : 0
        if (extraSize === null || dataSize === null || extraSize < 0 || extraSize > headerSize || dataSize < 0) return UNREADABLE
        const dataStart = bodyStart + headerSize

        if (type === T5_ENCRYPTION) return { kind: 'locked' }
        if (type === T5_END) return { kind: 'entries', entries: found, volume }
        // The archive's flags, then its volume number where it says one (from the second volume on).
        if (type === T5_MAIN && ((next() ?? 0) & MAIN5_VOLUME_NUMBER) !== 0) volume = next() ?? undefined
        if (type === T5_FILE) {
            const fileFlags = next()
            const unpacked = next()
            const attributes = next()
            if (fileFlags === null || unpacked === null || attributes === null) return UNREADABLE
            if ((fileFlags & FILE5_TIME) !== 0) at += 4
            if ((fileFlags & FILE5_CRC) !== 0) at += 4
            const compression = next()
            const hostOs = next()
            const nameLength = next()
            if (compression === null || hostOs === null || nameLength === null) return UNREADABLE
            if (nameLength < 0 || at + nameLength > headerSize - extraSize) return UNREADABLE
            const name = new TextDecoder().decode(body.subarray(at, at + nameLength))
            const method = Math.floor(compression / 128) & 7
            const locked = hasEncryptionRecord(body, headerSize - extraSize, headerSize)
            const directory = (fileFlags & FILE5_DIRECTORY) !== 0
            if (dataStart + dataSize > total && (flags & H5_SPLIT_AFTER) === 0) return UNREADABLE
            found.push({
                name: directory && !name.endsWith('/') ? `${name}/` : name,
                method,
                compressedSize: dataSize,
                // An entry whose size is not known up front cannot be sliced.
                uncompressedSize: (fileFlags & FILE5_UNKNOWN_SIZE) !== 0 ? -1 : unpacked,
                headerOffset: pos,
                encrypted: locked,
                nameLength,
                dataStart,
                split: (flags & (H5_SPLIT_BEFORE | H5_SPLIT_AFTER)) !== 0,
                splitBefore: (flags & H5_SPLIT_BEFORE) !== 0,
                splitAfter: (flags & H5_SPLIT_AFTER) !== 0,
            })
        }
        pos = dataStart + dataSize
    }
    return { kind: 'entries', entries: found, volume }
}

/** Records in one extra area that are looked at; a real header holds a handful. */
const MAX_EXTRA_RECORDS = 256

/**
 * The extra area closes a file header: a file encryption record in it locks the data. Each
 * record's length is checked against the room left, every step moves forward, and only
 * MAX_EXTRA_RECORDS are looked at, so a crafted area ends the walk.
 */
function hasEncryptionRecord(body: Uint8Array, from: number, to: number): boolean {
    if (from < 0 || to > body.length) return false
    let at = from
    for (let records = 0; at < to && records < MAX_EXTRA_RECORDS; records++) {
        const size = vint(body, at)
        if (!size || size.value <= 0) return false
        const room = to - at - size.length
        if (size.value > room) return false
        const end = at + size.length + size.value
        const kind = vint(body, at + size.length)
        if (!kind) return false
        if (kind.value === EXTRA5_ENCRYPTION) return true
        if (end <= at) return false
        at = end
    }
    return false
}

/** One run of a video's bytes in the volumes joined: `length` bytes from `start`. */
export interface RarSlice {
    start: number
    length: number
}

/** Where a stored video cut over volumes plays from, or why it does not (core's RarArchive.inspectVolumes). */
export type RarVolumes =
    | { kind: 'plays'; video: RarEntry; slices: RarSlice[]; missingPart: number }
    | { kind: 'compressed' | 'encrypted' | 'unreadable' | 'volumes' }

/** More volumes than this in one set is not one to walk. */
export const MAX_VOLUMES = 999

/**
 * Follows `video` (split, found in `walks[0]`) volume to volume by its name: its part in each one
 * slice, the volumes starting at `starts` in the joined stream and `sizes` long. A volume the video
 * goes on into that is not in `walks` is `missingPart` (counted from 1), and it plays up to there.
 */
export function followVolumes(video: RarEntry, walks: RarEntry[][], starts: number[], sizes: number[]): RarVolumes {
    if (video.splitBefore) return { kind: 'volumes' }
    const slices: RarSlice[] = []
    let have = 0
    let part: RarEntry = video
    for (let index = 0; index < walks.length; index++) {
        if (index > 0) {
            const next = walks[index].find((e) => e.splitBefore && e.name === video.name)
            if (!next) return { kind: 'unreadable' }
            part = next
        }
        if (part.encrypted) return { kind: 'encrypted' }
        if (part.method !== 0) return { kind: 'compressed' }
        // Every part states the whole video's size: another size is a part of another cut of it.
        if (part.uncompressedSize !== video.uncompressedSize) return { kind: 'unreadable' }
        const length = part.compressedSize
        if (!(length >= 0) || part.dataStart < 0 || length > sizes[index] - part.dataStart || length > video.uncompressedSize - have) return { kind: 'unreadable' }
        if (length > 0) slices.push({ start: starts[index] + part.dataStart, length })
        have += length
        if (!part.splitAfter) break
    }
    if (video.uncompressedSize < 0) return { kind: 'unreadable' }
    const missingPart = part.splitAfter ? walks.length + 1 : 0
    if ((missingPart === 0 && have !== video.uncompressedSize) || have === 0) return { kind: 'unreadable' }
    return { kind: 'plays', video, slices, missingPart }
}

/** The video of `entries` when it is cut over volumes, or null: the largest video of all, so a small split sample never wins over a whole video beside it. */
export function splitVideo(entries: RarEntry[]): RarEntry | null {
    let best: RarEntry | null = null
    for (const e of entries) if (!e.name.endsWith('/') && isVideoName(e.name) && (!best || e.uncompressedSize > best.uncompressedSize)) best = e
    return best?.split ? best : null
}

/** One volume of the joined stream, read as a file of its own. */
export function volumeOf(source: ZipSource, start: number, size: number): ZipSource {
    return {
        size,
        read: async (offset, length) => (offset < 0 || offset > size ? null : source.read(start + offset, Math.min(length, size - offset))),
    }
}
