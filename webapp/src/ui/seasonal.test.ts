// The Christmas hat window, `node --test src/ui/seasonal.test.ts`
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { hatOn, markSrc } from './seasonal.ts'

test('the hat runs from December 1 to January 6', () => {
    assert.equal(hatOn(new Date(2026, 10, 30)), false)
    assert.equal(hatOn(new Date(2026, 11, 1)), true)
    assert.equal(hatOn(new Date(2026, 11, 31)), true)
    assert.equal(hatOn(new Date(2027, 0, 6)), true)
    assert.equal(hatOn(new Date(2027, 0, 7)), false)
    assert.equal(hatOn(new Date(2027, 6, 1)), false)
})

test('the mark picture follows the window', () => {
    assert.equal(markSrc('/', new Date(2026, 11, 25)), '/icon-xmas.svg')
    assert.equal(markSrc('/', new Date(2026, 5, 1)), '/icon.svg')
})
