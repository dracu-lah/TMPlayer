import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'
import { FADE_FROM, FADE_MS, FILL_MS, SPLASH_MS, SPLASH_TO, step } from './startLoader.ts'

const read = (path: string) => readFileSync(new URL(path, import.meta.url), 'utf8')

test('the start numbers are the ones the apps use (StartFill.kt)', () => {
    const kotlin = read('../../../ui/src/shared/kotlin/com/tmplayer/ui/components/StartFill.kt')
    const number = (name: string) => kotlin.match(new RegExp(`const val ${name} = ([0-9.]+|Motion\\.Short)`))![1].replace('Motion.Short', '160')
    assert.equal(parseFloat(number('SPLASH_TO')), SPLASH_TO)
    assert.equal(Number(number('SPLASH_MS')), SPLASH_MS)
    assert.equal(Number(number('FILL_MS')), FILL_MS)
    assert.equal(Number(number('FADE_FROM')), FADE_FROM)
    assert.equal(Number(number('FADE_MS')), FADE_MS)
})

test('index.html paints the slider from 0 to SPLASH_TO in SPLASH_MS', () => {
    const page = read('../../index.html')
    assert.ok(page.includes(`translateX(${(SPLASH_TO * 768).toFixed(1)}px)`))
    assert.ok(page.includes(`scaleX(.15)`))
    assert.equal(page.match(new RegExp(`animation:boot-(knob|line) \\.${SPLASH_MS / 100}s`, 'g'))?.length, 2)
})

test('a start that never finished is named in the next one\'s log, in fixed words', (t) => {
    const kept = new Map<string, string>()
    Object.assign(globalThis, { localStorage: { getItem: (k: string) => kept.get(k) ?? null, setItem: (k: string, v: string) => void kept.set(k, v) } })
    const warn = t.mock.method(console, 'warn', () => {})
    for (const last of ['done', 'a chat name']) {
        kept.set('tmplayer-start', last)
        step('script')
    }
    assert.equal(warn.mock.callCount(), 0)
    kept.set('tmplayer-start', 'language')
    step('script')
    assert.match(String(warn.mock.calls[0].arguments[0]), /stopped after "language"/)
    assert.equal(kept.get('tmplayer-start'), 'script')
})

test('only a failing script of the app itself shows the too old page', () => {
    const script = [...read('../../index.html').matchAll(/<script[^>]*>([\s\S]*?)<\/script>/g)].map((m) => m[1]).find((s) => s.includes('tmBootError'))!
    const tooOld = (filename: string, booting = true) => {
        const dataset: Record<string, string> = {}
        let fail: (e: { filename: string }) => void = () => {}
        const window = { structuredClone, BigInt, Worker: class {} }
        runInNewContext(script, {
            window, Promise, setTimeout: () => 0, navigator: { userAgent: 'x' }, localStorage: { getItem: () => null }, location: { origin: 'https://web.tmplayer.org' },
            document: { documentElement: { dataset }, readyState: 'complete', getElementById: (id: string) => (id === 'boot' && !booting ? null : { appendChild() {} }), createElement: () => ({ style: {} }) },
            addEventListener: (_: string, listener: typeof fail) => { fail = listener },
        })
        fail({ filename })
        return dataset.old === '1'
    }
    assert.equal(tooOld('https://web.tmplayer.org/assets/index-abc.js'), true)
    assert.equal(tooOld('https://web.tmplayer.org/tv/assets/index-abc.js'), true)
    assert.equal(tooOld('https://web.tmplayer.org/'), false)
    assert.equal(tooOld('https://web.tmplayer.org/?chat=1'), false)
    assert.equal(tooOld('https://elsewhere.example/assets/a.js'), false)
    assert.equal(tooOld('https://web.tmplayer.org/assets/index-abc.js', false), false)
})
