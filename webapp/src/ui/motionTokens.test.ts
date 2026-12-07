// UX1 (2026-12-06): the web's motion, shape and spacing tokens are the Kotlin ones (Motion.kt, Tokens.kt,
// Palette.kt's Corner, Skeleton.kt's sweep), and reduced motion zeroes them. Both sides are read from
// their files, so a change on one side alone fails here (docs/agents/motion.md is the rule book).
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'

const css = readFileSync(new URL('../styles.css', import.meta.url), 'utf8')
const theme = new URL('../../../ui/src/shared/kotlin/com/tmplayer/ui/theme/', import.meta.url)
const motionKt = readFileSync(new URL('Motion.kt', theme), 'utf8')
const tokensKt = readFileSync(new URL('Tokens.kt', theme), 'utf8')
const paletteKt = readFileSync(new URL('Palette.kt', theme), 'utf8')
const skeletonKt = readFileSync(new URL('../components/Skeleton.kt', theme), 'utf8')

/** The first `:root {` block's custom properties. */
function root(): Record<string, string> {
    const at = css.indexOf(':root {')
    const close = css.indexOf('\n}', at)
    const out: Record<string, string> = {}
    for (const m of css.slice(at, close).replace(/\/\*[\s\S]*?\*\//g, '').matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)) out[m[1]!] = m[2]!.trim()
    return out
}

const kotlinInt = (src: string, name: string): number => {
    const m = src.match(new RegExp(`const val ${name} = ([\\d_]+)`))
    assert.ok(m, name)
    return Number(m[1]!.replace(/_/g, ''))
}
const kotlinDp = (src: string, name: string): number => {
    const m = src.match(new RegExp(`val ${name}(?::\\s*\\w+)? = (\\d+)\\.dp`))
    assert.ok(m, name)
    return Number(m[1])
}

test('the durations are the Kotlin ones and none is over 300 ms', () => {
    const t = root()
    assert.equal(t['--dur-fast'], `${kotlinInt(motionKt, 'Fast')}ms`)
    assert.equal(t['--dur-normal'], `${kotlinInt(motionKt, 'Normal')}ms`)
    assert.equal(t['--dur-slow'], `${kotlinInt(motionKt, 'Slow')}ms`)
    assert.equal(t['--fast'], t['--dur-fast'])
    for (const k of ['--dur-fast', '--dur-normal', '--dur-slow']) assert.ok(parseInt(t[k]!, 10) <= 300, k)
    assert.equal(t['--stagger'], `${kotlinInt(motionKt, 'StaggerStepMs')}ms`)
    assert.equal(t['--sweep'], `${kotlinInt(skeletonKt, 'SHIMMER_SWEEP_MS') / 1000}s`)
    assert.equal(t['--press-scale'], '.97')
    assert.equal(t['--focus-scale'], '1.05')
    assert.equal(t['--rise'], '8px')
})

test('the radii, spacing, gutters and icons are the Kotlin ones', () => {
    const t = root()
    const corner = paletteKt.slice(paletteKt.indexOf('object Corner'))
    assert.equal(t['--r-xs'], `${kotlinDp(corner, 'ExtraSmall')}px`)
    assert.equal(t['--r-s'], `${kotlinDp(corner, 'Small')}px`)
    assert.equal(t['--r-m'], `${kotlinDp(corner, 'Medium')}px`)
    assert.equal(t['--r-l'], `${kotlinDp(corner, 'Large')}px`)
    assert.equal(t['--r-xl'], `${kotlinDp(corner, 'ExtraLarge')}px`)
    assert.equal(t['--r-poster'], t['--r-m'])
    const space = tokensKt.slice(tokensKt.indexOf('object Space'))
    for (const n of [1, 2, 3, 4, 5, 6, 8, 10, 12]) assert.equal(t[`--space-${n}`], `${kotlinDp(space, `X${n}`)}px`, `space ${n}`)
    const gutter = tokensKt.slice(tokensKt.indexOf('object Gutter'))
    assert.equal(t['--gutter-compact'], `${kotlinDp(gutter, 'Compact')}px`)
    assert.equal(t['--gutter-medium'], `${kotlinDp(gutter, 'Medium')}px`)
    assert.equal(t['--gutter-expanded'], `${kotlinDp(gutter, 'Expanded')}px`)
    const icon = tokensKt.slice(tokensKt.indexOf('object IconSize'))
    assert.equal(t['--icon-s'], `${kotlinDp(icon, 'Small')}px`)
    assert.equal(t['--icon'], `${kotlinDp(icon, 'Standard')}px`)
    assert.equal(t['--icon-l'], `${kotlinDp(icon, 'Large')}px`)
})

test('reduced motion, from the system or from Settings, zeroes the motion and stills the skeleton', () => {
    const tail = css.slice(css.indexOf('.skeleton {'))
    const media = tail.slice(tail.indexOf('@media (prefers-reduced-motion: reduce)'))
    for (const k of ['--dur-fast: 0ms', '--dur-normal: 0ms', '--dur-slow: 0ms', '--press-scale: 1', '--rise: 0px']) {
        assert.ok(media.includes(k), `system: ${k}`)
        assert.ok(tail.includes(`html[data-motion="reduce"] { --dur-fast: 0ms`), 'settings')
    }
    assert.match(media, /\.skeleton \{ animation: none/)
    assert.match(tail, /html\[data-motion="reduce"\] \.skeleton \{ animation: none/)
    assert.match(tail, /:root\[data-form="tv"\] \.skeleton \{ animation: none/)
})

test('the shared pieces use logical properties, so a right-to-left page mirrors', () => {
    const tail = css.slice(css.indexOf('.skeleton {'))
    assert.doesNotMatch(tail.replace(/\/\*[\s\S]*?\*\//g, ''), /(margin|padding)-(left|right)|\b(left|right)\s*:/)
})
