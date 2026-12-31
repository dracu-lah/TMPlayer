// WP-60: the colour tokens clear WCAG: a field's edge 3:1 (1.4.11) against the surface it sits on,
// text 4.5:1 (1.4.3), and what High contrast brings forward clears the stricter marks. The tokens are
// read from styles.css itself, in each theme's block, so a change to a colour is checked where it is made.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { DEFAULT_THEME, resolveInitialTheme } from './stored.ts'

const css = readFileSync(new URL('../styles.css', import.meta.url), 'utf8')

/** The declarations of the first rule whose selector line starts with `selector` (comments dropped). */
function block(selector: string, from = 0): Record<string, string> {
    const at = css.indexOf(selector, from)
    assert.ok(at >= 0, selector)
    const open = css.indexOf('{', at)
    const close = css.indexOf('}', open)
    const out: Record<string, string> = {}
    for (const m of css.slice(open + 1, close).replace(/\/\*[\s\S]*?\*\//g, '').matchAll(/(--[\w-]+)\s*:\s*([^;]+);/g)) out[m[1]!] = m[2]!.trim()
    return out
}

const light = block('  :root[data-theme="system"]', css.indexOf('@media (prefers-color-scheme: light)'))
const themes = {
    dark: block(':root {'),
    light: block(':root[data-theme="light"] {'),
    black: { ...block(':root {'), ...block(':root[data-theme="black"] {') },
}

const channel = (v: number) => ((v /= 255) <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4)
function luminance(hex: string): number {
    const h = hex.replace('#', '')
    const full = h.length === 3 ? [...h].map((c) => c + c).join('') : h
    const [r, g, b] = [0, 2, 4].map((i) => channel(parseInt(full.slice(i, i + 2), 16)))
    return 0.2126 * r! + 0.7152 * g! + 0.0722 * b!
}
export const ratio = (a: string, b: string) => {
    const [x, y] = [luminance(a), luminance(b)].sort((p, q) => q - p)
    return (x! + 0.05) / (y! + 0.05)
}

test('the system light block and the chosen Light theme hold the same field and contrast tokens', () => {
    for (const key of [
        '--field-line',
        '--muted-hc',
        '--line-hc',
        '--field-line-hc',
        '--accent',
        '--focus',
        '--progress',
        '--progress-on-art',
        '--link',
        '--primary-action',
        '--on-primary-action',
        '--selected',
        '--on-selected',
    ]) assert.equal(light[key], themes.light[key], key)
})

function blendHex(fgHex: string, bgHex: string, alpha: number): string {
    const parse = (h: string) => {
        const clean = h.replace('#', '')
        const full = clean.length === 3 ? [...clean].map((c) => c + c).join('') : clean
        return [0, 2, 4].map((i) => parseInt(full.slice(i, i + 2), 16))
    }
    const fg = parse(fgHex)
    const bg = parse(bgHex)
    return (
        '#' +
        [0, 1, 2]
            .map((i) => Math.round(bg[i]! + (fg[i]! - bg[i]!) * alpha).toString(16).padStart(2, '0'))
            .join('')
    )
}

for (const [name, t] of Object.entries(themes)) {
    test(`${name}: Monochrome focus, progress, link and primary-action roles clear WCAG across surfaces and scrims`, () => {
        const heroScrimOnWhite = blendHex(t['--bg']!, '#ffffff', 0.84)
        const heroScrimOnBlack = blendHex(t['--bg']!, '#000000', 0.84)
        for (const ground of [t['--bg']!, t['--surface']!, t['--surface-high']!, t['--dialog']!, heroScrimOnWhite, heroScrimOnBlack]) {
            assert.ok(ratio(t['--focus']!, ground) >= 3, `${name} --focus on ${ground}: ${ratio(t['--focus']!, ground).toFixed(2)}`)
            assert.ok(ratio(t['--progress']!, ground) >= 3, `${name} --progress on ${ground}: ${ratio(t['--progress']!, ground).toFixed(2)}`)
            assert.ok(ratio(t['--link']!, ground) >= 4.5, `${name} --link on ${ground}: ${ratio(t['--link']!, ground).toFixed(2)}`)
        }
        for (const cardArt of ['#ffffff', '#000000']) {
            const cardScrim = blendHex('#000000', cardArt, 0.72)
            assert.ok(ratio(t['--progress-on-art']!, cardScrim) >= 3, `${name} --progress-on-art on ${cardArt}`)
        }
        assert.ok(ratio(t['--on-primary-action']!, t['--primary-action']!) >= 4.5, `${name} primary-action ink`)
        assert.ok(ratio(t['--on-selected']!, t['--selected']!) >= 4.5, `${name} selected ink`)
        if (name !== 'light') {
            assert.equal(t['--primary-action']!.toLowerCase(), '#f2f4f5', 'pure black and dark avoid glaring #ffffff')
        }
    })
    test(`${name}: a field's edge is 3:1 against every surface it can sit on`, () => {
        for (const ground of ['--bg', '--surface', '--surface-high', '--dialog']) assert.ok(ratio(t['--field-line']!, t[ground]!) >= 3, `${name} --field-line on ${ground}: ${ratio(t['--field-line']!, t[ground]!).toFixed(2)}`)
    })

    test(`${name}: text and second lines are 4.5:1`, () => {
        for (const ground of ['--bg', '--surface', '--surface-high', '--dialog']) {
            assert.ok(ratio(t['--fg']!, t[ground]!) >= 4.5, `fg on ${ground}`)
            assert.ok(ratio(t['--muted']!, t[ground]!) >= 4.5, `muted on ${ground}: ${ratio(t['--muted']!, t[ground]!).toFixed(2)}`)
        }
    })

    test(`${name}: High contrast brings the second lines to 7:1, the hairlines and field edges to 3:1 and 4.5:1`, () => {
        for (const ground of ['--bg', '--surface', '--surface-high', '--dialog']) {
            assert.ok(ratio(t['--muted-hc']!, t[ground]!) >= 7, `muted-hc on ${ground}: ${ratio(t['--muted-hc']!, t[ground]!).toFixed(2)}`)
            assert.ok(ratio(t['--line-hc']!, t[ground]!) >= 3, `line-hc on ${ground}: ${ratio(t['--line-hc']!, t[ground]!).toFixed(2)}`)
            assert.ok(ratio(t['--field-line-hc']!, t[ground]!) >= 4.5, `field-line-hc on ${ground}: ${ratio(t['--field-line-hc']!, t[ground]!).toFixed(2)}`)
        }
    })
}

test('Automatic follows prefers-contrast, On is a data attribute, and Off beats the system', () => {
    assert.match(css, /@media \(prefers-contrast: more\)\s*\{\s*:root:not\(\[data-contrast="off"\]\)/)
    assert.match(css, /:root\[data-contrast="high"\]\s*\{/)
})

test('forced colours get their own rules for the highlight, the chosen choice and the progress', () => {
    const at = css.indexOf('@media (forced-colors: active)')
    assert.ok(at > 0)
    const rules = css.slice(at)
    for (const part of ['.nav-highlight', '.segmented label.on', '.card-progress', '[aria-checked=true] > .switch']) assert.ok(rules.includes(part), part)
})

test('Reduce motion has a switch in the CSS for every system rule: a rule under the media query has its On twin', () => {
    const media = [...css.matchAll(/@media \(prefers-reduced-motion: reduce\)/g)].length
    const twins = [...css.matchAll(/The same, when Reduce motion is On in Settings \(WP-60\)/g)].length
    assert.ok(media > 5)
    assert.equal(twins, media)
})

test('first visit defaults to dark theme while a returning visitor with stored data keeps system', () => {
    assert.equal(DEFAULT_THEME, 'dark')
    assert.equal(resolveInitialTheme(undefined, false), 'dark')
    assert.equal(resolveInitialTheme(undefined, true), 'system')
    assert.equal(resolveInitialTheme('light', true), 'light')
    assert.equal(resolveInitialTheme('black', false), 'black')
})

test('a web TV chosen chip is 3:1 against the focus fill and the other chips, its words 4.5:1', () => {
    const tv = readFileSync(new URL('../tv/tv.css', import.meta.url), 'utf8')
    const dim = (selector: string) => tv.slice(tv.indexOf(selector)).match(/--chip-on:\s*(#[0-9a-f]{6})/i)![1]!
    const onDark = dim('html[data-form=tv] { --chip-on')
    const onLight = dim('html[data-form=tv][data-theme=light] { --chip-on')
    for (const [name, on, ink, focus] of [
        ['dark', onDark, themes.dark['--bg']!, themes.dark['--accent']!],
        ['black', onDark, themes.black['--bg']!, themes.black['--accent']!],
        ['light', onLight, themes.light['--bg']!, themes.light['--accent-container']!],
    ] as const) {
        const theme = themes[name]
        assert.ok(ratio(on, focus) >= 3, `${name}: against focus ${ratio(on, focus)}`)
        assert.ok(ratio(on, theme['--surface-high']!) >= 3, `${name}: against a chip ${ratio(on, theme['--surface-high']!)}`)
        assert.ok(ratio(on, ink) >= 4.5, `${name}: words ${ratio(on, ink)}`)
    }
})
