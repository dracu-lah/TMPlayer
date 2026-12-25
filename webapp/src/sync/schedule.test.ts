import assert from 'node:assert/strict'
import { test } from 'node:test'
import { COOL_MS, MIN_GAP_MS, QUICK_GAP_MS, writePace, stretches } from './schedule.ts'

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

test('an outcome that waits for the viewer stretches the gap as a write does', () => {
    for (const kind of ['choose', 'tooNew', 'unreadable', 'otherAccount']) assert.equal(stretches({ kind }), true, kind)
    assert.equal(stretches({ kind: 'done', wrote: true }), true)
    assert.equal(stretches({ kind: 'done', wrote: false }), false)
    assert.equal(stretches({ kind: 'failed' }), false)
})
