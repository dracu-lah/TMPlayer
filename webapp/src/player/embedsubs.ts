// The text subtitles inside a Matroska file, for the engines that play it without them (the repack,
// the TV's decoders, libav): mediabunny reads no subtitle tracks, so a Samsung TV showed none. The
// tracks are read from the head; a track's cues only while it is shown, from the clusters around the
// play time, through the same MediaFile whose cache holds what plays. The whole file is never read.
// Cue text follows core's WebVtt.fromMatroska (change both together). The file is outside data:
// nothing here throws past `readSubTracks` and `SubWalker.step`, and every loop moves forward.
import { element, uint, type El } from './chapters.ts'
import type { MediaFile } from '../stream/reader'

const KiB = 1024
const MiB = 1024 * KiB

const EBML = 0x1a45dfa3
const SEGMENT = 0x18538067
const SEEK_HEAD = 0x114d9b74
const SEEK = 0x4dbb
const SEEK_ID = 0x53ab
const SEEK_POSITION = 0x53ac
const INFO = 0x1549a966
const TIMECODE_SCALE = 0x2ad7b1
const DURATION = 0x4489
const TRACKS = 0x1654ae6b
const TRACK_ENTRY = 0xae
const TRACK_NUMBER = 0xd7
const TRACK_TYPE = 0x83
const CODEC_ID = 0x86
const NAME = 0x536e
const LANGUAGE = 0x22b59c
const LANGUAGE_BCP47 = 0x22b59d
const FLAG_DEFAULT = 0x88
const FLAG_FORCED = 0x55aa
const ENCODINGS = 0x6d80
const ENCODING = 0x6240
const ENCODING_SCOPE = 0x5032
const ENCODING_TYPE = 0x5033
const COMPRESSION = 0x5034
const COMP_ALGO = 0x4254
const COMP_SETTINGS = 0x4255
const CUES = 0x1c53bb6b
const CUE_POINT = 0xbb
const CUE_TIME = 0xb3
const CUE_POSITIONS = 0xb7
const CUE_CLUSTER = 0xf1
const CLUSTER = 0x1f43b675
const TIMECODE = 0xe7
const SIMPLE_BLOCK = 0xa3
const BLOCK_GROUP = 0xa0
const BLOCK = 0xa1
const BLOCK_DURATION = 0x9b
/** What ends a cluster written with no size: the next top level element. */
const TOP = new Set([CLUSTER, CUES, SEEK_HEAD, INFO, TRACKS, 0x1043a770, 0x1254c367, 0x1941a469, SEGMENT, EBML])

/** Tracks and Info, each read whole, and the Cues of a long file. */
const MAX_ELEMENT = 2 * MiB
const MAX_CUES = 8 * MiB
/** One subtitle line, stored or inflated: anything larger is not one. */
const MAX_FRAME = 64 * KiB
/** A cue with no duration in the file, as core's DEFAULT_CUE_MS. */
const DEFAULT_CUE = 4
const MAX_TRACKS = 32
/** How far the resync after a jump with no Cues looks for a cluster. */
const RESYNC_SPAN = 4 * MiB

export interface SubTrack {
    number: number
    codec: 'srt' | 'ass' | 'vtt'
    name: string
    language: string
    isDefault: boolean
    forced: boolean
    /** Header removal: put back in front of every frame. */
    stripped: Uint8Array | null
    zlib: boolean
}

export interface SubFile {
    tracks: SubTrack[]
    /** The file has picture subtitles (PGS, VobSub), which only the apps draw. */
    picture: boolean
    segmentStart: number
    segmentEnd: number
    /** Seconds of one timecode tick. */
    scale: number
    /** Seconds; 0 when the file does not say. */
    duration: number
    firstCluster: number
    cuesAt: number | null
}

export interface SubCue {
    /** Where its block sits, so a cluster walked twice adds nothing twice. */
    at: number
    track: number
    start: number
    end: number
    text: string
}

/** Small reads in order, served from one window so a cluster walk is not a read per block. */
class Window {
    private buf: Uint8Array = new Uint8Array(0)
    private from = 0
    private readonly file: MediaFile
    constructor(file: MediaFile) {
        this.file = file
    }

