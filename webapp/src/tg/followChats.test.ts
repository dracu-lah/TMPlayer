import { test } from 'node:test'
import assert from 'node:assert/strict'
import { createFollow, KEPT_MS, unheard } from './followChats.ts'

const never = { waiting: () => false, gapMs: 0 }

test('only the chats the search across the account showed nothing of are asked, an archived group among them', () => {
    assert.deepEqual(unheard([-1001, -1002, -5000], [-1001, -1001], 30), [-1002, -5000])
    assert.equal(unheard(Array.from({ length: 100 }, (_, i) => i), [], 30).length, 30)
})

test('each chat once, two at a time, and what it answered is kept for some minutes', async () => {
    let at = 0
    const follow = createFollow<string>(() => at)
    const asked: number[] = []
    let open = 0
    let most = 0
    const ask = async (c: number) => {
        asked.push(c)
        most = Math.max(most, ++open)
        await new Promise((r) => setTimeout(r, 1))
        open--
        return [`${c}`]
    }
    const got = await follow.chats([1, 2, 3, 4, 5], 'word', ask, never)
    assert.equal(got.messages.length, 5)
    assert.deepEqual(asked, [1, 2, 3, 4, 5])
    assert.equal(most, 2)
    await follow.chats([1, 2], 'word', ask, never)
    assert.equal(asked.length, 5)
    at = KEPT_MS
    await follow.chats([1], 'word', ask, never)
    assert.equal(asked.length, 6)
})

test('the first wait stops the asking, and nothing cut short is kept', async () => {
    const follow = createFollow<string>()
    const asked: number[] = []
    let waiting = false
    const ask = async (c: number) => {
        asked.push(c)
        if (c === 1) waiting = true
        return []
    }
    await follow.chats([1, 2, 3, 4, 5, 6], 'word', ask, { waiting: () => waiting, gapMs: 0 })
    assert.ok(asked.length <= 2)
    waiting = false
    await follow.chats([1], 'word', ask, never)
    assert.equal(asked.filter((c) => c === 1).length, 2)
})

test('a new word cancels the rest', async () => {
    const follow = createFollow<string>()
    const stop = new AbortController()
    const asked: number[] = []
    const ask = async (c: number) => {
        asked.push(c)
        stop.abort()
        return []
    }
    await assert.rejects(follow.chats([1, 2, 3, 4, 5], 'word', ask, { ...never, signal: stop.signal }))
    assert.ok(asked.length <= 2)
})
