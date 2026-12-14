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

import { showAll } from './sensitiveRules.ts'

test('unblurred only with the setting on and the account allowing it', () => {
    assert.equal(showAll(true, { enabled: true, canChange: true }), true)
    assert.equal(showAll(true, { enabled: false, canChange: true }), false)
    assert.equal(showAll(false, { enabled: true, canChange: true }), false)
    assert.equal(showAll(false, { enabled: false, canChange: false }), false)
})

test('no answer from Telegram (not asked, or it failed) stays blurred', () => {
    assert.equal(showAll(true, null), false)
    assert.equal(showAll(true, undefined), false)
    assert.equal(isBlurred({ chatId: 1, messageId: 2, sensitive: true }, showAll(true, null), new Set()), true)
})