    /** Up to `length` bytes at `pos`; fewer at the end of the file. */
    async get(pos: number, length: number): Promise<Uint8Array> {
        const end = Math.min(this.file.size, pos + length)
        if (pos < 0 || end <= pos) return new Uint8Array(0)
        if (pos < this.from || end > this.from + this.buf.length) {
            this.buf = await this.file.read(pos, Math.min(this.file.size, Math.max(end, pos + 32 * KiB)), { side: true })
            this.from = pos
        }
        return this.buf.subarray(pos - this.from, end - this.from)
    }

    /** The element header at the file offset `pos`, its offsets made absolute. */
    async header(pos: number): Promise<El | null> {
        const e = element(await this.get(pos, 12), 0)
        return e && { id: e.id, size: e.size, data: pos + e.data, end: e.size < 0 ? -1 : pos + e.end }
    }
}

/** The elements inside `b`; stops at the first that is cut short or has no size. */
function* each(b: Uint8Array, from = 0, to = b.length): Generator<El> {
    let pos = from
    while (pos < to) {
        const e = element(b, pos, to)
        if (!e || e.size < 0 || e.end > to) return
        yield e
        pos = e.end
    }
}

const str = (b: Uint8Array, e: El) => new TextDecoder().decode(b.subarray(e.data, Math.min(e.end, e.data + 256))).replace(/\0[\s\S]*$/, '')

async function body(win: Window, e: El, max: number): Promise<Uint8Array | null> {
    if (e.size < 0 || e.size > max) return null
    const b = await win.get(e.data, e.size)
    return b.length === e.size ? b : null
}

/** The file's text subtitle tracks, or null for a file that is no Matroska or has no subtitles. */
export async function readSubTracks(file: MediaFile): Promise<SubFile | null> {
    try {
        const win = new Window(file)
        const ebml = await win.header(0)
        if (!ebml || ebml.id !== EBML || ebml.end < 0) return null
        const segment = await win.header(ebml.end)
        if (!segment || segment.id !== SEGMENT) return null
        const out: SubFile = {
            tracks: [],
            picture: false,
            segmentStart: segment.data,
            segmentEnd: segment.size < 0 ? file.size : Math.min(file.size, segment.end),
            scale: 0.001,
            duration: 0,
            firstCluster: -1,
            cuesAt: null,
        }
        const pointed = new Map<number, number>()
        let haveInfo = false
        let haveTracks = false
        const info = async (e: El) => {
            const b = await body(win, e, MAX_ELEMENT)
            if (!b) return
            let ticks = 0
            for (const f of each(b)) {
                if (f.id === TIMECODE_SCALE) out.scale = (uint(b, f) || 1_000_000) / 1e9
                else if (f.id === DURATION && (f.size === 4 || f.size === 8)) {
                    const v = new DataView(b.buffer, b.byteOffset + f.data, f.size)
                    ticks = f.size === 4 ? v.getFloat32(0) : v.getFloat64(0)
                }
            }
            out.duration = Number.isFinite(ticks) && ticks > 0 ? ticks * out.scale : 0
            haveInfo = true
        }
        const tracks = async (e: El) => {
            const b = await body(win, e, MAX_ELEMENT)
            if (!b) return
            for (const entry of each(b)) if (entry.id === TRACK_ENTRY) addTrack(out, b, entry)
            haveTracks = true
        }
        let pos = segment.data
        for (let n = 0; n < 64 && pos < out.segmentEnd; n++) {
            const e = await win.header(pos)
            if (!e) break
            if (e.id === CLUSTER) {
                out.firstCluster = pos
                break
            }
            if (e.size < 0) break
            if (e.id === INFO) await info(e)
            else if (e.id === TRACKS) await tracks(e)
            else if (e.id === CUES) out.cuesAt = pos
            else if (e.id === SEEK_HEAD) {
                const b = await body(win, e, MAX_ELEMENT)
                if (b) {
                    for (const seek of each(b)) {
                        if (seek.id !== SEEK) continue
                        let id: number | null = null
                        let at: number | null = null
                        for (const f of each(b, seek.data, seek.end)) {
                            if (f.id === SEEK_ID) id = uint(b, f)
                            else if (f.id === SEEK_POSITION) at = uint(b, f)
                        }
                        if (id !== null && at !== null) pointed.set(id, segment.data + at)
                    }
                }
            }
            pos = e.end
        }
        for (const [id, have, read] of [[INFO, haveInfo, info], [TRACKS, haveTracks, tracks]] as const) {
            const at = pointed.get(id)
            if (have || at === undefined) continue
            const e = await win.header(at)
            if (e && e.id === id) await read(e)
        }
        out.cuesAt = out.cuesAt ?? pointed.get(CUES) ?? null
        if (out.firstCluster < 0) out.firstCluster = pos
        return out.tracks.length || out.picture ? out : null
    } catch {
        return null
    }
}

