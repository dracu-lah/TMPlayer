import { test, type TestContext } from 'node:test'
import assert from 'node:assert/strict'

type Module = typeof import('./startMark.ts')
let runs = 0

/** A start of its own over `kept`, as a page load is: importing the module marks it. */
async function start(t: TestContext, kept: Map<string, string>, visibility = 'visible') {
    const listeners: (() => void)[] = []
    const page = { visibilityState: visibility, documentElement: { dataset: {} }, addEventListener: (_: string, f: () => void) => void listeners.push(f) }
    Object.assign(globalThis, {
        document: page,
        localStorage: { getItem: (k: string) => kept.get(k) ?? null, setItem: (k: string, v: string) => void kept.set(k, v), removeItem: (k: string) => void kept.delete(k) },
    })
    const warn = t.mock.method(console, 'warn', () => {})
    const marks = (await import(`./startMark.ts?run=${runs++}`)) as Module
    const see = () => {
        page.visibilityState = 'visible'
        listeners.splice(0).forEach((f) => f())
    }
    return { ...marks, warn, see, word: () => kept.get('tmplayer-start') }
}

test('the words in order, never backwards', async (t) => {
    const s = await start(t, new Map())
    assert.equal(s.word(), 'load')
    for (const name of ['script', 'shown', 'language', 'script'] as const) s.mark(name)
    assert.equal(s.word(), 'shown')
})

test('the session and the line, reached before the page is painted, are written after it', async (t) => {
    t.mock.timers.enable({ apis: ['setTimeout'] })
    const s = await start(t, new Map())
    s.mark('shown')
    s.mark('session')
    assert.equal(s.word(), 'shown')
    s.mark('painted')
    assert.equal(s.word(), 'session')
    s.mark('connected')
    assert.equal(s.word(), 'connected')
})

test('the route is written after the first frame, whichever came first', async (t) => {
    const early = await start(t, new Map())
    early.mark('shown')
    early.mark('routed')
    assert.equal(early.word(), 'shown')
    early.mark('drawn')
    assert.equal(early.word(), 'routed')
    const late = await start(t, new Map())
    late.mark('drawn')
    late.mark('routed')
    assert.equal(late.word(), 'routed')
})

test('done comes 10 s after painted with no connection', async (t) => {
    t.mock.timers.enable({ apis: ['setTimeout'] })
    const s = await start(t, new Map())
    s.mark('painted')
    t.mock.timers.tick(s.DONE_MS - 1)
    assert.equal(s.word(), 'painted')
    t.mock.timers.tick(1)
    assert.equal(s.word(), 'done')
})

test('done waits for the page to be seen', async (t) => {
    t.mock.timers.enable({ apis: ['setTimeout'] })
    const s = await start(t, new Map(), 'hidden')
    s.mark('painted')
    t.mock.timers.tick(s.DONE_MS)
    assert.equal(s.word(), 'painted')
    s.see()
    assert.equal(s.word(), 'done')
})

test('a start that never finished is kept, and named in the log in fixed words', async (t) => {
    const kept = new Map<string, string>()
    const first = await start(t, kept)
    first.mark('script')
    first.tvMark('code')
    first.tvMark('code')
    first.tvMark('keys')
    assert.equal(kept.get('tmplayer-start-tv'), 'code keys')
    const second = await start(t, kept)
    assert.equal(kept.get('tmplayer-start-tv'), undefined)
    second.mark('script')
    second.mark('language')
    assert.equal(kept.get('tmplayer-start-last'), 'script')
    assert.equal(kept.get('tmplayer-start-tv-last'), 'code keys')
    assert.equal(second.warn.mock.callCount(), 1)
    assert.match(String(second.warn.mock.calls[0].arguments[0]), /stopped after "script"/)
})

test('a finished start and an unknown word are not kept', async (t) => {
    for (const word of ['done', 'a chat name']) {
        const kept = new Map([['tmplayer-start', word]])
        const s = await start(t, kept)
        s.mark('script')
        assert.equal(kept.get('tmplayer-start-last'), undefined, word)
        assert.equal(s.warn.mock.callCount(), 0, word)
    }
})

test('storage that throws changes nothing', async (t) => {
    t.mock.timers.enable({ apis: ['setTimeout'] })
    const refuse = () => {
        throw new Error('SecurityError')
    }
    Object.assign(globalThis, { document: { documentElement: { dataset: {} } }, localStorage: { getItem: refuse, setItem: refuse, removeItem: refuse } })
    const s = (await import(`./startMark.ts?run=${runs++}`)) as Module
    s.mark('painted')
    s.tvMark('bar')
})
