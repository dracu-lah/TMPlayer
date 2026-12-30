import { test } from 'node:test'
import assert from 'node:assert/strict'
import { MAX_AGE_MS, MAX_BYTES, MAX_CARDS, pageOf, sizeMatches, heroOf, snapshotOf, SNAPSHOT_VERSION } from './homeSnapshot.ts'
import type { HomePage, HomeRow, Tile } from '../tg/types.ts'

const MB = 1024 * 1024
const NOW = 1_800_000_000_000
const ALL = { minBytes: 0, maxBytes: 8 * 1024 * MB, now: NOW }

const tile = (chatId: number, messageId: number, title = `Clip ${messageId}`, size = 500 * MB): Tile => ({
    key: `${chatId}:${messageId}`,
    kind: 'file',
    title,
    item: {
        key: `f${chatId}-${messageId}`,
        size,
        chatId,
        messageId,
        duration: 3600,
        title,
        name: title,
        chat: `Chat ${chatId}`,
        date: NOW - messageId * 1000,
        thumb: `t${chatId}-${messageId}`,
        cover: 'abc',
        copies: [{ key: 'c', size: 1, width: 1, height: 1, codec: null }],
        storyboard: { sprite: { key: 's', size: 1 }, map: { key: 'm', size: 1 } },
        canBeSaved: true,
        tile: '1080p',
        poster: null,
    },
    seasons: 0,
    episodes: 0,
    copies: 1,
    versions: 1,
    parts: 1,
    pieces: 1,
    extra: null,
    badge: null,
})

const row = (chatId: number, count: number, kind: HomeRow['kind'] = 'chat'): HomeRow => ({
    key: kind === 'chat' ? `chat:${chatId}` : kind,
    kind,
    chatId: kind === 'chat' ? chatId : null,
    title: kind === 'chat' ? `Chat ${chatId}` : null,
    loaded: true,
    starredOnly: false,
    tiles: Array.from({ length: count }, (_, i) => tile(chatId, i + 1)),
    hasMore: false,
    asRow: true,
    noneChosen: false,
})

const page = (rows: HomeRow[]): HomePage => ({ rows, gone: [{ chatId: 1, messageId: 2 }], selfId: 7, settled: true, failed: 2 })

test('an 18+ card comes back still marked, so it is drawn blurred (LG8)', () => {
    const marked = row(1, 2)
    marked.tiles[0]!.item.sensitive = true
    const back = pageOf(snapshotOf(page([marked]), NOW)!, ALL)!
    assert.deepEqual(back.rows[0]!.tiles.map((t) => t.item.sensitive === true), [true, false])
})

test('one card and a row of them come back as the page drew them, not settled and with nothing to forget', () => {
    const text = snapshotOf(page([row(1, 1)]), NOW)!
    const back = pageOf(text, ALL)!
    assert.equal(back.rows.length, 1)
    assert.equal(back.rows[0].tiles[0].item.messageId, 1)
    assert.equal(back.rows[0].tiles[0].item.thumb, 't1-1')
    assert.equal(back.rows[0].tiles[0].item.tile, '1080p')
    assert.equal(back.settled, false)
    assert.deepEqual(back.gone, [])
    assert.equal(back.failed, undefined)
    assert.equal(back.selfId, 7)
})

test('what only the player needs is not kept: no copies, no storyboard', () => {
    const back = pageOf(snapshotOf(page([row(1, 3)]), NOW), ALL)!
    assert.deepEqual(back.rows[0].tiles[0].item.copies, [])
    assert.equal(back.rows[0].tiles[0].item.storyboard, null)
})

test('nothing to keep is no file', () => {
    assert.equal(snapshotOf(page([]), NOW), null)
    assert.equal(snapshotOf(page([row(1, 0)]), NOW), null)
    // A named list's row is built in the page from the lists it keeps, never stored.
    assert.equal(snapshotOf(page([row(1, 3, 'list')]), NOW), null)
})

test('200 cards are the most, counted down the rows, and the file stays under 64 KB', () => {
    const rows = Array.from({ length: 12 }, (_, i) => row(i + 1, 60))
    const text = snapshotOf(page(rows), NOW)!
    assert.ok(text.length <= MAX_BYTES, `${text.length} bytes`)
    const back = pageOf(text, ALL)!
    const cards = back.rows.reduce((n, r) => n + r.tiles.length, 0)
    assert.ok(cards <= MAX_CARDS && cards > 0, `${cards} cards`)
    // The first rows are the ones kept, in order, and a cut row says it has more.
    assert.equal(back.rows[0].key, 'chat:1')
    assert.ok(back.rows.every((r) => r.hasMore))
})

test('right to left titles survive and a huge title is cut short, not kept whole', () => {
    const rtl = tile(3, 1, 'فيلم قصير ‏(2024) שלום')
    const huge = tile(3, 2, 'x'.repeat(10_000))
    const back = pageOf(snapshotOf(page([{ ...row(3, 0), tiles: [rtl, huge] }]), NOW), ALL)
    assert.ok(back)
    assert.equal(back!.rows[0].tiles.length, 2)
    assert.equal(back!.rows[0].tiles[1].title.length, 500)
    assert.equal(back!.rows[0].tiles[0].title, 'فيلم قصير ‏(2024) שלום')
})

