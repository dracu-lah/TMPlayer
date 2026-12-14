import assert from 'node:assert/strict'
import { test } from 'node:test'
import { isBlurred, revealKey } from './sensitiveRules.ts'

const v = { chatId: 7, messageId: 3, sensitive: true }

test('an 18+ video is blurred by default', () => {
    assert.equal(isBlurred(v, false, new Set()), true)
})

test('a video not marked 18+ is never blurred', () => {
    for (const x of [{ chatId: 7, messageId: 3 }, { chatId: 7, messageId: 3, sensitive: false }, null, undefined]) {
        assert.equal(isBlurred(x, false, new Set()), false)
    }
})

test('the reveal shows that video only', () => {
    const shown = new Set([revealKey(v)])
    assert.equal(isBlurred(v, false, shown), false)
    assert.equal(isBlurred({ ...v, messageId: 4 }, false, shown), true)
})

test('the setting shows every 18+ video', () => {
    assert.equal(isBlurred(v, true, new Set()), false)
})
