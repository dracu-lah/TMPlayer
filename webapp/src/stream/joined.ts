// A video cut into raw byte pieces (Name.mkv.001, Name.part001), or kept uncompressed in a ZIP
// whole or split the same way (Name.1080p.zip.001), as one file for the player: the Android app's
// JoinedDataSource and the desktop's JoinedStreamBytes, for the browser. The pieces are Telegram
// files read one at a time; the player reads this as if it were a single file, whatever it does
// (an index at the end, a seek across a seam, the Service Worker's ranges).
//
// No imports of reader.ts but its types, so a Node test can run it against in-memory pieces.
import type { MediaFile, ReadOptions } from './reader'
import { bestVideo, blockedVideo, blockerOf, dataOffset, endIsMissing, findVideo, looksLikeVideo, looksLikeZip, readZip, videoCount, type ZipSource } from './zip.ts'
import { followVolumes, looksLikeRar, MAX_VOLUMES, rarWalk, splitVideo, volumeOf, type RarEntry } from './rar.ts'

const KiB = 1024
const MiB = 1024 * KiB

/** Pieces held open at once. A piece's own head and tail chunks are never evicted from memory (reader.ts), so this keeps that to a few MiB however many pieces there are. */
export const MAX_OPEN = 3
/** Within this much of a piece's end the next piece is opened ahead, so playing across the seam does not stall. */
const SEAM_AHEAD = 8 * MiB

export interface Piece {
    key: string
    size: number
}

interface Slot {
    file: MediaFile
    /** Reads on their way: such a piece is not closed to make room. */
    busy: number
    /** When it was last used, for the oldest to go first. */
    used: number
}

/** One volume of a RAR set ("Name.part2.rar"), whose pieces mountZip walks one by one (core's ArchiveWindows.isRarVolume). */
export function isRarSetName(fileName: string): boolean {
    return /\.part\d{1,4}\.rar$/i.test(fileName.trim())
}

/** A name that may be one piece of a cut video ("Name.mkv.001", "Name.part3", "Name.part001.mkv", "001.mkv"), the cheap look before asking the chat for the rest. */
export function looksSplit(fileName: string, size = 0): boolean {
    // A name Telegram cut the part number out of (core's SplitPieces.cutRuns): long, and a full part's size.
    if (size >= 1_900_000_000 && /^.{56,}\.(rar|zip|mkv|mp4)$/i.test(fileName.trim())) return true
    return /(?:\.\d{1,4}|[._ -]part\s?\d+)$|part\s?\d+\.\w{2,4}$|^0\d\d\.\w{2,4}$/i.test(fileName.trim())
}

/**
 * The pieces read as one file, in order, opened lazily: a piece is a Telegram file (`open`) made
 * when a read first needs it, and the least recently used one goes when more than MAX_OPEN would
 * be open, so a seek far away leaves its old place behind. Optionally windows (see `windows`)
 * show parts of the joined bytes end to end, the video stored inside a ZIP or a RAR (one window, or
 * one a volume of a RAR set), as the whole file.
 */
export class JoinedFile implements MediaFile {
    readonly chunk = 512 * KiB
    private readonly sizes: number[]
    /** Where each piece starts in the joined bytes. */
    private readonly starts: number[]
    private readonly total: number
    /** The windows shown end to end: where each starts in the joined bytes, how long it is, and where it starts in the file shown. */
    private shown: { start: number; length: number; at: number }[]
    private length: number
    private slots = new Map<number, Slot>()
    private tick = 0
    private closed = false
    private ahead = true
    private search = false
    /** Bytes received and how much each piece had arrived by when it was closed: what a closed piece still counts for. */
    private receivedClosed = 0
    private loadedClosed: number[]
    readonly pieces: readonly Piece[]
    private readonly open: (piece: Piece, index: number) => MediaFile

    constructor(pieces: readonly Piece[], open: (piece: Piece, index: number) => MediaFile) {
        this.pieces = pieces
        this.open = open
        this.sizes = pieces.map((p) => (Number.isFinite(p.size) && p.size > 0 ? Math.floor(p.size) : 0))
        this.starts = []
        let at = 0
        for (const size of this.sizes) {
            this.starts.push(at)
            at += size
        }
        this.total = at
        this.length = at
        this.shown = [{ start: 0, length: at, at: 0 }]
        this.loadedClosed = this.sizes.map(() => 0)
    }

