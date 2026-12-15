import assert from 'node:assert/strict'
import { test } from 'node:test'
import { CAP_MS, isTransient, retrying, retryDelay } from './retry.ts'

test('the waits double from one second, are capped, and the jitter only shortens them', () => {
    assert.deepEqual([1, 2, 3, 4, 5].map((n) => retryDelay(n, 1)), [1000, 2000, 4000, 8000, 16000])
    assert.equal(retryDelay(6, 1), CAP_MS)
    assert.equal(retryDelay(Number.MAX_SAFE_INTEGER, 1), CAP_MS)
    assert.equal(retryDelay(0, 0.5), 0)
    assert.equal(retryDelay(2, 0), 1500)
    assert.equal(retryDelay(2, NaN), retryDelay(2, 0))
    assert.equal(retryDelay(2, 9), retryDelay(2, 1))
})

test('a failure that passes is transient, a verdict is not, and garbage never throws', () => {
    for (const yes of ['TDLib 500: Request aborted', 'Request aborted', 'timeout', 'Network error', '', '   ', 'FLOOD_WAIT_5', 'something odd'])
        assert.equal(isTransient(yes), true, yes)
    for (const no of ['CHANNEL_PRIVATE', 'AUTH_KEY_UNREGISTERED', 'PEER_ID_INVALID', 'TDLib 400: Bad Request'])
        assert.equal(isTransient(no), false, no)
    assert.equal(isTransient(null), true)
    for (const junk of ['\u0000￿', '5'.repeat(100_000), 'FLOOD_WAIT_99999999999999999999']) isTransient(junk)
})

test('Request aborted twice then success never throws, on a fake clock', async () => {
    let calls = 0
    const waits: number[] = []
    const answer = await retrying(
        async () => {
            if (++calls <= 2) throw new Error('TDLib 500: Request aborted')
            return 'ok'
        },
        { sleep: async (ms) => void waits.push(ms), onWait: () => {}, random: () => 1 },
    )
    assert.equal(answer, 'ok')
    assert.deepEqual(waits, [1000, 2000])
})

test('a call that never answers throws its last error after five waits; a verdict at once', async () => {
    const waits: number[] = []
    await assert.rejects(
        retrying(async () => { throw new Error('Request aborted') }, { sleep: async (ms) => void waits.push(ms), random: () => 1 }),
        /Request aborted/,
    )
    assert.deepEqual(waits, [1000, 2000, 4000, 8000, 16000])
    let calls = 0
    await assert.rejects(retrying(async () => { calls++; throw Object.assign(new Error('x'), { text: 'CHANNEL_PRIVATE' }) }, { sleep: async () => {} }))
    assert.equal(calls, 1)
})

test('a short flood wait is waited out, a long one and an abort are not', async () => {
    const waits: number[] = []
    let n = 0
    await retrying(async () => { if (n++ === 0) throw new Error('FLOOD_WAIT_30') }, { sleep: async (ms) => void waits.push(ms), random: () => 1 })
    assert.deepEqual(waits, [31000])
    await assert.rejects(retrying(async () => { throw new Error('FLOOD_WAIT_3600') }, { sleep: async () => {} }), /FLOOD/)
    let calls = 0
    await assert.rejects(retrying(async () => { calls++; throw new DOMException('aborted', 'AbortError') }, { sleep: async () => {} }))
    assert.equal(calls, 1)
})
