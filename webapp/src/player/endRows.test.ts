import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import type { Tile, VideoItem } from '../tg/types.ts'
import { noRows, ROW_MAX, selectEndRows } from './endRows.ts'

// The rule is core's EndScreenRows; this file reads its source so the number cannot drift.
const kotlin = readFileSync(new URL('../../../core/src/pureMain/kotlin/com/tmplayer/data/EndScreenRows.kt', import.meta.url), 'utf8')

const video = (chatId: number, messageId: number): VideoItem => ({ chatId, messageId, title: `v${messageId}`, name: `v${messageId}` }) as VideoItem
const tile = (v: VideoItem, kind: Tile['kind'] = 'file', title = v.title): Tile => ({ key: `${v.chatId}:${v.messageId}`, kind, title, item: v }) as Tile
const pick = (o: Partial<Parameters<typeof selectEndRows>[0]> & { current: VideoItem }) =>
    selectEndRows({ own: [], ownTitle: null, chat: [], recent: [], watched: new Set(), ...o })

test("the row size is the apps'", () => {
    assert.equal(ROW_MAX, Number(/const val ROW_MAX = (\d+)/.exec(kotlin)?.[1]))
})

test("a film offers the chat's other unwatched cards and not itself", () => {
    const here = video(1, 1)
    const a = video(1, 2)
    const b = video(1, 3)
    const seen = video(1, 4)
    const rows = pick({ current: here, chat: [tile(here), tile(a), tile(seen), tile(b)], watched: new Set(['1:4']) })
    assert.deepEqual(rows.more.map((t) => t.key), ['1:2', '1:3'])
    assert.equal(rows.nextSeries, null)
})

test('nothing to offer in a tiny chat, and nothing breaks on empty lists', () => {
    const here = video(1, 1)
    assert.deepEqual(pick({ current: here, chat: [tile(here)] }), noRows())
    assert.deepEqual(pick({ current: here }), noRows())
})

test('a row holds twelve at most', () => {
    const here = video(1, 1)
    const many = Array.from({ length: 40 }, (_, i) => tile(video(1, 10 + i)))
    assert.equal(pick({ current: here, chat: many }).more.length, ROW_MAX)
})

test('recently added leaves out what is above, watched and itself', () => {
    const here = video(1, 1)
    const inChat = video(1, 2)
    const elsewhere = video(9, 3)
    const seen = video(9, 4)
    const rows = pick({ current: here, chat: [tile(inChat)], recent: [tile(here), tile(elsewhere), tile(inChat), tile(seen), tile(elsewhere)], watched: new Set(['9:4']) })
    assert.deepEqual(rows.more.map((t) => t.key), ['1:2'])
    assert.deepEqual(rows.recent.map((t) => t.key), ['9:3'])
})

test("the show's own card and episodes are never offered; another show becomes the next series", () => {
    const e1 = video(1, 1)
    const e2 = video(1, 2)
    const other = video(1, 50)
    const rows = pick({
        current: e2,
        own: [e1, e2],
        ownTitle: 'Harbour Notes',
        chat: [tile(e2, 'show', 'Harbour Notes'), tile(other, 'show', 'Glass Garden')],
        recent: [tile(e1)],
    })
    assert.equal(rows.nextSeries?.title, 'Glass Garden')
    assert.deepEqual(rows.more, [])
    assert.deepEqual(rows.recent, [])
})

test('a watched show is not the next series, and a finished show says it is complete', () => {
    const e1 = video(1, 1)
    const e2 = video(1, 2)
    const done = video(1, 50)
    const rows = pick({ current: e2, own: [e1, e2], ownTitle: 'Harbour Notes', chat: [tile(done, 'show', 'Glass Garden')], watched: new Set(['1:1', '1:50']) })
    assert.equal(rows.nextSeries, null)
    assert.equal(rows.seriesComplete, true)
    assert.equal(pick({ current: e2, own: [e1, e2], watched: new Set() }).seriesComplete, false)
    assert.equal(pick({ current: video(1, 9) }).seriesComplete, false)
})

test('the same video twice in a cached list shows once, in either row', () => {
    const here = video(1, 1)
    const a = video(1, 2)
    const b = video(1, 3)
    const fresh = video(9, 3)
    const rows = pick({ current: here, chat: [tile(a), tile(b), tile(a), tile(b)], recent: [tile(fresh), tile(fresh), tile(a)] })
    assert.deepEqual(rows.more.map((t) => t.key), ['1:2', '1:3'])
    assert.deepEqual(rows.recent.map((t) => t.key), ['9:3'])
})
