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
const check = createContext({}) as { STEPS: { name: string }[]; lastLine(kept: string | null): string; WORKER_NAME: string; WORKER_DB: string; DB: string }
runInContext(script, check)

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
    ])
})

test('the line for a run that never finished', () => {
    assert.equal(check.lastLine('6'), 'Last time it stopped at step 6: wasm with SIMD')
    assert.equal(check.lastLine('10'), 'Last time it stopped at step 10: the Telegram worker, 10 seconds')
    for (const none of [null, '', '0', '11', '2.5', '-1', 'done', '{}', '9'.repeat(400)]) assert.equal(check.lastLine(none), '', String(none))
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
