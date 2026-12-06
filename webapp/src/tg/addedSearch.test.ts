// `node --test src/tg/addedSearch.test.ts` (pnpm test:tg): the search inside the added chats reads every chosen chat, and a refusing chat never hides the rest.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { readAddedChats, streamAddedChats } from './addedSearch.ts'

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

// Streamed (2026-12-06): one chat never waits for another, a slow chat is let go, the page is told how far it got.

const wait = (ms: number) => new Promise((r) => setTimeout(r, ms))

test('a free place takes the next chat at once: a slow chat never holds the others', async () => {
    const done: number[] = []
    const read = await streamAddedChats(
        [1, 2, 3, 4],
        async (id) => {
            await wait(id === 1 ? 120 : 10)
            done.push(id)
            return id
        },
        { atOnce: 2 },
    )
    assert.deepEqual(done, [2, 3, 4, 1])
    assert.equal(read.answered, 4)
})

test('a chat that does not answer in time is let go and counted as slow, never a failure', async () => {
    const read = await streamAddedChats([1, 2, 3], async (id) => (id === 2 ? new Promise<number>(() => {}) : id), { atOnce: 3, timeoutMs: 30 })
    assert.equal(read.slow, 1)
    assert.equal(read.failed, 0)
    assert.deepEqual([...read.answers].sort(), [1, 3])
})

test('progress counts every chat that finished, answered, failed or slow', async () => {
    const told: string[] = []
    await streamAddedChats(
        [1, 2, 3],
        async (id) => {
            if (id === 2) throw new Error('CHANNEL_PRIVATE')
            return id === 3 ? new Promise<number>(() => {}) : id
        },
        { atOnce: 1, timeoutMs: 20, onProgress: (read, total) => told.push(`${read}/${total}`) },
    )
    assert.deepEqual(told, ['1/3', '2/3', '3/3'])
})

test('other words typed stop the read: no chat is asked after the abort', async () => {
    const asked: number[] = []
    const stop = new AbortController()
    const read = streamAddedChats(
        Array.from({ length: 50 }, (_, i) => i + 1),
        async (id) => {
            asked.push(id)
            await wait(10)
            if (id === 4) stop.abort()
            return id
        },
        { atOnce: 2, signal: stop.signal },
    )
    await assert.rejects(read)
    assert.ok(asked.length <= 6, `asked ${asked.length}`)
})

test('garbage options: no chats, zero or negative places and timeout', async () => {
    assert.equal((await streamAddedChats([], async () => 1, { atOnce: 0 })).read, 0)
    assert.equal((await streamAddedChats([1, 2], async (id) => id, { atOnce: -3, timeoutMs: -1 })).read, 2)
})
