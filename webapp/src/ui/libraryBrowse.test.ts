import { test } from 'node:test'
import assert from 'node:assert/strict'
import { chipParams, chipsOf, narrowed, NO_CHIPS, ofKind } from './libraryBrowse.ts'

test('garbage in the address is every chip off', () => {
    const c = chipsOf({ kind: '<script>', un: 'yes', len: 'x'.repeat(10_000), lang: '../..' })
    assert.deepEqual(c, NO_CHIPS)
    assert.equal(narrowed(c), false)
})

test('the chips survive the address and back', () => {
    const c = { kind: 'shows', unwatched: true, length: 'long', language: 'hi' } as const
    assert.deepEqual(chipsOf(chipParams(c)), c)
    assert.equal(narrowed(c), true)
})

test('shows and single videos split the cards', () => {
    const tiles = [{ kind: 'show' }, { kind: 'file' }]
    assert.deepEqual(ofKind(tiles, 'shows'), [{ kind: 'show' }])
    assert.deepEqual(ofKind(tiles, 'singles'), [{ kind: 'file' }])
    assert.equal(ofKind(tiles, 'all').length, 2)
})
