import assert from 'node:assert/strict'
import { test } from 'node:test'
import { PAIRS } from '../ui/colour.ts'
import { ratio } from '../ui/contrast.test.ts'
import { coverBackground, coverInitial, coverPair, coverSpec, pairIndex } from './cover.ts'

test('the same title always gets the same NameColour pair, ignoring case, extra spaces and trailing year', () => {
    const idx = pairIndex('Harbour Notes (2024)')
    assert.equal(pairIndex('  harbour   notes '), idx)
    assert.equal(pairIndex('HARBOUR NOTES [2024]'), idx)
    assert.deepEqual(coverPair('Harbour Notes (2024)'), PAIRS[idx])
})

test('every cover pair clears 4.5:1 white title contrast on both gradient stops', () => {
    for (const [light, deep] of PAIRS) {
        assert.ok(ratio('#ffffff', light) >= 4.5, `${light}: ${ratio('#ffffff', light).toFixed(2)}`)
        assert.ok(ratio('#ffffff', deep) >= 4.5, `${deep}: ${ratio('#ffffff', deep).toFixed(2)}`)
    }
})

test('coverInitial extracts the first letter with combining marks and returns null for digit or emoji names', () => {
    assert.equal(coverInitial('Harbour Notes (2024)'), 'H')
    assert.equal(coverInitial('(YEDHU)'), 'Y')
    assert.equal(coverInitial('★ élan'), 'É')
    assert.equal(coverInitial('മലയാളം സിനിമ'), 'മ')
    assert.equal(coverInitial('فیلم'), 'ف')

    // Names with no letters fall back to null so the play glyph renders instead.
    assert.equal(coverInitial('2026'), null)
    assert.equal(coverInitial('1080 60'), null)
    assert.equal(coverInitial('🎬🍿'), null)
    assert.equal(coverInitial('   '), null)
})

test('coverSpec bundles background, cleaned TitleMark text, step and initial', () => {
    const spec = coverSpec('  Harbour Notes (2024)  ')
    assert.equal(spec.title, 'Harbour Notes')
    assert.equal(spec.initial, 'H')
    assert.equal(spec.step, 0)
    assert.equal(spec.plain, false)
    assert.ok(spec.background.includes(spec.pair[0]) && spec.background.includes(spec.pair[1]))
    assert.equal(coverBackground('Harbour Notes (2024)'), spec.background)
})
