import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { stripTypeScriptTypes } from 'node:module'
import { test } from 'node:test'

const src = readFileSync(new URL('./WideTitleCard.tsx', import.meta.url), 'utf8')
const pureSection = src
    .slice(0, src.indexOf('export interface WideTitleCardProps'))
    .replace(/^import .*$/gm, '')
    .replace(/^export /gm, '')
const {
    WIDE_LOGO_MAX_WIDTH_PCT,
    WIDE_LOGO_MAX_HEIGHT_PCT,
    WIDE_HOVER_ART_SCALE,
    pickWideCardArt,
    isContainedClip,
    versionsLabel,
} = new Function(
    `${stripTypeScriptTypes(pureSection)}\nreturn { WIDE_LOGO_MAX_WIDTH_PCT, WIDE_LOGO_MAX_HEIGHT_PCT, WIDE_HOVER_ART_SCALE, pickWideCardArt, isContainedClip, versionsLabel };`,
)() as {
    WIDE_LOGO_MAX_WIDTH_PCT: number
    WIDE_LOGO_MAX_HEIGHT_PCT: number
    WIDE_HOVER_ART_SCALE: number
    pickWideCardArt: (c: {
        backdropW780?: string | null
        backdropW300?: string | null
        frame?: string | null
        failed?: ReadonlySet<string>
    }) => { kind: 'backdrop' | 'frame' | 'cover'; src: string | null }
    isContainedClip: (w: number, h: number) => boolean
    versionsLabel: (copies: number | undefined, fmt: (n: number) => string) => string | null
}

test('pickWideCardArt prefers w780 backdrop, steps down to w300 on 404, then frame, then cover', () => {
    assert.deepEqual(
        pickWideCardArt({ backdropW780: '/w780.jpg', backdropW300: '/w300.jpg', frame: '/frame.jpg' }),
        { kind: 'backdrop', src: '/w780.jpg' },
    )
    assert.deepEqual(
        pickWideCardArt({
            backdropW780: '/w780.jpg',
            backdropW300: '/w300.jpg',
            frame: '/frame.jpg',
            failed: new Set(['/w780.jpg']),
        }),
        { kind: 'backdrop', src: '/w300.jpg' },
    )
    assert.deepEqual(
        pickWideCardArt({
            backdropW780: '/w780.jpg',
            backdropW300: '/w300.jpg',
            frame: '/frame.jpg',
            failed: new Set(['/w780.jpg', '/w300.jpg']),
        }),
        { kind: 'frame', src: '/frame.jpg' },
    )
    assert.deepEqual(
        pickWideCardArt({
            backdropW780: '/w780.jpg',
            backdropW300: '/w300.jpg',
            frame: '/frame.jpg',
            failed: new Set(['/w780.jpg', '/w300.jpg', '/frame.jpg']),
        }),
        { kind: 'cover', src: null },
    )
})

test('vertical 9:16 and square 1:1 clips are contained while 16:9 and 4:3 crop', () => {
    assert.equal(isContainedClip(1080, 1920), true)
    assert.equal(isContainedClip(1080, 1080), true)
    assert.equal(isContainedClip(1920, 1080), false)
    assert.equal(isContainedClip(1440, 1080), false)
    assert.equal(isContainedClip(0, 0), false)
})

test('versionsLabel hides single copies and formats multi-version counts', () => {
    const fmt = (n: number) => `${n} versions`
    assert.equal(versionsLabel(undefined, fmt), null)
    assert.equal(versionsLabel(1, fmt), null)
    assert.equal(versionsLabel(4, fmt), '4 versions')
    assert.equal(versionsLabel(300, fmt), '300 versions')
})

test('styles.css holds WideTitleCard 16:9 aspect-ratio, 60% x 36% logo cap, 1.03 hover scale and 360 px safety', () => {
    assert.equal(WIDE_LOGO_MAX_WIDTH_PCT, 60)
    assert.equal(WIDE_LOGO_MAX_HEIGHT_PCT, 36)
    assert.equal(WIDE_HOVER_ART_SCALE, 1.03)
    const css = readFileSync(new URL('../styles.css', import.meta.url), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '')
    assert.match(css, /\.wide-card\s*\{[^}]*max-inline-size:\s*100%/)
    assert.match(css, /\.wide-card-art\s*\{[^}]*container-type:\s*inline-size[^}]*aspect-ratio:\s*16\s*\/\s*9/)
    assert.match(css, /\.wide-card-scrim\s*\{[^}]*background:\s*var\(--scrim-card-foot\)/)
    assert.match(css, /\.wide-card-mark\.has-logo\s*\{\s*block-size:\s*36%/)
    assert.match(css, /\.wide-card-logo\s*\{[^}]*max-inline-size:\s*60%[^}]*max-block-size:\s*100%/)
    assert.match(css, /\.wide-card:hover\s+\.wide-card-img\s*\{\s*transform:\s*scale\(1\.03\)/)
})
