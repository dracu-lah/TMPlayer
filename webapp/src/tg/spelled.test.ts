// HX96 review, finding 7: the release spellings of a search no longer hold its first answer.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { addSpelled, firstThenSpelled } from './spelled.ts'

type M = { chat: number; id: number }
const key = (m: M) => `${m.chat}:${m.id}`
const never = () => new Promise<M[]>(() => {})

test('the first answer comes back without waiting for the spellings', async () => {
    let asked = 0
    const slow = () => {
        asked++
        return never()
    }
    const answer = await Promise.race([
        firstThenSpelled({ first: Promise.resolve([{ chat: 1, id: 1 }]), spelled: slow, spellings: 4, withSpellings: false, key }),
        new Promise<'waited'>((done) => setTimeout(() => done('waited'), 200)),
    ])
    assert.notEqual(answer, 'waited')
    assert.deepEqual(answer, { messages: [{ chat: 1, id: 1 }], pending: true })
    assert.equal(asked, 0)
})

test('the second call adds the spellings under the first answer, each message once', async () => {
    const first = [{ chat: 1, id: 1 }, { chat: 2, id: 5 }]
    const answer = await firstThenSpelled({
        first: Promise.resolve(first),
        spelled: () => Promise.resolve([{ chat: 2, id: 5 }, { chat: 3, id: 9 }]),
        spellings: 2,
        withSpellings: true,
        key,
    })
    assert.deepEqual(answer.messages, [...first, { chat: 3, id: 9 }])
    assert.equal(answer.pending, false)
})

test('nothing found by the words: the spellings are the answer, asked at once', async () => {
    const answer = await firstThenSpelled({ first: Promise.resolve([]), spelled: () => Promise.resolve([{ chat: 4, id: 2 }]), spellings: 1, withSpellings: false, key })
    assert.deepEqual(answer, { messages: [{ chat: 4, id: 2 }], pending: false })
})

test('a failed spelling leaves the first answer standing, and a query with no spellings is never pending', async () => {
    const failed = await firstThenSpelled({ first: Promise.resolve([{ chat: 1, id: 1 }]), spelled: () => Promise.reject(new Error('FLOOD_WAIT_30')), spellings: 3, withSpellings: true, key })
    assert.deepEqual(failed, { messages: [{ chat: 1, id: 1 }], pending: false })
    const plain = await firstThenSpelled({ first: Promise.resolve([{ chat: 1, id: 1 }]), spelled: never, spellings: 0, withSpellings: false, key })
    assert.equal(plain.pending, false)
})

test('addSpelled keeps the list as it was when nothing is new', () => {
    const first = [{ chat: 1, id: 1 }]
    assert.equal(addSpelled(first, [{ chat: 1, id: 1 }], key), first)
    assert.equal(addSpelled(first, [], key), first)
})
