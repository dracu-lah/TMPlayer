// The file's Dolby Vision record, for the repack (dolbybox.ts) and for the note. Dolby Vision with no
// base picture of its own (profile 5, or a single layer HEVC stream whose
// compatibility id is 0): a decoder that skips Dolby's data shows purple and green. The file says so
// in its `dvcC` or `dvvC` record (an MP4 box in the sample entry, a BlockAdditionMapping in
// Matroska), or with a `dvh1` or `dvhe` sample entry and no record. Profiles 7, 8.1 and 8.4 carry a
// picture any HEVC decoder shows right. The file is outside data: nothing here throws, every read is
// bounded and every loop moves forward. MPEG-TS is not read.
import { element, uint, type El } from './chapters.ts'
import type { MediaFile } from '../stream/reader'

export interface DolbyVision {
    /** The codecs string the browser is asked whether it decodes, e.g. `dvh1.05.06`. */
    codec: string
    profile: number
    level: number
    /** Which plain picture the base layer is: 0 none, 1 HDR10, 2 SDR, 4 HLG, 6 HDR10 (profile 7). */
    compatibility: number
    /** A second layer (profile 7). */
    enhancement: boolean
    /** The record as the file has it, padded or cut to 24 bytes; null for a `dvh1` entry with none. */
    raw: Uint8Array | null
    /** The MP4 box or Matroska mapping the record came in. */
    box: 'dvcC' | 'dvvC' | null
    /** MP4 only: the sample entry's name and where its four bytes sit in the file. */
    entry: string | null
    at: number | null
}

const UNKNOWN: DolbyVision = { codec: 'dvh1.05.06', profile: 5, level: 6, compatibility: 0, enhancement: false, raw: null, box: null, entry: null, at: null }
/** The length of a DOVIDecoderConfigurationRecord. */
export const RECORD_BYTES = 24
const MAX_TRACKS_BYTES = 1024 * 1024
const MAX_STSD_BYTES = 64 * 1024
const MAX_BOXES = 64
/** A VisualSampleEntry's fixed fields, between its header and its child boxes. */
const VIDEO_ENTRY = 78

/** A DOVIDecoderConfigurationRecord, or null when it is too short to say anything. */
function record(r: Uint8Array, box: 'dvcC' | 'dvvC'): DolbyVision | null {
    if (r.length < 5) return null
    const profile = r[2] >> 1
    const level = ((r[2] & 1) << 5) | (r[3] >> 3)
    const two = (n: number) => String(n).padStart(2, '0')
    const raw = new Uint8Array(RECORD_BYTES)
    raw.set(r.subarray(0, RECORD_BYTES))
    // Profile 10 is Dolby Vision over AV1.
    return { codec: `${profile === 10 ? 'dav1' : 'dvh1'}.${two(profile)}.${two(level)}`, profile, level, compatibility: r[4] >> 4, enhancement: !!((r[3] >> 1) & 1), raw, box, entry: null, at: null }
}

/** No base picture of its own: a decoder that skips Dolby's data shows purple and green. */
export function needsNote(dv: DolbyVision): boolean {
    return dv.profile === 5 || (dv.compatibility === 0 && !dv.enhancement)
}

const fourcc = (b: Uint8Array, at: number) => String.fromCharCode(b[at], b[at + 1], b[at + 2], b[at + 3])
const u32 = (b: Uint8Array, at: number) => b[at] * 0x1000000 + ((b[at + 1] << 16) | (b[at + 2] << 8) | b[at + 3])

export async function readDolbyVision(file: MediaFile): Promise<DolbyVision | null> {
    try {
        const head = await file.read(0, Math.min(file.size, 16), { side: true })
        if (head.length < 12) return null
        if (u32(head, 0) === 0x1a45dfa3) return await matroska(file)
        return ['ftyp', 'moov', 'wide'].includes(fourcc(head, 4)) ? await mp4(file) : null
    } catch {
        return null
    }
}

// ---- MP4 -----------------------------------------------------------------------------------

interface Box {
    type: string
    data: number
    end: number
}

