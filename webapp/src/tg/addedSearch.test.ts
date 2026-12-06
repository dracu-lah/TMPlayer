// `node --test src/tg/addedSearch.test.ts` (pnpm test:tg): the search inside the added chats reads every chosen chat, and a refusing chat never hides the rest.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { readAddedChats } from './addedSearch.ts'

test('reads every chosen chat, not only the first 60', async () => {
    const asked: number[] = []
    const chats = Array.from({ length: 150 }, (_, i) => i + 1)
    const found = await readAddedChats(chats, 6, async (id) => {
        asked.push(id)
        return id === 140 ? 'hit' : null
    })
    assert.equal(asked.length, 150)
    assert.deepEqual(found, ['hit'])
})

test('a chat that throws does not hide the others', async () => {
    const found = await readAddedChats([1, 2, 3], 3, async (id) => {
        if (id === 2) throw new Error('CHAT_ID_INVALID')
        return `chat ${id}`
    })
    assert.deepEqual(found, ['chat 1', 'chat 3'])
})

test('every chat failing is a failed search, not an empty one', async () => {
    await assert.rejects(
        readAddedChats([1, 2], 2, async (id) => {
            throw new Error(`refused ${id}`)
        }),
        /refused 1/,
    )
})

test('chats that answered with nothing make an empty search, not a failed one', async () => {
    assert.deepEqual(await readAddedChats([1, 2], 2, async () => null), [])
})

test('garbage input: no chats, a zero batch size', async () => {
    assert.deepEqual(await readAddedChats([], 6, async () => 'x'), [])
    assert.deepEqual(await readAddedChats([1, 2], 0, async (id) => id), [1, 2])
})

test('stops after the batch that brought enough', async () => {
    const asked: number[] = []
    const found = await readAddedChats(
        [1, 2, 3, 4, 5, 6],
        2,
        async (id) => {
            asked.push(id)
            return id
        },
        (a) => a.length >= 3,
    )
    assert.deepEqual(asked, [1, 2, 3, 4])
    assert.deepEqual(found, [1, 2, 3, 4])
})
