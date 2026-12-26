// The ZIP reader against archives built here byte by byte (core's ZipArchiveTest has the same layouts).
// `node --test "src/stream/*.test.ts"` (pnpm test:stream).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { bestVideo, blockedVideo, blockerOf, dataOffset, looksLikeZip, MAX_ENTRIES, TAIL_READ, videoCount, zipEntries, readZip, findVideo, type ZipEntry, type ZipSource } from './zip.ts'

interface Item {
    name: string
    data: Uint8Array
    method?: number
    flags?: number
    /** Declared compressed size when it is not the data's length. */
    declared?: number
}

const enc = new TextEncoder()

class Out {
    parts: number[] = []
    get length() {
        return this.parts.length
    }
    u8(...v: number[]) {
        this.parts.push(...v)
    }
    u16(v: number) {
        this.parts.push(v & 0xff, (v >> 8) & 0xff)
    }
    u32(v: number) {
        this.u16(v & 0xffff)
        this.u16(Math.floor(v / 65536) & 0xffff)
    }
    u64(v: number) {
        this.u32(v % 0x100000000)
        this.u32(Math.floor(v / 0x100000000))
    }
    bytes(b: Uint8Array) {
        for (let i = 0; i < b.length; i++) this.parts.push(b[i])
    }
}

/** A ZIP as the spec lays it out: local headers and data, the central directory, the end record (with ZIP64 records on request). */
function build(items: Item[], opts: { comment?: string; zip64?: boolean; localExtra?: number } = {}): Uint8Array {
    const out = new Out()
    const placed: { item: Item; offset: number }[] = []
    for (const item of items) {
        placed.push({ item, offset: out.length })
        const name = enc.encode(item.name)
        out.u32(0x04034b50)
        out.u16(20)
        out.u16(item.flags ?? 0)
        out.u16(item.method ?? 0)
        out.u32(0)
        out.u32(0)
        out.u32(item.declared ?? item.data.length)
        out.u32(item.data.length)
        out.u16(name.length)
        out.u16(opts.localExtra ?? 0)
        out.bytes(name)
        for (let i = 0; i < (opts.localExtra ?? 0); i++) out.u8(0xee)
        out.bytes(item.data)
    }
    const directory = out.length
    for (const { item, offset } of placed) {
        const name = enc.encode(item.name)
        const compressed = item.declared ?? item.data.length
        out.u32(0x02014b50)
        out.u16(45)
        out.u16(20)
        out.u16(item.flags ?? 0)
        out.u16(item.method ?? 0)
        out.u32(0)
        out.u32(0)
        if (opts.zip64) {
            out.u32(0xffffffff)
            out.u32(0xffffffff)
        } else {
            out.u32(compressed)
            out.u32(item.data.length)
        }
        out.u16(name.length)
        out.u16(opts.zip64 ? 4 + 24 : 0)
        out.u16(0)
        out.u16(0)
        out.u16(0)
        out.u32(0)
        out.u32(opts.zip64 ? 0xffffffff : offset)
        out.bytes(name)
        if (opts.zip64) {
            out.u16(0x0001)
            out.u16(24)
            // Uncompressed, compressed, offset: the order the spec gives.
            out.u64(item.data.length)
            out.u64(compressed)
            out.u64(offset)
        }
    }
    const directorySize = out.length - directory
    const comment = enc.encode(opts.comment ?? '')
    if (opts.zip64) {
        const record = out.length
        out.u32(0x06064b50)
        out.u64(44)
        out.u16(45)
        out.u16(45)
        out.u32(0)
        out.u32(0)
        out.u64(items.length)
        out.u64(items.length)
        out.u64(directorySize)
        out.u64(directory)
        out.u32(0x07064b50)
        out.u32(0)
        out.u64(record)
        out.u32(1)
    }
    out.u32(0x06054b50)
    out.u16(0)
    out.u16(0)
    out.u16(opts.zip64 ? 0xffff : items.length)
    out.u16(opts.zip64 ? 0xffff : items.length)
    out.u32(opts.zip64 ? 0xffffffff : directorySize)
    out.u32(opts.zip64 ? 0xffffffff : directory)
    out.u16(comment.length)
    out.bytes(comment)
    return Uint8Array.from(out.parts)
}

