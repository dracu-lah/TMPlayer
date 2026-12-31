import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { blurChoiceOf, noBlur } from './blur.ts'

test('a choice by hand beats the device, Automatic follows it, junk is Automatic', () => {
    for (const off of [false, true]) {
        assert.equal(noBlur('on', off), true)
        assert.equal(noBlur('off', off), false)
        assert.equal(noBlur('automatic', off), off)
    }
    for (const junk of [undefined, null, '', 'ON', 7, {}]) assert.equal(blurChoiceOf(junk), 'automatic')
})

test('the stylesheet never takes the blur off an 18+ picture', () => {
    const css = readFileSync(new URL('../styles.css', import.meta.url), 'utf8')
    const rules = css.split('\n').filter((line) => line.startsWith('html[data-noblur]') || line.startsWith('html[data-fast] .hero-pic'))
    assert.ok(rules.length >= 1)
    // The wide card's fill follows "Reduce blur" too, never under an 18+ card.
    assert.ok(rules.some((line) => line.startsWith('html[data-noblur] .wide-card-art:not(.blurred) > .wide-card-fill')))
    for (const selector of rules.flatMap((line) => line.split(' {')[0].split(', '))) assert.match(selector, /:not\(\.blurred\)/)
})
