// The volume above 100 per cent on the web player: the class logic, the rule for the warning line (the twin of core's
// VolumeWarningTest) and the stylesheet's yellow. `node --test "src/player/*.test.ts"` (pnpm test:player).
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { aboveClass, aboveLimit, clampPercent, VOLUME_CROSSFADE_MS, VOLUME_YELLOW, volumeWarningRule, WARNING_FIRST_MS, WARNING_MS } from './volumeWarning.ts'

const css = readFileSync(new URL('./player.css', import.meta.url), 'utf8')

test('the class changes exactly at 100 and not at 101', () => {
    assert.deepEqual([99, 100, 101, 150, 200].map(aboveClass), ['', '', 'pc-above', 'pc-above', 'pc-above'])
    assert.equal(aboveLimit(100), false)
    assert.equal(aboveLimit(101), true)
})

test('garbage levels clamp to 0 to 200', () => {
    assert.deepEqual([NaN, -40, 500, Infinity, -Infinity, 'x', null, undefined, 149.6].map(clampPercent), [0, 0, 200, 200, 0, 0, 0, 0, 150])
})

test('the yellow is one token, in the stylesheet, with the 150 ms crossfade and none under reduce motion', () => {
    assert.equal(VOLUME_YELLOW, '#FFD600')
    assert.equal(VOLUME_CROSSFADE_MS, 150)
    assert.match(css, /--vol-yellow:\s*#FFD600/i)
    assert.match(css, /\.pc-above\s*\{[^}]*var\(--vol-yellow\)[^}]*transition:\s*color 150ms/)
    assert.match(css, /html\[data-motion="reduce"\][^{]*\.pc-above[^{]*\{[^}]*transition:\s*none/)
    assert.match(css, /prefers-reduced-motion: reduce\)\s*\{[^}]*\.pc-above/)
})

test('passing 100 upwards shows once; exactly 100 does not', () => {
    const rule = volumeWarningRule()
    rule.sync(90)
    assert.deepEqual(rule.observe(100, 0), { show: false, holdMs: 0 })
    assert.deepEqual(rule.observe(101, 1_000), { show: true, holdMs: WARNING_MS })
    for (let i = 2; i < 30; i++) assert.equal(rule.observe(101 + i, i * 1_000).show, false)
})

test('down to 100 and up again shows only after the 10 second gap', () => {
    const rule = volumeWarningRule()
    rule.sync(90)
    assert.equal(rule.observe(125, 0).show, true)
    rule.observe(100, 2_000)
    assert.equal(rule.observe(150, 5_000).show, false)
    rule.observe(100, 9_000)
    assert.equal(rule.observe(125, 9_999).show, false)
    rule.observe(100, 10_500)
    assert.equal(rule.observe(125, 11_000).show, true)
})

test('the first time on a device keeps the line for 4 seconds; off or not applied shows nothing but follows the level', () => {
    const rule = volumeWarningRule()
    rule.sync(100)
    assert.deepEqual(rule.observe(200, 0, { firstTime: true }), { show: true, holdMs: WARNING_FIRST_MS })
    const off = volumeWarningRule()
    off.sync(100)
    assert.equal(off.observe(150, 0, { enabled: false }).show, false)
    assert.equal(off.observe(175, 20_000).show, false)
    const quiet = volumeWarningRule()
    quiet.sync(100)
    assert.equal(quiet.observe(150, 0, { applied: false }).show, false)
})

test('a level seen without a start is not judged, and garbage never throws', () => {
    const rule = volumeWarningRule()
    assert.equal(rule.observe(150, 0).show, false)
    rule.sync(NaN)
    assert.equal(rule.observe(500, 1).show, true)
    rule.observe(-20, 2)
    rule.sync(undefined)
    assert.equal(rule.observe(Infinity, 30_000).show, true)
    rule.observe(100, 31_000)
    // A clock that went backwards never locks the line out.
    assert.equal(rule.observe(150, 5).show, true)
})