/** The boxes between two file offsets, by their headers alone. */
async function boxes(file: MediaFile, from: number, to: number): Promise<Box[]> {
    const out: Box[] = []
    let pos = from
    while (out.length < MAX_BOXES && pos + 8 <= to) {
        const h = await file.read(pos, Math.min(to, pos + 16), { side: true })
        if (h.length < 8) break
        let size = u32(h, 0)
        let header = 8
        if (size === 1 && h.length >= 16) {
            size = u32(h, 8) * 0x100000000 + u32(h, 12)
            header = 16
        }
        if (size < header || pos + size > to) break
        out.push({ type: fourcc(h, 4), data: pos + header, end: pos + size })
        pos += size
    }
    return out
}

async function mp4(file: MediaFile): Promise<DolbyVision | null> {
    let level = await boxes(file, 0, file.size)
    const inside = async (parents: Box[], type: string) => {
        const out: Box[] = []
        for (const p of parents) out.push(...(await boxes(file, p.data, p.end)).filter((b) => b.type === type))
        return out
    }
    level = level.filter((b) => b.type === 'moov')
    for (const type of ['trak', 'mdia', 'minf', 'stbl', 'stsd']) level = await inside(level, type)
    for (const stsd of level) {
        const length = stsd.end - stsd.data
        if (length > MAX_STSD_BYTES) continue
        const found = sampleEntry(await file.read(stsd.data, stsd.end, { side: true }))
        if (found !== undefined) return found && { ...found, at: stsd.data + found.at! }
    }
    return null
}

/** The answer of an `stsd` body's first HEVC, AV1 or Dolby Vision entry (`at` within the body); undefined when it has neither. */
function sampleEntry(b: Uint8Array): DolbyVision | null | undefined {
    // Version, flags and the entry count, then the entries.
    let pos = 8
    while (pos + 8 <= b.length) {
        const size = u32(b, pos)
        if (size < 8 || pos + size > b.length) return undefined
        const type = fourcc(b, pos + 4)
        const own = type === 'dvh1' || type === 'dvhe' || type === 'dav1'
        if (own || type === 'hvc1' || type === 'hev1' || type === 'av01') {
            const end = pos + size
            const named = (dv: DolbyVision | null) => dv && { ...dv, entry: type, at: pos + 4 }
            let child = pos + 8 + VIDEO_ENTRY
            while (child + 8 <= end) {
                const length = u32(b, child)
                if (length < 8 || child + length > end) break
                const name = fourcc(b, child + 4)
                if (name === 'dvcC' || name === 'dvvC') return named(record(b.subarray(child + 8, child + length), name))
                child += length
            }
            return own ? named(type === 'dav1' ? { ...UNKNOWN, codec: 'dav1.10.06', profile: 10 } : UNKNOWN) : null
        }
        pos += size
    }
    return undefined
}

// ---- Matroska ------------------------------------------------------------------------------

const SEGMENT = 0x18538067
const SEEK_HEAD = 0x114d9b74
const SEEK = 0x4dbb
const SEEK_ID = 0x53ab
const SEEK_POSITION = 0x53ac
const TRACKS = 0x1654ae6b
const TRACK_ENTRY = 0xae
const CODEC_ID = 0x86
const MAPPING = 0x41e4
const MAPPING_TYPE = 0x41e7
const MAPPING_DATA = 0x41ed
const CLUSTER = 0x1f43b675
const DVCC = 0x64766343
const DVVC = 0x64767643

function children(b: Uint8Array, from: number, to: number): El[] {
    const out: El[] = []
    let pos = from
    while (pos < to) {
        const e = element(b, pos, to)
        if (!e || e.size < 0 || e.end > to) break
        out.push(e)
        pos = e.end
    }
    return out
}

/** The element header at a file offset, its offsets made absolute. */
async function headerAt(file: MediaFile, pos: number): Promise<El | null> {
    if (pos < 0 || pos >= file.size) return null
    const e = element(await file.read(pos, Math.min(file.size, pos + 12), { side: true }), 0)
    return e && { id: e.id, size: e.size, data: pos + e.data, end: e.size < 0 ? -1 : pos + e.end }
}

