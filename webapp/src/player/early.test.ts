import { test } from 'node:test'
import assert from 'node:assert/strict'
import { mayPress } from './early.ts'

test('a finger waits half a second', () => {
    assert.equal(mayPress(1000, 1100, true, 1), false)
    assert.equal(mayPress(1000, 1600, true, 1), true)
})

test('a mouse, a keyboard and a screen reader do not', () => {
    assert.equal(mayPress(1000, 1100, false, 1), true)
    assert.equal(mayPress(1000, 1100, true, 0), true)
})
