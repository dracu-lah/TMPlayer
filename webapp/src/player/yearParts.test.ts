import assert from 'node:assert/strict'
import { test } from 'node:test'
import { yearParts } from './yearParts.ts'

test('the year stands apart from the name that may be cut', () => {
    assert.deepEqual(yearParts('2012 (2009)'), ['2012', ' (2009)'])
    assert.deepEqual(yearParts('Night Train'), ['Night Train', ''])
    assert.deepEqual(yearParts('(2009)'), ['(2009)', ''])
})