async function matroska(file: MediaFile): Promise<DolbyVision | null> {
    const ebml = await headerAt(file, 0)
    if (!ebml || ebml.end < 0) return null
    const segment = await headerAt(file, ebml.end)
    if (!segment || segment.id !== SEGMENT) return null
    let pos = segment.data
    let pointed: number | null = null
    for (let i = 0; i < MAX_BOXES; i++) {
        const child = await headerAt(file, pos)
        if (!child || child.size < 0 || child.id === CLUSTER) break
        if (child.id === TRACKS) return tracks(file, child)
        if (child.id === SEEK_HEAD && child.size <= MAX_STSD_BYTES) {
            const b = await file.read(child.data, child.end, { side: true })
            for (const seek of children(b, 0, b.length)) {
                if (seek.id !== SEEK) continue
                const fields = children(b, seek.data, seek.end)
                const id = fields.find((f) => f.id === SEEK_ID)
                const at = fields.find((f) => f.id === SEEK_POSITION)
                if (id && at && uint(b, id) === TRACKS) pointed = segment.data + (uint(b, at) ?? 0)
            }
        }
        pos = child.end
    }
    const found = pointed === null ? null : await headerAt(file, pointed)
    return found && found.id === TRACKS ? tracks(file, found) : null
}

async function tracks(file: MediaFile, e: El): Promise<DolbyVision | null> {
    if (e.size < 0 || e.size > MAX_TRACKS_BYTES) return null
    const b = await file.read(e.data, e.end, { side: true })
    for (const entry of children(b, 0, b.length)) {
        if (entry.id !== TRACK_ENTRY) continue
        const fields = children(b, entry.data, entry.end)
        const codec = fields.find((f) => f.id === CODEC_ID)
        if (!codec || !/^V_(MPEGH\/ISO\/HEVC|AV1)/.test(new TextDecoder().decode(b.subarray(codec.data, Math.min(codec.end, codec.data + 32))))) continue
        for (const mapping of fields.filter((f) => f.id === MAPPING)) {
            const inner = children(b, mapping.data, mapping.end)
            const type = inner.find((f) => f.id === MAPPING_TYPE)
            const data = inner.find((f) => f.id === MAPPING_DATA)
            const kind = type && uint(b, type)
            if (data && (kind === DVCC || kind === DVVC)) return record(b.subarray(data.data, data.end), kind === DVCC ? 'dvcC' : 'dvvC')
        }
    }
    return null
}

// ---- the details line ----------------------------------------------------------------------

/** Whether the record was read, is not in the file, or had not arrived when the file was opened. */
export type RecordState = 'found' | 'none' | 'late'

const TEN_BIT = /^((hvc1|hev1)\.[abc]?2\.|av01\.\d\.\d+[MH]\.(10|12))/

/** The profile and what became of it, e.g. `Dolby Vision 5.0 left out (name refused)`. */
export const dolbyWords = (dv: Pick<DolbyVision, 'profile' | 'compatibility'>, how = '') => `Dolby Vision ${dv.profile}.${dv.compatibility}${how && ` ${how}`}`

/**
 * The details line's part on Dolby Vision, for MP4 and Matroska; '' when there is nothing to say. A
 * missing record is said only of 10 bit HEVC and AV1, so ordinary files stay short.
 */
export function dolbyPart(dv: DolbyVision | null, state: RecordState, vcodec: string | null, container: string, how = ''): string {
    if (!/MP4|QuickTime|Matroska/.test(container)) return ''
    if (dv) return dolbyWords(dv, how)
    if (!TEN_BIT.test(vcodec ?? '')) return ''
    return `Dolby Vision: ${state === 'late' ? 'record came late' : 'no record in the file'}`
}

// ---- the note ------------------------------------------------------------------------------

/**
 * Whether the picture on screen comes from a Dolby Vision decoder. Only the element playing the file
 * itself can: every other engine hands the decoder plain HEVC. There the browser says whether it has
 * one. An LG TV may say no and still show it, so nothing is claimed on webOS, save for AV1 (`dav1`),
 * which no LG TV of these is known to decode as Dolby Vision.
 */
export function decodesDolbyVision(dv: Pick<DolbyVision, 'codec'>, engine: string, canPlayType: (mime: string) => string, userAgent: string): boolean {
    if (engine !== 'native') return false
    return (/Web0S|webOS/.test(userAgent) && !dv.codec.startsWith('dav1')) || canPlayType(`video/mp4; codecs="${dv.codec}"`) !== ''
}

/** True once for each video that needs the note; `shown` is the videos already told. */
export function dolbyNoteDue(shown: Set<string>, video: string, dv: DolbyVision | null, decoded: boolean): boolean {
    if (!dv || !needsNote(dv) || decoded || shown.has(video)) return false
    shown.add(video)
    return true
}
