import assert from 'node:assert/strict'
import { test, type TestContext } from 'node:test'
import { createFloodRetry, createSettle, searchKey, settleMs } from './searchPace.ts'

const clock = (t: TestContext) => t.mock.timers.enable({ apis: ['setTimeout'] })
const flood = (seconds: number) => ({ text: `FLOOD_WAIT_${seconds}`, seconds })

test('words are searched after the rest, once, and at once on Enter', (t) => {
    clock(t)
    const asked: string[] = []
    const settle = createSettle((w) => asked.push(w), settleMs(false))
    settle.type('ha')
    t.mock.timers.tick(499)
    settle.type('har')
    t.mock.timers.tick(499)
    assert.deepEqual(asked, [])
    assert.equal(settle.typing(), true)
    t.mock.timers.tick(1)
    assert.deepEqual(asked, ['har'])
    settle.type('harb')
    settle.now('harb')
    t.mock.timers.tick(1000)
    assert.deepEqual(asked, ['har', 'harb'])
})

test('a remote rests longer than a keyboard', () => assert.ok(settleMs(true) > settleMs(false)))

test('blank words ask nothing and a space at the end is the same search', () => {
    assert.equal(searchKey(undefined), false)
    assert.equal(searchKey('   '), false)
    assert.equal(searchKey('harbour ', 'a'), searchKey('harbour', 'a'))
    assert.notEqual(searchKey('harbour', 'a'), searchKey('harbour', 'b'))
})

test('a short flood wait is followed by one run, and a refused run by none', (t) => {
    clock(t)
    let runs = 0
    const retry = createFloodRetry(() => runs++)
    retry.failed(flood(20), retry.begin())
    t.mock.timers.tick(20_499)
    assert.equal(runs, 0)
    t.mock.timers.tick(1)
    assert.equal(runs, 1)
    // The page's ask starts after the retry has returned.
    const auto = retry.begin()
    assert.equal(auto, true)
    retry.failed(flood(20), auto)
    t.mock.timers.tick(120_000)
    assert.equal(runs, 1)
})

test('words typed during a wait replace the waiting run', (t) => {
    clock(t)
    let runs = 0
    const retry = createFloodRetry(() => runs++)
    retry.failed(flood(20), retry.begin())
    t.mock.timers.tick(5_000)
    retry.failed(flood(15), retry.begin())
    t.mock.timers.tick(60_000)
    assert.equal(runs, 1)
})

test('a long wait and another failure are left to Try again', (t) => {
    clock(t)
    let runs = 0
    const retry = createFloodRetry(() => runs++)
    retry.failed(flood(61), false)
    retry.failed({ message: 'CHANNEL_PRIVATE' }, false)
    retry.failed(null, false)
    t.mock.timers.tick(600_000)
    assert.equal(runs, 0)
})

test('leaving the page drops the resting letter and the waiting run', (t) => {
    clock(t)
    let calls = 0
    const settle = createSettle(() => calls++, 500)
    const retry = createFloodRetry(() => calls++)
    settle.type('harbour')
    retry.failed(flood(20), false)
    settle.cancel()
    retry.cancel()
    t.mock.timers.tick(60_000)
    assert.equal(calls, 0)
})
