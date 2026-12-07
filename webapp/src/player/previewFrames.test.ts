import assert from 'node:assert/strict'
import { test } from 'node:test'
import { readFileSync } from 'node:fs'
import { better, clampMs, coverTile, cycleTiles, faceOf, fitTiles, FrameRing, jpegSize, LONE_TILE_MS, MAX_TILES, nearHint, pickFrame, pickHeld, Shelf, stillTile, tileFor } from './previewFrames.ts'

test('pickHeld: the slot that holds the moment is exact, else the nearest, earlier wins a tie', () => {
    assert.deepEqual(pickHeld(4000, [0, 3000, 9000]), { atMs: 3000, exact: true })
    assert.deepEqual(pickHeld(7000, [0, 9000]), { atMs: 9000, exact: false })
    assert.deepEqual(pickHeld(6000, [0, 9001]), { atMs: 0, exact: false })
    assert.deepEqual(pickHeld(6000, [0, 9000]), { atMs: 9000, exact: false })
    assert.equal(pickHeld(5, []), null)
})

test('garbage times and empty frames give no frame', () => {
    for (const bad of [NaN, Infinity, -Infinity, undefined as unknown as number, '1' as unknown as number]) {
        assert.equal(pickHeld(bad, [0]), null)
        assert.equal(tileFor([{ t: 0, x: 0, y: 0 }], bad), null)
        assert.equal(clampMs(bad, 1000), null)
    }
    assert.equal(pickHeld(10, [NaN, -5, Infinity]), null)
    assert.equal(tileFor([], 100), null)
    assert.equal(pickFrame(100, 1000, [], new FrameRing(() => {})), null)
    assert.equal(faceOf(null), 'time')
})

test('clampMs keeps the moment inside the video', () => {
    assert.equal(clampMs(-5, 1000), 0)
    assert.equal(clampMs(5000, 1000), 999)
    assert.equal(clampMs(5000, 0), 5000)
})

test('tileFor: exact inside, nearest before the first and past the last step', () => {
    const tiles = [{ t: 2, x: 0, y: 0 }, { t: 4, x: 1, y: 0 }, { t: 6, x: 2, y: 0 }]
    assert.deepEqual(tileFor(tiles, 5000), { atMs: 4000, exact: true, x: 1, y: 0 })
    assert.equal(tileFor(tiles, 500)?.exact, false)
    assert.equal(tileFor(tiles, 7999)?.exact, true)
    assert.equal(tileFor(tiles, 8000)?.exact, false)
    assert.equal(tileFor(tiles, 8000)?.atMs, 6000)
})

test('fitTiles drops tiles outside the sprite', () => {
    const tiles = [{ t: 1, x: 0, y: 0 }, { t: 0, x: 160, y: 0 }, { t: 2, x: 320, y: 0 }]
    assert.deepEqual(fitTiles(tiles, 160, 90, 320, 90).map((t) => t.t), [0, 1])
    assert.deepEqual(fitTiles(tiles, 160, 90, 0, 0), [])
})

test('better prefers exact, then the closer, first on a tie', () => {
    const a = { atMs: 0, exact: false }
    const b = { atMs: 9000, exact: true }
    assert.equal(better(8000, a, b), b)
    assert.equal(better(1000, a, { atMs: 9000, exact: false }), a)
    assert.equal(better(5, null, null), null)
})

test('the ring is capped in frames and bytes and drops the farthest frame, never the new one', () => {
    const released: string[] = []
    const ring = new FrameRing((u) => released.push(u), 3, 1000)
    ring.put(0, 'a', 100)
    ring.put(3000, 'b', 100)
    ring.put(6000, 'c', 100)
    ring.put(60_000, 'd', 100)
    assert.equal(ring.size, 3)
    assert.deepEqual(released, ['a'])
    ring.put(61_000, 'e', 950)
    assert.equal(ring.bytes <= 1000, true)
    assert.equal(ring.has(60_000) || ring.has(61_000), true)
    assert.equal(ring.put(0, 'big', 5000), false)
    assert.equal(ring.put(NaN, 'x', 10), false)
    assert.equal(released.includes('big') && released.includes('x'), true)
    ring.clear()
    assert.equal(ring.size, 0)
})

test('pickFrame uses the ring where no tile is, and says nearest with a hint', () => {
    const ring = new FrameRing(() => {})
    ring.put(0, 'u0', 10)
    const p = pickFrame(20_000, 30_000, null, ring)
    assert.equal(p?.exact, false)
    assert.equal(nearHint(p!, (s) => `0:0${s}`), '≈ 0:00')
})

test('jpegSize reads a header and refuses garbage', () => {
    const jpg = Uint8Array.from([0xff, 0xd8, 0xff, 0xc0, 0, 8, 8, 0, 90, 0, 160, 1, 0, 0, 0])
    assert.deepEqual(jpegSize(jpg), { width: 160, height: 90 })
    const garbage = [new Uint8Array(), Uint8Array.from([1, 2, 3, 4, 5]), Uint8Array.from([0xff, 0xd8, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0]), null as unknown as Uint8Array]
    for (const bad of garbage) assert.equal(jpegSize(bad), null)
})