const payload = (size: number, seed = 1): Uint8Array => {
    // A small deterministic generator, so a failure repeats.
    let x = seed * 2654435761 || 1
    const b = new Uint8Array(size)
    for (let i = 0; i < size; i++) {
        x ^= x << 13
        x ^= x >>> 17
        x ^= x << 5
        b[i] = x & 0xff
    }
    return b
}

const over = (data: Uint8Array): ZipSource => ({
    size: data.length,
    read: async (offset, length) => (offset < 0 || offset > data.length ? null : data.subarray(offset, Math.min(data.length, offset + length))),
})

const find = async (zip: Uint8Array) => {
    const source = over(zip)
    const entries = await zipEntries(source)
    assert.ok(entries)
    const best = bestVideo(entries)
    return { source, entries, best }
}

test('a stored video is found and its bytes are where the header says, behind a header with an extra field', async () => {
    const video = payload(300_000)
    const zip = build([{ name: 'Movie.2160p.mkv', data: video }, { name: 'info.txt', data: payload(40, 2) }], { localExtra: 12 })
    const { source, best } = await find(zip)
    assert.equal(best?.name, 'Movie.2160p.mkv')
    const start = await dataOffset(source, best!)
    assert.ok(start !== null)
    assert.deepEqual(zip.subarray(start, start + video.length), video)
    assert.equal(start + video.length <= zip.length, true)
})

test('the largest stored video wins, and a folder, a sample name or a subtitle is not one', async () => {
    const zip = build([
        { name: 'Pack/', data: new Uint8Array(0) },
        { name: 'Pack/Sample.mkv', data: payload(1000, 3) },
        { name: 'Pack/Film.MP4', data: payload(5000, 4) },
        { name: 'Pack/Film.srt', data: payload(9000, 5) },
    ])
    const { best } = await find(zip)
    assert.equal(best?.name, 'Pack/Film.MP4')
})

test('a comment after the directory, even one that holds an end record signature, is stepped over', async () => {
    const fake = 'PK\x05\x06' + '\0'.repeat(18)
    const zip = build([{ name: 'a.mkv', data: payload(2000) }], { comment: `trailing ${fake} words` })
    const { best, entries } = await find(zip)
    assert.equal(entries.length, 1)
    assert.equal(best?.name, 'a.mkv')
})

test('ZIP64 (sizes and offset in the extra field, a ZIP64 end record) reads the same', async () => {
    const video = payload(70_000, 6)
    const zip = build([{ name: 'big.1080p.mkv', data: video }, { name: 'readme.txt', data: payload(10, 7) }], { zip64: true, comment: 'x' })
    const { source, best, entries } = await find(zip)
    assert.equal(entries.length, 2)
    assert.equal(best?.uncompressedSize, 70_000)
    const start = await dataOffset(source, best!)
    assert.deepEqual(zip.subarray(start!, start! + video.length), video)
})

test('a deflated video is named as compressed, a locked one as encrypted, and neither has a start', async () => {
    const deflated = build([{ name: 'a.mkv', data: payload(900), method: 8 }])
    const { source, entries, best } = await find(deflated)
    assert.equal(best, null)
    const blocked = blockedVideo(entries)
    assert.equal(blockerOf(blocked!), 'compressed')
    assert.equal(await dataOffset(source, blocked!), null)

    const locked = build([{ name: 'a.mkv', data: payload(900), flags: 1 }])
    const second = await find(locked)
    assert.equal(second.best, null)
    assert.equal(blockerOf(blockedVideo(second.entries)!), 'encrypted')

    // Encrypted wins over compressed: that is what stops it first.
    const both = await find(build([{ name: 'a.mkv', data: payload(50), method: 8, flags: 1 }]))
    assert.equal(blockerOf(blockedVideo(both.entries)!), 'encrypted')
})

test('an archive with no video says so: no best, no blocked', async () => {
    const { best, entries } = await find(build([{ name: 'notes.txt', data: payload(30) }, { name: 'cover.jpg', data: payload(50) }]))
    assert.equal(best, null)
    assert.equal(blockedVideo(entries), null)
    const empty = await zipEntries(over(build([])))
    assert.deepEqual(empty, [])
})

test('a stored entry whose two sizes disagree does not stream', async () => {
    const { best, entries } = await find(build([{ name: 'a.mkv', data: payload(900), declared: 400 }]))
    assert.equal(best, null)
    assert.equal(entries.length, 1)
})