    /** Each piece's length, in order: a RAR set's volumes. */
    get pieceSizes(): readonly number[] {
        return this.sizes
    }

    /** The first volume of a RAR set the video goes on into and that is not here (counted from 1), set by mountZip; 0 for none. */
    missingPart = 0
    /** How many videos the archive playing names. */
    videos = 1

    /** Every piece's bytes added up, whatever the window shows. */
    get joinedSize(): number {
        return this.total
    }

    /** What the player sees: the window's length, or every piece's bytes added up. */
    get size(): number {
        return this.length
    }

    /** The same for the same pieces and window, and different for any other, so the Service Worker's address names this stream alone. */
    get key(): string {
        const whole = this.shown.length === 1 && this.shown[0].start === 0 && this.length === this.total
        return `join:${this.pieces.map((p) => p.key).join('~')}${whole ? '' : `@${this.shown.map((w) => `${w.start}-${w.length}`).join(',')}`}`
    }

    /**
     * Shows `length` bytes from `start` of the joined bytes as the whole file, before anything is
     * served from it. A window outside the pieces is refused.
     */
    window(start: number, length: number) {
        this.windows([{ start, length }])
    }

    /** Shows these runs of the joined bytes end to end as the whole file (a RAR set's video, one a volume). */
    windows(list: readonly { start: number; length: number }[]) {
        if (!list.length) throw new RangeError('no window')
        const shown: { start: number; length: number; at: number }[] = []
        let at = 0
        for (const { start, length } of list) {
            if (!Number.isSafeInteger(start) || !Number.isSafeInteger(length) || start < 0 || length <= 0 || start + length > this.total) {
                throw new RangeError('window outside the pieces')
            }
            shown.push({ start, length, at })
            at += length
        }
        this.shown = shown
        this.length = at
    }

    /** Where byte `at` of the file shown is in the joined bytes. */
    private joinedAt(at: number): number {
        let lo = 0
        let hi = this.shown.length - 1
        while (lo < hi) {
            const mid = (lo + hi + 1) >> 1
            if (this.shown[mid].at <= at) lo = mid
            else hi = mid - 1
        }
        const w = this.shown[lo]
        return w.start + (at - w.at)
    }

    get searched(): boolean {
        return this.search
    }
    set searched(v: boolean) {
        this.search = v
        for (const s of this.slots.values()) s.file.searched = v
    }

    get wantAhead(): boolean {
        return this.ahead
    }
    set wantAhead(v: boolean) {
        this.ahead = v
        for (const s of this.slots.values()) s.file.wantAhead = v
    }

    get received(): number {
        let n = this.receivedClosed
        for (const s of this.slots.values()) n += s.file.received
        return n
    }

    /** How much of the window has arrived, 0 to 1 (a closed piece counts for what it had). */
    get loaded(): number {
        if (!this.total) return 1
        let got = 0
        for (let i = 0; i < this.sizes.length; i++) got += this.sizes[i] * (this.slots.get(i)?.file.loaded ?? this.loadedClosed[i])
        return Math.min(1, got / this.total)
    }

    get pending(): number {
        let n = 0
        for (const s of this.slots.values()) n += s.file.pending
        return n
    }

    get waiting(): boolean {
        for (const s of this.slots.values()) if (s.file.waiting) return true
        return false
    }

    /** Pieces open now, for tests and the details panel. */
    get openPieces(): number[] {
        return [...this.slots.keys()]
    }

    /** The first piece the window shows and the last: their heads and tails are what an index asks for first. */
    warmUp() {
        if (this.closed || !this.length) return
        const first = this.pieceAt(this.joinedAt(0))
        const last = this.pieceAt(this.joinedAt(this.length - 1))
        this.slot(first).file.warmUp()
        if (last !== first) this.slot(last).file.warmUp()
    }

    /** Bytes [start, end) of the window. */
    async read(start: number, end: number, options?: ReadOptions): Promise<Uint8Array> {
        if (this.closed) throw new DOMException('closed', 'AbortError')
        end = Math.min(end, this.length)
        start = Math.max(0, start)
        if (!(start < end)) return new Uint8Array(0)
        if (this.shown.length === 1) return this.readJoined(this.shown[0].start + start, this.shown[0].start + end, options)
        // Across windows: each window's share read from where it is in the pieces, then put end to end.
        const parts: Uint8Array[] = []
        for (const w of this.shown) {
            const from = Math.max(start, w.at)
            const to = Math.min(end, w.at + w.length)
            if (to > from) parts.push(await this.readJoined(w.start + (from - w.at), w.start + (to - w.at), options))
        }
        if (parts.length === 1) return parts[0]
        const out = new Uint8Array(end - start)
        let at = 0
        for (const part of parts) {
            out.set(part, at)
            at += part.length
        }
        return out
    }

