import assert from 'node:assert/strict'
import { test } from 'node:test'
import { keptOrder, readTyped, searchFeeds, tileIds, trustedIds, type SearchFeed } from './searchKeep.ts'

const msg = (id: number, text = '', album: string | null = null, type = 'video') => ({ id, chat: { id: -100 }, text, groupedId: album, media: { type } })
const feed = (filter: string): SearchFeed<string> => ({ filter, next: undefined, done: false })

test('ranked tiles lead, the other finds of the typed words follow, strays are left out', () => {
    assert.deepEqual(keptOrder([2], 4, (i) => i === 0 || i === 2), [2, 0])
    assert.deepEqual(keptOrder([], 2, () => false), [])
})

test('hits none of which fits the words are all listed for the typed words, and none for another spelling', () => {
    // Telegram answered, the ranking placed nothing: the typed words are trusted, another spelling's finds are not.
    const tiles = trustedIds([msg(1), msg(2)], [], [])
    const trusted = new Set(tiles)
    assert.deepEqual(keptOrder([], 2, (i) => trusted.has(tiles[i])), [0, 1])
    assert.deepEqual(keptOrder([], 2, () => false), [])
    // Telegram answered nothing: nothing to trust, so the page can say so.
    assert.deepEqual(trustedIds([], [], []), [])
})

test('a video Telegram found by a tag line is trusted though its kept text lacks the words', () => {
    assert.deepEqual(trustedIds([msg(1), msg(2)], [], []), ['-100:1', '-100:2'])
})

test("a found picture brings its album's videos with no words of their own, and no others", () => {
    const photo = msg(10, '#tag', 'a', 'photo')
    const around = [photo, msg(11, '', 'a'), msg(12, '#tag', 'a'), msg(13, 'Other title', 'a'), msg(14, '', 'b'), msg(15, '', null)]
    assert.deepEqual(trustedIds([], [photo], around), ['-100:11', '-100:12'])
    // A non-photo answer of the photo search names no album.
    assert.deepEqual(trustedIds([], [msg(10, '#tag', 'a', 'document')], [msg(11, '', 'a')]), [])
})

test('a tile is found by any video it stands for', () => {
    const none = { video: null, copies: [], parts: [], pieces: [], seasons: [], packs: [] }
    assert.deepEqual(tileIds({ ...none, video: { id: 'a' }, copies: ['a', 'b'], parts: ['c'], pieces: ['d'] }), ['a', 'a', 'b', 'c', 'd'])
    assert.deepEqual(tileIds({ ...none, seasons: [{ episodes: [{ video: { id: 'e' }, copies: ['f'] }] }], packs: [{ video: { id: 'g' } }] }), ['e', 'f', 'g'])
})

test('the photo search has its own cursor, six a page, and counts before the search is over', async () => {
    const asked: [string, number | undefined, number][] = []
    const feeds = [feed('video'), feed('photo')]
    const ask = async (f: SearchFeed<string>, limit: number) => {
        asked.push([f.filter, f.next, limit])
        return f.filter === 'video' ? Object.assign(['v'], { next: undefined }) : Object.assign(['p'], { next: f.next === undefined ? 6 : undefined })
    }
    assert.deepEqual(await searchFeeds(feeds, 'photo', ask), { hits: ['v'], photos: ['p'] })
    assert.equal(feeds.every((f) => f.done), false)
    assert.deepEqual(await searchFeeds(feeds, 'photo', ask), { hits: [], photos: ['p'] })
    assert.equal(feeds.every((f) => f.done), true)
    assert.deepEqual(asked, [['video', undefined, 50], ['photo', undefined, 6], ['photo', 6, 6]])
})

test('a failing photo search leaves the others standing, and throws once it is the only one left', async () => {
    const feeds = [feed('video'), feed('photo')]
    const ask = async (f: SearchFeed<string>) => {
        if (f.filter === 'photo') throw new Error('FLOOD_WAIT_5')
        return Object.assign(['v'], { next: undefined })
    }
    assert.deepEqual(await searchFeeds(feeds, 'photo', ask), { hits: ['v'], photos: [] })
    assert.equal(feeds[1].done, false)
    await assert.rejects(searchFeeds(feeds, 'photo', ask), /FLOOD_WAIT_5/)
})

test('a garbage answer ends that search', async () => {
    const feeds = [feed('video'), feed('photo')]
    assert.deepEqual(await searchFeeds(feeds, 'photo', async () => Object.assign([], { next: 50 })), { hits: [], photos: [] })
    assert.equal(feeds.every((f) => f.done), true)
})

test('an empty first page that is not the end is read on, three pages at most', async () => {
    let reads = 0
    assert.equal(await readTyped(async () => ++reads === 2, () => false), true)
    assert.equal(reads, 2)
    reads = 0
    assert.equal(await readTyped(async () => (reads++, false), () => false), false)
    assert.equal(reads, 3)
    reads = 0
    await readTyped(async () => (reads++, false), () => true)
    assert.equal(reads, 1)
})
