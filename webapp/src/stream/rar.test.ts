// The RAR header reader against archives built here byte by byte (core's RarArchiveTest has the
// same layouts). `node --test "src/stream/*.test.ts"` (pnpm test:stream).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { followVolumes, looksLikeRar, MAX_BLOCKS, rarVersion, rarVolumeNumber, rarWalk, type RarEntry } from './rar.ts'
import { bestVideo, blockedVideo, blockerOf, type ZipSource } from './zip.ts'

interface Item {
    name: string
    packed: Uint8Array
    unpacked?: number
    method?: number
    encrypted?: boolean
    splitBefore?: boolean
    splitAfter?: boolean
    directory?: boolean
}

const enc = new TextEncoder()
const le16 = (v: number) => [v & 0xff, (v >> 8) & 0xff]
const le32 = (v: number) => [v & 0xff, (v >>> 8) & 0xff, (v >>> 16) & 0xff, (v >>> 24) & 0xff]
const vint = (value: number): number[] => {
    const out: number[] = []
    let v = value
    for (;;) {
        const low = v % 128
        v = Math.floor(v / 128)
        if (v === 0) {
            out.push(low)
            return out
        }
        out.push(low | 0x80)
    }
}
const bytes = (n: number, seed = 1) => Uint8Array.from({ length: n }, (_, i) => (i * 31 + seed) & 0xff)

function rar4(items: Item[], opts: { headersLocked?: boolean; end?: boolean } = {}): Uint8Array {
    const out: number[] = [0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x00]
    out.push(0, 0, 0x73, ...le16(opts.headersLocked ? 0x80 : 0), ...le16(13), ...new Array(6).fill(0))
    for (const e of items) {
        const name = [...enc.encode(e.name)]
        let flags = 0x8000
        if (e.splitBefore) flags |= 1
        if (e.splitAfter) flags |= 2
        if (e.encrypted) flags |= 4
        if (e.directory) flags |= 0xe0
        out.push(0, 0, 0x74, ...le16(flags), ...le16(32 + name.length))
        out.push(...le32(e.packed.length), ...le32(e.unpacked ?? e.packed.length), 0, ...le32(0), ...le32(0), 29, 0x30 + (e.method ?? 0))
        out.push(...le16(name.length), ...le32(0), ...name)
        for (const b of e.packed) out.push(b)
    }
    if (opts.end !== false) out.push(0, 0, 0x7b, ...le16(0x4000), ...le16(7))
    return Uint8Array.from(out)
}

function block5(type: number, flags: number, data: Uint8Array, body: number[], extra: number[] = []): number[] {
    const header: number[] = [...vint(type), ...vint(flags)]
    if (flags & 1) header.push(...vint(extra.length))
    if (flags & 2) header.push(...vint(data.length))
    header.push(...body, ...extra)
    return [...le32(0), ...vint(header.length), ...header, ...data]
}

function rar5(items: Item[], opts: { headersLocked?: boolean; end?: boolean } = {}): Uint8Array {
    const out: number[] = [0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x01, 0x00]
    if (opts.headersLocked) {
        out.push(...block5(4, 0, new Uint8Array(0), [...vint(0), ...new Array(16).fill(0)]))
        return Uint8Array.from(out)
    }
    out.push(...block5(1, 0, new Uint8Array(0), vint(0)))
    for (const e of items) {
        let flags = 2
        if (e.encrypted) flags |= 1
        if (e.splitBefore) flags |= 8
        if (e.splitAfter) flags |= 0x10
        const name = [...enc.encode(e.name)]
        const body = [...vint(e.directory ? 5 : 4), ...vint(e.unpacked ?? e.packed.length), ...vint(0), ...le32(0), ...vint((e.method ?? 0) * 128), ...vint(0), ...vint(name.length), ...name]
        const extra = e.encrypted ? [...vint(7), ...vint(1), ...new Array(6).fill(0)] : []
        out.push(...block5(2, flags, e.packed, body, extra))
    }
    if (opts.end !== false) out.push(...block5(5, 0, new Uint8Array(0), vint(0)))
    return Uint8Array.from(out)
}