test('a local header that points outside the archive gives no start', async () => {
    const zip = build([{ name: 'a.mkv', data: payload(900) }])
    const { source, best } = await find(zip)
    const lying: ZipEntry = { ...best!, uncompressedSize: 10_000_000, compressedSize: 10_000_000 }
    assert.equal(await dataOffset(source, lying), null)
    assert.equal(await dataOffset(source, { ...best!, headerOffset: 5 }), null)
    assert.equal(await dataOffset(source, { ...best!, headerOffset: zip.length - 3 }), null)
})

test('a failing or lying source gives null, never a throw', async () => {
    const zip = build([{ name: 'a.mkv', data: payload(900) }])
    assert.equal(await zipEntries({ size: zip.length, read: async () => null }), null)
    assert.equal(await zipEntries({ size: zip.length, read: async () => { throw new Error('network') } }), null)
    assert.equal(await zipEntries({ size: zip.length, read: async () => new Uint8Array(3) }), null)
    assert.equal(await zipEntries({ size: Number.NaN, read: async () => zip }), null)
    assert.equal(await zipEntries({ size: -5, read: async () => zip }), null)
    assert.equal(await zipEntries({ size: 10, read: async () => zip }), null)
    assert.equal(await dataOffset({ size: zip.length, read: async () => { throw new Error('x') } }, { name: 'a.mkv', method: 0, compressedSize: 1, uncompressedSize: 1, headerOffset: 0, encrypted: false, nameLength: 5 }), null)
})

test('the tail read is bounded by the longest comment, and a directory past the limits is refused', async () => {
    const zip = build([{ name: 'a.mkv', data: payload(900) }], { comment: 'c'.repeat(60_000) })
    let asked = 0
    const source: ZipSource = {
        size: zip.length,
        read: async (offset, length) => {
            asked = Math.max(asked, length)
            return zip.subarray(offset, offset + length)
        },
    }
    assert.ok(await zipEntries(source))
    assert.ok(asked <= TAIL_READ)
    assert.equal(TAIL_READ, 65557)

    // An end record claiming a directory of 20 MiB, or more entries than the limit.
    const big = build([{ name: 'a.mkv', data: payload(100) }])
    const eocd = big.length - 22
    const sized = big.slice()
    new DataView(sized.buffer).setUint32(eocd + 12, 20 * 1024 * 1024, true)
    assert.equal(await zipEntries(over(sized)), null)
    const many = big.slice()
    assert.ok(0xfffe > MAX_ENTRIES)
    new DataView(many.buffer).setUint16(eocd + 10, 0xfffe, true)
    assert.equal(await zipEntries(over(many)), null)
})

test('a multi-disk end record (a real split archive) is not read as one stream', async () => {
    const zip = build([{ name: 'a.mkv', data: payload(900) }])
    const split = zip.slice()
    new DataView(split.buffer).setUint16(split.length - 22 + 6, 3, true)
    assert.equal(await zipEntries(over(split)), null)
})

test('the first bytes tell a ZIP from a video', () => {
    assert.equal(looksLikeZip(Uint8Array.of(0x50, 0x4b, 3, 4)), true)
    assert.equal(looksLikeZip(Uint8Array.of(0x50, 0x4b, 5, 6)), true)
    assert.equal(looksLikeZip(Uint8Array.of(0x1a, 0x45, 0xdf, 0xa3)), false)
    assert.equal(looksLikeZip(new Uint8Array(2)), false)
})

test('truncated at every length, a flipped byte anywhere and random bytes never throw', async () => {
    const zip = build([{ name: 'a.1080p.mkv', data: payload(400) }, { name: 'b.txt', data: payload(30, 2) }], { comment: 'hello' })
    for (let cut = 0; cut <= zip.length; cut++) {
        const prefix = zip.subarray(0, cut)
        const entries = await zipEntries(over(prefix))
        assert.ok(entries === null || Array.isArray(entries))
        if (entries) for (const e of entries) await dataOffset(over(prefix), e)
    }
    // Every byte of the directory and end record set to a few hostile values in turn.
    const tailFrom = zip.length - 22 - 2 * 80
    for (let at = Math.max(0, tailFrom); at < zip.length; at++) {
        for (const value of [0x00, 0xff, 0x7f, 0x80]) {
            const hit = zip.slice()
            hit[at] = value
            const entries = await zipEntries(over(hit))
            assert.ok(entries === null || Array.isArray(entries))
            if (entries) for (const e of entries) await dataOffset(over(hit), e)
        }
    }
    for (let seed = 1; seed <= 60; seed++) {
        const noise = payload(1 + (seed * 997) % 70_000, seed)
        const entries = await zipEntries(over(noise))
        assert.ok(entries === null || Array.isArray(entries))
    }
    // Noise ending in an end record signature that claims a huge directory.
    const nasty = new Uint8Array(400).fill(0xff)
    nasty.set([0x50, 0x4b, 5, 6], 378)
    nasty.fill(0, 382, 400)
    nasty.fill(0xff, 388, 396)
    assert.equal(await zipEntries(over(nasty)), null)
})

