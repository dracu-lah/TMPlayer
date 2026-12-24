import assert from 'node:assert/strict'
import { test } from 'node:test'
import { asksMatch, yearParts } from './yearParts.ts'

test('the year stands apart from the name that may be cut', () => {
    assert.deepEqual(yearParts('2012 (2009)'), ['2012', ' (2009)'])
    assert.deepEqual(yearParts('Night Train'), ['Night Train', ''])
    assert.deepEqual(yearParts('(2009)'), ['(2009)', ''])
})

test('a renamed video is asked about only when a title was picked for it', () => {
    assert.equal(asksMatch(true, null, null, false), true)
    assert.equal(asksMatch(true, null, 'Holiday cut', false), false)
    assert.equal(asksMatch(true, null, 'Holiday cut', true), true)
    assert.equal(asksMatch(false, null, null, false), false)
    assert.equal(asksMatch(true, 'Harbour Notes', null, false), false)
})
