// The carousel's dwell: a pause keeps what is left, anything that takes the bar off restarts it whole.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createDwell } from './heroDwell.ts'

test('a pause keeps the time left and a resume carries on from it', () => {
    const d = createDwell(8000)
    d.at(0)
    d.spend(3000)
    assert.equal(d.left(), 5000)
    d.at(0)
    assert.equal(d.left(), 5000)
    d.spend(1000)
    assert.equal(d.left(), 4000)
})

test('a new page starts whole', () => {
    const d = createDwell(8000)
    d.at(0)
    d.spend(7500)
    d.at(1)
    assert.equal(d.left(), 8000)
})

test('idle sleep, stop or reduced motion restart the dwell whole, not at once', () => {
    const d = createDwell(8000)
    d.at(2)
    d.spend(7999)
    d.reset()
    d.at(2)
    assert.equal(d.left(), 8000)
})

test('an overlong spend never goes below nothing', () => {
    const d = createDwell(8000)
    d.at(0)
    d.spend(99999)
    assert.equal(d.left(), 0)
})
