import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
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
