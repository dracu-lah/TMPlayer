// `node --test src/ui/chatsVisit.test.ts`
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { expiries, seen, staleEntry } from './chatsVisit.ts'

const t0 = 1_000_000

test('only an absence of more than two minutes counts', () => {
    const before = expiries()
    seen(false, t0)
    seen(true, t0)
    seen(false, t0 + 119_000)
    assert.equal(expiries(), before)
    seen(true, t0)
    seen(false, t0 + 121_000)
    assert.equal(expiries(), before + 1)
})

test('an entry stamped before an absence is stale, a new one is not', () => {
    assert.equal(staleEntry(0, 1), true)
    assert.equal(staleEntry(1, 1), false)
    assert.equal(staleEntry(undefined, 1), false)
    assert.equal(staleEntry('0', 1), false)
    // The count starts over with a page load, while the entry keeps its stamp.
    assert.equal(staleEntry(3, 0), false)
})
