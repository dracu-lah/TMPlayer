import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readWhole, type WholeStep } from './wholeRead.ts'

const run = async (steps: WholeStep[], stopAfter = Infinity) => {
    const waits: number[] = []
    const slept: number[] = []
    let asked = 0
    await readWhole({
        step: async () => steps[asked++] ?? 'done',
        alive: () => asked < stopAfter,
        waiting: (s) => waits.push(s),
        sleep: async (ms) => void slept.push(ms),
    })
    return { asked, waits, slept }
}

test('pages are read until the chat ends', async () => {
    assert.equal((await run(['more', 'more', 'done', 'more'])).asked, 3)
})

test('a flood wait is said, sat out, and the reading goes on', async () => {
    const got = await run(['more', { wait: 7 }, 'done'])
    assert.equal(got.asked, 3)
    assert.deepEqual(got.waits, [7, 0])
    assert.deepEqual(got.slept, [7250])
})

test('a failed page or Stop ends it', async () => {
    assert.equal((await run(['more', 'failed', 'more'])).asked, 2)
    assert.equal((await run(['more', 'more', 'more'], 2)).asked, 2)
})
