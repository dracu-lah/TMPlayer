// Arabic and Persian mirror the whole page, so a side in CSS is named by where the line starts and
// ends (margin-inline-start, padding-inline, text-align: start), never left or right.
import assert from 'node:assert/strict'
import { readdirSync, readFileSync } from 'node:fs'
import { test } from 'node:test'

/** Boxes that are always left to right (the time bar, the dial code), where left means left. */
const ALWAYS_LTR = ['.dial input', '.pc-thumb', '.pc-mark']

function sheets(dir = new URL('../', import.meta.url), prefix = ''): { path: string; css: string }[] {
    return readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
        if (e.isDirectory()) return sheets(new URL(`${e.name}/`, dir), `${prefix}${e.name}/`)
        return e.name.endsWith('.css') ? [{ path: prefix + e.name, css: readFileSync(new URL(e.name, dir), 'utf8') }] : []
    })
}

/** The parts of a value at its own spaces, those inside brackets kept whole. */
function parts(value: string): string[] {
    const out = ['']
    let depth = 0
    for (const c of value.replace('!important', '').trim()) {
        if (c === '(') depth++
        if (c === ')') depth--
        if (/\s/.test(c) && depth === 0) out.push('')
        else out[out.length - 1] += c
    }
    return out.filter(Boolean)
}

function sided(css: string): string[] {
    const bad: string[] = []
    let selector = ''
    css.replace(/\/\*[\s\S]*?\*\//g, (c) => c.replace(/[^\n]/g, ' ')).split('\n').forEach((line, i) => {
        if (line.includes('{')) selector = line.split('{')[0]!
        if (ALWAYS_LTR.some((s) => selector.includes(s))) return
        for (const m of line.matchAll(/(?<![-\w])(margin-left|margin-right|padding-left|padding-right)\s*:|text-align\s*:\s*(?:left|right)\b/g)) bad.push(`${i + 1} ${m[0]}`)
        // A four value shorthand with different sides is a left and a right by another name. The
        // screen's safe areas are the device's real sides, so those stay.
        for (const m of line.matchAll(/(?<![-\w])(margin|padding)\s*:\s*([^;{}]+)/g)) {
            const p = parts(m[2]!)
            if (p.length === 4 && p[1] !== p[3] && !m[2]!.includes('safe-area')) bad.push(`${i + 1} ${m[0]}`)
        }
    })
    return bad
}

test('no CSS names a left or right side', () => {
    const bad = sheets().flatMap(({ path, css }) => sided(css).map((b) => `${path}:${b}`))
    assert.deepEqual(bad, [], 'right to left is left half mirrored by a left or right: use the logical property')
})

test('the checker catches each way of naming a side', () => {
    const bad = sided('a { margin-left: 1px; }\nb { padding-right: 1px }\nc { text-align: left; }\nd { padding: 0 1px 0 2px; }\ne { padding: 0 2px 0 2px; margin-inline-start: 1px; }\n.pc-thumb { margin-left: -6px; }')
    assert.deepEqual(bad.map((b) => b.split(' ')[0]), ['1', '2', '3', '4'])
})

test('a fade from one side is mirrored right to left, stop for stop', () => {
    const rule = (file: string, selector: string) => readFileSync(new URL(`../${file}`, import.meta.url), 'utf8').split(`${selector} {`)[1]?.split('}')[0]?.replace(/\s+/g, ' ').trim() ?? ''
    const fade = rule('tv/tv.css', '\nhtml[data-form=tv] .detail-fade')
    assert.match(fade, /90deg/)
    assert.equal(rule('tv/tv.css', '\nhtml[data-form=tv][dir=rtl] .detail-fade'), fade.replaceAll('90deg', '270deg'))
    const scrim = rule('player/player.css', '\n.pc-loader.pictured .pc-loader-scrim')
    assert.match(scrim, /to right/)
    assert.equal(rule('player/player.css', '\n  [dir=rtl] .pc-loader.pictured .pc-loader-scrim'), scrim.replace('to right', 'to left'))
})