    /** Bytes [a, b) of the pieces joined. */
    private async readJoined(a: number, b: number, options?: ReadOptions): Promise<Uint8Array> {
        const first = this.pieceAt(a)
        const last = this.pieceAt(b - 1)
        const jobs: Promise<Uint8Array>[] = []
        for (let i = first; i <= last; i++) {
            const from = Math.max(a, this.starts[i]) - this.starts[i]
            const to = Math.min(b, this.starts[i] + this.sizes[i]) - this.starts[i]
            if (to > from) jobs.push(this.fromPiece(i, from, to, options))
        }
        const parts = await Promise.all(jobs)
        if (this.closed) throw new DOMException('closed', 'AbortError')
        if (!options?.side) this.seam(last, b)
        if (parts.length === 1) return parts[0]
        const out = new Uint8Array(b - a)
        let at = 0
        for (const part of parts) {
            out.set(part, at)
            at += part.length
        }
        return out
    }

    close() {
        this.closed = true
        for (const index of [...this.slots.keys()]) this.drop(index)
    }

    private async fromPiece(index: number, from: number, to: number, options?: ReadOptions): Promise<Uint8Array> {
        const slot = this.slot(index)
        slot.busy++
        try {
            const bytes = await slot.file.read(from, to, options)
            // A piece shorter than Telegram said it was would shift every byte after it: fail instead of playing garbage.
            if (bytes.length !== to - from) throw new Error(`piece ${index + 1} came short`)
            return bytes
        } finally {
            slot.busy--
        }
    }

    /** The piece's file, opened now when it is not: the least recently used idle one makes room. */
    private slot(index: number): Slot {
        const have = this.slots.get(index)
        if (have) {
            have.used = ++this.tick
            return have
        }
        while (this.slots.size >= MAX_OPEN) {
            let oldest = -1
            for (const [i, s] of this.slots) if (!s.busy && (oldest < 0 || s.used < this.slots.get(oldest)!.used)) oldest = i
            // Everything open is being read: a read spanning pieces goes over the limit for its length rather than wait on itself.
            if (oldest < 0) break
            this.drop(oldest)
        }
        const file = this.open(this.pieces[index], index)
        file.wantAhead = this.ahead
        file.searched = this.search
        const slot: Slot = { file, busy: 0, used: ++this.tick }
        this.slots.set(index, slot)
        return slot
    }

    private drop(index: number) {
        const slot = this.slots.get(index)
        if (!slot) return
        this.slots.delete(index)
        this.receivedClosed += slot.file.received
        this.loadedClosed[index] = slot.file.loaded
        slot.file.close()
    }

    /** Near a piece's end, the next piece starts arriving, once, while the player plays on. */
    private seam(last: number, end: number) {
        const next = last + 1
        if (!this.ahead || this.closed || next >= this.pieces.length || this.slots.has(next)) return
        const shownEnd = this.shown[this.shown.length - 1]
        if (this.starts[next] >= shownEnd.start + shownEnd.length || this.starts[last] + this.sizes[last] - end > SEAM_AHEAD) return
        const slot = this.slot(next)
        slot.busy++
        // One byte: the first chunk, and the piece's own read-ahead goes on from there.
        slot.file.read(0, 1).then(
            () => slot.busy--,
            () => slot.busy--,
        )
    }

    /** The piece holding byte `at` of the joined bytes. */
    private pieceAt(at: number): number {
        let lo = 0
        let hi = this.starts.length - 1
        while (lo < hi) {
            const mid = (lo + hi + 1) >> 1
            if (this.starts[mid] <= at) lo = mid
            else hi = mid - 1
        }
        // Empty pieces share a start with the next: step over them.
        while (lo < this.sizes.length - 1 && this.sizes[lo] === 0) lo++
        return lo
    }
}

/** Why a video kept in a ZIP or a RAR cannot play, as the player says it (core's player.zip_* and player.rar_*; `too_large` and `volumes` are a RAR's alone). */
export type ZipFailure = 'compressed' | 'encrypted' | 'no_video' | 'unreadable' | 'too_large' | 'volumes' | 'end_missing' | 'seven'

