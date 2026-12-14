// The avatar colour rule, the web twin of core's NameColourTest. `node --test src/ui/colour.test.ts`
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { artTint, averagePixels, nameArt, pairIndexOf, pairOf, PAIRS, sampleImageAverage } from './colour.ts'

test('the same name always wears the same pair, whatever its case or spacing', () => {
    const one = pairIndexOf('Mallu Movies')
    assert.equal(pairIndexOf('mallu movies'), one)
    assert.equal(pairIndexOf('MALLU MOVIES'), one)
    assert.equal(pairIndexOf('  Mallu   Movies  '), one)
    assert.equal(pairIndexOf('Mallu\tMovies'), one)
})

test('every name gets a pair in range, a missing one included', () => {
    for (const name of [null, undefined, '', '   ', '🎬🍿', 'A', 'മലയാളം സിനിമ', 'فیلم‌ها', '日本語のチャット']) {
        const index = pairIndexOf(name)
        assert.ok(index >= 0 && index < PAIRS.length, `${name} gave ${index}`)
        assert.deepEqual(pairOf(name), PAIRS[index])
    }
})

// The same table core's NameColourTest asserts: the two hashes have to agree name for name, or a
// chat is one colour in the apps and another in the browser.
test("the apps' hash agrees name for name", () => {
    const expected: Record<string, number> = {
        '': 1,
        'Mallu Movies': 1,
        'Add-on Database: MSB': 6,
        DiccoBot: 7,
        'Saved Messages': 5,
        'മലയാളം സിനിമ': 4,
        'فیلم‌ها': 0,
        '10bitclub': 5,
        'Zeyrox Movies Official': 7,
        Nevil: 7,
        '🎬🎬': 3,
        A: 0,
        B: 3,
        C: 7,
        'Films & Shows': 0,
        TMPlayer: 1,
        日本語のチャット: 0,
    }
    for (const [name, index] of Object.entries(expected)) assert.equal(pairIndexOf(name), index, name)
})

test('a large account fills the palette', () => {
    const counts = new Array(PAIRS.length).fill(0)
    for (let i = 0; i < 4000; i++) counts[pairIndexOf(`Chat ${i} name`)]++
    for (const [index, count] of counts.entries()) {
        assert.ok(count >= 333 && count <= 666, `pair ${index} got ${count} of 4000`)
    }
})

test('the background carries both layers and the name pair', () => {
    const art = nameArt('Mallu Movies')
    const [light, deep] = pairOf('Mallu Movies')
    assert.ok(art.includes(light) && art.includes(deep), art)
    assert.ok(art.includes('radial-gradient') && art.includes('linear-gradient'), art)
})

test('artTint leaves grey art and pure black unchanged, clamps saturated colours, and is NaN-safe', () => {
    assert.equal(artTint([128, 128, 128], '#0c0e10', 'dark'), '#0c0e10')
    assert.equal(artTint([128, 128, 128], '#f6fafd', 'light'), '#f6fafd')
    assert.equal(artTint([255, 0, 0], '#000000', 'black'), '#000000')
    assert.equal(artTint([Number.NaN, 50, 50], '#0c0e10', 'dark'), '#0c0e10')
    assert.equal(artTint(null, '#0c0e10', 'dark'), '#0c0e10')

    const darkRed = artTint([255, 0, 0], '#0c0e10', 'dark')
    assert.notEqual(darkRed, '#0c0e10')
    const rDark = parseInt(darkRed.slice(1, 3), 16)
    const bDark = parseInt(darkRed.slice(5, 7), 16)
    assert.ok(rDark > bDark && rDark < 60, `subtle clamped dark red: ${darkRed}`)

    const lightRed = artTint([255, 0, 0], '#f6fafd', 'light')
    assert.notEqual(lightRed, '#f6fafd')
    const rLight = parseInt(lightRed.slice(1, 3), 16)
    assert.ok(rLight > 220, `light tint stays light: ${lightRed}`)
})

test('sampleImageAverage reads a 16 px canvas when CORS-readable and returns null on SecurityError', () => {
    const px = new Uint8ClampedArray(16 * 16 * 4)
    for (let i = 0; i < px.length; i += 4) {
        px[i] = 30
        px[i + 1] = 120
        px[i + 2] = 210
        px[i + 3] = 255
    }
    assert.deepEqual(averagePixels(px), [30, 120, 210])

    const readable = sampleImageAverage(
        { complete: true, naturalWidth: 320, naturalHeight: 180, src: 'blob:ok' },
        () => ({
            drawImage: () => {},
            getImageData: () => ({ data: px }),
        }),
    )
    assert.deepEqual(readable, [30, 120, 210])

    const corsBlocked = sampleImageAverage(
        { complete: true, naturalWidth: 320, naturalHeight: 180, src: 'https://cross.example/tainted.jpg' },
        () => ({
            drawImage: () => {},
            getImageData: () => {
                throw new Error('SecurityError: tainted canvas')
            },
        }),
    )
    assert.equal(corsBlocked, null)
})
