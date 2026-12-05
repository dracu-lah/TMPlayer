// "Choose your own picture" on the web: which file is taken, by its bytes, and the cut. Garbage never throws.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { cropFor, fits, MAX_COUNT, MAX_FILE_BYTES, probe, putAll } from './ownPoster.ts'
import { prepare } from './ownPosterFile.ts'

const be32 = (v: number) => [(v >>> 24) & 255, (v >>> 16) & 255, (v >>> 8) & 255, v & 255]
const ascii = (s: string) => [...s].map((c) => c.charCodeAt(0))

function png(width: number, height: number, animated = false): Uint8Array<ArrayBuffer> {
    const chunk = (type: string, data: number[]) => [...be32(data.length), ...ascii(type), ...data, 0, 0, 0, 0]
    return Uint8Array.from([
        0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
        ...chunk('IHDR', [...be32(width), ...be32(height), 8, 2, 0, 0, 0]),
        ...(animated ? chunk('acTL', new Array(8).fill(0)) : []),
        ...chunk('IDAT', [0, 0, 0, 0]),
        ...chunk('IEND', []),
    ])
}

function jpeg(width: number, height: number, orientation?: number): Uint8Array<ArrayBuffer> {
    const exif =
        orientation === undefined
            ? []
            : (() => {
                  const tiff = [0x4d, 0x4d, 0, 0x2a, 0, 0, 0, 8, 0, 1, 0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, orientation, 0, 0, 0, 0, 0, 0]
                  const body = [...ascii('Exif'), 0, 0, ...tiff]
                  return [0xff, 0xe1, (body.length + 2) >> 8, (body.length + 2) & 255, ...body]
              })()
    return Uint8Array.from([0xff, 0xd8, ...exif, 0xff, 0xc0, 0, 17, 8, height >> 8, height & 255, width >> 8, width & 255, 3, ...new Array(9).fill(0)])
}

function webp(kind: 'VP8L' | 'VP8X', width: number, height: number, animated = false): Uint8Array<ArrayBuffer> {
    const head = [...ascii('RIFF'), 0, 0, 0, 0, ...ascii('WEBP'), ...ascii(kind)]
    if (kind === 'VP8L') {
        const bits = ((width - 1) | ((height - 1) << 14)) >>> 0
        return Uint8Array.from([...head, 5, 0, 0, 0, 0x2f, bits & 255, (bits >>> 8) & 255, (bits >>> 16) & 255, (bits >>> 24) & 255])
    }
    const w = width - 1
    const h = height - 1
    return Uint8Array.from([...head, 10, 0, 0, 0, animated ? 2 : 0, 0, 0, 0, w & 255, (w >> 8) & 255, (w >> 16) & 255, h & 255, (h >> 8) & 255, (h >> 16) & 255])
}

test('a jpeg, a png and a webp are read by their bytes', () => {
    assert.deepEqual(probe(jpeg(1200, 1800)), { ok: true, kind: 'jpeg', width: 1200, height: 1800, orientation: 1 })
    assert.deepEqual(probe(png(800, 1200)), { ok: true, kind: 'png', width: 800, height: 1200, orientation: 1 })
    assert.deepEqual(probe(webp('VP8L', 640, 960)), { ok: true, kind: 'webp', width: 640, height: 960, orientation: 1 })
    assert.deepEqual(probe(webp('VP8X', 100, 150)), { ok: true, kind: 'webp', width: 100, height: 150, orientation: 1 })
})

test('animated pictures, gifs, text and video are refused whatever they are named', () => {
    assert.deepEqual(probe(png(500, 750, true)), { ok: false, why: 'animated' })
    assert.deepEqual(probe(webp('VP8X', 500, 750, true)), { ok: false, why: 'animated' })
    for (const junk of [ascii('GIF89a'), ascii('<svg/>'), ascii('hello world'), [0, 0, 0, 0x18, 0x66, 0x74, 0x79, 0x70, 0, 0, 0, 0]]) {
        assert.deepEqual(probe(Uint8Array.from([...junk, ...new Array(30).fill(65)])), { ok: false, why: 'type' })
    }
    assert.deepEqual(probe(new Uint8Array(0)), { ok: false, why: 'empty' })
})

test('the size caps: the file in bytes, the picture in pixels, a speck and a strip', () => {
    assert.deepEqual(probe(jpeg(500, 750), MAX_FILE_BYTES + 1), { ok: false, why: 'big' })
    assert.equal(probe(jpeg(500, 750), MAX_FILE_BYTES).ok, true)
    assert.deepEqual(probe(png(9000, 6000)), { ok: false, why: 'pixels' })
    assert.deepEqual(probe(png(16_385, 10)), { ok: false, why: 'pixels' })
    assert.deepEqual(probe(png(0xffffffff, 0xffffffff)), { ok: false, why: 'pixels' })
    assert.deepEqual(probe(png(0, 100)), { ok: false, why: 'damaged' })
    assert.deepEqual(probe(png(16, 16)), { ok: false, why: 'small' })
    assert.deepEqual(probe(png(10_000, 40)), { ok: false, why: 'small' })
})

