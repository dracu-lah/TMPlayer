// The settings tiles keep TileHues.kt's fills and SettingsHues.of's page hues (UI refresh UR-04).
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { PAGE_HUES, pageHueOf } from './tileHues.ts'

const css = readFileSync(new URL('../styles.css', import.meta.url), 'utf8')
const kt = readFileSync(new URL('../../../ui/src/shared/kotlin/com/tmplayer/ui/theme/TileHues.kt', import.meta.url), 'utf8')

test('every fill matches TileHues.kt', () => {
    const fills = [...kt.matchAll(/^\s+(\w+)\(Color\(0xFF([0-9A-F]{6})\)\)/gm)]
    assert.equal(fills.length, 12)
    for (const [, name, hex] of fills) assert.match(css, new RegExp(`--hue-${name!.toLowerCase()}: #${hex!.toLowerCase()};`), name)
})

test('every page hue exists as a fill and a tile rule', () => {
    for (const hue of Object.values(PAGE_HUES)) {
        assert.match(css, new RegExp(`--hue-${hue}: #`), hue)
        assert.match(css, new RegExp(`\\.set-icon\\[data-hue="${hue}"\\]`), hue)
    }
})

test('the page of an address gives its hue, anything else none', () => {
    assert.equal(pageHueOf('/settings/playback'), 'pink')
    assert.equal(pageHueOf('/settings/playback?x=1'), 'pink')
    assert.equal(pageHueOf('/settings'), null)
    assert.equal(pageHueOf('/settings/__proto__'), null)
    assert.equal(pageHueOf(''), null)
})
