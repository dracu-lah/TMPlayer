// The desktop Search's rows for the web, the twin of the rules in SearchPalette.kt. `node --test src/ui/searchPalette.test.ts`
import assert from 'node:assert/strict'
import { test } from 'node:test'
import type { ChatItem, Tile } from '../tg/types.ts'
import { buildSections, CHAT_PREVIEW, CLIP_MIN, DEFAULT_FILTERS, filterTiles, filtersAreDefault, flatten, isFilmTile, keepKey, moveKey, PLACE_IDS, placeMatches, readFilters, RECENT_CHATS, RECENT_SHOWN, topMatchTile, type RowsInput } from './searchPalette.ts'

const chat = (id: number): ChatItem => ({ id, title: `Chat ${id}`, photo: null, pinned: false, kind: 'group', forum: false, self: false })
const tile = (n: number, kind: 'file' | 'show' = 'file', size = CLIP_MIN * 2): Tile =>
    ({ key: `t${n}`, kind, title: `Video ${n}`, item: { chatId: 1, messageId: n, size } as Tile['item'], seasons: 0, episodes: 0, copies: 1, versions: 1, parts: 1, pieces: 1, extra: null }) as Tile
const input = (more: Partial<RowsInput> = {}): RowsInput => ({
    text: '',
    recents: [],
    recentChats: [],
    matchingChats: [],
    showAllChats: false,
    tiles: [],
    videosShown: 40,
    actions: [],
    places: PLACE_IDS,
    ...more,
})
const ids = (i: RowsInput) => buildSections(i).map((s) => s.id)

test('an empty box lists recent searches, recent chats and Go to, in that order, each capped', () => {
    const s = buildSections(input({ recents: Array.from({ length: 20 }, (_, n) => `q${n}`), recentChats: Array.from({ length: 20 }, (_, n) => chat(n)) }))
    assert.deepEqual(s.map((x) => x.id), ['recents', 'chats', 'goto'])
    assert.equal(s[0].rows.length, RECENT_SHOWN)
    assert.equal(s[1].rows.length, RECENT_CHATS)
    assert.equal(s[2].rows.length, PLACE_IDS.length)
})

test('an empty box with nothing recent still offers Go to; a blank box counts as empty', () => {
    assert.deepEqual(ids(input()), ['goto'])
    assert.deepEqual(ids(input({ text: '   ', recents: ['a'] })), ['recents', 'goto'])
})

test('words list chats (three, then Show all), videos, ways on and Go to', () => {
    const matching = Array.from({ length: 5 }, (_, n) => chat(n))
    const s = buildSections(input({ text: 'harbour', matchingChats: matching, tiles: [tile(1), tile(2)], actions: ['other-chats'], places: ['home'] }))
    assert.deepEqual(s.map((x) => x.id), ['chats', 'videos', 'actions', 'goto'])
    assert.equal(s[0].rows.length, CHAT_PREVIEW + 1)
    assert.deepEqual(s[0].rows.at(-1), { kind: 'more-chats', key: 'more-chats', count: 5 })
    const all = buildSections(input({ text: 'harbour', matchingChats: matching, showAllChats: true }))
    assert.equal(all[0].rows.length, 5)
    assert.ok(!all[0].rows.some((r) => r.kind === 'more-chats'))
})

test('exactly the preview of chats has no Show all line', () => {
    const s = buildSections(input({ text: 'x', matchingChats: [chat(1), chat(2), chat(3)] }))
    assert.equal(s[0].rows.length, 3)
})

test('only the first videosShown cards are rows, and a negative count draws none', () => {
    const tiles = Array.from({ length: 100 }, (_, n) => tile(n))
    assert.equal(flatten(buildSections(input({ text: 'x', tiles, videosShown: 40 }))).filter((r) => r.kind === 'video').length, 40)
    assert.deepEqual(ids(input({ text: 'x', tiles, videosShown: -5, places: [] })), [])
})

test('row keys are unique across the list', () => {
    const rows = flatten(buildSections(input({ text: 'x', matchingChats: [chat(1), chat(2)], tiles: [tile(1), tile(2)], actions: ['clear-filters', 'add-chats'] })))
    assert.equal(new Set(rows.map((r) => r.key)).size, rows.length)
})

test('moveKey stops at both ends and starts from the right end', () => {
    const keys = ['a', 'b', 'c']
    assert.equal(moveKey(keys, 'a', 1), 'b')
    assert.equal(moveKey(keys, 'c', 1), 'c')
    assert.equal(moveKey(keys, 'a', -1), 'a')
    assert.equal(moveKey(keys, 'a', 6), 'c')
    assert.equal(moveKey(keys, null, 1), 'a')
    assert.equal(moveKey(keys, null, -1), 'c')
    assert.equal(moveKey(keys, 'gone', 1), 'a')
    assert.equal(moveKey(keys, 'gone', -1), 'c')
})

test('moveKey on garbage: no keys, a NaN or infinite step', () => {
    assert.equal(moveKey([], 'a', 1), null)
    assert.equal(moveKey(['a', 'b'], 'a', Number.NaN), 'a')
    assert.equal(moveKey(['a', 'b'], 'a', Number.POSITIVE_INFINITY), 'a')
    assert.equal(moveKey(['a', 'b'], 'a', 1.9), 'b')
})

