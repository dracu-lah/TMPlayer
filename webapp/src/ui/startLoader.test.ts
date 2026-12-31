import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'
import { FADE_FROM, FADE_MS, FILL_MS, SPLASH_MS, SPLASH_TO } from './startLoader.ts'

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

for (const [name, animate] of [
    ['never finishes', () => ({})],
    ['throws', () => { throw new TypeError('not a valid value for easing') }],
    ['is not there', undefined],
] as const) {
    test(`the loader goes when the engine's fade ${name}`, async (t) => {
        t.mock.timers.enable({ apis: ['setTimeout'] })
        let gone = false
        const root = { animate, querySelector: () => null, remove: () => void (gone = true) }
        Object.assign(globalThis, {
            document: { documentElement: { dataset: { motion: 'reduce' } }, getElementById: () => (gone ? null : root) },
            getComputedStyle: () => ({ getPropertyValue: () => '' }),
        })
        // A module of its own: finish() works once per page.
        const fresh = (await import(`./startLoader.ts?fade=${encodeURIComponent(name)}`)) as typeof import('./startLoader.ts')
        fresh.finish()
        t.mock.timers.tick(FADE_FROM + FADE_MS + 300)
        assert.equal(gone, true)
    })
}

for (const [form, fast, cut] of [['tv', '', true], ['tv', undefined, false], ['desktop', '', false], ['phone', '', false]] as const) {
    test(`on a ${form} ${fast === undefined ? 'without' : 'with'} fast mode the loader ${cut ? 'is gone at once' : 'fades'}`, async (t) => {
        t.mock.timers.enable({ apis: ['setTimeout'] })
        let gone = false
        const animate = t.mock.fn(() => ({}))
        const root = { animate, querySelector: () => null, remove: () => void (gone = true) }
        Object.assign(globalThis, {
            document: { documentElement: { dataset: { motion: 'full', form, fast } }, getElementById: () => (gone ? null : root) },
            getComputedStyle: () => ({ getPropertyValue: () => '' }),
        })
        const fresh = (await import(`./startLoader.ts?cut=${form}-${fast === undefined}`)) as typeof import('./startLoader.ts')
        fresh.finish()
        assert.equal(gone, cut)
        assert.equal(animate.mock.callCount(), cut ? 0 : 1)
    })
}
