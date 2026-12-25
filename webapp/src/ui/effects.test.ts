import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { effectsOf, motionMark, reducing, showEffectsCard } from './effects.ts'

test('older Reduce motion choices carry over, a press of On alone becomes Off', () => {
    assert.equal(effectsOf({ reduceMotion: 'on' }), 'off')
    assert.equal(effectsOf({ reduceMotion: 'auto' }), 'full')
    assert.equal(effectsOf({ reduceMotion: 'off' }), 'full')
    assert.equal(effectsOf({}), 'full')
    assert.equal(effectsOf({ effects: '', reduceMotion: 'on' }), 'off')
    assert.equal(effectsOf({ effects: 'subtle', reduceMotion: 'on' }), 'subtle')
    assert.equal(effectsOf({ effects: 'sparkly', reduceMotion: 'on' }), 'full')
})

test('the switch Reduce animations: on for subtle and off, and it writes subtle or full', () => {
    const shown = (effects?: string) => effectsOf({ effects }) !== 'full'
    assert.equal(shown('full'), false)
    assert.equal(shown('subtle'), true)
    assert.equal(shown('off'), true)
    assert.equal(shown('sparkly'), false)
    assert.equal(shown(undefined), false)
    assert.equal(reducing(true), 'subtle')
    assert.equal(reducing(false), 'full')
})

test('the card is for a weak device that has chosen nothing', () => {
    const weak = { chosen: false, dismissed: false, memoryGb: 2, systemStill: false }
    assert.equal(showEffectsCard(weak), true)
    for (const change of [{ chosen: true }, { dismissed: true }, { systemStill: true }, { memoryGb: 4 }, { memoryGb: undefined }]) {
        assert.equal(showEffectsCard({ ...weak, ...change }), false, JSON.stringify(change))
    }
})

test('Subtle differs from Full on the page: its own mark, no scaling, no shimmer, short fades', () => {
    assert.equal(motionMark('full'), undefined)
    assert.equal(motionMark('subtle'), 'subtle')
    assert.equal(motionMark('off'), 'reduce')
    const css = readFileSync(new URL('../styles.css', import.meta.url), 'utf8')
    assert.match(css, /html\[data-motion="subtle"\] \{[^}]*--dur-normal: var\(--dur-fast\)[^}]*--focus-scale: 1;/)
    assert.match(css, /html\[data-motion="subtle"\] \.card:hover \.card-art[^{]*\{ transform: none; \}/)
    assert.match(css, /html\[data-motion="subtle"\] \.skeleton[^{]*\{[^}]*animation: none/)
})
