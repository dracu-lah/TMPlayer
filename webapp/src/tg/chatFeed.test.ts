// `node --test src/tg/chatFeed.test.ts` (pnpm test:tg): a chat's grid is newest first across videos and files
// (core's PageHorizon, over the real rules).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import * as core from '../rules/core/tmplayer-rules.mjs'
import type { Rules, Video } from '../rules'
import { arrangedFor, listedOf, readPage, readPast, readRound, type PageFeed } from './chatFeed.ts'

const r = core as unknown as Rules

interface Msg { id: number }
type Feed = PageFeed & { kind: 'video' | 'file' }

/** A chat of message ids by kind, paged newest first `size` at a time; `asks` what was asked. */
function chat(videos: number[], files: number[], size = 10) {
    const posts = { video: [...videos].sort((a, b) => b - a), file: [...files].sort((a, b) => b - a) }
    const feeds: Feed[] = (['video', 'file'] as const).map((kind) => ({ kind, next: undefined, done: false }))
    const held = new Map<number, Video>()
    const asks: string[] = []
    const failing = new Set<string>()
    const listed = () => listedOf(r, held.values(), feeds).map((v) => v.messageId)
    const page = () =>
        readPage(feeds, () => listed().length, () =>
            readRound<Feed, Msg>(
                r,
                feeds,
                async (f) => {
                    asks.push(f.kind)
                    if (failing.has(f.kind)) throw new Error('offline')
                    const older = posts[f.kind].filter((id) => !f.next || id < f.next)
                    const messages = older.slice(0, size).map((id) => ({ id }))
                    return { messages, next: older.length > size ? messages[messages.length - 1].id : undefined }
                },
                async (messages) => {
                    for (const m of messages) held.set(m.id, { messageId: m.id } as Video)
                },
            ),
        )
    /** A video a search brought in ahead of the pages. */
    const find = (id: number) => held.set(id, { messageId: id } as Video)
    return { page, listed, find, feeds, asks, failing }
}

const range = (from: number, to: number) => Array.from({ length: to - from + 1 }, (_, i) => from + i)
const newestFirst = (ids: number[]) => ids.every((id, i) => i === 0 || ids[i - 1] > id)

test('files newer than every video lead the grid, and older videos wait for their turn', async () => {
    const c = chat(range(1, 30), range(101, 130))
    await c.page()
    assert.deepEqual(c.listed(), range(121, 130).reverse())
})

test('a page only adds at the foot, down to the oldest message of both kinds', async () => {
    const c = chat(range(1, 40).map((i) => i * 2), range(1, 7).map((i) => i * 10 - 1))
    let before: number[] = []
    for (let i = 0; i < 12 && !c.feeds.every((f) => f.done); i++) {
        await c.page()
        const now = c.listed()
        assert.ok(newestFirst(now))
        assert.deepEqual(now.slice(0, before.length), before)
        before = now
    }
    assert.equal(before.length, 47)
})

test('a video found far back is not listed until the pages reach it', async () => {
    const c = chat(range(101, 140), [])
    await c.page()
    c.find(3)
    assert.equal(c.listed().at(-1), 131)
    for (let i = 0; i < 4; i++) await c.page()
    assert.equal(c.listed().at(-1), 3)
})

test('a kind that ran out holds nothing back', async () => {
    const c = chat(range(1, 30), [200])
    await c.page()
    assert.deepEqual(c.listed(), [200, ...range(21, 30).reverse()])
    c.asks.length = 0
    await c.page()
    assert.deepEqual(c.asks, ['video'])
})

test('a search that fails holds nothing back and is asked again; both failing is the page failing', async () => {
    const c = chat(range(1, 30), range(101, 130))
    c.failing.add('file')
    await c.page()
    assert.deepEqual(c.listed(), range(21, 30).reverse())
    c.failing.delete('file')
    await c.page()
    assert.equal(c.listed()[0], 130)
    c.failing.add('file').add('video')
    await assert.rejects(c.page())
})

test('a date filter is at its edge once every search has been read back past it', () => {
    const feed = (reachedAt?: number, done = false): PageFeed => ({ next: 1, done, reachedAt })
    assert.ok(!readPast([feed(50), feed(150)], 100))
    assert.ok(readPast([feed(50), feed(150, true)], 100))
    assert.ok(!readPast([feed(50), feed()], 100))
    assert.ok(!readPast([feed(50)], 0))
})

test('a read the page has given up is not arranged', () => {
    const given = new AbortController()
    let arranged = 0
    assert.equal(arrangedFor(given.signal, () => ++arranged), 1)
    given.abort()
    assert.throws(() => arrangedFor(given.signal, () => ++arranged))
    assert.equal(arranged, 1)
})
