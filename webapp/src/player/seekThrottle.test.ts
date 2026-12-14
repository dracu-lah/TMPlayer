// Leading-edge (0 ms) + trailing-edge seek throttle and WASM SIMD feature/URL checks.
// `node --test "src/player/*.test.ts"` (pnpm test:player).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { SeekThrottle } from './engines.ts'
import { newerWasm, simdWasm, wasmUrlFor } from './libavload.ts'

function fakeClock() {
    let now = 0
    let nextId = 1
    const timers = new Map<number, { at: number; fn: () => void }>()
    return {
        clock: () => now,
        setTimer: (fn: () => void, ms: number) => {
            const id = nextId++
            timers.set(id, { at: now + ms, fn })
            return id as unknown as ReturnType<typeof setTimeout>
        },
        clearTimer: (id: ReturnType<typeof setTimeout> | undefined) => {
            if (id !== undefined) timers.delete(id as unknown as number)
        },
        advance(ms: number) {
            const end = now + ms
            for (;;) {
                let earliestId: number | null = null
                let earliestAt = Infinity
                for (const [id, entry] of timers) {
                    if (entry.at <= end && entry.at < earliestAt) {
                        earliestAt = entry.at
                        earliestId = id
                    }
                }
                if (earliestId === null) break
                const entry = timers.get(earliestId)!
                timers.delete(earliestId)
                now = entry.at
                entry.fn()
            }
            now = end
        },
    }
}

test('first seek fires immediately at 0 ms with no debounce delay', () => {
    const fc = fakeClock()
    const fired: [number, number][] = []
    const throttle = new SeekThrottle((t) => fired.push([fc.clock(), t]), 120, fc.clock, fc.setTimer, fc.clearTimer)

    throttle.schedule(42)
    assert.deepEqual(fired, [[0, 42]])

    fc.advance(200)
    assert.deepEqual(fired, [[0, 42]])
})

test('rapid scrub updates coalesce within window and commit the final target on release', () => {
    const fc = fakeClock()
    const fired: [number, number][] = []
    const throttle = new SeekThrottle((t) => fired.push([fc.clock(), t]), 120, fc.clock, fc.setTimer, fc.clearTimer)

    // Leading edge at 0 ms
    throttle.schedule(10)
    assert.deepEqual(fired, [[0, 10]])

    // Rapid updates during first 120 ms window coalesce to 45
    fc.advance(20)
    throttle.schedule(20)
    fc.advance(30)
    throttle.schedule(30)
    fc.advance(40)
    throttle.schedule(45)
    assert.deepEqual(fired, [[0, 10]])

    // Trailing edge fires at 120 ms with latest target 45
    fc.advance(30)
    assert.deepEqual(fired, [
        [0, 10],
        [120, 45],
    ])

    // Final release update at 150 ms commits at 240 ms
    fc.advance(30)
    throttle.schedule(60)
    fc.advance(90)
    assert.deepEqual(fired, [
        [0, 10],
        [120, 45],
        [240, 60],
    ])
})

test('a second isolated seek after the cooldown window fires immediately at 0 ms', () => {
    const fc = fakeClock()
    const fired: [number, number][] = []
    const throttle = new SeekThrottle((t) => fired.push([fc.clock(), t]), 120, fc.clock, fc.setTimer, fc.clearTimer)

    throttle.schedule(15)
    fc.advance(200)
    throttle.schedule(90)
    assert.deepEqual(fired, [
        [0, 15],
        [200, 90],
    ])
})

test('cancel drops pending trailing seeks', () => {
    const fc = fakeClock()
    const fired: [number, number][] = []
    const throttle = new SeekThrottle((t) => fired.push([fc.clock(), t]), 120, fc.clock, fc.setTimer, fc.clearTimer)

    throttle.schedule(10)
    fc.advance(30)
    throttle.schedule(50)
    throttle.cancel()
    fc.advance(300)
    assert.deepEqual(fired, [[0, 10]])
})

test('synchronous cancel inside onSeek does not re-arm a timer', () => {
    let activeTimers = 0
    const fc = fakeClock()
    const setTimer = (fn: () => void, ms: number) => {
        activeTimers++
        return fc.setTimer(() => {
            activeTimers--
            fn()
        }, ms)
    }
    const clearTimer = (id: ReturnType<typeof setTimeout> | undefined) => {
        if (id !== undefined) activeTimers--
        fc.clearTimer(id)
    }
    const throttle = new SeekThrottle(
        () => {
            throttle.cancel()
        },
        120,
        fc.clock,
        setTimer,
        clearTimer,
    )
    throttle.schedule(10)
    assert.equal(activeTimers, 0)
})

test('libavload detects WASM SIMD and resolves default vs SIMD wasm URL cleanly', () => {
    assert.equal(newerWasm(), true)
    assert.equal(simdWasm(), true)
    assert.equal(wasmUrlFor('tmplayer'), undefined)
    assert.equal(wasmUrlFor('tmplayer', { simdAvailable: false }), undefined)
    assert.equal(wasmUrlFor('tmplayer', { simdAvailable: true }), '/libav/libav-6.10.9.0-tmplayer.simd.wasm')
    assert.equal(wasmUrlFor('tmplayer-sound', { simdAvailable: true }), '/libav/libav-6.10.9.0-tmplayer-sound.simd.wasm')
})
