// UX1 (2026-12-06): the web's motion, shape and spacing tokens are the Kotlin ones (Motion.kt, Tokens.kt,
// Palette.kt's Corner, Skeleton.kt's sweep), and reduced motion zeroes them. Both sides are read from
// their files, so a change on one side alone fails here (docs/agents/motion.md is the rule book).
import assert from 'node:assert/strict'
import { readdirSync, readFileSync } from 'node:fs'
import { test } from 'node:test'
import { HERO_ADVANCE_MS } from './motion.ts'

const css = readFileSync(new URL('../styles.css', import.meta.url), 'utf8')
const theme = new URL('../../../ui/src/shared/kotlin/com/tmplayer/ui/theme/', import.meta.url)
const motionKt = readFileSync(new URL('Motion.kt', theme), 'utf8')
const scrimsKt = readFileSync(new URL('Scrims.kt', theme), 'utf8')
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
    assert.equal(t['--dur-fast'], `${kotlinInt(motionKt, 'Quick')}ms`)
    assert.equal(t['--dur-normal'], `${kotlinInt(motionKt, 'Normal')}ms`)
    assert.equal(t['--dur-slow'], `${kotlinInt(motionKt, 'Long')}ms`)
    assert.equal(t['--fast'], t['--dur-fast'])
    for (const k of ['--dur-fast', '--dur-150', '--dur-normal', '--dur-250', '--dur-slow']) assert.ok(parseInt(t[k]!, 10) <= 300, k)
    assert.equal(t['--dur-150'], '150ms')
    assert.equal(t['--dur-250'], '250ms')
    assert.equal(t['--sweep'], `${kotlinInt(skeletonKt, 'SHIMMER_SWEEP_MS') / 1000}s`)
    assert.equal(t['--focus-scale'], '1.05')
})

test('the page, parallax and hero turn tokens are the Kotlin ones, tweens within 300 ms', () => {
    const t = root()
    assert.equal(t['--parallax'], String(Number(motionKt.match(/const val Parallax = ([\d.]+)f/)![1])))
    assert.equal(t['--page-enter'], '300ms var(--ease-emphasized-decelerate)')
    assert.equal(t['--page-exit'], `${kotlinInt(motionKt, 'Normal')}ms var(--ease-emphasized-accelerate)`)
    assert.equal(t['--hero-turn'], t['--page-enter'])
    assert.equal(HERO_ADVANCE_MS, kotlinInt(motionKt, 'HeroAdvanceMs'))
    assert.equal(t['--hero-advance'], `${HERO_ADVANCE_MS / 1000}s`)
})

test('the easings are Material 3 standard curves and the state layers are its 8 % and 10 %', () => {
    const t = root()
    assert.equal(t['--ease-standard'], 'cubic-bezier(.2, 0, 0, 1)')
    assert.equal(t['--ease'], t['--ease-standard'])
    assert.equal(t['--ease-decelerate'], 'cubic-bezier(0, 0, 0, 1)')
    assert.equal(t['--ease-accelerate'], 'cubic-bezier(.3, 0, 1, 1)')
    assert.equal(t['--hover-pct'], '8%')
    assert.equal(t['--press-pct'], '10%')
})

