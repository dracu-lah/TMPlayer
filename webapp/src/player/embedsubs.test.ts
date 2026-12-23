import assert from 'node:assert/strict'
import { test } from 'node:test'
import { deflateSync } from 'node:zlib'
import type { MediaFile } from '../stream/reader.ts'
import { AHEAD_BYTES, cueText, ownChoice, readSubTracks, SubReader, SubWalker, type SubCue } from './embedsubs.ts'

// ---- a small Matroska writer ---------------------------------------------------------------

type Part = Uint8Array
const cat = (...parts: Part[]) => new Uint8Array(Buffer.concat(parts))
const idBytes = (id: number) => {
    const out: number[] = []
    for (let v = id; v; v = Math.floor(v / 256)) out.unshift(v % 256)
    return Uint8Array.from(out)
}
/** A size as an 8 byte vint. */
const sizeBytes = (n: number) => {
    const b = new Uint8Array(8)
    new DataView(b.buffer).setBigUint64(0, BigInt(n))
    b[0] = 0x01
    return b
}
const el = (id: number, ...body: Part[]) => {
    const b = cat(...body)
    return cat(idBytes(id), sizeBytes(b.length), b)
}
const unknown = (id: number, ...body: Part[]) => cat(idBytes(id), Uint8Array.from([0x01, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff]), ...body)
const num = (id: number, v: number, width = 4) => {
    const b = new Uint8Array(width)
    for (let i = width - 1; i >= 0; i--, v = Math.floor(v / 256)) b[i] = v % 256
    return el(id, b)
}
const str = (id: number, s: string) => el(id, new TextEncoder().encode(s))
const float = (id: number, v: number) => {
    const b = new Uint8Array(8)
    new DataView(b.buffer).setFloat64(0, v)
    return el(id, b)
}
const bytes = (s: string) => new TextEncoder().encode(s)

const block = (track: number, rel: number, data: Part, flags = 0x80) => cat(Uint8Array.from([0x80 | track, (rel >> 8) & 0xff, rel & 0xff, flags]), data)
const simple = (track: number, rel: number, text: string | Part) => el(0xa3, block(track, rel, typeof text === 'string' ? bytes(text) : text))
const group = (track: number, rel: number, text: string, duration: number) => el(0xa0, el(0xa1, block(track, rel, bytes(text), 0)), num(0x9b, duration))
const cluster = (timeMs: number, ...blocks: Part[]) => el(0x1f43b675, num(0xe7, timeMs), ...blocks)

const track = (n: number, codec: string, ...more: Part[]) => el(0xae, num(0xd7, n, 1), num(0x83, 17, 1), str(0x86, codec), ...more)
const video = el(0xae, num(0xd7, 1, 1), num(0x83, 1, 1), str(0x86, 'V_MPEG4/ISO/AVC'))

interface Build {
    tracks: Part[]
    clusters: Part[]
    /** Cue times in ms, one per cluster in order; no Cues when absent. */
    cues?: number[]
    durationMs?: number
}

function mkv({ tracks, clusters, cues, durationMs = 60_000 }: Build): Uint8Array {
    const info = el(0x1549a966, num(0x2ad7b1, 1_000_000), float(0x4489, durationMs))
    const list = el(0x1654ae6b, video, ...tracks)
    // SeekHead with fixed widths, so its length does not depend on the position it holds.
    const seekHead = (cuesAt: number) => el(0x114d9b74, el(0x4dbb, num(0x53ab, 0x1c53bb6b), num(0x53ac, cuesAt, 8)))
    const headLength = (cues ? seekHead(0).length : 0) + info.length + list.length
    const at: number[] = []
    let pos = headLength
    for (const c of clusters) (at.push(pos), (pos += c.length))
    const cueElement = cues ? el(0x1c53bb6b, ...cues.map((t, i) => el(0xbb, num(0xb3, t), el(0xb7, num(0xf7, 1, 1), num(0xf1, at[i], 8))))) : new Uint8Array(0)
    const segment = el(0x18538067, cues ? seekHead(pos) : new Uint8Array(0), info, list, ...clusters, cueElement)
    return cat(el(0x1a45dfa3, str(0x4282, 'matroska')), segment)
}

function file(data: Uint8Array) {
    const reads: [number, number][] = []
    const f = {
        size: data.length,
        waiting: false,
        reads,
        read: async (start: number, end: number) => (reads.push([start, end]), data.subarray(start, Math.min(end, data.length))),
    }
    return f as unknown as MediaFile & { reads: [number, number][] }
}

