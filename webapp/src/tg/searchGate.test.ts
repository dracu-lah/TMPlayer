import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createFloodClock } from './flood.ts'
import { createSearchGate } from './searchGate.ts'

const gateAt = () => {
    let now = 0
    return { gate: createSearchGate(createFloodClock(() => now)), pass: (s: number) => (now += s * 1000) }
}

test('a request answered for these words is not sent again', async () => {
    const { gate } = gateAt()
    const answered = new Map<string, unknown>()
    let sent = 0
    const ask = async () => ++sent
    assert.equal(await gate.run(answered).send('a', ask), 1)
    assert.equal(await gate.run(answered).send('a', ask), 1)
    assert.equal(sent, 1)
})

test('a search given up sends nothing more, and its late answer serves only its own words', async () => {
    const { gate } = gateAt()
    const older = new AbortController()
    const answered = new Map<string, unknown>()
    let finish!: (v: string) => void
    const run = gate.run(answered, older.signal)
    const late = run.send('a', () => new Promise<string>((r) => (finish = r)))
    older.abort()
    let sent = 0
    await assert.rejects(run.send('b', async () => ++sent), { name: 'AbortError' })
    assert.equal(sent, 0)
    finish('old')
    assert.equal(await late, 'old')
    assert.equal(await gate.run(new Map()).send('a', async () => 'new'), 'new')
})

test('nothing is sent until a flood wait ends', async () => {
    const { gate, pass } = gateAt()
    const run = gate.run(new Map())
    await assert.rejects(run.send('a', async () => Promise.reject({ text: 'FLOOD_WAIT_%d', seconds: 20 })))
    assert.ok(run.flooded())
    assert.equal(gate.left(), 20)
    let sent = 0
    const next = gate.run(new Map())
    pass(5)
    await assert.rejects(next.send('b', async () => ++sent), { seconds: 15 })
    assert.equal(sent, 0)
    assert.ok(next.flooded())
    pass(15)
    assert.equal(await gate.run(new Map()).send('b', async () => ++sent), 1)
})

test('another failure holds nothing back', async () => {
    const { gate } = gateAt()
    const run = gate.run(new Map())
    await assert.rejects(run.send('a', async () => Promise.reject(new Error('CHANNEL_PRIVATE'))))
    assert.equal(run.flooded(), null)
    assert.equal(gate.left(), 0)
})
