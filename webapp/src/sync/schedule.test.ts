import assert from 'node:assert/strict'
import { test } from 'node:test'
import { COOL_MS, MIN_GAP_MS, QUICK_GAP_MS, writePace } from './schedule.ts'

test('a few quick writes, then the gap stretches to a few minutes and comes back when quiet', () => {
    const pace = writePace()
    let now = 1_800_000_000_000
    const gaps: number[] = []
    for (let i = 0; i < 8; i++) {
        const gap = pace.gap(now)
        gaps.push(gap)
        now += gap
        pace.wrote(now)
    }
    assert.deepEqual(gaps, [30_000, 30_000, 30_000, 60_000, 120_000, MIN_GAP_MS, MIN_GAP_MS, MIN_GAP_MS])
    assert.equal(pace.gap(now + 3 * COOL_MS), QUICK_GAP_MS)
    pace.reset()
    assert.equal(pace.gap(now), QUICK_GAP_MS)
})
