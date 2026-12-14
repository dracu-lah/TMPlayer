import { test } from 'node:test'
import assert from 'node:assert/strict'
import { parallaxShift, parallaxTravel } from './cardParallaxMath.ts'

test('a card at the middle of the screen has no travel and no shift', () => {
    assert.equal(parallaxTravel(500, 1000), 0)
    assert.equal(parallaxShift(0, 300, 1.12), 0)
})

test('travel is held inside the screen and garbage reads as still', () => {
    assert.equal(parallaxTravel(5000, 1000), 1)
    assert.equal(parallaxTravel(-5000, 1000), -1)
    assert.equal(parallaxTravel(Number.NaN, 1000), 0)
    assert.equal(parallaxTravel(10, 0), 0)
    assert.equal(parallaxShift(Number.NaN, 300, 1.12), 0)
    assert.equal(parallaxShift(0.5, Infinity, 1.12), 0)
})

test('the picture slides against the card and never past the room the enlargement leaves', () => {
    const room = ((1.12 - 1) / 2) * 300
    assert.ok(parallaxShift(0.5, 300, 1.12) < 0)
    assert.ok(parallaxShift(-0.5, 300, 1.12) > 0)
    assert.ok(Math.abs(parallaxShift(1, 300, 1.12) + room) < 1e-9)
    assert.ok(Math.abs(parallaxShift(7, 300, 1.12) + room) < 1e-9)
})