const source = (data: Uint8Array): ZipSource => ({
    size: data.length,
    read: async (offset, length) => (offset < 0 || offset > data.length ? null : data.slice(offset, Math.min(data.length, offset + length))),
})

const BUILDERS = { 'RAR 4': rar4, 'RAR 5': rar5 }

for (const [version, build] of Object.entries(BUILDERS)) {
    test(`${version}: a stored video is found and its bytes are where the headers say`, async () => {
        const film = bytes(40_000, 5)
        const archive = build([{ name: 'Release.1080p.mkv', packed: film }, { name: 'info.nfo', packed: bytes(30, 2) }])
        const walked = await rarWalk(source(archive))
        assert.equal(walked.kind, 'entries')
        if (walked.kind !== 'entries') return
        const best = bestVideo(walked.entries)
        assert.equal(best?.name, 'Release.1080p.mkv')
        const at = walked.entries.find((e) => e === best)!.dataStart
        assert.deepEqual([...archive.subarray(at, at + film.length)], [...film])
        assert.equal(best?.uncompressedSize, film.length)
    })

    test(`${version}: the largest stored video wins, a sample does not`, async () => {
        const archive = build([{ name: 'Sample/sample.mkv', packed: bytes(500, 4) }, { name: 'Show.S01E02.mkv', packed: bytes(9_000, 3) }, { name: 'a.txt', packed: bytes(10) }])
        const walked = await rarWalk(source(archive))
        assert.equal(walked.kind === 'entries' && bestVideo(walked.entries)?.name, 'Show.S01E02.mkv')
    })

    test(`${version}: compressed, locked and cut-over-volumes entries cannot stream`, async () => {
        const packed = await rarWalk(source(build([{ name: 'a.mkv', packed: bytes(1_000), unpacked: 8_000, method: 3 }])))
        assert.equal(packed.kind === 'entries' && bestVideo(packed.entries), null)
        assert.equal(packed.kind === 'entries' && blockerOf(blockedVideo(packed.entries)!), 'compressed')
        const locked = await rarWalk(source(build([{ name: 'a.mkv', packed: bytes(1_000), encrypted: true }])))
        assert.equal(locked.kind === 'entries' && blockerOf(blockedVideo(locked.entries)!), 'encrypted')
        const cutOver = await rarWalk(source(build([{ name: 'a.mkv', packed: bytes(1_000), unpacked: 9_000, splitAfter: true }])))
        assert.ok(cutOver.kind === 'entries' && cutOver.entries[0].split)
        assert.equal(cutOver.kind === 'entries' && bestVideo(cutOver.entries), null)
        const hidden = await rarWalk(source(build([{ name: 'a.mkv', packed: bytes(10) }], { headersLocked: true })))
        assert.equal(hidden.kind, 'locked')
    })

    test(`${version}: cut short, with no end block, or lying about sizes it answers, never throws`, async () => {
        const archive = build([{ name: 'Release.mkv', packed: bytes(5_000) }])
        for (const cut of [0, 3, 7, 8, 9, 20, 40, 70, 100, 2_000]) await rarWalk(source(archive.subarray(0, cut)))
        const noEnd = await rarWalk(source(build([{ name: 'a.mkv', packed: bytes(100) }], { end: false })))
        assert.equal(noEnd.kind, 'entries')
        const failing: ZipSource = { size: archive.length, read: async (offset) => (offset === 0 ? archive.slice(0, 8) : null) }
        assert.equal((await rarWalk(failing)).kind, 'unreadable')
        const throwing: ZipSource = {
            size: archive.length,
            read: async (offset) => {
                if (offset === 0) return archive.slice(0, 8)
                throw new Error('gone')
            },
        }
        assert.equal((await rarWalk(throwing)).kind, 'unreadable')
        // Every byte of the first headers overwritten in turn, with values that lie.
        for (let at = 0; at < 100 && at < archive.length; at++) {
            for (const v of [0, 1, 0x7f, 0x80, 0xff]) {
                const copy = archive.slice()
                copy[at] = v
                await rarWalk(source(copy))
            }
        }
    })

    test(`${version}: more blocks than the limit are named, not opened`, async () => {
        const many = Array.from({ length: MAX_BLOCKS + 5 }, (_, i) => ({ name: `f${i}.txt`, packed: bytes(1) }))
        assert.equal((await rarWalk(source(build(many)))).kind, 'huge')
    })
}

