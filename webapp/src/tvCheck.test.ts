// public/check.html, the TV's start check: its step list, the line for a run that never finished, and
// that the old TVs can read it. e2e/check.spec.ts runs it.
import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { createContext, runInContext } from 'node:vm'
import { parse } from 'acorn'

const at = (path: string) => readFileSync(new URL(path, import.meta.url), 'utf8')
const page = at('../public/check.html')
const script = /<script>([\s\S]*?)<\/script>/.exec(page)![1]
// With no document the script only declares.
type Check = { STEPS: { name: string }[]; PART2: number; lastLine(kept: string | null): string; leftBehind(): Promise<unknown>; WORKER_NAME: string; WORKER_DB: string; DB: string; MARKS: string[]; TV_MARKS: string[] }
const check = createContext({}) as unknown as Check
runInContext(script, check)

/** The lines the page writes about the app's last starts, with `globals` as the browser's storage and workers. */
async function left(globals: Record<string, unknown>) {
    const lines: string[] = []
    const element = () => ({ id: '', set textContent(text: string) { if (text) lines.push(text) }, appendChild: () => {} })
    const context = createContext({ setTimeout, clearTimeout, ...globals }) as unknown as Check
    runInContext(script, context)
    // Declared only, with no document: the script's own start never runs.
    Object.assign(context, { document: { createElement: element, getElementById: element } })
    await context.leftBehind()
    return lines
}
const storage = (kept: Record<string, string>) => ({ getItem: (k: string) => kept[k] ?? null })

test('the steps, in the order that finds the part', () => {
    assert.deepEqual(Array.from(check.STEPS, (s) => s.name), [
        'the page alone',
        'the logo and its animation',
        'storage (IndexedDB)',
        'an empty worker',
        'wasm without SIMD',
        'wasm with SIMD',
        'older-browser code in the page',
        'reading the Telegram worker file',
        'the service worker',
        'the Telegram worker, 10 seconds',
        'the loader over the full screen',
        'the app styles, as on a computer',
        'the fonts',
        'the app styles, as on a TV',
        'the TV screen styles and sizes',
        'the video element and its codecs',
        'locks and number formats',
        'reading the app script',
        'reading the TV screen script',
        'the Telegram worker with its storage',
        'steps 11 to 20 all at once',
    ])
    assert.equal(check.PART2, 10)
})

test('the line for a run that never finished', () => {
    assert.equal(check.lastLine('6'), 'Last time it stopped at step 6: wasm with SIMD')
    assert.equal(check.lastLine('10'), 'Last time it stopped at step 10: the Telegram worker, 10 seconds')
    assert.equal(check.lastLine('11'), 'Last time it stopped at step 11: the loader over the full screen')
    assert.equal(check.lastLine('21'), 'Last time it stopped at step 21: steps 11 to 20 all at once')
    for (const none of [null, '', '0', '22', '2.5', '-1', 'done', '{}', '9'.repeat(400)]) assert.equal(check.lastLine(none), '', String(none))
})

test('what the last starts left: known words, yes and no, never a value', async () => {
    const workers = (controller: unknown) => ({ serviceWorker: { controller, getRegistrations: async () => (controller ? [{}] : []) } })
    assert.deepEqual(
        await left({
            localStorage: storage({ 'tmplayer-start': 'script', 'tmplayer-start-last': 'done', 'tmplayer-start-tv': 'code keys', 'tmplayer-fast-on': '1' }),
            indexedDB: { databases: async () => [{ name: 'tmplayer' }, { name: 'tmplayer-abc123' }] },
            navigator: workers({}),
        }),
        [
            "The app's last start: script, the one before that did not finish: done",
            'TV screen parts: code keys, before that: none',
            'Fast mode note yes / storage tmplayer yes, tmplayer-app no / service worker registered yes, controls this page yes',
        ],
    )
    const garbage = await left({ localStorage: storage({ 'tmplayer-start': 'a chat name', 'tmplayer-start-tv-last': 'keys +15550000' }), indexedDB: { databases: async () => [] }, navigator: workers(null) })
    assert.equal(garbage[0], "The app's last start: unknown, the one before that did not finish: none")
    assert.equal(garbage[1], 'TV screen parts: none, before that: unknown')
    assert.equal(garbage[2], 'Fast mode note no / storage tmplayer no, tmplayer-app no / service worker registered no, controls this page no')
    const blocked = () => {
        throw new Error('SecurityError')
    }
    assert.deepEqual(await left({ localStorage: { getItem: blocked }, indexedDB: { databases: blocked }, navigator: {} }), [
        "The app's last start: blocked, the one before that did not finish: blocked",
        'TV screen parts: blocked, before that: blocked',
        'Fast mode note blocked / storage tmplayer unknown, tmplayer-app unknown / service worker unknown',
    ])
})

test('it knows the words the app writes', async () => {
    const { MARKS, TV_MARKS } = await import('./ui/startMark.ts')
    assert.deepEqual(Array.from(check.MARKS), [...MARKS])
    assert.deepEqual(Array.from(check.TV_MARKS), [...TV_MARKS])
})

test("its storage is its own, never a profile's", async () => {
    const { storageOfWorker, namesOf, ADOPTED } = await import('./ui/accountBook.ts')
    assert.equal(storageOfWorker(check.WORKER_NAME), check.WORKER_DB)
    assert.notEqual(check.WORKER_DB, namesOf(ADOPTED).mtcute)
    assert.ok(!['tmplayer', 'tmplayer-app', namesOf(ADOPTED).subpicks].includes(check.DB))
})

test('its second address is deployed, and not kept for a year', () => {
    assert.match(at('../../.github/workflows/webapp.yml'), /cp webapp\/dist\/tv\/check\.html webapp\/dist\/libav\/check\.html/)
    assert.match(at('../public/_headers'), /\/libav\/check\*\n  ! Cache-Control\n  Cache-Control: no-cache/)
})

test('the old TVs can read it, it is not listed, and its script is allowed', () => {
    parse(script, { ecmaVersion: 5 })
    assert.match(page, /<meta name="robots" content="noindex/)
    const hash = `'sha256-${createHash('sha256').update(script).digest('base64')}'`
    assert.ok(at('../public/_headers').includes(hash), `public/_headers lacks ${hash}`)
    // The one outside address a page could name: there is none.
    assert.doesNotMatch(page, /(?:https?|wss?):\/\//)
})