/** Every stylesheet of the page, comments stripped. */
function sheets(): Map<string, string> {
    const out = new Map<string, string>()
    const walk = (dir: URL) => {
        for (const e of readdirSync(dir, { withFileTypes: true })) {
            if (e.isDirectory()) walk(new URL(`${e.name}/`, dir))
            else if (e.name.endsWith('.css')) out.set(e.name, readFileSync(new URL(e.name, dir), 'utf8').replace(/\/\*[\s\S]*?\*\//g, ''))
        }
    }
    walk(new URL('../', import.meta.url))
    return out
}

test('no stylesheet uses a keyword easing, an overshoot curve or a duration off the Material 3 tokens', () => {
    const offTokens = new Set([120, 160, 180, 220, 240, 280, 320, 360, 650, 750])
    for (const [name, text] of sheets()) {
        for (const m of text.matchAll(/(?:^|[;{\s])(?:transition|animation)(?:-timing-function)?\s*:\s*([^;}]+)/g)) {
            const value = m[1]!
            assert.doesNotMatch(value, /(^|[\s,])(ease|ease-in|ease-out|ease-in-out)(?=[\s,]|$)/, `${name}: ${value}`)
            assert.doesNotMatch(value, /cubic-bezier\(\s*\.?\d*\.?\d*\s*,\s*\.?\d*\.?\d*\s*,\s*\.?\d*\.?\d*\s*,\s*1\.[1-9]/, `${name}: overshoot ${value}`)
            // The first time of each part is its duration; the second is a delay, which has no token.
            for (const part of value.split(/,(?![^(]*\))/)) {
                const d = part.match(/(?<![\w.-])(\d*\.?\d+)(ms|s)\b/)
                if (!d) continue
                const v = Math.round(Number(d[1]) * (d[2] === 's' ? 1000 : 1))
                assert.ok(!offTokens.has(v), `${name}: ${d[0]} is off the Material 3 durations (${value})`)
            }
        }
    }
})

test('the dead press and enter-fade helpers are gone', () => {
    for (const [name, text] of sheets()) assert.doesNotMatch(text, /\.press\b|\.enter-fade|--press-scale|--rise\b|--stagger/, name)
})

test('the navigation bar highlight slides 300 ms on the standard curve, with no overshoot', () => {
    assert.match(css, /\.nav-highlight \{[^}]*transition: transform var\(--dur-slow\) var\(--ease\)/)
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
    for (const k of ['--dur-fast: 0ms', '--dur-150: 0ms', '--dur-normal: 0ms', '--dur-250: 0ms', '--dur-slow: 0ms', '--focus-scale: 1']) {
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

test('the scrim foot is the eight Kotlin stops, and the top is capped at 0.45', () => {
    const t = root()
    const stops = [[10, 20], [30, 38], [52, 52], [72, 66], [86, 78], [95, 90]]
    for (const [alpha, at] of stops) {
        assert.match(t['--scrim-hero-foot']!, new RegExp(`${alpha}%, transparent\\) ${at}%`))
        assert.ok(scrimsKt.includes(`${at / 100}f to ${alpha / 100}f`) || scrimsKt.includes(`0.${at}f to 0.${alpha}f`), `${at} to ${alpha}`)
    }
    assert.match(t['--scrim-hero-top']!, /rgba\(0, 0, 0, \.45\)/)
    assert.match(scrimsKt, /HERO_TOP_CAP = 0\.45f/)
})

test('the motion roles are the list in motion.md, on the television and reduced too', () => {
    const doc = readFileSync(new URL('../../../docs/agents/motion.md', import.meta.url), 'utf8')
    const list = JSON.parse(doc.match(/```json motion-roles\n([\s\S]*?)```/)![1]!) as { curve: number[], roles: Record<string, number[]> }
    const declared = (selector: string) => {
        const at = css.indexOf(`\n${selector} {`)
        assert.ok(at >= 0, selector)
        const body = css.slice(at, css.indexOf('}', at))
        return Object.fromEntries([...body.matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)].map((m) => [m[1]!, m[2]!.trim()]))
    }
    const base = root()
    assert.equal(base['--settle'], `cubic-bezier(${list.curve.map((n) => String(n).replace(/^0\./, '.')).join(', ')})`)
    const tv = { ...base, ...declared('html[data-form="tv"]') }
    const off = declared('html[data-motion="reduce"]')
    for (const [role, [enter, leave, tvEnter, tvLeave]] of Object.entries(list.roles)) {
        assert.equal(base[`--${role}-in`], `${enter}ms`, role)
        assert.equal(base[`--${role}-out`], `${leave}ms`, role)
        assert.equal(tv[`--${role}-in`], `${tvEnter}ms`, `tv ${role}`)
        assert.equal(tv[`--${role}-out`], `${tvLeave}ms`, `tv ${role}`)
        assert.equal(off[`--${role}-in`], '0ms', `reduced ${role}`)
        assert.equal(off[`--${role}-out`], '0ms', `reduced ${role}`)
    }
})