test('the videos an archive names are counted, a Mac\'s shadow files are not', () => {
    const entries = ['S01E01.mkv', 'S01E02.MKV', '__MACOSX/._S01E01.mkv', 'x/._S01E02.mkv', 'sample.mkv', 'x/Show-Sample.mp4', 'info.txt', 'folder/'].map((name) => ({ name }) as ZipEntry)
    assert.equal(videoCount(entries), 2)
})

// The same shapes as core's ZipArchiveTest: a directory away from where it says, broken or nameless.

/** Bytes that are zero except for the patches, so an archive of several GB costs nothing. */
const holes = (size: number, patches: { at: number; bytes: Uint8Array }[]): ZipSource => ({
    size,
    read: async (offset, length) => {
        if (offset < 0 || offset > size) return null
        const out = new Uint8Array(Math.min(size - offset, length))
        for (const { at, bytes } of patches) {
            const from = Math.max(at, offset)
            const to = Math.min(at + bytes.length, offset + out.length)
            if (from < to) out.set(bytes.subarray(from - at, to - at), from - offset)
        }
        return out
    },
})

/** A stored archive of these sizes; without ZIP64 the sizes and offsets are cut to 32 bits, as such a writer leaves them. */
function large(items: { name: string; size: number; head?: Uint8Array }[], zip64 = false) {
    const patches: { at: number; bytes: Uint8Array }[] = []
    const offsets: number[] = []
    const dataAt: number[] = []
    let at = 0
    for (const item of items) {
        const name = enc.encode(item.name)
        const local = new Out()
        local.u32(0x04034b50)
        for (let i = 0; i < 5; i++) local.u16(0)
        local.u32(0)
        local.u32(item.size % 0x100000000)
        local.u32(item.size % 0x100000000)
        local.u16(name.length)
        local.u16(0)
        local.bytes(name)
        offsets.push(at)
        patches.push({ at, bytes: Uint8Array.from(local.parts) })
        at += local.length
        dataAt.push(at)
        if (item.head) patches.push({ at, bytes: item.head })
        at += item.size
    }
    const tail = new Out()
    items.forEach((item, i) => {
        const name = enc.encode(item.name)
        tail.u32(0x02014b50)
        for (let j = 0; j < 6; j++) tail.u16(0)
        tail.u32(0)
        tail.u32(zip64 ? 0xffffffff : item.size % 0x100000000)
        tail.u32(zip64 ? 0xffffffff : item.size % 0x100000000)
        tail.u16(name.length)
        tail.u16(zip64 ? 28 : 0)
        for (let j = 0; j < 3; j++) tail.u16(0)
        tail.u32(0)
        tail.u32(zip64 ? 0xffffffff : offsets[i] % 0x100000000)
        tail.bytes(name)
        if (zip64) {
            tail.u16(1)
            tail.u16(24)
            tail.u64(item.size)
            tail.u64(item.size)
            tail.u64(offsets[i])
        }
    })
    const directorySize = tail.length
    if (zip64) {
        tail.u32(0x06064b50)
        tail.u64(44)
        tail.u16(45)
        tail.u16(45)
        tail.u32(0)
        tail.u32(0)
        tail.u64(items.length)
        tail.u64(items.length)
        tail.u64(directorySize)
        tail.u64(at)
        tail.u32(0x07064b50)
        tail.u32(0)
        tail.u64(at + directorySize)
        tail.u32(1)
    }
    tail.u32(0x06054b50)
    tail.u32(0)
    tail.u16(items.length)
    tail.u16(items.length)
    tail.u32(zip64 ? 0xffffffff : directorySize)
    tail.u32(zip64 ? 0xffffffff : at % 0x100000000)
    tail.u16(0)
    patches.push({ at, bytes: Uint8Array.from(tail.parts) })
    return { source: holes(at + tail.length, patches), dataAt }
}

