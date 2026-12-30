import { test } from 'node:test'
import assert from 'node:assert/strict'
import { knownChat } from './chatState.ts'

test('a chat a link brought is read back', () => {
    assert.deepEqual(knownChat({ chat: { title: 'Test Clips', photo: 'p1', self: false } }), { title: 'Test Clips', photo: 'p1', self: false })
})

test('anything else is no name', () => {
    for (const bad of [null, undefined, 7, 'x', {}, { chat: 7 }, { chat: { title: 7 } }, { chat: { title: '' } }, { chat: null }]) assert.equal(knownChat(bad), null, JSON.stringify(bad))
    assert.deepEqual(knownChat({ chat: { title: 'a'.repeat(5_000_000), photo: 'b'.repeat(400), self: 'yes' } }), { title: 'a'.repeat(300), photo: null, self: false })
})