function addTrack(out: SubFile, b: Uint8Array, entry: El) {
    let number = 0
    let type = 0
    let codecId = ''
    let name = ''
    let language: string | null = null
    let bcp47 = ''
    let isDefault = true
    let forced = false
    let stripped: Uint8Array | null = null
    let zlib = false
    let unreadable = false
    for (const f of each(b, entry.data, entry.end)) {
        if (f.id === TRACK_NUMBER) number = uint(b, f) ?? 0
        else if (f.id === TRACK_TYPE) type = uint(b, f) ?? 0
        else if (f.id === CODEC_ID) codecId = str(b, f)
        else if (f.id === NAME) name = str(b, f).trim()
        else if (f.id === LANGUAGE) language = str(b, f)
        else if (f.id === LANGUAGE_BCP47) bcp47 = str(b, f)
        else if (f.id === FLAG_DEFAULT) isDefault = uint(b, f) !== 0
        else if (f.id === FLAG_FORCED) forced = uint(b, f) === 1
        else if (f.id === ENCODINGS) {
            let count = 0
            for (const enc of each(b, f.data, f.end)) {
                if (enc.id !== ENCODING) continue
                if (++count > 1) unreadable = true
                let algo = 0
                let settings: Uint8Array | null = null
                let compressed = false
                for (const g of each(b, enc.data, enc.end)) {
                    // Scope 1 is the frames; anything else (the codec's private data) or encryption is not read.
                    if (g.id === ENCODING_SCOPE && uint(b, g) !== 1) unreadable = true
                    else if (g.id === ENCODING_TYPE && uint(b, g) !== 0) unreadable = true
                    else if (g.id === COMPRESSION) {
                        compressed = true
                        for (const k of each(b, g.data, g.end)) {
                            if (k.id === COMP_ALGO) algo = uint(b, k) ?? -1
                            else if (k.id === COMP_SETTINGS && k.size <= 256) settings = b.slice(k.data, k.end)
                        }
                    }
                }
                if (!compressed) unreadable = true
                else if (algo === 0) zlib = true
                else if (algo === 3) stripped = settings
                else unreadable = true
            }
        }
    }
    // Track type 0x11 is subtitles.
    if (type !== 17 || !number) return
    if (codecId === 'S_HDMV/PGS' || codecId === 'S_VOBSUB' || codecId === 'S_DVBSUB') {
        out.picture = true
        return
    }
    const codec = codecId === 'S_TEXT/UTF8' || codecId === 'S_TEXT/ASCII' ? 'srt' : /^S_(TEXT\/)?(ASS|SSA)$/.test(codecId) ? 'ass' : codecId === 'S_TEXT/WEBVTT' ? 'vtt' : null
    // zlib needs the browser's inflate (Chromium 80 and on): an older TV leaves such a track out.
    if (!codec || unreadable || (zlib && typeof DecompressionStream === 'undefined') || out.tracks.length >= MAX_TRACKS) return
    const said = bcp47 || (language ?? 'eng')
    out.tracks.push({ number, codec, name: name.slice(0, 80), language: said === 'und' || !/^[A-Za-z]{2,3}(-[A-Za-z0-9]{1,8})*$/.test(said) ? '' : said, isDefault, forced, stripped, zlib })
}