async function all(data: Uint8Array, from = 0) {
    const f = file(data)
    const info = await readSubTracks(f)
    assert.ok(info)
    const w = new SubWalker(f, info)
    if (from) await w.seek(from)
    const cues: SubCue[] = []
    for (let n = 0; n < 10_000; n++) {
        const s = await w.step()
        if (!s) return { info, cues, f }
        cues.push(...s.cues)
    }
    throw new Error('the walk does not end')
}

const said = (cues: SubCue[]) => cues.map((c) => [c.track, c.start, c.end, c.text])

// ---- tests ---------------------------------------------------------------------------------

test('SRT and ASS tracks are listed with name, language and flags, and their lines read', async () => {
    const data = mkv({
        tracks: [track(2, 'S_TEXT/UTF8', str(0x536e, 'English'), str(0x22b59c, 'eng')), track(3, 'S_TEXT/ASS', str(0x22b59d, 'he'), num(0x55aa, 1, 1), num(0x88, 0, 1))],
        clusters: [cluster(0, simple(1, 0, 'picture'), group(2, 1000, '<i>Hello</i> <font color="red">there</font>', 1500), group(3, 2000, '0,0,Default,,0,0,0,,{\\an8}שלום\\NOK.', 1000)), cluster(5000, simple(2, 500, 'a < b & c'), group(3, 0, '1,0,D,,0,0,0,,{\\p1}m 0 0', 1000))],
    })
    const { info, cues } = await all(data)
    assert.deepEqual(
        info.tracks.map((t) => [t.number, t.codec, t.name, t.language, t.isDefault, t.forced]),
        [
            [2, 'srt', 'English', 'eng', true, false],
            [3, 'ass', '', 'he', false, true],
        ],
    )
    assert.equal(info.picture, false)
    assert.deepEqual(said(cues), [
        [2, 1, 2.5, '<i>Hello</i> there'],
        [3, 2, 3, 'שלום\nOK.'],
        [2, 5.5, 9.5, 'a < b &amp; c'],
    ])
})

test('picture tracks are said, not listed', async () => {
    const info = await readSubTracks(file(mkv({ tracks: [track(2, 'S_HDMV/PGS'), track(3, 'S_VOBSUB')], clusters: [cluster(0)] })))
    assert.deepEqual([info?.tracks.length, info?.picture], [0, true])
})

test('header removal and zlib are undone; encryption and other scopes leave the track out', async () => {
    const enc = (...body: Part[]) => el(0x6d80, el(0x6240, ...body))
    const data = mkv({
        tracks: [
            track(2, 'S_TEXT/UTF8', enc(el(0x5034, num(0x4254, 3, 1), el(0x4255, bytes('He'))))),
            track(3, 'S_TEXT/UTF8', enc(el(0x5034))),
            track(4, 'S_TEXT/UTF8', enc(num(0x5033, 1, 1))),
        ],
        clusters: [cluster(0, simple(2, 0, 'llo'), simple(3, 0, new Uint8Array(deflateSync('squeezed'))), simple(3, 100, bytes('not zlib')), simple(3, 200, new Uint8Array(deflateSync('x'.repeat(1_000_000)))))],
    })
    const { info, cues } = await all(data)
    assert.deepEqual(info.tracks.map((t) => t.number), [2, 3])
    assert.deepEqual(cues.map((c) => c.text), ['Hello', 'squeezed'])
})

test('laced blocks are passed over, unknown size clusters walked', async () => {
    const laced = el(0xa3, block(2, 0, bytes('\x01\x02abcd'), 0x82))
    const data = mkv({
        tracks: [track(2, 'S_TEXT/UTF8')],
        clusters: [unknown(0x1f43b675, num(0xe7, 0), laced, simple(2, 10, 'one')), unknown(0x1f43b675, num(0xe7, 1000), simple(2, 0, 'two'))],
    })
    assert.deepEqual((await all(data)).cues.map((c) => [c.start, c.text]), [
        [0.01, 'one'],
        [1, 'two'],
    ])
})

/** Clusters a second apart, each with a line and `padding` bytes of picture. */
const long = (seconds: number, padding = 0, withCues = true) =>
    mkv({
        tracks: [track(2, 'S_TEXT/UTF8')],
        clusters: Array.from({ length: seconds }, (_, i) => cluster(i * 1000, simple(1, 0, new Uint8Array(padding)), simple(2, 0, `line ${i}`))),
        cues: withCues ? Array.from({ length: seconds }, (_, i) => i * 1000) : undefined,
        durationMs: seconds * 1000,
    })