test('the storyboard numbers match the apps (StoryboardMaps.kt)', () => {
    const kotlin = readFileSync(new URL('../../../core/src/pureMain/kotlin/com/tmplayer/data/StoryboardMaps.kt', import.meta.url), 'utf8')
    const number = (name: string) => Number(kotlin.match(new RegExp(`const val ${name} = ([0-9_]+)`))?.[1].replaceAll('_', ''))
    assert.equal(number('LONE_TILE_MS'), LONE_TILE_MS)
    assert.equal(number('MAX_TILES'), MAX_TILES)
})

const sheet = (n: number) => Array.from({ length: n }, (_, i) => ({ t: i * 10, x: (i % 10) * 160, y: Math.floor(i / 10) * 90 }))

test('cycleTiles spreads up to eight tiles over the video in time order; stillTile is the middle', () => {
    const tiles = sheet(80)
    const picked = cycleTiles(tiles)
    assert.equal(picked.length, 8)
    assert.deepEqual(
        picked.map((t) => t.t),
        [50, 150, 250, 350, 450, 550, 650, 750],
    )
    assert.deepEqual(cycleTiles(sheet(3)).map((t) => t.t), [0, 10, 20])
    assert.deepEqual(cycleTiles(sheet(1)), sheet(1))
    assert.equal(stillTile(tiles)?.t, 400)
    for (const bad of [[], null, undefined, 'x', 5] as unknown as ReturnType<typeof sheet>[]) {
        assert.deepEqual(cycleTiles(bad), [])
        assert.equal(stillTile(bad), null)
    }
    for (const count of [0, -1, NaN, '3' as unknown as number]) assert.deepEqual(cycleTiles(tiles, count), [])
})

test('coverTile fills a 2:3 card from a 16:9 tile, cut round its middle', () => {
    // A 160 by 90 tile at (160, 90) into a 200 by 300 card: scaled by 300 / 90.
    const s = 300 / 90
    const placed = coverTile({ t: 0, x: 160, y: 90 }, 160, 90, 1600, 900, 200, 300)
    assert.ok(placed)
    assert.deepEqual(placed.size, [1600 * s, 900 * s])
    assert.ok(Math.abs(placed.at[0] - ((200 - 160 * s) / 2 - 160 * s)) < 1e-9)
    assert.ok(Math.abs(placed.at[1] - -90 * s) < 1e-9)
    for (const bad of [0, -1, NaN, Infinity, '5' as unknown as number]) {
        assert.equal(coverTile({ t: 0, x: 0, y: 0 }, bad, 90, 1600, 900, 200, 300), null)
        assert.equal(coverTile({ t: 0, x: 0, y: 0 }, 160, 90, 1600, 900, bad, 300), null)
    }
    assert.equal(coverTile(null as unknown as { t: number; x: number; y: number }, 160, 90, 1600, 900, 200, 300), null)
})

const tick = () => new Promise((done) => setTimeout(done, 0))

test('the shelf reads one storyboard at a time, only for the latest wish, and keeps six', async () => {
    const reads: string[] = []
    const released: string[] = []
    const pending = new Map<string, (v: string) => void>()
    const shelf = new Shelf<string, string>(
        (key) => {
            reads.push(key)
            return new Promise((done) => pending.set(key, done))
        },
        (v) => released.push(v),
    )
    const got: string[] = []
    shelf.want('a', 'a', (v) => got.push(v))
    // While a is read, b then c ask: b's wish is replaced, so b is never read.
    shelf.want('b', 'b', (v) => got.push(v))
    const stopC = shelf.want('c', 'c', (v) => got.push(v))
    assert.deepEqual(reads, ['a'])
    pending.get('a')!('A')
    await tick()
    // a's card moved on, so nothing is shown for it, but it is kept; c is read next.
    assert.equal(got.length, 0)
    assert.deepEqual(reads, ['a', 'c'])
    stopC()
    pending.get('c')!('C')
    await tick()
    assert.equal(got.length, 0)
    assert.equal(shelf.size, 2)
    // A kept one answers at once, with no read.
    shelf.want('a', 'a', (v) => got.push(v))
    assert.deepEqual(got, ['A'])
    assert.deepEqual(reads, ['a', 'c'])
    // Past six the least recently used goes: c, since a was just used.
    for (const k of ['d', 'e', 'f', 'g', 'h']) {
        shelf.want(k, k, (v) => got.push(v))
        pending.get(k)!(k.toUpperCase())
        await tick()
    }
    assert.equal(shelf.size, 6)
    assert.deepEqual(released, ['C'])
    shelf.clear()
    assert.equal(shelf.size, 0)
    assert.equal(released.length, 7)
})

test('garbage: a storyboard that fails to read, or throws, is not asked again and the shelf goes on', async () => {
    let reads = 0
    const warn = console.warn
    console.warn = () => {}
    try {
        const shelf = new Shelf<string, string>(
            (key) => {
                reads++
                if (key === 'throws') throw new Error('bad')
                return key === 'bad' ? Promise.reject(new Error('cut short')) : Promise.resolve(key)
            },
            () => {},
        )
        shelf.want('bad', 'bad', () => assert.fail('no answer for a failed read'))
        await tick()
        shelf.want('bad', 'bad', () => assert.fail('no answer for a failed read'))
        shelf.want('throws', 'throws', () => assert.fail('no answer for a failed read'))
        await tick()
        assert.equal(shelf.busy, false)
        const got: string[] = []
        shelf.want('good', 'good', (v) => got.push(v))
        await tick()
        assert.deepEqual(got, ['good'])
        assert.equal(reads, 3)
    } finally {
        console.warn = warn
    }
})