test('the exif turn swaps the sides', () => {
    const turned = probe(jpeg(1000, 600, 6))
    assert.deepEqual(turned, { ok: true, kind: 'jpeg', width: 600, height: 1000, orientation: 6 })
    assert.equal((probe(jpeg(1000, 600, 9)) as { orientation: number }).orientation, 1)
})

test('the cut is the centre at two by three, never scaled up', () => {
    assert.deepEqual(cropFor(1000, 3000), { x: 0, y: 750, width: 1000, height: 1500, outWidth: 500, outHeight: 750 })
    assert.deepEqual(cropFor(3000, 1000), { x: 1167, y: 0, width: 666, height: 1000, outWidth: 500, outHeight: 750 })
    assert.deepEqual(cropFor(200, 300), { x: 0, y: 0, width: 200, height: 300, outWidth: 200, outHeight: 300 })
    assert.equal(cropFor(0, 10), null)
    assert.equal(cropFor(Number.NaN, 10), null)
})

test('the limit counts new pictures only, so a replacement at the limit fits', () => {
    assert.equal(fits(MAX_COUNT, 0), true)
    assert.equal(fits(MAX_COUNT, 1), false)
    assert.equal(fits(MAX_COUNT - 1, 1), true)
})

test('garbage and cut off headers never throw', () => {
    let seed = 37
    const next = () => (seed = (seed * 1103515245 + 12345) & 0x7fffffff)
    const seeds = [jpeg(500, 750), png(500, 750), webp('VP8L', 500, 750), webp('VP8X', 500, 750)]
    for (let round = 0; round < 2000; round++) {
        let bytes: Uint8Array
        if (round % 2 === 0) bytes = Uint8Array.from({ length: next() % 80 }, () => next() & 255)
        else {
            const base = seeds[round % seeds.length]
            bytes = base.slice(0, (next() % base.length) + 1)
            for (let i = next() % 4; i > 0; i--) bytes[next() % bytes.length] = next() & 255
        }
        const result = probe(bytes)
        if (result.ok) {
            assert.ok(result.width >= 1 && result.height >= 1 && result.width <= 16_384 && result.height <= 16_384)
            assert.ok(cropFor(result.width, result.height))
        }
    }
})

test('prepare refuses an empty, huge, wrong and animated file before any decoding, and a decode failure is a plain refusal', async () => {
    const draw = async () => {
        throw new Error('the decoder must not be reached')
    }
    assert.deepEqual(await prepare(new Blob([]), draw), { ok: false, why: 'empty' })
    assert.deepEqual(await prepare(new Blob([new Uint8Array(MAX_FILE_BYTES + 1)]), draw), { ok: false, why: 'big' })
    assert.deepEqual(await prepare(new Blob(['not a picture']), draw), { ok: false, why: 'type' })
    assert.deepEqual(await prepare(new Blob([png(500, 750, true)]), draw), { ok: false, why: 'animated' })
    // A good header whose decode fails (damaged past it, out of memory): plain "damaged", nothing thrown.
    assert.deepEqual(await prepare(new Blob([jpeg(500, 750)]), draw), { ok: false, why: 'damaged' })
    const out = new Blob(['jpeg'])
    const done = await prepare(new Blob([png(500, 750)]), async () => out)
    assert.equal(done.ok && done.jpeg, out)
})

test('putAll is all or none: a failure after the second of three copies removes the new blobs, never an old one', async () => {
    const blobs = new Map<string, string>([['b', 'old']])
    const put = async (key: string) => {
        if (key === 'c') throw new Error('quota')
        blobs.set(key, 'new')
    }
    const drop = async (key: string) => void blobs.delete(key)
    await assert.rejects(putAll(['a', 'b', 'c'], new Set(['b']), put, drop), /quota/)
    // 'a' was new and is gone; 'b' was already kept (its blob is the replacement, still listed); 'c' never landed.
    assert.deepEqual([...blobs.keys()].sort(), ['b'])
    // A clean run writes every key and says which.
    const ok = new Map<string, string>()
    assert.deepEqual(await putAll(['x', 'y'], new Set(), async (k) => void ok.set(k, '1'), drop), ['x', 'y'])
    assert.deepEqual([...ok.keys()], ['x', 'y'])
    // A failing drop never hides the original failure.
    await assert.rejects(putAll(['a', 'c'], new Set(), put, async () => { throw new Error('drop failed') }), /quota/)
})