test('keepKey keeps a line that is still there and goes to the first once it has gone', () => {
    assert.equal(keepKey(['a', 'b'], 'b'), 'b')
    assert.equal(keepKey(['a', 'b'], 'z'), 'a')
    assert.equal(keepKey(['a', 'b'], null), 'a')
    assert.equal(keepKey([], 'a'), null)
})

test('Go to matches by words, folding case and accents; empty words match nothing', () => {
    assert.ok(placeMatches('Favourites', 'fav'))
    assert.ok(placeMatches('Écrans', 'ecr'))
    assert.ok(placeMatches('Watch later', 'later watch'))
    assert.ok(!placeMatches('Home', ''))
    assert.ok(!placeMatches('Home', 'zzz'))
})

test('filters: kind and small clips screen the cards; a show is never small', () => {
    const tiles = [tile(1), tile(2, 'show'), tile(3, 'file', 1000)]
    assert.equal(filterTiles(tiles, DEFAULT_FILTERS).length, 3)
    assert.deepEqual(filterTiles(tiles, { kind: 'shows', hideSmall: false }).map((x) => x.key), ['t2'])
    assert.deepEqual(filterTiles(tiles, { kind: 'videos', hideSmall: false }).map((x) => x.key), ['t1', 't3'])
    assert.deepEqual(filterTiles(tiles, { kind: 'all', hideSmall: true }).map((x) => x.key), ['t1', 't2'])
    assert.ok(filtersAreDefault(DEFAULT_FILTERS))
    assert.ok(!filtersAreDefault({ kind: 'all', hideSmall: true }))
})

test('stored filters: garbage reads as the defaults', () => {
    assert.deepEqual(readFilters('{"kind":"shows","hideSmall":true}'), { kind: 'shows', hideSmall: true })
    assert.deepEqual(readFilters('{"kind":"films","hideSmall":false}'), { kind: 'films', hideSmall: false })
    // Chats alone is not put back: a palette opened later would hide every video.
    assert.deepEqual(readFilters('{"kind":"chats","hideSmall":true}'), { kind: 'all', hideSmall: true })
    for (const bad of [null, undefined, 'not json', '[]', '{"kind":"zzz","hideSmall":"yes"}', 42, '{"kind":{"a":1}}']) assert.deepEqual(readFilters(bad), DEFAULT_FILTERS)
})

const named = (n: number, title: string, more: Partial<Tile['item']> = {}, kind: 'file' | 'show' = 'file'): Tile =>
    ({ ...tile(n, kind), title, item: { chatId: 1, messageId: n, size: CLIP_MIN * 2, duration: 0, ...more } as Tile['item'] }) as Tile

test('top match: the first card when its title is the words or starts with them, with another card beside it', () => {
    const tiles = [named(1, 'Night Harbour 2021'), named(2, 'Harbour Lights')]
    assert.equal(topMatchTile(tiles, 'night harbour')?.key, 't1')
    assert.equal(topMatchTile(tiles, 'Night.Harbour')?.key, 't1')
    // Only a word shared, one card alone, or one letter: no top card.
    assert.equal(topMatchTile(tiles, 'harbour'), null)
    assert.equal(topMatchTile(tiles.slice(0, 1), 'night harbour'), null)
    assert.equal(topMatchTile(tiles, 'n'), null)
    assert.equal(topMatchTile([], 'night'), null)
})

test('films: a year, feature length or an unknown length that is no clip; never a show', () => {
    assert.ok(isFilmTile(named(1, 'Night Harbour 2021')))
    assert.ok(isFilmTile(named(2, 'Night Harbour', { duration: 90 * 60 })))
    assert.ok(isFilmTile(named(3, 'Night Harbour', { duration: 0, size: CLIP_MIN * 2 })))
    assert.ok(!isFilmTile(named(4, 'Night Harbour', { duration: 5 * 60 })))
    assert.ok(!isFilmTile(named(5, 'Night Harbour', { duration: 0, size: 1000 })))
    assert.ok(!isFilmTile(named(6, 'Harbour Lights 2021', {}, 'show')))
})

test('the top match is a line of its own first, and not listed again among the videos', () => {
    const tiles = [named(1, 'Night Harbour 2021'), named(2, 'Harbour Lights'), named(3, 'Harbour Notes')]
    const s = buildSections(input({ text: 'night harbour', matchingChats: [chat(1)], tiles, top: tiles[0] }))
    assert.deepEqual(s.map((x) => x.id), ['top', 'chats', 'videos', 'goto'])
    const rows = flatten(s)
    assert.deepEqual(rows.filter((r) => r.kind === 'video').map((r) => r.key), ['v-t1', 'v-t2', 'v-t3'])
    assert.equal(new Set(rows.map((r) => r.key)).size, rows.length)
    assert.deepEqual(s[0].rows, [{ kind: 'video', key: 'v-t1', tile: tiles[0], top: true }])
})
