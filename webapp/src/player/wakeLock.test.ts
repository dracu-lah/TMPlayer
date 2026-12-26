import assert from 'node:assert/strict'
import test from 'node:test'
import { screenAwake, type ScreenSource } from './wakeLock.ts'

function fake() {
    let held = 0
    let asked = 0
    let onChange = () => {}
    let onRelease = () => {}
    const document = {
        visibilityState: 'visible' as DocumentVisibilityState,
        addEventListener: (_: string, f: () => void) => void (onChange = f),
        removeEventListener: () => void (onChange = () => {}),
    }
    const source: ScreenSource = {
        document: document as unknown as ScreenSource['document'],
        wakeLock: {
            request: async () => {
                asked++
                held++
                return { release: async () => void held--, addEventListener: (_, f) => void (onRelease = f) }
            },
        },
    }
    return {
        source,
        held: () => held,
        asked: () => asked,
        show(state: DocumentVisibilityState) {
            document.visibilityState = state
            if (state === 'hidden') (held--, onRelease())
            onChange()
        },
    }
}
const settle = () => new Promise((r) => setTimeout(r, 0))

test('held while playing, let go on pause and on close', async () => {
    const f = fake()
    const screen = screenAwake(f.source)
    screen.set(true)
    screen.set(true)
    await settle()
    assert.equal(f.held(), 1)
    screen.set(false)
    assert.equal(f.held(), 0)
    screen.set(true)
    await settle()
    screen.close()
    assert.equal(f.held(), 0)
})

test('taken again when a hidden page is back, only while playing', async () => {
    const f = fake()
    const screen = screenAwake(f.source)
    screen.set(true)
    await settle()
    f.show('hidden')
    assert.equal(f.held(), 0)
    f.show('visible')
    await settle()
    assert.equal(f.held(), 1)
    screen.set(false)
    f.show('visible')
    await settle()
    assert.equal(f.asked(), 2)
})

test('a pause before the answer releases what arrives, and no API is no error', async () => {
    const f = fake()
    const screen = screenAwake(f.source)
    screen.set(true)
    screen.set(false)
    await settle()
    assert.equal(f.held(), 0)
    screenAwake({ document: f.source.document }).set(true)
})