const read = async (source: ZipSource) => {
    const found = await readZip(source)
    const video = await findVideo(source, found)
    return { found, video }
}

test('a season over 4 GB plays with and without ZIP64', async () => {
    for (const zip64 of [true, false]) {
        for (const pick of [2, 7]) {
            const made = large(Array.from({ length: 8 }, (_, i) => ({ name: `Show.S01E0${i + 1}.mkv`, size: i === pick ? 900_000_000 : 825_000_000 + i })), zip64)
            const { video, found } = await read(made.source)
            assert.equal(found.entries?.length, 8)
            assert.equal(await dataOffset(made.source, video!), made.dataAt[pick])
        }
    }
})

test('bytes in front of the archive, or a whole ZIP in front of another, do not hide it', async () => {
    const video = payload(60_000)
    const zip = build([{ name: 'v.mkv', data: video }, { name: 'info.txt', data: payload(40, 2) }])
    for (const front of [payload(500, 3), build([{ name: 'first.mkv', data: payload(7_000, 4) }])]) {
        const joined = new Uint8Array(front.length + zip.length)
        joined.set(front)
        joined.set(zip, front.length)
        const source = over(joined)
        const got = await read(source)
        assert.equal(got.video?.name, 'v.mkv')
        const start = await dataOffset(source, got.video!)
        assert.deepEqual(joined.subarray(start!, start! + video.length), video)
    }
})

test('parts of two sets are unreadable and never play', async () => {
    const small = build([{ name: 'one.mkv', data: payload(40_000, 5) }])
    const big = build([{ name: 'another.mkv', data: payload(90_000, 6) }])
    for (const [a, b] of [[small, big], [big, small]]) {
        const mixed = Uint8Array.from([...a.subarray(0, a.length >> 1), ...b.subarray(b.length >> 1)])
        const got = await read(over(mixed))
        assert.equal(got.video, null)
        assert.ok(got.found.broken || got.found.moved)
    }
})

test('a directory that breaks off before any video is broken, a large nameless video plays', async () => {
    const zip = build([{ name: 'readme.txt', data: payload(100) }, { name: 'v.mkv', data: payload(5_000) }])
    const directory = new DataView(zip.buffer).getUint32(zip.length - 6, true)
    zip[directory + 46 + 'readme.txt'.length] = 0
    assert.equal((await read(over(zip))).found.broken, true)
    const head = Uint8Array.from([0x1a, 0x45, 0xdf, 0xa3])
    const big = 100 * 1024 * 1024
    const made = large([{ name: 'info.txt', size: 10 }, { name: 'Show.S01E01', size: big, head }])
    const got = await read(made.source)
    assert.equal(got.video?.name, 'Show.S01E01')
    assert.equal(await dataOffset(made.source, got.video!), made.dataAt[1])
    for (const item of [{ name: 'Show.S01E01', size: big, head: payload(192, 8) }, { name: 'Show.S01E01', size: big - 1, head }]) {
        assert.equal((await read(large([item]).source)).video, null)
    }
})

test('offsets, sizes and counts at their edges, moved or not, never throw and read only inside', async () => {
    const zip = build([{ name: 'a.mkv', data: payload(2000) }])
    const end = zip.length - 22
    const directory = new DataView(zip.buffer).getUint32(end + 16, true)
    const fields = [[end + 10, 2], [end + 12, 4], [end + 16, 4], [directory + 20, 4], [directory + 24, 4], [directory + 28, 2], [directory + 42, 4]]
    for (const front of [0, 77]) {
        for (const [at, width] of fields) {
            for (const value of [0, 1, 0xfffe, 0xffff, 0xfffffffe, 0xffffffff]) {
                const data = new Uint8Array(front + zip.length)
                data.set(zip, front)
                for (let i = 0; i < width; i++) data[front + at + i] = Math.floor(value / 256 ** i) & 0xff
                let reads = 0
                const source: ZipSource = {
                    size: data.length,
                    read: async (offset, length) => {
                        reads++
                        assert.ok(offset >= 0 && offset <= data.length)
                        return data.subarray(offset, offset + length)
                    },
                }
                await read(source)
                assert.ok(reads <= 7, `${reads} reads`)
            }
        }
    }
})