test('signatures are told apart', () => {
    assert.equal(rarVersion(rar4([])), 4)
    assert.equal(rarVersion(rar5([])), 5)
    assert.equal(rarVersion(Uint8Array.of(0x50, 0x4b, 3, 4, 0, 0, 0, 0)), 0)
    assert.equal(rarVersion(new Uint8Array(0)), 0)
    assert.equal(looksLikeRar(Uint8Array.of(0x52, 0x61, 0x72)), false)
})

test('a volume of another cut with the same inner name is refused', () => {
    const part = (splitBefore: boolean, splitAfter: boolean, uncompressedSize = 100): RarEntry =>
        ({ name: 'Release.mkv', method: 0, encrypted: false, compressedSize: splitBefore && splitAfter ? 30 : splitAfter ? 40 : 30, uncompressedSize, dataStart: 10, split: true, splitBefore, splitAfter }) as RarEntry
    const open = (middle: number) => followVolumes(part(false, true), [[part(false, true)], [part(true, true, middle)], [part(true, false)]], [0, 100, 200], [100, 100, 100])
    assert.equal(open(100).kind, 'plays')
    assert.equal(open(105).kind, 'unreadable')
})

test('a volume number is never read out of garbage', () => {
    let seed = 11
    const next = () => (seed = (seed * 1103515245 + 12345) & 0x7fffffff) / 0x7fffffff
    const bodies = [new Uint8Array(0), new Uint8Array(64), new Uint8Array(64).fill(0xff)]
    for (let round = 0; round < 500; round++) bodies.push(Uint8Array.from({ length: Math.floor(next() * 40) }, () => Math.floor(next() * 256)))
    for (const body of bodies) {
        for (const head of [body, Uint8Array.from([0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x01, 0x00, ...body]), Uint8Array.from([0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x00, ...body])]) {
            const n = rarVolumeNumber(head)
            assert.ok(n === null || (Number.isInteger(n) && n >= 1 && n <= 999))
        }
    }
})

test('random bytes after a signature are unreadable or empty, never a throw', async () => {
    let seed = 7
    const next = () => (seed = (seed * 1103515245 + 12345) & 0x7fffffff) / 0x7fffffff
    for (let round = 0; round < 300; round++) {
        const body = Uint8Array.from({ length: Math.floor(next() * 200) }, () => Math.floor(next() * 256))
        for (const sig of [[0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x00], [0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x01, 0x00]]) {
            await rarWalk(source(Uint8Array.from([...sig, ...body])))
        }
    }
})

const SIG5_BYTES = [0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x01, 0x00]
const SIG4_BYTES = [0x52, 0x61, 0x72, 0x21, 0x1a, 0x07, 0x00]
const ENDLESS = Array.from({ length: 9 }, () => 0xff)
const BIGGEST = [0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0x7f]

function fileBody5(nameLength?: number[], unpacked: number[] = vint(1000)): number[] {
    const name = [...enc.encode('Release.mkv')]
    return [...vint(4), ...unpacked, ...vint(0), ...le32(0), ...vint(0), ...vint(0), ...(nameLength ?? vint(name.length)), ...name]
}

