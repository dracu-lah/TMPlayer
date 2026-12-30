import { test } from 'node:test'
import assert from 'node:assert/strict'
import { applyWaiting } from './applyWaiting.ts'

function fakes() {
    const seen = { reloads: 0, skips: 0, controlling: () => {} }
    const wb = { addEventListener: (_: 'controlling', fn: () => void) => void (seen.controlling = fn), messageSkipWaiting: () => void seen.skips++ }
    return { seen, wb, reload: () => void seen.reloads++ }
}

test('Reload with no waiting worker reloads at once', () => {
    for (const registration of [{ waiting: null }, undefined]) {
        const { seen, wb, reload } = fakes()
        applyWaiting(wb, registration, reload)
        assert.deepEqual([seen.reloads, seen.skips], [1, 0])
    }
})

test('Reload with a waiting worker asks it to take over, then reloads', () => {
    const { seen, wb, reload } = fakes()
    applyWaiting(wb, { waiting: {} }, reload)
    assert.deepEqual([seen.reloads, seen.skips], [0, 1])
    seen.controlling()
    assert.equal(seen.reloads, 1)
})
