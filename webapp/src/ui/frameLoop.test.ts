import { test } from 'node:test'
import assert from 'node:assert/strict'
import { frameLoop } from './frameLoop.ts'

function rig() {
    const state = { screen: 'home', video: false, done: false, now: 20_000, hidden: false }
    const gaps: [string, number][] = []
    let next: ((t: number) => void) | null = null
    let input = () => {}
    let attached = false
    frameLoop({
        now: () => state.now,
        request: (fn) => (next = fn),
        hidden: () => state.hidden,
        screen: () => state.screen,
        video: () => state.video,
        done: () => state.done,
        gap: (screen, ms) => gaps.push([screen, ms]),
        listen: (fn) => {
            input = fn
            attached = true
            return () => (attached = false)
        },
    })
    const frame = (ms: number) => {
        state.now += ms
        const fn = next
        next = null
        fn?.(state.now)
    }
    // Away and back, so the screen is past its first visit.
    const settle = () => {
        state.screen = 'chats'
        input()
        frame(0)
        state.screen = 'home'
        state.now += 5_000
        frame(0)
        input()
        frame(0)
    }
    return { state, gaps, frame, settle, input: () => input(), attached: () => attached }
}

test('frames count against the screen the input was on', () => {
    const r = rig()
    r.settle()
    r.frame(16)
    r.frame(16)
    assert.deepEqual(r.gaps, [['home', 16], ['home', 16]])
})

test('frames of a navigation or a player start are dropped', () => {
    for (const change of [{ screen: 'title' }, { video: true }]) {
        const r = rig()
        r.settle()
        Object.assign(r.state, change)
        r.frame(200)
        r.frame(200)
        assert.deepEqual(r.gaps, [], JSON.stringify(change))
    }
})

test('the listeners go once there is a verdict', () => {
    const r = rig()
    r.settle()
    assert.equal(r.attached(), true)
    r.state.done = true
    r.frame(16)
    assert.equal(r.attached(), false)
    const later = rig()
    later.state.done = true
    later.input()
    assert.equal(later.attached(), false)
})