test('hostile RAR 5 headers (endless numbers, huge or zero lengths, cut numbers) end at once and are never played', async () => {
    const main = block5(1, 0, new Uint8Array(0), vint(0))
    const data = bytes(50)
    const cases: Record<string, number[]> = {
        'endless header size': [...SIG5_BYTES, 0, 0, 0, 0, ...ENDLESS, ...Array(40).fill(0)],
        'biggest header size': [...SIG5_BYTES, 0, 0, 0, 0, ...BIGGEST, ...Array(40).fill(0)],
        'all 0xFF': [...SIG5_BYTES, ...Array(200).fill(0xff)],
        'name length endless': [...SIG5_BYTES, ...main, ...block5(2, 2, data, fileBody5(ENDLESS))],
        'name length biggest': [...SIG5_BYTES, ...main, ...block5(2, 2, data, fileBody5(BIGGEST))],
        'unpacked endless': [...SIG5_BYTES, ...main, ...block5(2, 2, data, fileBody5(undefined, ENDLESS))],
    }
    // A data size of 2^62 and ones at 2^53: claimed, not held.
    for (const size of [2 ** 62, 2 ** 53, 2 ** 53 - 1, 51]) {
        const header = [...vint(2), ...vint(2), ...vint(size), ...fileBody5()]
        cases[`data size ${size}`] = [...SIG5_BYTES, ...main, ...le32(0), ...vint(header.length), ...header, ...data]
    }
    for (const [label, bytesIn] of Object.entries(cases)) {
        const started = Date.now()
        const walk = await rarWalk(source(Uint8Array.from(bytesIn)))
        assert.ok(Date.now() - started < 3000, label)
        if (walk.kind === 'entries') assert.equal(bestVideo(walk.entries), null, label)
    }
    // Extra area records that lie about their length: none is an encryption record.
    const extras: Record<string, number[]> = {
        'endless length': [...ENDLESS, 1, 0, 0],
        'biggest length': [...BIGGEST, 1, 0, 0],
        'zero length': [0, 1, 0, 0],
        'longer than the area': [0x7f, 2, 0, 0],
        'cut in a number': [0x80],
        'length 1 forever': Array.from({ length: 300 }, (_, i) => (i % 2 === 0 ? 1 : 7)),
        zeros: Array(2000).fill(0),
    }
    for (const [label, extra] of Object.entries(extras)) {
        const walk = await rarWalk(source(Uint8Array.from([...SIG5_BYTES, ...main, ...block5(2, 3, data, fileBody5(), extra)])))
        if (walk.kind === 'entries') assert.equal(walk.entries[0]?.encrypted ?? false, false, label)
    }
    // An honest encryption record among others is still found.
    const honest = [...vint(3), ...vint(9), 0, 0, ...vint(7), ...vint(1), 0, 0, 0, 0, 0, 0]
    const found = await rarWalk(source(Uint8Array.from([...SIG5_BYTES, ...main, ...block5(2, 3, data, fileBody5(), honest)])))
    assert.equal(found.kind === 'entries' && found.entries[0].encrypted, true)
})

test('ten thousand headers end at the block cap, in RAR 4 and 5', async () => {
    const tiny5 = block5(3, 0, new Uint8Array(0), vint(0))
    const five = [...SIG5_BYTES, ...block5(1, 0, new Uint8Array(0), vint(0))]
    for (let i = 0; i < 10_000; i++) five.push(...tiny5)
    const four = [...SIG4_BYTES, 0, 0, 0x73, 0, 0, 13, 0, 0, 0, 0, 0, 0, 0]
    for (let i = 0; i < 10_000; i++) four.push(0, 0, 0x75, 0, 0, 7, 0)
    for (const archive of [five, four]) {
        const started = Date.now()
        const walk = await rarWalk(source(Uint8Array.from(archive)))
        assert.equal(walk.kind, 'huge')
        assert.ok(Date.now() - started < 3000)
    }
})

test('a small stored sample beside a large compressed video is not what plays (core SAMPLE_SHARE)', async () => {
    const archive = rar5([
        { name: 'Sample/sample.mkv', packed: bytes(3_000, 4) },
        { name: 'Release.2160p.mkv', packed: bytes(9_000, 5), unpacked: 400_000, method: 3 },
    ])
    const walked = await rarWalk(source(archive))
    assert.equal(walked.kind, 'entries')
    if (walked.kind !== 'entries') return
    assert.equal(bestVideo(walked.entries), null)
    assert.equal(blockedVideo(walked.entries)?.name, 'Release.2160p.mkv')
})
