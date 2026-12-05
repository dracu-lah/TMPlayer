// The subtitle look's arithmetic (T15): the free size, height and opacities, a stored look from before them, and garbage.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
    bottomFraction, boxColour, boxOpacity, DEFAULT_LOOK, edgeOpacity, edgeShadow, positionNow, sanitiseLook, sizeFraction, sizeNow, SIZE_FRACTION,
    withEdge, withPosition, withSize, type SubtitleLook,
} from './look.ts'

test('a look stored before the sliders keeps its steps and a full edge', () => {
    const old = sanitiseLook({ size: 'large', colour: 'yellow', edge: 'shadow', box: 60, position: 'raised' })
    assert.deepEqual(old, { size: 'large', colour: 'yellow', edge: 'shadow', box: 60, position: 'raised' })
    assert.equal(boxOpacity(old), 60)
    assert.equal(edgeOpacity(old), 100)
    assert.equal(sizeFraction(old), SIZE_FRACTION.large)
    assert.equal(bottomFraction(old), 0.16)
    assert.equal(sizeNow(old), 123)
})

test('the size runs 50 to 300 and 100 is the Medium preset again', () => {
    assert.equal(withSize(DEFAULT_LOOK, 285).sizePercent, 285)
    assert.equal(withSize(DEFAULT_LOOK, 9999).sizePercent, 300)
    assert.equal(withSize(DEFAULT_LOOK, 1).sizePercent, 50)
    assert.deepEqual(withSize({ ...DEFAULT_LOOK, size: 'large', sizePercent: 150 }, 100), DEFAULT_LOOK)
    assert.ok(Math.abs(sizeFraction(withSize(DEFAULT_LOOK, 300)) - 0.195) < 1e-9)
})

test('the height runs from the very bottom to the middle, a preset figure is the preset', () => {
    assert.equal(withPosition(DEFAULT_LOOK, 0).positionPercent, 0)
    assert.equal(bottomFraction(withPosition(DEFAULT_LOOK, 0)), 0)
    assert.equal(withPosition(DEFAULT_LOOK, 500).positionPercent, 50)
    assert.equal(withPosition(DEFAULT_LOOK, -4).positionPercent, 0)
    assert.deepEqual(withPosition(DEFAULT_LOOK, 8), DEFAULT_LOOK)
    assert.equal(withPosition(DEFAULT_LOOK, 26).position, 'high')
    assert.equal(positionNow(withPosition(DEFAULT_LOOK, 37)), 37)
})

test('the edge opacity reaches the shadow, and none or 0 draws no edge', () => {
    const half = withEdge(DEFAULT_LOOK, 50)
    assert.equal(half.edgePercent, 50)
    assert.match(edgeShadow(half), /rgba\(0,0,0,0\.5\)/)
    assert.equal(edgeShadow(withEdge(DEFAULT_LOOK, 0)), 'none')
    assert.equal(edgeShadow({ ...DEFAULT_LOOK, edge: 'none' }), 'none')
    assert.deepEqual(withEdge(half, 100), DEFAULT_LOOK)
    assert.equal(boxColour({ ...DEFAULT_LOOK, box: 47 }), 'rgba(0,0,0,0.47)')
})

test('a stored look that is garbage is the default, a part of it keeps the rest', () => {
    for (const bad of [null, undefined, 7, 'x', [], [1, 2], true, NaN, () => 1]) assert.deepEqual(sanitiseLook(bad), DEFAULT_LOOK)
    const part = sanitiseLook({ size: 'huge', colour: 5, edge: 'shadow', box: 'dark', position: null, sizePercent: 'big', positionPercent: 99, edgePercent: -3 })
    assert.deepEqual(part, { ...DEFAULT_LOOK, edge: 'shadow' })
    const kept = sanitiseLook({ box: 150, sizePercent: 120.4, positionPercent: 12, edgePercent: 40 }) as SubtitleLook
    assert.equal(kept.box, 0)
    assert.equal(kept.sizePercent, 120)
    assert.equal(kept.positionPercent, 12)
    assert.equal(kept.edgePercent, 40)
    assert.equal(sanitiseLook({ edgePercent: 100 }).edgePercent, undefined)
    assert.equal(sanitiseLook({ box: Infinity }).box, 0)
})
