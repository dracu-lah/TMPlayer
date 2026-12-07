// How long a toast stays (ui/toastTiming.ts): never forever. `node --test src/ui/toastTiming.test.ts`
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { toastDurationMs } from './toastTiming.ts'

test('a short line stays 4 s, a long one longer, never past 10 s', () => {
    assert.equal(toastDurationMs('Saved', false), 4000)
    assert.equal(toastDurationMs('x'.repeat(40), false), 4000)
    assert.equal(toastDurationMs('x'.repeat(80), false), 4000 + 40 * 70)
    assert.equal(toastDurationMs('x'.repeat(100000), false), 10000)
})

test('an action holds it 8 s at least, an error with a retry 10 s', () => {
    assert.equal(toastDurationMs('Hidden', true), 8000)
    assert.equal(toastDurationMs('Hidden', true, 'success'), 8000)
    assert.equal(toastDurationMs('Could not load', true, 'error'), 10000)
    assert.equal(toastDurationMs('Could not load', false, 'error'), 4000)
    assert.equal(toastDurationMs('x'.repeat(5000), true), 10000)
})

test('a TV reads from the sofa: 1.5 times as long, 12 s at most', () => {
    assert.equal(toastDurationMs('Saved', false, 'info', true), 6000)
    assert.equal(toastDurationMs('Hidden', true, 'info', true), 12000)
    assert.equal(toastDurationMs('x'.repeat(5000), true, 'error', true), 12000)
})

test('garbage in gives a finite time', () => {
    assert.equal(toastDurationMs('', false), 4000)
    assert.equal(toastDurationMs(undefined as unknown as string, true), 8000)
})
