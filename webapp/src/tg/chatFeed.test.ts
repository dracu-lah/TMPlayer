// `node --test src/tg/chatFeed.test.ts` (pnpm test:tg): a chat's grid is newest first across videos and files
// (core's PageHorizon, over the real rules).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import * as core from '../rules/core/tmplayer-rules.mjs'
import type { Rules, Video } from '../rules'
import { AUTO_PAGES, AUTO_TOTAL, IDLE_PAGES, offersKeepLooking } from '../ui/videoFilter.ts'
import { arrangedFor, listedOf, missingOf, readPage, readPast, readRound, type PageFeed } from './chatFeed.ts'

const r = core as unknown as Rules

interface Msg { id: number }
type Feed = PageFeed & { kind: 'video' | 'file' }

/** A chat of message ids by kind, paged newest first `size` at a time; `asks` what was asked. */
function chat(videos: number[], files: number[], size = 10, documents = new Set<number>()) {
    const posts = { video: [...videos].sort((a, b) => b - a), file: [...files].sort((a, b) => b - a) }
    const feeds: Feed[] = (['video', 'file'] as const).map((kind) => ({ kind, next: undefined, done: false }))
    const held = new Map<number, Video>()
    const asks: string[] = []
    const failing = new Set<string>()
    /** Kinds Telegram tells to wait, with the seconds. */
    const flooded = new Map<string, number>()
    const clock = { now: 0 }
    const listed = () => listedOf(r, held.values(), feeds).map((v) => v.messageId)
    const page = () =>
        readPage(feeds, () => listed().length, (skip) =>
            readRound<Feed, Msg>(
                r,
                feeds,
                async (f) => {
                    asks.push(f.kind)
                    if (failing.has(f.kind)) throw new Error('offline')
                    const wait = flooded.get(f.kind)
                    if (wait) throw new Error(`FLOOD_WAIT_${wait}`)
                    const older = posts[f.kind].filter((id) => !f.next || id < f.next)
                    const messages = older.slice(0, size).map((id) => ({ id }))
                    return { messages, next: older.length > size ? messages[messages.length - 1].id : undefined }
                },
                async (messages) => {
                    for (const m of messages) if (!documents.has(m.id)) held.set(m.id, { messageId: m.id } as Video)
                },
                skip,
                () => clock.now,
            ),
        )
    /** A video a search brought in ahead of the pages. */
    const find = (id: number) => held.set(id, { messageId: id } as Video)
    return { page, listed, find, feeds, asks, failing, flooded, clock }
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

test('a search told to wait is left alone until the wait is over, and what the other found is shown', async () => {
    const c = chat(range(1, 30), range(101, 130))
    c.flooded.set('video', 60)
    await c.page()
    assert.deepEqual(c.listed(), range(121, 130).reverse())
    assert.deepEqual(missingOf(c.feeds, c.clock.now), { wait: 60 })
    c.asks.length = 0
    await c.page()
    await c.page()
    await c.page()
    assert.deepEqual(c.asks, ['file', 'file'])
    // The files ran out, the videos have not: the chat is not finished, and asking while waiting asks nothing.
    assert.ok(!c.feeds.every((f) => f.done))
    assert.ok(newestFirst(c.listed()))
    c.flooded.clear()
    c.clock.now = 59_000
    await c.page()
    assert.deepEqual(c.asks, ['file', 'file'])
    assert.deepEqual(missingOf(c.feeds, c.clock.now), { wait: 1 })
    c.clock.now = 60_000
    await c.page()
    assert.deepEqual(c.asks.slice(2), ['video'])
    assert.equal(missingOf(c.feeds, c.clock.now), undefined)
})

test('a search that fails is asked once a page, not once a round', async () => {
    // The files list nothing in round after round (none is a video): the failed one is not asked again meanwhile.
    const c = chat(range(1, 30), range(101, 200), 10, new Set(range(101, 200)))
    c.failing.add('video')
    await c.page()
    assert.deepEqual(c.asks, ['video', 'file', 'file', 'file', 'file', 'file'])
    assert.deepEqual(missingOf(c.feeds, 0), { wait: 0 })
})

test('Keep looking is offered once nothing more is read by itself', () => {
    const at = (state: Parameters<typeof offersKeepLooking>[0]['state'], o: Partial<Parameters<typeof offersKeepLooking>[0]> = {}) =>
        offersKeepLooking({ state, auto: 0, total: 0, idle: 0, shown: 5, ...o })
    // No tiles: nothing asks for more by itself.
    assert.ok(at('off', { shown: 0 }))
    assert.ok(!at('off'))
    assert.ok(at('off', { idle: IDLE_PAGES }))
    // A filter reads by itself until its budget is spent, whether or not it hides anything.
    assert.ok(!at('on', { shown: 0 }))
    assert.ok(at('on', { auto: AUTO_PAGES }))
    assert.ok(at('on', { total: AUTO_TOTAL }))
    assert.ok(at('hides-all', { shown: 0, auto: AUTO_PAGES }))
})
