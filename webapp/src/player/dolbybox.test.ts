import { test } from 'node:test'
import assert from 'node:assert/strict'
import { addDolby, colrUnknown, dolbyNames, fixColr, saysHlg } from './dolbybox.ts'
import type { DolbyVision } from './dolbyvision.ts'

const bytes = (...parts: (number | string | number[] | Uint8Array)[]) =>
    new Uint8Array(parts.flatMap((p) => (typeof p === 'number' ? [p] : typeof p === 'string' ? [...p].map((c) => c.charCodeAt(0)) : [...p])))
const be32 = (n: number) => [(n >>> 24) & 255, (n >>> 16) & 255, (n >>> 8) & 255, n & 255]
const box = (type: string, ...body: Uint8Array[]): Uint8Array => {
    const inner = bytes(...body)
    return bytes(be32(8 + inner.length), type, inner)
}
const colr = (primaries: number, transfer: number) => box('colr', bytes('nclx', 0, primaries, 0, transfer, 0, 9, 0))
const init = (entry: string, ...children: Uint8Array[]) =>
    bytes(
        box('ftyp', bytes('isom', 0, 0, 0, 0)),
        box('moov', box('mvhd', new Uint8Array(20)), box('trak', box('mdia', box('minf', box('stbl', box('stsd', bytes(0, 0, 0, 0, be32(1)), box(entry, new Uint8Array(78), box('hvcC', new Uint8Array(23)), ...children)), box('stts', new Uint8Array(8)))))), box('trak', box('tkhd', new Uint8Array(4)))),
    )

/** Every box's size adds up: the types in order, or a throw. */
function tree(b: Uint8Array, from = 0, to = b.length): string {
    const out: string[] = []
    let at = from
    while (at < to) {
        const size = ((b[at] << 24) | (b[at + 1] << 16) | (b[at + 2] << 8) | b[at + 3]) >>> 0
        const type = String.fromCharCode(...b.subarray(at + 4, at + 8))
        assert.ok(size >= 8 && at + size <= to, `${type} of ${size} overruns`)
        const inner = ['moov', 'trak', 'mdia', 'minf', 'stbl'].includes(type) ? at + 8 : type === 'stsd' ? at + 16 : /^(hvc1|hev1|dvh1|dvhe)$/.test(type) ? at + 86 : null
        out.push(inner === null ? type : `${type}(${tree(b, inner, at + size)})`)
        at += size
    }
    assert.equal(at, to)
    return out.join(' ')
}

const raw = bytes(1, 0, 10, 53, 0, new Array<number>(19).fill(0))
const dv = (profile: number, more: Partial<DolbyVision> = {}): DolbyVision => ({ codec: `dvh1.0${profile}.06`, profile, level: 6, compatibility: profile === 5 ? 0 : 1, enhancement: false, raw, box: 'dvcC', entry: null, at: null, ...more })

test('the name and the record go into the entry and every box around it grows', () => {
    for (const [profile, type] of [[5, 'dvcC'], [8, 'dvvC']] as const) {
        const before = init('hvc1')
        const after = addDolby(before, `dvh1.0${profile}.06`, dv(profile))
        assert.equal(after.length, before.length + 32)
        assert.equal(tree(after), tree(before).replace('hvc1(hvcC)', `dvh1(hvcC ${type})`))
    }
    assert.match(tree(addDolby(init('hev1'), 'dvhe.05.06', dv(5))), /dvhe\(hvcC dvcC\)/)
})

test('nothing to do gives the input back', () => {
    const b = init('hvc1')
    const done = addDolby(b, 'dvh1.05.06', dv(5))
    assert.equal(addDolby(done, 'dvh1.05.06', dv(5)), done)
    assert.equal(addDolby(b, 'hvc1.2.4.L153', dv(5)), b)
    assert.equal(addDolby(b, 'dvh1.05.06', dv(5, { raw: null })), b)
    const media = bytes(box('moof', new Uint8Array(8)), box('mdat', new Uint8Array(40)))
    assert.equal(addDolby(media, 'dvh1.05.06', dv(5)), media)
    const other = init('avc1')
    assert.equal(addDolby(other, 'dvh1.05.06', dv(5)), other)
})

