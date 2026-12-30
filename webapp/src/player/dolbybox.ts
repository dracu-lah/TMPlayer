// What the repack's init segment (ftyp, moov) is given that mediabunny does not write: the Dolby
// Vision record under a `dvh1` or `dvhe` name, and a `colr` box that does not contradict an HLG
// stream. Pure byte work; anything unexpected gives the input back as it was.
import type { DolbyVision } from './dolbyvision.ts'

/** How long the video waits for the file's Dolby Vision record before going on without it. */
export const RECORD_WAIT_MS = 3000

/** A sample entry's fixed fields, between its header and its child boxes. */
const VIDEO_ENTRY = 78
const HEVC_ENTRIES = ['hvc1', 'hev1', 'dvh1', 'dvhe']

/**
 * The names to try on the Source Buffer for a file with this record, the browser's yes first; empty
 * when Dolby Vision is not tried. Only profiles 5 and 8 with one layer: 7 plays its base as plain
 * HEVC, 10 is AV1. An LG TV can say no to a name it takes, so it is tried there unasked. Never on a
 * Samsung TV, which has no Dolby Vision.
 */
export function dolbyNames(dv: DolbyVision | null, supported: (mime: string) => boolean, userAgent: string): string[] {
    if (!dv?.raw || dv.enhancement || (dv.profile !== 5 && dv.profile !== 8) || /Tizen/.test(userAgent)) return []
    const names = ['dvh1', 'dvhe'].map((n) => n + dv.codec.slice(4))
    const taken = names.filter((name) => {
        try {
            return supported(`video/mp4; codecs="${name}"`)
        } catch {
            return false
        }
    })
    return taken.length ? taken : /Web0S|webOS/.test(userAgent) ? names : []
}

interface Box {
    at: number
    size: number
    type: string
}

const u32 = (b: Uint8Array, at: number) => b[at] * 0x1000000 + ((b[at + 1] << 16) | (b[at + 2] << 8) | b[at + 3])
const fourcc = (b: Uint8Array, at: number) => String.fromCharCode(b[at], b[at + 1], b[at + 2], b[at + 3])

/** The whole boxes from `from` to `to`; a 64 bit or broken size ends the walk. */
function boxes(b: Uint8Array, from: number, to: number): Box[] {
    const out: Box[] = []
    let at = from
    while (at + 8 <= to) {
        const size = u32(b, at)
        if (size < 8 || at + size > to) break
        out.push({ at, size, type: fourcc(b, at + 4) })
        at += size
    }
    return out
}

/** The boxes from `moov` down to the first HEVC sample entry, outermost first; null when there is none. */
function entryPath(b: Uint8Array): Box[] | null {
    const walk = (within: Box[], types: string[], path: Box[]): Box[] | null => {
        const [type, ...rest] = types
        for (const box of within) {
            if (box.type !== type) continue
            const all = [...path, box]
            if (rest.length) {
                const found = walk(boxes(b, box.at + 8, box.at + box.size), rest, all)
                if (found) return found
                continue
            }
            // `stsd`: version, flags and the entry count, then the entries.
            const entry = boxes(b, box.at + 16, box.at + box.size).find((e) => HEVC_ENTRIES.includes(e.type) && e.size >= 8 + VIDEO_ENTRY)
            if (entry) return [...all, entry]
        }
        return null
    }
    return walk(boxes(b, 0, b.length), ['moov', 'trak', 'mdia', 'minf', 'stbl', 'stsd'], [])
}

const children = (b: Uint8Array, entry: Box) => boxes(b, entry.at + 8 + VIDEO_ENTRY, entry.at + entry.size)

/** `data` with `[from, to)` replaced by `put`, and every box of `path` resized by the difference. */
function splice(data: Uint8Array, path: Box[], from: number, to: number, put: Uint8Array): Uint8Array {
    const grow = put.length - (to - from)
    const out = new Uint8Array(data.length + grow)
    out.set(data.subarray(0, from))
    out.set(put, from)
    out.set(data.subarray(to), from + put.length)
    const view = new DataView(out.buffer)
    for (const box of path) view.setUint32(box.at, box.size + grow)
    return out
}

