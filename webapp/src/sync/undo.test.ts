// The web's Undo (restoreHistory, restoreLater) dates what it puts back with undoTimes.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { undoTimes } from './undo.ts'

const NOW = 1_800_000_000_000

test('entries whose removal was synced are dated after that sync, in the old order', () => {
    const entries = [3, 1, 2].map((time) => ({ time, removedAt: NOW - 10 }))
    const times = undoTimes(entries, NOW - 5, NOW)
    assert.ok(times.every((t) => t > NOW - 10))
    assert.deepEqual([times[1] < times[2], times[2] < times[0]], [true, true])
})

test('an entry whose removal has not gone out, or with sync off, keeps its date', () => {
    assert.deepEqual(undoTimes([{ time: 7, removedAt: NOW - 1 }, { time: 8 }], NOW - 5, NOW), [7, 8])
    assert.deepEqual(undoTimes([{ time: 7, removedAt: NOW - 1 }], 0, NOW), [7])
})
