import { test } from 'node:test'
import assert from 'node:assert/strict'
import { effectsOf, showEffectsCard } from './effects.ts'

test('older Reduce motion choices carry over, a press of On alone becomes Off', () => {
    assert.equal(effectsOf({ reduceMotion: 'on' }), 'off')
    assert.equal(effectsOf({ reduceMotion: 'auto' }), 'full')
    assert.equal(effectsOf({ reduceMotion: 'off' }), 'full')
    assert.equal(effectsOf({}), 'full')
    assert.equal(effectsOf({ effects: '', reduceMotion: 'on' }), 'off')
    assert.equal(effectsOf({ effects: 'subtle', reduceMotion: 'on' }), 'subtle')
    assert.equal(effectsOf({ effects: 'sparkly', reduceMotion: 'on' }), 'full')
})

test('the card is for a weak device that has chosen nothing', () => {
    const weak = { chosen: false, dismissed: false, memoryGb: 2, systemStill: false }
    assert.equal(showEffectsCard(weak), true)
    for (const change of [{ chosen: true }, { dismissed: true }, { systemStill: true }, { memoryGb: 4 }, { memoryGb: undefined }]) {
        assert.equal(showEffectsCard({ ...weak, ...change }), false, JSON.stringify(change))
    }
})
