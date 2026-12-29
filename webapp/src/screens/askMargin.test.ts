import assert from 'node:assert/strict'
import { test } from 'node:test'
import { askMargin } from './askMargin.ts'

test('a card asks 600 px ahead, and only on screen under Save-Data, Fast mode and on a television', () => {
    const plain = { saveData: false, fast: false, tv: false }
    assert.equal(askMargin(plain), 600)
    for (const held of ['saveData', 'fast', 'tv'] as const) assert.equal(askMargin({ ...plain, [held]: true }), 0)
})
