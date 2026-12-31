import { test } from 'node:test'
import assert from 'node:assert/strict'
import { decodesDolbyVision, dolbyNoteDue, dolbyPart, needsNote, readDolbyVision } from './dolbyvision.ts'
import type { MediaFile } from '../stream/reader'

const bytes = (...parts: (number | string | number[] | Uint8Array)[]) =>
    new Uint8Array(parts.flatMap((p) => (typeof p === 'number' ? [p] : typeof p === 'string' ? [...p].map((c) => c.charCodeAt(0)) : [...p])))
const be32 = (n: number) => [(n >>> 24) & 255, (n >>> 16) & 255, (n >>> 8) & 255, n & 255]

const file = (b: Uint8Array) => ({ size: b.length, read: async (from: number, to: number) => b.slice(from, to) }) as unknown as MediaFile

/** A DOVIDecoderConfigurationRecord at level 6. */
const dovi = (profile: number, compatibility: number, enhancement = 0) => bytes(1, 0, profile << 1, (6 << 3) | 4 | (enhancement << 1) | 1, compatibility << 4, new Array<number>(19).fill(0))

const box = (type: string, ...body: Uint8Array[]): Uint8Array => {
    const inner = bytes(...body)
    return bytes(be32(8 + inner.length), type, inner)
}
const mp4 = (entry: string, ...children: Uint8Array[]) =>
    bytes(box('ftyp', bytes('isom', 0, 0, 0, 0)), box('mdat', new Uint8Array(64)), box('moov', box('trak', box('mdia', box('minf', box('stbl', box('stsd', bytes(0, 0, 0, 0, be32(1)), box(entry, new Uint8Array(78), ...children))))))))

const el = (id: number[], ...body: Uint8Array[]) => {
    const inner = bytes(...body)
    return bytes(id, 0x10, be32(inner.length).slice(1), inner)
}
const mkv = (record: Uint8Array | null, codec = 'V_MPEGH/ISO/HEVC') => {
    const mapping = record ? el([0x41, 0xe4], el([0x41, 0xe7], bytes('dvcC')), el([0x41, 0xed], record)) : new Uint8Array(0)
    const tracks = el([0x16, 0x54, 0xae, 0x6b], el([0xae], el([0x86], bytes(codec)), mapping))
    return bytes(el([0x1a, 0x45, 0xdf, 0xa3]), el([0x18, 0x53, 0x80, 0x67], el([0x15, 0x49, 0xa9, 0x66]), tracks))
}

/** The codec of a video that needs the note, else null. */
const only = async (b: Uint8Array) => {
    const dv = await readDolbyVision(file(b))
    return dv && needsNote(dv) ? dv.codec : null
}

test('profile 5 and a single layer with no compatible base are found', async () => {
    assert.equal(await only(mp4('dvh1', box('dvcC', dovi(5, 0)))), 'dvh1.05.06')
    assert.equal(await only(mp4('hvc1', box('dvcC', dovi(5, 0)))), 'dvh1.05.06')
    assert.equal(await only(mp4('hev1', box('dvvC', dovi(8, 0)))), 'dvh1.08.06')
    assert.equal(await only(mp4('dvhe')), 'dvh1.05.06')
    assert.equal(await only(mkv(dovi(5, 0))), 'dvh1.05.06')
})

test('a compatible base, plain HEVC and other codecs get nothing', async () => {
    for (const [profile, compatibility, enhancement] of [[8, 1, 0], [8, 4, 0], [7, 6, 1], [7, 0, 1]]) {
        assert.equal(await only(mp4('hvc1', box('dvvC', dovi(profile, compatibility, enhancement)))), null)
        assert.equal(await only(mkv(dovi(profile, compatibility, enhancement))), null)
    }
    assert.equal(await only(mp4('dvh1', box('dvvC', dovi(8, 1)))), null)
    assert.equal(await only(mp4('hvc1', box('hvcC', new Uint8Array(23)))), null)
    assert.equal(await only(mp4('avc1')), null)
    assert.equal(await only(mkv(null)), null)
    assert.equal(await only(mkv(dovi(5, 0), 'V_VP9')), null)
    assert.equal(await only(mp4('av01')), null)
})

test('garbage and truncated boxes are not Dolby Vision and do not throw', async () => {
    assert.equal(await only(new Uint8Array(0)), null)
    assert.equal(await only(new Uint8Array(500).fill(0xff)), null)
    assert.equal(await only(bytes(be32(16), 'ftyp', new Array<number>(8).fill(0), be32(0xffffffff), 'moov', new Array<number>(40).fill(7))), null)
    // A record too short to say, and a box that claims more than its entry holds.
    assert.equal(await only(mp4('hvc1', box('dvcC', bytes(1, 0, 10)))), null)
    assert.equal(await only(mp4('hvc1', bytes(be32(4000), 'dvcC', dovi(5, 0)))), null)
    assert.equal(await only(mkv(bytes(1, 0))), null)
    for (const whole of [mp4('hvc1', box('dvcC', dovi(5, 0))), mkv(dovi(5, 0))])
        for (let n = 0; n < whole.length - 24; n++) assert.equal(await only(whole.slice(0, n)), null, `cut at ${n}`)
    const failing = { size: 100, read: async () => Promise.reject(new Error('gone')) } as unknown as MediaFile
    assert.equal(await readDolbyVision(failing), null)
})

