import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { effectsOf, motionMark, showEffectsCard } from './effects.ts'
import { cleanSettings } from './stored.ts'

test('older Reduce motion choices carry over, a press of On alone becomes Off, a saved Subtle is On', () => {
    assert.equal(effectsOf({ reduceMotion: 'on' }), 'off')
    assert.equal(effectsOf({ reduceMotion: 'auto' }), 'full')
    assert.equal(effectsOf({ reduceMotion: 'off' }), 'full')
    assert.equal(effectsOf({}), 'full')
    assert.equal(effectsOf({ effects: '', reduceMotion: 'on' }), 'off')
    assert.equal(effectsOf({ effects: 'subtle', reduceMotion: 'on' }), 'full')
    assert.equal(effectsOf({ effects: 'sparkly', reduceMotion: 'on' }), 'full')
})

test('the card is for a weak device that has chosen nothing', () => {
    const weak = { chosen: false, dismissed: false, memoryGb: 2, systemStill: false }
    assert.equal(showEffectsCard(weak), true)
    for (const change of [{ chosen: true }, { dismissed: true }, { systemStill: true }, { memoryGb: 4 }, { memoryGb: undefined }]) {
        assert.equal(showEffectsCard({ ...weak, ...change }), false, JSON.stringify(change))
    }
})

test('On leaves the page to the system, Off marks it, and no Subtle style is left', () => {
    assert.equal(motionMark('full'), undefined)
    assert.equal(motionMark('off'), 'reduce')
    const css = readFileSync(new URL('../styles.css', import.meta.url), 'utf8')
    assert.doesNotMatch(css, /data-motion="subtle"/)
})

test('a stored Subtle is read as On, so it is never written back', () => {
    assert.deepEqual(cleanSettings({ effects: 'subtle' }), { effects: 'full' })
    assert.deepEqual(cleanSettings({ effects: 'off' }), { effects: 'off' })
})
