import assert from 'node:assert/strict'
import { test } from 'node:test'
import { NO_PICKS, paramsOf, picksOf } from './seeAll.ts'
import { releasesOn } from './homeOrder.ts'

test('See all filters come back from the address as they were written', () => {
    const picks = { fresh: true, unwatched: true, type: 'Shows' as const, chat: -100123, facets: 'len=short' }
    assert.deepEqual(picksOf(paramsOf(picks)), picks)
})

test('junk in the address reads as off', () => {
    assert.deepEqual(picksOf({ new: 'yes', un: ['1'], type: 'x', chat: '1e9', f: '<img src=x>' }), NO_PICKS)
    assert.equal(picksOf({ chat: '9999999999999999' }).chat, 0)
    assert.equal(picksOf({ f: 'a'.repeat(500) }).facets, '')
})

test('New releases is on for a Home never arranged, and as said or stored otherwise', () => {
    assert.equal(releasesOn('', '', true), true)
    assert.equal(releasesOn('', '', false), false)
    assert.equal(releasesOn('', 'continue,recent', true), false)
    assert.equal(releasesOn('', 'new-releases,recent', false), true)
    assert.equal(releasesOn('off', '', true), false)
    assert.equal(releasesOn('on', 'recent', false), true)
})
