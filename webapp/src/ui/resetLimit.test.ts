import assert from 'node:assert/strict'
import { test } from 'node:test'
import { RESET_IDLE_MS, RESET_MAX_MS, resetLimit } from './resetLimit.ts'

function clocks() {
    const at = { wall: 1_000_000, mono: 0 }
    const limit = resetLimit(
        () => at.wall,
        () => at.mono,
    )
    const pass = (ms: number) => ((at.wall += ms), (at.mono += ms))
    return { at, limit, pass }
}

test('two minutes without input end it, and it stays over', () => {
    const { limit, pass } = clocks()
    pass(RESET_IDLE_MS - 1)
    assert.equal(limit.input(), true)
    pass(RESET_IDLE_MS)
    assert.equal(limit.input(), false)
    assert.equal(limit.left(), 0)
    assert.equal(limit.input(), false)
})

test('five minutes end it however often a key is pressed', () => {
    const { limit, pass } = clocks()
    let taken = 0
    for (let t = 30_000; t <= RESET_MAX_MS; t += 30_000) {
        pass(30_000)
        if (limit.input()) taken++
    }
    assert.equal(taken, RESET_MAX_MS / 30_000 - 1)
})

test('a sleep counts, though the page clock stood still', () => {
    const { at, limit } = clocks()
    at.wall += RESET_IDLE_MS
    assert.equal(limit.input(), false)
})

test('a clock set back ends it, and never gives more time', () => {
    const { at, limit, pass } = clocks()
    pass(60_000)
    assert.equal(limit.input(), true)
    at.wall -= 3_600_000
    assert.equal(limit.input(), false)
})

test("a time sync's small step back is let through, and the page clock still counts", () => {
    const { at, limit, pass } = clocks()
    pass(1_000)
    assert.equal(limit.input(), true)
    at.wall -= 500
    assert.equal(limit.input(), true)
    at.mono += RESET_IDLE_MS
    assert.equal(limit.input(), false)
})