const cleanSrt = (text: string) =>
    text
        .replace(/\{\\[^}]*\}/g, '')
        .replace(/<\/?font[^>]*>/gi, '')
        .replace(/<(\/?)([biu])>/gi, (_, slash: string, tag: string) => `<${slash}${tag.toLowerCase()}>`)
        .replace(/<(?!\/?[biu]>)[^>]*>/g, '')
        .replace(/&(?![A-Za-z]+;|#[0-9]+;)/g, '&amp;')

/** One block's text as cue text; '' for an empty line or a drawing. */
export function cueText(codec: SubTrack['codec'], raw: string): string {
    let text = raw.replace(/\0+$/, '').replace(/\r\n?/g, '\n')
    if (codec === 'ass') {
        // ReadOrder, Layer, Style, Name, MarginL, MarginR, MarginV, Effect, Text.
        const parts = text.split(',')
        if (parts.length >= 9) text = parts.slice(8).join(',')
        if (/\\p[1-9]/.test(text)) return ''
        text = text.replace(/\{[^}]*\}/g, '').replace(/\\[Nn]/g, '\n').replace(/\\h/g, ' ').replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    } else if (codec === 'srt') text = cleanSrt(text)
    // A blank line would end a WebVTT cue.
    return text.split('\n').map((l) => l.trim()).filter(Boolean).join('\n')
}

async function inflate(data: Uint8Array): Promise<Uint8Array | null> {
    const stream = new DecompressionStream('deflate')
    const writer = stream.writable.getWriter()
    writer.write(data.slice()).catch(() => {})
    writer.close().catch(() => {})
    const reader = stream.readable.getReader()
    const parts: Uint8Array[] = []
    let size = 0
    for (;;) {
        const { done, value } = await reader.read()
        if (done) break
        size += value.length
        if (size > MAX_FRAME) {
            void reader.cancel()
            return null
        }
        parts.push(value)
    }
    const out = new Uint8Array(size)
    let at = 0
    for (const p of parts) (out.set(p, at), (at += p.length))
    return out
}

/** Walks the clusters one at a time, keeping every text track's blocks, reading the others' headers only. */
export class SubWalker {
    private win: Window
    /** The file offset of the next cluster to walk. */
    next: number
    private tracks: Map<number, SubTrack>
    /** Cues' cluster positions by time, once read; null before. */
    private index: { time: number; at: number }[] | null = null

    private readonly file: MediaFile
    readonly info: SubFile

    constructor(file: MediaFile, info: SubFile) {
        this.file = file
        this.info = info
        this.win = new Window(file)
        this.next = info.firstCluster
        this.tracks = new Map(info.tracks.map((t) => [t.number, t]))
    }

    /** Stands at the cluster to read from for `time` seconds: from the Cues, else by the share of the file. */
    async seek(time: number) {
        const { firstCluster, segmentEnd, duration } = this.info
        this.next = firstCluster
        if (time <= 0) return
        const index = await this.cues()
        if (index.length) {
            let lo = 0
            let hi = index.length
            while (lo < hi) {
                const mid = (lo + hi) >> 1
                if (index[mid].time <= time) lo = mid + 1
                else hi = mid
            }
            if (lo) this.next = index[lo - 1].at
            return
        }
        if (duration <= 0) return
        const guess = firstCluster + Math.floor((segmentEnd - firstCluster) * Math.min(1, time / duration)) - MiB
        if (guess > firstCluster) this.next = (await this.resync(guess)) ?? segmentEnd
    }

    private async cues(): Promise<{ time: number; at: number }[]> {
        if (this.index) return this.index
        const list: { time: number; at: number }[] = []
        const { cuesAt, segmentStart, segmentEnd, scale } = this.info
        if (cuesAt !== null) {
            const e = await this.win.header(cuesAt)
            const b = e && e.id === CUES ? await body(this.win, e, MAX_CUES) : null
            if (b) {
                for (const point of each(b)) {
                    if (point.id !== CUE_POINT) continue
                    let time: number | null = null
                    let at: number | null = null
                    for (const f of each(b, point.data, point.end)) {
                        if (f.id === CUE_TIME) time = uint(b, f)
                        else if (f.id === CUE_POSITIONS) for (const g of each(b, f.data, f.end)) if (g.id === CUE_CLUSTER) at = uint(b, g)
                    }
                    if (time !== null && at !== null && segmentStart + at < segmentEnd) list.push({ time: time * scale, at: segmentStart + at })
                }
            }
        }
        list.sort((a, b) => a.time - b.time)
        return (this.index = list)
    }

    /** The first cluster at or after `from`: its id, a readable size and a timecode near the front. */
    private async resync(from: number): Promise<number | null> {
        const end = Math.min(this.info.segmentEnd, from + RESYNC_SPAN)
        for (let pos = from; pos < end; pos += 64 * KiB) {
            const b = await this.file.read(pos, Math.min(this.file.size, pos + 64 * KiB + 3), { side: true })
            for (let i = 0; i + 3 < b.length; i++) {
                if (b[i] !== 0x1f || b[i + 1] !== 0x43 || b[i + 2] !== 0xb6 || b[i + 3] !== 0x75) continue
                const cluster = await this.win.header(pos + i)
                if (!cluster) continue
                const first = await this.win.header(cluster.data)
                if (first && (first.id === TIMECODE || first.id === 0xbf)) return pos + i
            }
        }
        return null
    }

    /**
     * The cluster at `next`: its time and its subtitle cues. null at the end of the file, or when
     * what is there cannot be read.
     */
    async step(): Promise<{ time: number; cues: SubCue[] } | null> {
        const end = this.info.segmentEnd
        try {
            let cluster: El | null = null
            for (let n = 0; n < 16 && this.next < end; n++) {
                const e = await this.win.header(this.next)
                if (e && e.id === CLUSTER) {
                    cluster = e
                    break
                }
                const skip = e && e.size >= 0 ? e.end : null
                const to = skip ?? (await this.resync(this.next + 1))
                if (to === null || to <= this.next) break
                this.next = to
            }
            if (!cluster) return this.done()
            const limit = cluster.size < 0 ? end : Math.min(end, cluster.end)
            let time = 0
            const cues: SubCue[] = []
            let pos = cluster.data
            while (pos < limit) {
                const e = await this.win.header(pos)
                if (!e || (cluster.size < 0 && TOP.has(e.id))) break
                if (e.size < 0 || e.end > limit) {
                    pos = limit
                    break
                }
                if (e.id === TIMECODE) {
                    const b = await body(this.win, e, 8)
                    if (b) time = (uint(b, { ...e, data: 0 }) ?? 0) * this.info.scale
                } else if (e.id === SIMPLE_BLOCK) {
                    await this.block(e, time, null, cues)
                } else if (e.id === BLOCK_GROUP) {
                    let block: El | null = null
                    let duration: number | null = null
                    let p = e.data
                    while (p < e.end) {
                        const f = await this.win.header(p)
                        if (!f || f.size < 0 || f.end > e.end) break
                        if (f.id === BLOCK) block = f
                        else if (f.id === BLOCK_DURATION) {
                            const b = await body(this.win, f, 8)
                            if (b) duration = (uint(b, { ...f, data: 0 }) ?? 0) * this.info.scale
                        }
                        p = f.end
                    }
                    if (block) await this.block(block, time, duration, cues)
                }
                pos = e.end
            }
            // Where an unknown size cluster stopped is where the next element starts.
            this.next = cluster.size < 0 ? Math.max(pos, cluster.data + 1) : cluster.end
            return { time, cues }
        } catch (e) {
            // A read dropped by a seek (or the file closed) is tried again by the caller, at the same place.
            if ((e as Error)?.name === 'AbortError') throw e
            return this.done()
        }
    }

    private done(): null {
        this.next = this.info.segmentEnd
        return null
    }

    private async block(e: El, clusterTime: number, duration: number | null, cues: SubCue[]) {
        const h = await this.win.get(e.data, 12)
        if (!h[0]) return
        const n = Math.clz32(h[0]) - 23
        if (n > 4 || h.length < n + 3) return
        let number = h[0] & (0xff >> n)
        for (let i = 1; i < n; i++) number = number * 256 + h[i]
        const track = this.tracks.get(number)
        // Laced subtitle blocks (none of the muxers writes them) are passed over.
        if (!track || h[n + 2] & 0x06) return
        const offset = (((h[n] << 8) | h[n + 1]) << 16) >> 16
        const size = e.size - n - 3
        if (size <= 0 || size > MAX_FRAME) return
        let data = await this.win.get(e.data + n + 3, size)
        if (data.length !== size) return
        if (track.zlib) {
            const out = await inflate(data).catch(() => null)
            if (!out) return
            data = out
        }
        if (track.stripped) {
            const whole = new Uint8Array(track.stripped.length + data.length)
            whole.set(track.stripped)
            whole.set(data, track.stripped.length)
            data = whole
        }
        const text = cueText(track.codec, new TextDecoder().decode(data))
        const start = Math.max(0, clusterTime + offset * this.info.scale)
        if (text) cues.push({ at: e.data, track: number, start, end: start + (duration && duration > 0 ? duration : DEFAULT_CUE), text })
    }
}

/**
 * The track shown without being asked, as the app with no language set shows the file's own choice:
 * the first marked default (not forced), else the forced one of the sound's language. -1 for none.
 */
export function ownChoice(tracks: Pick<SubTrack, 'isDefault' | 'forced' | 'language'>[], audio: string): number {
    const plain = tracks.findIndex((t) => t.isDefault && !t.forced)
    if (plain >= 0) return plain
    const base = (l: string) => l.toLowerCase().split('-')[0].slice(0, 2)
    return tracks.findIndex((t) => t.forced && !!audio && !!t.language && base(t.language) === base(audio))
}

/** Seconds read ahead of the clock. */
const AHEAD = 30
/** Seconds read before the clock after a jump, for the line already on screen. */
const BACK = 10
/** How far past the playing cluster the walk may go: inside what the player reads ahead anyway. */
export const AHEAD_BYTES = 6 * MiB

/** What has been walked, and whether the next cluster is wanted yet. */
export class SubReader {
    private from = 0
    private until = 0
    private started = false
    private ended = false
    private passed: { time: number; at: number }[] = []
    private seen = new Set<number>()

    readonly walker: SubWalker
    constructor(walker: SubWalker) {
        this.walker = walker
    }

    /**
     * Reads one cluster if the clock `time` calls for it; its new cues, or null when nothing is to be read now.
     * While the player waits for bytes (`starved`) nothing past the clock is asked for: up to it, what
     * the walk wants is what the player is fetching anyway, so a slow line still gets its lines.
     */
    async more(time: number, starved = false): Promise<SubCue[] | null> {
        const w = this.walker
        const wanted = Math.max(0, time - BACK)
        // A jump, back or far on: stand there anew.
        if (!this.started || wanted < this.from - 0.5 || (!this.ended && time > this.until + AHEAD)) {
            await w.seek(wanted)
            this.started = true
            this.ended = false
            this.passed = []
            this.from = this.until = wanted
        }
        if (this.ended || this.until > time + (starved ? 0 : AHEAD)) return null
        while (this.passed.length > 1 && this.passed[1].time <= time) this.passed.shift()
        if (this.passed.length && this.passed[0].time <= time && w.next - this.passed[0].at > AHEAD_BYTES) return null
        const at = w.next
        const step = await w.step()
        if (!step) {
            this.ended = true
            return null
        }
        this.passed.push({ time: step.time, at })
        this.until = Math.max(this.until, step.time)
        return step.cues.filter((c) => !this.seen.has(c.at) && !!this.seen.add(c.at))
    }
}

export interface Embedded {
    readonly picture: boolean
    /** Takes the tracks away; the label of the one showing, null when none was. */
    destroy(): string | null
}

export interface AttachOptions {
    /** The sound's language, for a forced track. */
    audio: string
    /** The label showing before the same video was opened again (null: none); undefined on the first opening. */
    kept: string | null | undefined
    /** Whether the file's own default may be shown: nothing remembered for this video says otherwise. */
    mayShow: () => Promise<boolean>
    delay: () => number
    /** The track to open with (core's TrackRules), -1 for none; absent, the file's own choice. */
    choose?: (tracks: SubTrack[]) => Promise<number>
    /** Places and delays the cues just added. */
    place: () => void
}

/**
 * The file's text tracks as `<track>` elements of `video`, off until picked, so the Subtitles sheet,
 * the look, the delay and the cue layer treat them like a file laid over the picture. Nothing past
 * the head is read while none is showing.
 */
export async function embedSubtitles(file: MediaFile, video: HTMLVideoElement, alive: () => boolean, o: AttachOptions): Promise<Embedded | null> {
    const info = await readSubTracks(file)
    if (!info || !alive()) return null
    // Each element loads an empty WebVTT file: with no address Chromium takes the track for failed and drops its cues.
    const empty = URL.createObjectURL(new Blob(['WEBVTT\n\n'], { type: 'text/vtt' }))
    const made = info.tracks.map((t, i) => {
        const el = document.createElement('track')
        el.kind = 'subtitles'
        el.label = t.name || t.language.toUpperCase() || `${i + 1}`
        if (t.language) el.srclang = t.language
        el.src = empty
        video.append(el)
        el.track.mode = 'disabled'
        return { el, number: t.number }
    })
    const reader = new SubReader(new SubWalker(file, info))
    const held = new Map<number, SubCue[]>()
    let gone = false
    let busy = false
    const shown = () => made.find((m) => m.el.track.mode === 'showing')
    const add = (m: (typeof made)[number], c: SubCue) => m.el.track.addCue(new VTTCue(c.start, c.end, c.text))
    // Cues are laid once the track has loaded (it loads when first shown): the load empties the list.
    const laid = new Set<number>()
    const lay = () => {
        const m = shown()
        if (!m || m.el.readyState < 2) return false
        const list = held.get(m.number) ?? []
        let added = false
        for (const c of list) if (!laid.has(c.at)) (laid.add(c.at), add(m, c), (added = true))
        return added
    }
    const run = async () => {
        if (busy || gone) return
        busy = true
        try {
            while (!gone && shown()) {
                const cues = await reader.more(Math.max(0, video.currentTime - o.delay()), file.waiting)
                if (cues === null || gone) break
                for (const c of cues) {
                    const list = held.get(c.track)
                    if (list) list.push(c)
                    else held.set(c.track, [c])
                }
                if (lay()) o.place()
            }
        } catch (e) {
            console.warn('[subtitles] inside the file', e)
        } finally {
            busy = false
        }
    }
    const onChange = () => {
        if (lay()) o.place()
        void run()
    }
    const tick = () => void run()
    for (const m of made) for (const type of ['load', 'error']) m.el.addEventListener(type, onChange)
    video.textTracks.addEventListener('change', onChange)
    for (const type of ['timeupdate', 'seeking', 'seeked']) video.addEventListener(type, tick)

    const pick = (i: number) => {
        if (i < 0 || gone || Array.from(video.textTracks).some((tt) => tt.mode === 'showing')) return
        made[i].el.track.mode = 'showing'
        onChange()
    }
    if (o.kept !== undefined) pick(made.findIndex((m) => m.el.label === o.kept))
    else
        void o.mayShow().then(
            async (may) => may && pick(o.choose ? await o.choose(info.tracks) : ownChoice(info.tracks, o.audio)),
            () => {},
        )

    return {
        picture: info.picture,
        destroy() {
            gone = true
            const label = shown()?.el.label ?? null
            video.textTracks.removeEventListener('change', onChange)
            for (const type of ['timeupdate', 'seeking', 'seeked']) video.removeEventListener(type, tick)
            for (const m of made) {
                m.el.track.mode = 'disabled'
                m.el.remove()
            }
            URL.revokeObjectURL(empty)
            return label
        },
    }
}
