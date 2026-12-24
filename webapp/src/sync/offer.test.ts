// Home's offer of another device's chats is taken whole or not at all.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { offeredPick } from './offer.ts'

const offer = { all: false, ids: [1, 2], at: 1, device: 'TV', folders: [] }
const here = [{ id: 1, title: 'One' }, { id: 2, title: 'Two' }]
const chosen = [{ chatId: 9, title: 'Nine' }]

test('every chat of the offer joins what was picked here', () => {
    assert.deepEqual(offeredPick(offer, here, chosen, true)?.map((c) => c.chatId), [9, 1, 2])
    assert.deepEqual(offeredPick(offer, here, chosen, false)?.map((c) => c.chatId), [1, 2])
})

test('a chat this account could not load keeps the present choice', () => {
    assert.equal(offeredPick(offer, here.slice(0, 1), chosen, true), null)
})