export class ZipProblem extends Error {
    readonly kind: ZipFailure
    /** The archive is a RAR: the sentence is the RAR one. */
    readonly rar: boolean
    /** For `end_missing`: how many pieces of the set are in hand. */
    readonly count: number
    /** `facts` go into the message, so the log of a report has them. */
    constructor(kind: ZipFailure, cause?: unknown, rar = false, count = 0, facts = '') {
        super(`${rar ? 'rar' : 'zip'}: ${kind}${facts ? ` (${facts})` : ''}`, { cause })
        this.kind = kind
        this.rar = rar
        this.count = count
        this.name = 'ZipProblem'
    }

    /** The catalog key of the sentence the player shows. */
    get key(): (typeof ZIP_KEYS)[ZipFailure] | (typeof RAR_KEYS)[ZipFailure] {
        return this.rar ? RAR_KEYS[this.kind] : ZIP_KEYS[this.kind]
    }
}

const ZIP_KEYS = {
    compressed: 'player.zip_compressed',
    encrypted: 'player.zip_encrypted',
    no_video: 'player.zip_no_video',
    unreadable: 'player.zip_unreadable',
    too_large: 'player.zip_unreadable',
    // A ZIP cut over volumes is read as one stream or not at all: a part missing is unreadable.
    volumes: 'player.zip_unreadable',
    // A raw-piece set with no end record in its tail: the last pieces are not in the chat yet.
    end_missing: 'player.zip_last_missing',
    seven: 'grid.archive_reason',
} as const

const RAR_KEYS = {
    compressed: 'player.rar_compressed',
    encrypted: 'player.rar_encrypted',
    no_video: 'player.rar_no_video',
    unreadable: 'player.rar_unreadable',
    too_large: 'player.rar_too_large',
    // A later volume of a set without the first: the video's start is not here.
    volumes: 'player.rar_first_missing',
    end_missing: 'player.rar_unreadable',
    seven: 'grid.archive_reason',
} as const

/** Pieces of a video missing from the chat: with the first gone nothing starts, a later gap plays up to it (core's player.pieces_*). */
export class PiecesProblem extends Error {
    /** The first piece missing, counted from 1. */
    readonly number: number
    readonly total: number
    constructor(number: number, total: number) {
        super(`pieces: ${number} of ${total} missing`)
        this.number = number
        this.total = total
        this.name = 'PiecesProblem'
    }
}

/** 7z's signature: recognised to say so, nothing here opens one. */
function looksLike7z(head: Uint8Array): boolean {
    return [0x37, 0x7a, 0xbc, 0xaf, 0x27, 0x1c].every((byte, i) => head[i] === byte)
}

/** The joined bytes as a ZIP source: a read that fails or runs off the end is null, never a throw. */
function sourceOf(file: JoinedFile): ZipSource {
    return {
        size: file.joinedSize,
        read: async (offset, length) => {
            if (offset < 0 || offset > file.joinedSize) return null
            try {
                // Read through the whole joined bytes, whatever window is set.
                return await file.read(offset, Math.min(file.joinedSize, offset + length))
            } catch {
                return null
            }
        },
    }
}

/**
 * If the joined bytes are a ZIP or a RAR (their first bytes say so), finds the stored video inside,
 * reading the ZIP's directory from the end or the RAR's block headers from the start, and shows
 * just that video through the file's window, so the player sees an ordinary video file. Returns
 * whether it did. `expectZip`: the name said ZIP or RAR, so anything else is an unreadable archive
 * and not a video to try as it is. Throws ZipProblem with the reason when the archive cannot be
 * read, holds no video, or its video is compressed, locked or cut over volumes.
 */