/**
 * The init segment with its HEVC entry named as `name` says (`dvh1` or `dvhe`) and the record after
 * its other boxes, `dvcC` to profile 7, `dvvC` from 8. The input itself when there is no such entry,
 * no record, or a record already in.
 */
export function addDolby(data: Uint8Array, name: string, dv: DolbyVision): Uint8Array {
    const as = name.slice(0, 4)
    if (!dv.raw || (as !== 'dvh1' && as !== 'dvhe')) return data
    const path = entryPath(data)
    const entry = path?.[path.length - 1]
    if (!path || !entry || children(data, entry).some((c) => c.type === 'dvcC' || c.type === 'dvvC')) return data
    const box = new Uint8Array(8 + dv.raw.length)
    new DataView(box.buffer).setUint32(0, box.length)
    const type = dv.profile > 7 ? 'dvvC' : 'dvcC'
    for (let i = 0; i < 4; i++) box[4 + i] = type.charCodeAt(i)
    box.set(dv.raw, 8)
    const out = splice(data, path, entry.at + entry.size, entry.at + entry.size, box)
    for (let i = 0; i < 4; i++) out[entry.at + 4 + i] = as.charCodeAt(i)
    return out
}

/** The `colr` box of an HEVC entry that says BT.2020 with a transfer the writer did not know (2). */
function unknownTransfer(data: Uint8Array): { path: Box[]; colr: Box } | null {
    const path = entryPath(data)
    const entry = path?.[path.length - 1]
    if (!path || !entry) return null
    const colr = children(data, entry).find((c) => c.type === 'colr' && c.size >= 19)
    if (!colr || fourcc(data, colr.at + 8) !== 'nclx') return null
    const primaries = (data[colr.at + 12] << 8) | data[colr.at + 13]
    const transfer = (data[colr.at + 14] << 8) | data[colr.at + 15]
    return primaries === 9 && transfer === 2 ? { path, colr } : null
}

/** Whether the `colr` box wants [fixColr]. */
export const colrUnknown = (data: Uint8Array) => unknownTransfer(data) !== null

/**
 * An HLG stream whose header says transfer 14 comes out of the writer as "unknown". With the HLG
 * SEI (`hlg`) the box says 18; without it the box goes, and the stream's own header speaks.
 */
export function fixColr(data: Uint8Array, hlg: boolean): Uint8Array {
    const found = unknownTransfer(data)
    if (!found) return data
    const { path, colr } = found
    if (!hlg) return splice(data, path, colr.at, colr.at + colr.size, new Uint8Array(0))
    const out = data.slice()
    out[colr.at + 14] = 0
    out[colr.at + 15] = 18
    return out
}

/** The NAL units of an HEVC packet: Annex B start codes, else 4 byte lengths. */
function nals(b: Uint8Array): Uint8Array[] {
    const out: Uint8Array[] = []
    const startAt = (i: number) => b[i] === 0 && b[i + 1] === 0 && b[i + 2] === 1
    if (startAt(0) || (b[0] === 0 && startAt(1))) {
        let from = -1
        for (let i = 0; i + 3 <= b.length && out.length < 64; i++) {
            if (!startAt(i)) continue
            if (from >= 0) out.push(b.subarray(from, i))
            from = i + 3
            i += 2
        }
        if (from >= 0) out.push(b.subarray(from))
        return out
    }
    for (let at = 0; at + 4 <= b.length && out.length < 64; ) {
        const length = u32(b, at)
        if (length === 0 || at + 4 + length > b.length) break
        out.push(b.subarray(at + 4, at + 4 + length))
        at += 4 + length
    }
    return out
}

/** Whether the packet carries the SEI that asks for HLG (alternative transfer characteristics, 147, saying 18). */
export function saysHlg(packet: Uint8Array): boolean {
    for (const nal of nals(packet)) {
        // A prefix SEI (type 39), its two header bytes, then payloads of type, size, bytes.
        if (nal.length < 5 || ((nal[0] >> 1) & 0x3f) !== 39) continue
        let at = 2
        const number = () => {
            let n = 0
            while (at < nal.length && nal[at] === 255) n += nal[at++]
            return n + (nal[at++] ?? 0)
        }
        while (at + 2 < nal.length) {
            const type = number()
            const size = number()
            if (type === 147 && size >= 1) return nal[at] === 18
            at += size
        }
    }
    return false
}
