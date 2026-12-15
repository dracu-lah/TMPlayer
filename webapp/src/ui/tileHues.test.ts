// The settings tiles keep TileHues.kt's fills and SettingsHues.of's page hues (UI refresh UR-04).
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { PAGE_HUES, pageHueOf } from './tileHues.ts'
import { ratio } from './contrast.test.ts'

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

// The web's page ids against SettingsGroup in TileHues.kt (SettingsHues.of): a changed mapping fails here.
const GROUP_OF_PAGE: Record<string, string> = { account: 'Accounts', playback: 'Playback', subtitles: 'Subtitles', storage: 'Storage', appearance: 'Appearance', home: 'Library', privacy: 'Privacy', notifications: 'Notifications', help: 'Help', about: 'About' }

test('the page hues are the ones SettingsHues.of gives', () => {
    const of = new Map([...kt.matchAll(/SettingsGroup\.(\w+) -> TileHue\.(\w+)/g)].map((m) => [m[1]!, m[2]!.toLowerCase()]))
    for (const [page, group] of Object.entries(GROUP_OF_PAGE)) assert.equal(PAGE_HUES[page], of.get(group), page)
    // The two sub-pages of Help keep their own hues (the web has no row for them yet).
    assert.equal(of.get('SetupChoices'), 'sky')
    assert.equal(of.get('Troubleshooting'), 'slate')
})

test('the section headers (accent on the page background) read at 4.5:1 in light, dark and black', () => {
    const block = (sel: string) => Object.fromEntries([...css.slice(css.indexOf(sel)).split('}')[0]!.matchAll(/(--[\w-]+)\s*:\s*(#[0-9a-fA-F]{3,6})\s*;/g)].map((m) => [m[1]!, m[2]!]))
    const dark = block(':root {')
    for (const [name, theme] of [['dark', dark], ['light', block(':root[data-theme="light"] {')], ['black', { ...dark, ...block(':root[data-theme="black"] {') }]] as const)
        assert.ok(ratio(theme['--accent']!, theme['--bg']!) >= 4.5, name)
})