export async function mountZip(file: JoinedFile, expectZip: boolean, volumes = false): Promise<boolean> {
    let head: Uint8Array | null = null
    try {
        // Enough for a transport stream's second sync byte; the archive signatures are in the first 8.
        head = await file.read(0, Math.min(192, file.joinedSize))
    } catch (e) {
        if (expectZip) throw new ZipProblem('unreadable', e)
        return false
    }
    if (looksLikeRar(head)) return mountRar(file, volumes)
    if (looksLike7z(head)) throw new ZipProblem('seven')
    // A video's own first bytes win over a name that says ZIP (MKV pieces named ".zip.001"): played joined, as it is.
    if (looksLikeVideo(head)) return false
    // A name that said ZIP is read whatever it opens with: bytes in front of an archive do not hide its directory.
    if (!expectZip && !looksLikeZip(head)) return false
    const source = sourceOf(file)
    const found = await readZip(source)
    const entries = found.entries
    if (!entries) {
        // Raw pieces whose directory (in the last piece) is not in hand: say so rather than "could not be read".
        const pieces = file.pieceSizes.length
        if (pieces > 1 && (await endIsMissing(source))) throw new ZipProblem('end_missing', undefined, false, pieces)
        throw new ZipProblem('unreadable', undefined, false, 0, found.facts)
    }
    const video = await findVideo(source, found)
    if (!video || video.uncompressedSize <= 0) {
        const blocked = blockedVideo(entries)
        const why = blocked ? blockerOf(blocked) : null
        // A directory read short says nothing of what it did not list.
        throw new ZipProblem(why ?? (found.broken ? 'unreadable' : 'no_video'), undefined, false, 0, found.facts)
    }
    const start = await dataOffset(source, video)
    if (start === null) throw new ZipProblem('unreadable', undefined, false, 0, found.facts)
    try {
        file.window(start, video.uncompressedSize)
    } catch (e) {
        throw new ZipProblem('unreadable', e)
    }
    file.videos = videoCount(entries)
    return true
}

/**
 * The RAR case of [mountZip]: the block headers say where the stored video's bytes are, no directory
 * at the end. `volumes`: the pieces are a RAR set's volumes (isRarSetName), each with its own
 * headers; otherwise they are raw bytes of one RAR, read as one.
 */
async function mountRar(file: JoinedFile, volumes: boolean): Promise<boolean> {
    const problem = (kind: ZipFailure, cause?: unknown) => new ZipProblem(kind, cause, true)
    const source = sourceOf(file)
    const walked = await rarWalk(source)
    if (walked.kind === 'huge') throw problem('too_large')
    if (walked.kind === 'locked') throw problem('encrypted')
    if (walked.kind !== 'entries') throw problem('unreadable')
    const entries = walked.entries
    // The video lies across volumes: a set's (`Name.part1.rar`, one piece a volume, each with its own
    // headers) is followed through them; a volume alone plays its part. It plays up to a volume not here.
    const split = splitVideo(entries)
    if (split) {
        // A volume of unknown size ends the set there, as a gap does: it plays up to it.
        const known = file.pieceSizes.findIndex((size) => !(size > 0))
        const sizes = volumes ? file.pieceSizes.slice(0, known < 0 ? undefined : known) : [file.joinedSize]
        if (!sizes.length) throw problem('unreadable')
        if (sizes.length > MAX_VOLUMES) throw problem('unreadable')
        const starts: number[] = []
        let at = 0
        for (const size of sizes) {
            starts.push(at)
            at += size
        }
        const walks: RarEntry[][] = []
        for (let i = 0; i < sizes.length; i++) {
            const one = await rarWalk(volumeOf(source, starts[i], sizes[i]))
            if (one.kind === 'locked') throw problem('encrypted')
            if (one.kind !== 'entries') throw problem('unreadable')
            // The set was put together by order in the chat: a volume that says another number is out of place.
            if (i > 0 && one.volume !== undefined && one.volume !== i) throw problem('unreadable')
            walks.push(one.entries)
        }
        const first = splitVideo(walks[0])
        const followed = first ? followVolumes(first, walks, starts, sizes) : ({ kind: 'unreadable' } as const)
        if (followed.kind !== 'plays') throw problem(followed.kind)
        try {
            file.windows(followed.slices)
        } catch (e) {
            throw problem('unreadable', e)
        }
        file.missingPart = followed.missingPart
        file.videos = videoCount(walks[0])
        return true
    }
    const video = bestVideo(entries)
    if (!video || video.uncompressedSize <= 0) {
        const blocked = blockedVideo(entries)
        throw problem((blocked ? blockerOf(blocked) : null) ?? 'no_video')
    }
    const start = entries.find((e) => e === video)?.dataStart
    if (start === undefined || start < 0 || video.uncompressedSize > file.joinedSize - start) throw problem('unreadable')
    try {
        file.window(start, video.uncompressedSize)
    } catch (e) {
        throw problem('unreadable', e)
    }
    file.videos = videoCount(entries)
    return true
}