test('100 KB of noise, text that is not JSON and the wrong thing entirely are no snapshot', () => {
    assert.equal(pageOf('x'.repeat(100 * 1024), ALL), null)
    assert.equal(pageOf('{"v":1,"at":1,"selfId":null,"rows":' + '['.repeat(100_000), ALL), null)
    assert.equal(pageOf('', ALL), null)
    assert.equal(pageOf(null, ALL), null)
    assert.equal(pageOf(undefined, ALL), null)
    assert.equal(pageOf(42, ALL), null)
    assert.equal(pageOf('[]', ALL), null)
    assert.equal(pageOf('null', ALL), null)
    assert.equal(pageOf('{}', ALL), null)
})

test('a wrong version is no snapshot', () => {
    const text = snapshotOf(page([row(1, 2)]), NOW)!
    assert.ok(pageOf(text, ALL))
    assert.equal(pageOf(text.replace(`"v":${SNAPSHOT_VERSION}`, `"v":${SNAPSHOT_VERSION + 1}`), ALL), null)
    assert.equal(pageOf(text.replace(`"v":${SNAPSHOT_VERSION}`, '"v":0'), ALL), null)
})

test('a row or a card that does not hold up is skipped and the others stay', () => {
    const good = JSON.parse(snapshotOf(page([row(1, 2), row(2, 2)]), NOW)!)
    good.rows[0].tiles[0] = { key: 5 }
    good.rows.splice(1, 0, 'garbage', null, { key: 'x' })
    const back = pageOf(JSON.stringify(good), ALL)!
    assert.deepEqual(back.rows.map((r) => r.key), ['chat:1', 'chat:2'])
    assert.equal(back.rows[0].tiles.length, 1)
})

test('the size limits the viewer has now apply to the stored cards', () => {
    const rows = [{ ...row(1, 0), tiles: [tile(1, 1, 'small', 5 * MB), tile(1, 2, 'fine', 600 * MB), tile(1, 3, 'huge', 30 * 1024 * MB)] }]
    const text = snapshotOf(page(rows), NOW)!
    const back = pageOf(text, { minBytes: 50 * MB, maxBytes: 4 * 1024 * MB, now: NOW })!
    assert.deepEqual(back.rows[0].tiles.map((t) => t.title), ['fine'])
    // A row the limits empty has nothing to draw, and a page of such rows is no snapshot.
    assert.equal(pageOf(text, { minBytes: 31 * 1024 * MB, maxBytes: 8 * 1024 * MB, now: NOW }), null)
    assert.equal(sizeMatches(0, 50 * MB, 4 * 1024 * MB), true, 'a file of no known size passes')
    assert.equal(sizeMatches(100 * 1024 * MB, 50 * MB, 8 * 1024 * MB), true, 'the top is no ceiling')
})

test('a stored snapshot too old is not drawn, one from the future (a clock set back) is', () => {
    const text = snapshotOf(page([row(1, 2)]), NOW)!
    assert.ok(pageOf(text, { ...ALL, now: NOW + MAX_AGE_MS - 1 }))
    assert.equal(pageOf(text, { ...ALL, now: NOW + MAX_AGE_MS + 1 }), null)
    assert.ok(pageOf(text, { ...ALL, now: NOW - 3 * 24 * 3600 * 1000 }))
})

test('another profile reads nothing of this one: the key is the profile\'s own and the text has no account in it', () => {
    const text = snapshotOf(page([row(1, 2)]), NOW)!
    // The profile scoping is store/kv.ts' (scopedKey); the file itself names no account, name or number.
    assert.ok(!/"(phone|username|accountId|me)"/.test(text))
})

test('a thousand garbage shapes never throw', () => {
    const base = JSON.parse(snapshotOf(page([row(1, 3)]), NOW)!)
    const shapes: unknown[] = [1, 'a', null, true, [], {}, [null], { rows: 3 }, { v: 1 }, { v: 1, at: 'x', rows: [] }, { ...base, rows: 'x' }, { ...base, at: NaN }, { ...base, selfId: 'x' }]
    for (let i = 0; i < 1000; i++) {
        const s = shapes[i % shapes.length]
        assert.doesNotThrow(() => pageOf(typeof s === 'string' ? s : JSON.stringify(s), ALL))
    }
})

test('the carousel flag: kept, absent on an old file, and noise says nothing', () => {
    assert.equal(heroOf(JSON.stringify({ v: 2, at: 1, selfId: null, rows: [], hero: false })), false)
    assert.equal(heroOf(JSON.stringify({ v: 2, at: 1, selfId: null, rows: [], hero: true })), true)
    for (const bad of [null, 7, '', 'nope', 'null', '[]', '{"v":2}', '{"hero":"no"}', '{"hero":{}}']) assert.equal(heroOf(bad), null, String(bad))
})
