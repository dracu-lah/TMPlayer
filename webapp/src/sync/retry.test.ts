// T11: a sync that did not go through is tried again by itself after a growing wait with jitter,
// never before a flood wait ends; the same numbers as core's SyncRetryTest, on a fake clock.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { CAP_MS, CAUSE_MAX, IDLE_MS, MAX_FLOOD_MS, after, delayMs, failing, floodSeconds, holdUntil, readTiming, scrub, type Timing } from './retry.ts'

const T0 = 1_800_000_000_000
const MIN = 60_000

test('the wait doubles with each failure, from a minute to an hour, and the jitter takes off at most half', () => {
    assert.deepEqual(
        [1, 2, 3, 4, 5, 6, 7, 8].map((n) => delayMs(n, 0, 1)),
        [1, 2, 4, 8, 16, 32, 60, 60].map((m) => m * MIN),
    )
    for (let n = 1; n <= 30; n++) {
        const top = delayMs(n, 0, 1)
        assert.equal(delayMs(n, 0, 0), top / 2)
        const mid = delayMs(n, 0, 0.37)
        assert.ok(mid >= top / 2 && mid <= top)
    }
    // Garbage is held to its limits.
    assert.equal(delayMs(3, 0, 9), delayMs(3, 0, 1))
    assert.equal(delayMs(3, 0, -1), delayMs(3, 0, 0))
    assert.equal(delayMs(3, 0, NaN), delayMs(3, 0, 0))
    assert.equal(delayMs(0, 0, 0.5), 0)
    assert.equal(delayMs(NaN, 0, 0.5), 0)
    assert.equal(delayMs(1e9, 0, 1), CAP_MS)
})

test('a flood wait is never cut short and an absurd one is held to a day', () => {
    assert.equal(delayMs(1, 7200, 0), 7200_000 + 1000)
    assert.equal(delayMs(5, 3, 1), delayMs(5, 0, 1))
    assert.equal(delayMs(1, 1e12, 0.5), MAX_FLOOD_MS)
    assert.equal(delayMs(1, -5, 0.5), delayMs(1, 0, 0.5))
    assert.equal(floodSeconds(new Error('FLOOD_WAIT_42')), 42)
    assert.equal(floodSeconds({ text: 'FLOOD_WAIT_X', seconds: 7 }), 7)
    assert.equal(floodSeconds(new Error('Too Many Requests: retry after 9')), 9)
    assert.equal(floodSeconds(new Error('PEER_ID_INVALID')), 0)
    assert.equal(floodSeconds(null), 0)
})

test('after a run the status carries the next try, by kind, and the count', () => {
    const run = (kind: Timing['kind'], before?: Timing, flood = 0) => after<Timing>(before, { kind, at: T0 }, flood, 1)
    assert.equal(run('failed').retryAt, T0 + MIN)
    const third = run('failed', { kind: 'failed', at: 1, failures: 2 })
    assert.equal(third.failures, 3)
    assert.equal(third.retryAt, T0 + 4 * MIN)
    assert.ok(failing(third))
    assert.equal(run('noConnection', third).failures, 3)
    assert.equal(run('noConnection').retryAt, T0 + IDLE_MS)
    assert.equal(run('waitingForFile').retryAt, T0 + IDLE_MS)
    for (const kind of ['done', 'unreadable', 'tooNew', 'otherAccount', 'twoCopies'] as const) {
        assert.equal(run(kind, third).retryAt, 0, kind)
        assert.equal(run(kind, third).failures, 0, kind)
    }
    const flood = run('failed', undefined, 600)
    assert.equal(flood.floodUntil, T0 + 601_000)
    assert.equal(flood.retryAt, T0 + 601_000)
})

test('a start or the line back waits only for a flood wait; every other run for the back off too', () => {
    const s: Timing = { kind: 'failed', at: T0, retryAt: T0 + 30 * MIN, floodUntil: T0 + 5 * MIN }
    assert.equal(holdUntil(s, true), T0 + 5 * MIN)
    assert.equal(holdUntil(s, false), T0 + 30 * MIN)
    assert.equal(holdUntil(null, false), 0)
})

test('on a fake clock, failures are tried again by themselves with growing gaps until one goes through', () => {
    // index.ts's schedule in miniature: the next run is at the later of the few-minutes gap and the hold.
    const script: Timing['kind'][] = ['failed', 'failed', 'failed', 'failed', 'failed', 'done']
    let now = T0
    let status: Timing | null = null
    const at: number[] = []
    for (const kind of script) {
        at.push(now)
        status = after(status, { kind, at: now }, 0, 0.5)
        if (!status.retryAt) break
        now = Math.max(now + 3 * MIN, holdUntil(status, false))
    }
    assert.equal(at.length, 6)
    const gaps = at.slice(1).map((t, i) => t - at[i])
    assert.deepEqual(gaps, [...gaps].sort((a, b) => a - b))
    assert.ok(gaps.every((g) => g >= 3 * MIN && g <= CAP_MS))
    assert.equal(status?.kind, 'done')
    assert.equal(status?.failures, 0)
})

test('a stored status reads as numbers held to what a run could set, whatever was kept', () => {
    assert.deepEqual(readTiming({ kind: 'failed', at: T0, failures: 2, retryAt: T0 + MIN, floodUntil: T0 + 5 }), { failures: 2, retryAt: T0 + MIN, floodUntil: T0 + 5 })
    const far = readTiming({ kind: 'failed', at: T0, failures: 1e9, retryAt: Number.MAX_SAFE_INTEGER, floodUntil: 1e300 })
    assert.equal(far.failures, 99)
    assert.equal(far.retryAt, T0 + CAP_MS + MAX_FLOOD_MS)
    assert.equal(far.floodUntil, T0 + MAX_FLOOD_MS)
    for (const garbage of [null, undefined, {}, { at: 'x', retryAt: '5' }, { at: -1, retryAt: T0 }, { at: T0, retryAt: -9, failures: -3 }] as unknown[]) {
        const r = readTiming(garbage as Partial<Timing>)
        assert.equal(r.retryAt, 0)
        assert.equal(r.floodUntil, 0)
        assert.ok(r.failures >= 0)
    }
})

test('the cause in the log keeps the code and drops paths, links, ids and names', () => {
    assert.equal(scrub('run: FLOOD_WAIT_7200'), 'run: FLOOD_WAIT_#')
    assert.equal(scrub('edit: 400 MESSAGE_ID_INVALID chat -1001735939005'), 'edit: 400 MESSAGE_ID_INVALID chat #')
    assert.equal(scrub("read: Can't read /home/someone/x.gz"), "read: Can't read <path>")
    assert.equal(scrub('see https://t.me/somechannel/12'), 'see <link>')
    assert.equal(scrub('send: Привет 名前:'), 'send: :')
    assert.equal(scrub(null), '')
    assert.ok(scrub('x'.repeat(10_000)).length <= CAUSE_MAX)
    for (const garbage of [undefined, 5, {}, [], '\u0000￿', '\n\t']) assert.equal(typeof scrub(garbage), 'string')
})
