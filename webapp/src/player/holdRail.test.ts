import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { ARM_MOUSE_MS, ARM_MS, HoldRailTracker, SPEEDS, STEP_PX, startIndex } from './holdRail.ts'

// The rule is core's HoldRail; this file reads its source so the two cannot drift.
const kotlin = readFileSync(new URL('../../../core/src/pureMain/kotlin/com/tmplayer/player/HoldRail.kt', import.meta.url), 'utf8')
const constant = (name: string) => Number(new RegExp(`const val ${name} = (\\d+(?:\\.\\d+)?)`).exec(kotlin)?.[1]?.replace(/f$/, ''))

test('the numbers are the app\'s', () => {
    assert.equal(ARM_MS, constant('ARM_MS'))
    assert.equal(ARM_MOUSE_MS, constant('ARM_MOUSE_MS'))
    assert.equal(STEP_PX, constant('STEP_DP'))
    const speeds = /SPEEDS = listOf\(([^)]*)\)/.exec(kotlin)?.[1].split(',').map((s) => Number(s.trim().replace(/f$/, '')))
    assert.deepEqual([...SPEEDS], speeds)
})

test('a hold starts on 2x, or the nearest step to the speed given', () => {
    assert.equal(startIndex(2), 1)
    assert.equal(startIndex(1.5), 0)
    assert.equal(startIndex(3.2), 2)
})

test('one step per 48 px, up is faster, back needs a full step', () => {
    const t = new HoldRailTracker(1)
    assert.equal(t.move(47), false)
    assert.equal(t.move(48), true)
    assert.equal(t.speed, 3)
    assert.equal(t.move(96), true)
    assert.equal(t.speed, 4)
    assert.equal(t.move(60), false)
    assert.equal(t.move(48), true)
    assert.equal(t.speed, 3)
    assert.equal(t.move(-48), true)
    assert.equal(t.speed, 1.5)
})

test('travel past either end is not owed back', () => {
    const t = new HoldRailTracker(1)
    t.move(400)
    assert.equal(t.speed, 4)
    assert.equal(t.move(360), false)
    assert.equal(t.move(352), true)
    assert.equal(t.speed, 3)
    t.move(-400)
    assert.equal(t.speed, 1.5)
    assert.equal(t.move(-352), true)
    assert.equal(t.speed, 2)
})

test('garbage in stays on the rail', () => {
    assert.equal(new HoldRailTracker(-5).index, 0)
    assert.equal(new HoldRailTracker(99).index, 3)
    const t = new HoldRailTracker(1)
    assert.equal(t.move(Number.NaN), false)
    assert.equal(t.speed, 2)
})