test('garbage and cut input come back as they were, with no throw', () => {
    const whole = init('hvc1', colr(9, 2))
    const moovEnd = whole.length
    const inputs = [new Uint8Array(0), new Uint8Array(300).fill(0xff), new Uint8Array(300), bytes(be32(1), 'moov', new Array<number>(20).fill(9)), bytes(be32(0xffffffff), 'moov')]
    for (let n = 0; n < moovEnd; n++) inputs.push(whole.slice(0, n))
    for (let i = 0; i < 200; i++) inputs.push(Uint8Array.from({ length: 400 }, () => Math.floor(Math.random() * 256)))
    for (const b of inputs) {
        assert.equal(addDolby(b, 'dvh1.05.06', dv(5)), b)
        assert.equal(fixColr(b, true), b)
        assert.equal(typeof saysHlg(b), 'boolean')
    }
})

test('a colr with an unknown transfer says HLG with the SEI, and goes without it', () => {
    const b = init('hvc1', colr(9, 2))
    assert.equal(colrUnknown(b), true)
    const hlg = fixColr(b, true)
    assert.equal(hlg.length, b.length)
    assert.equal(colrUnknown(hlg), false)
    assert.equal(hlg.filter((v, i) => v !== b[i]).length, 1)
    assert.ok(hlg.includes(18))
    assert.equal(tree(fixColr(b, false)), tree(init('hvc1')))
    // PQ, HLG as the header says it, and SDR are not touched.
    for (const [primaries, transfer] of [[9, 16], [9, 18], [9, 14], [1, 1], [1, 2]]) {
        const same = init('hvc1', colr(primaries, transfer))
        assert.equal(colrUnknown(same), false)
        assert.equal(fixColr(same, true), same)
    }
})

test('the HLG SEI is found in a packet, by length or by start code', () => {
    const sei = (value: number) => bytes(39 << 1, 1, 147, 1, value, 0x80)
    const framed = (nal: Uint8Array) => bytes(be32(nal.length), nal)
    const aud = bytes(35 << 1, 1, 0x50)
    assert.equal(saysHlg(bytes(framed(aud), framed(sei(18)))), true)
    assert.equal(saysHlg(framed(sei(16))), false)
    assert.equal(saysHlg(bytes(0, 0, 0, 1, aud, 0, 0, 1, sei(18))), true)
    // Another payload before it.
    assert.equal(saysHlg(framed(bytes(39 << 1, 1, 5, 2, 7, 7, 147, 1, 18, 0x80))), true)
    assert.equal(saysHlg(framed(bytes(39 << 1, 1, 255, 255, 255, 255, 255))), false)
})

test('the name ladder: yes, no and throw, on webOS, Tizen and a computer', () => {
    const lg = 'Mozilla/5.0 (Web0S; Linux/SmartTV)'
    const yes = () => true
    const no = () => false
    const boom = () => {
        throw new Error('no')
    }
    assert.deepEqual(dolbyNames(dv(5), yes, 'Chrome'), ['dvh1.05.06', 'dvhe.05.06'])
    assert.deepEqual(dolbyNames(dv(8), (m) => m.includes('dvhe'), 'Chrome'), ['dvhe.08.06'])
    assert.deepEqual(dolbyNames(dv(5), no, 'Chrome'), [])
    assert.deepEqual(dolbyNames(dv(5), boom, 'Chrome'), [])
    assert.deepEqual(dolbyNames(dv(5), no, lg), ['dvh1.05.06', 'dvhe.05.06'])
    assert.deepEqual(dolbyNames(dv(5), yes, 'SMART-TV; Tizen 6.0'), [])
    assert.deepEqual(dolbyNames(dv(7, { enhancement: true }), yes, lg), [])
    assert.deepEqual(dolbyNames(dv(10), yes, lg), [])
    assert.deepEqual(dolbyNames(dv(5, { raw: null }), yes, lg), [])
    assert.deepEqual(dolbyNames(null, yes, lg), [])
})
