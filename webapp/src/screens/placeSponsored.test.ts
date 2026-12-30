import { test } from 'node:test'
import assert from 'node:assert/strict'
import { placeSponsored } from './placeSponsored.ts'

const ad = (id: number) => ({ id }) as never
const cards = (n: number) => Array.from({ length: n }, (_, i) => `c${i}`)
/** How many cards stand before each sponsored message. */
const before = (n: number, between: number, cols: number) => {
    const at: number[] = []
    let seen = 0
    for (const e of placeSponsored(cards(n), [ad(1), ad(2)], between, cols)) typeof e === 'string' ? seen++ : at.push(seen)
    return at
}

test('one column keeps the spacing as it is', () => assert.deepEqual(before(10, 3, 1), [3, 6]))

test('a message waits for the end of its row', () => {
    assert.deepEqual(before(20, 3, 3), [3, 6])
    assert.deepEqual(before(20, 3, 5), [5, 10])
    assert.deepEqual(before(30, 3, 10), [10, 20])
    assert.deepEqual(before(30, 7, 5), [10, 20])
})

test('fewer cards than a row: after the last one, once', () => assert.deepEqual(before(4, 3, 10), [4]))

test('fewer cards than the spacing: none', () => assert.deepEqual(before(2, 3, 5), []))