test('a seek goes by the Cues, and without them by the share of the file', async () => {
    const withCues = await all(long(100, 50_000), 60)
    assert.equal(withCues.cues[0].text, 'line 60')
    assert.ok(!withCues.f.reads.some(([a]) => a > 500_000 && a < 2_000_000), 'nothing between the head and the place asked for')
    const without = await all(long(100, 50_000, false), 60)
    assert.ok(without.cues[0].start <= 60 && without.cues[0].start > 30, `landed at ${without.cues[0].start}`)
    assert.equal(without.cues[without.cues.length - 1].text, 'line 99')
})

test('the reader stays near the clock, in seconds and in bytes, and adds nothing twice', async () => {
    const f = file(long(300))
    const r = new SubReader(new SubWalker(f, (await readSubTracks(f))!))
    const drain = async (time: number) => {
        const got: string[] = []
        for (let n = 0; n < 1000; n++) {
            const cues = await r.more(time)
            if (!cues) return got
            got.push(...cues.map((c) => c.text))
        }
        throw new Error('no end')
    }
    const first = await drain(0)
    assert.deepEqual([first[0], first[first.length - 1]], ['line 0', 'line 31'])
    assert.deepEqual(await drain(0), [])
    const slow = new SubReader(new SubWalker(f, (await readSubTracks(f))!))
    while (await slow.more(5, true)) {}
    assert.equal((await slow.more(5))?.[0]?.text, 'line 7', 'a starved player is not read past its clock')
    const later = await drain(200)
    assert.deepEqual([later[0], later[later.length - 1]], ['line 190', 'line 231'])
    // Back into what was read before a jump: walked again, only what was not seen comes.
    assert.deepEqual((await drain(15)).slice(0, 1), ['line 32'])

    const big = file(long(40, 1024 * 1024))
    const walker = new SubWalker(big, (await readSubTracks(big))!)
    const reader = new SubReader(walker)
    while (await reader.more(0)) {}
    assert.ok(walker.next < AHEAD_BYTES + 2 * 1024 * 1024, `walked to ${walker.next}`)
})

test('garbage and cut files never throw and always end', async () => {
    for (const data of [new Uint8Array(0), bytes('not a video at all'), new Uint8Array(4096).fill(0xff), cat(el(0x1a45dfa3), bytes('junk'))]) assert.equal(await readSubTracks(file(data)), null)
    const whole = long(20, 100)
    for (let cut = 1; cut < whole.length; cut += 97) {
        const f = file(whole.subarray(0, cut))
        const info = await readSubTracks(f)
        if (!info) continue
        const w = new SubWalker(f, info)
        await w.seek(10)
        for (let n = 0; await w.step(); n++) assert.ok(n < 100)
    }
    let seed = 7
    const random = () => (seed = (seed * 48271) % 2147483647)
    for (let round = 0; round < 400; round++) {
        const bad = whole.slice()
        for (let i = 0; i < 8; i++) bad[40 + (random() % (bad.length - 40))] = random() & 0xff
        const f = file(bad)
        const info = await readSubTracks(f)
        if (!info) continue
        const w = new SubWalker(f, info)
        await w.seek(random() % 30)
        for (let n = 0; await w.step(); n++) assert.ok(n < 200, `round ${round}`)
    }
})

test('a read the player dropped is left to be tried again', async () => {
    const data = long(5)
    const f = file(data)
    const w = new SubWalker(f, (await readSubTracks(f))!)
    const read = f.read
    f.read = async () => {
        throw new DOMException('dropped', 'AbortError')
    }
    const fresh = new SubWalker(f, w.info)
    await assert.rejects(fresh.step())
    f.read = read
    assert.equal((await fresh.step())?.cues[0].text, 'line 0')
})

test('the file\'s own choice: a default that is not forced, else the forced one of the sound', () => {
    const t = (isDefault: boolean, forced: boolean, language = '') => ({ isDefault, forced, language })
    assert.equal(ownChoice([t(false, false), t(true, false)], ''), 1)
    assert.equal(ownChoice([t(true, true, 'eng'), t(false, false)], 'eng'), 0)
    assert.equal(ownChoice([t(false, true, 'fr'), t(false, false)], 'en'), -1)
    assert.equal(ownChoice([], 'en'), -1)
})

test('cue text: tags, blank lines and ASS breaks', () => {
    assert.equal(cueText('srt', 'a\r\n\r\n<B>b</B><x y="1">\0'), 'a\n<b>b</b>')
    assert.equal(cueText('ass', '0,0,D,,0,0,0,,one, two\\hthree'), 'one, two three')
    assert.equal(cueText('vtt', '<v Ann>hi'), '<v Ann>hi')
})