test('only the element playing the file can decode it, and an LG TV is not second guessed', () => {
    const dv = { codec: 'dvh1.05.06' }
    const yes = () => 'probably'
    const no = () => ''
    assert.equal(decodesDolbyVision(dv, 'native', yes, 'Safari'), true)
    assert.equal(decodesDolbyVision(dv, 'remux', yes, 'Safari'), false)
    assert.equal(decodesDolbyVision(dv, 'movi', yes, 'Chrome'), false)
    assert.equal(decodesDolbyVision(dv, 'native', no, 'Chrome'), false)
    assert.equal(decodesDolbyVision(dv, 'native', no, 'SMART-TV; Tizen 6.0'), false)
    assert.equal(decodesDolbyVision(dv, 'native', no, 'Web0S; SmartTV'), true)
})

test('the note is due once for each video', () => {
    const shown = new Set<string>()
    const dv = { codec: 'dvh1.05.06', profile: 5, level: 6, compatibility: 0, enhancement: false, raw: null, box: null, entry: null, at: null }
    assert.equal(dolbyNoteDue(shown, 'a', null, false), false)
    assert.equal(dolbyNoteDue(shown, 'a', { ...dv, profile: 8, compatibility: 1 }, false), false)
    assert.equal(dolbyNoteDue(shown, 'a', dv, true), false)
    assert.equal(dolbyNoteDue(shown, 'a', dv, false), true)
    assert.equal(dolbyNoteDue(shown, 'a', dv, false), false)
    assert.equal(dolbyNoteDue(shown, 'b', dv, false), true)
})

test('every profile gives its record, with where the MP4 entry name sits', async () => {
    for (const [profile, compatibility, enhancement] of [[5, 0, 0], [7, 6, 1], [8, 1, 0], [8, 4, 0], [10, 1, 0], [10, 0, 0]]) {
        for (const b of [mp4('hvc1', box('dvvC', dovi(profile, compatibility, enhancement))), mkv(dovi(profile, compatibility, enhancement))]) {
            const dv = (await readDolbyVision(file(b)))!
            assert.deepEqual([dv.profile, dv.level, dv.compatibility, dv.enhancement, dv.raw!.length], [profile, 6, compatibility, !!enhancement, 24])
        }
    }
    const b = mp4('dvh1', box('dvcC', dovi(5, 0)))
    const dv = (await readDolbyVision(file(b)))!
    assert.equal(String.fromCharCode(...b.subarray(dv.at!, dv.at! + 4)), 'dvh1')
    assert.deepEqual([dv.entry, dv.box], ['dvh1', 'dvcC'])
})

test('the details line says what was read of the record, and nothing of ordinary files', async () => {
    const dv = (await readDolbyVision(file(mp4('hvc1', box('dvvC', dovi(8, 1))))))!
    const main10 = 'hvc1.2.4.L150.90'
    assert.equal(dolbyPart(dv, 'found', main10, 'MP4'), 'Dolby Vision 8.1')
    assert.equal(dolbyPart(dv, 'found', main10, 'Matroska', 'left out'), 'Dolby Vision 8.1 left out')
    assert.equal(dolbyPart(null, 'none', main10, 'MP4'), 'Dolby Vision: no record in the file')
    assert.equal(dolbyPart(null, 'late', 'av01.0.13M.10', 'Matroska'), 'Dolby Vision: record came late')
    for (const [vcodec, container] of [['hvc1.1.6.L120.90', 'MP4'], ['av01.0.08M.08', 'MP4'], ['avc1.640028', 'Matroska'], [main10, 'MPEG Transport Stream'], [null, 'MP4']] as const)
        assert.equal(dolbyPart(null, 'none', vcodec, container), '')
})

test('AV1: profile 10.0 has no plain picture, 10.1 and 10.4 do, and a dav1 entry counts', async () => {
    for (const make of [(r: Uint8Array) => mp4('av01', box('dvvC', r)), (r: Uint8Array) => mp4('dav1', box('dvvC', r)), (r: Uint8Array) => mkv(r, 'V_AV1')]) {
        assert.equal(await only(make(dovi(10, 0))), 'dav1.10.06')
        assert.equal(await only(make(dovi(10, 1))), null)
        assert.equal(await only(make(dovi(10, 4))), null)
    }
    assert.equal(await only(mp4('dav1')), 'dav1.10.06')
    const webos = 'Web0S; SmartTV'
    assert.equal(decodesDolbyVision({ codec: 'dav1.10.06' }, 'native', () => '', webos), false)
})
