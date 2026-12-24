import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createGoneCheck, type Ref } from './goneCheck.ts'

const refs = (...ids: number[]) => ids.map((messageId) => ({ chatId: 1, messageId }))

test('a deleted message is named and forgotten, the rest stay', async () => {
    const forgot: Ref[] = []
    const gone = createGoneCheck(async (_, ids) => ids.map((id) => (id === 2 ? null : {})), (r) => forgot.push(...r))
    assert.deepEqual([...(await gone(refs(1, 2, 3)))], ['1:2'])
    assert.deepEqual(forgot, refs(2))
})

test('a failed lookup keeps the videos, a closed chat drops them', async () => {
    let error: unknown = new Error('FLOOD_WAIT_30')
    const gone = createGoneCheck(async () => Promise.reject(error), () => {})
    assert.equal((await gone(refs(1))).size, 0)
    error = { text: 'CHANNEL_PRIVATE' }
    assert.deepEqual([...(await gone(refs(1)))], ['1:1'])
})

test('a message seen a moment ago is not asked again, and calls hold 100', async () => {
    let time = 0
    const calls: number[] = []
    const gone = createGoneCheck(async (_, ids) => (calls.push(ids.length), ids.map(() => ({}))), () => {}, () => time)
    const many = refs(...Array.from({ length: 150 }, (_, i) => i + 1))
    await gone(many)
    await gone(many)
    assert.deepEqual(calls, [100, 50])
    time = 10 * 60_000
    await gone(refs(1))
    assert.deepEqual(calls, [100, 50, 1])
})
