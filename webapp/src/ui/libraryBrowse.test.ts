import { test } from 'node:test'
import assert from 'node:assert/strict'
import { chipParams, chipsOf, narrowed, NO_CHIPS, ofKind, pickPool, genresIn } from './libraryBrowse.ts'

test('garbage in the address is every chip off', () => {
    const c = chipsOf({ kind: '<script>', un: 'yes', len: 'x'.repeat(10_000), lang: '../..' })
    assert.deepEqual(c, NO_CHIPS)
    assert.equal(narrowed(c), false)
})

test('the chips survive the address and back', () => {
    const c = { ...NO_CHIPS, kind: 'shows', unwatched: true, length: 'long', language: 'hi' } as const
    assert.deepEqual(chipsOf(chipParams(c)), c)
    assert.equal(narrowed(c), true)
})

test('shows and single videos split the cards', () => {
    const tiles = [{ kind: 'show' }, { kind: 'file' }]
    assert.deepEqual(ofKind(tiles, 'shows'), [{ kind: 'show' }])
    assert.deepEqual(ofKind(tiles, 'singles'), [{ kind: 'file' }])
    assert.equal(ofKind(tiles, 'all').length, 2)
})

test('Pick one for me never offers an 18+ video (DSC-H)', () => {
    const tile = (messageId: number, sensitive?: boolean) => ({ kind: 'file', item: { messageId, sensitive } })
    const tiles = [tile(1), tile(2, true), tile(3, false), { kind: 'show', item: { messageId: 4, sensitive: true } }]
    assert.deepEqual(pickPool(tiles).map((t) => t.item.messageId), [1, 3])
    assert.deepEqual(pickPool([tile(2, true)]), [])
})

test('year and genre survive the address; garbage there is off', () => {
    const c = { ...NO_CHIPS, year: 2019, genre: 3 }
    assert.deepEqual(chipsOf(chipParams(c)), c)
    assert.equal(narrowed(c), true)
    assert.deepEqual(chipsOf({ yr: '3019', gen: '64' }), NO_CHIPS)
    assert.deepEqual(chipsOf({ yr: '2019.5', gen: '-1' }), NO_CHIPS)
})

test('genres are read from a kept poster answer, TMDB ids and provider words, and garbage is dropped', () => {
    assert.deepEqual(genresIn({ match: true, genreIds: [35, 18, 'x', 1.5, -2] }), { ids: [35, 18], names: [] })
    assert.deepEqual(genresIn({ match: true, genres: ['Comedy', 7, 'x'.repeat(200)] }), { ids: [], names: ['Comedy'] })
    assert.deepEqual(genresIn({ match: false, genreIds: [35] }), { ids: [], names: [] })
    for (const junk of [null, 5, 'x', [], { match: true, genreIds: 'no', genres: {} }]) assert.deepEqual(genresIn(junk), { ids: [], names: [] })
    assert.equal(genresIn({ match: true, genreIds: Array.from({ length: 500 }, (_, i) => i) }).ids.length, 12)
})
