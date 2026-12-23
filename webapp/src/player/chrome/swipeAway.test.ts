import assert from 'node:assert/strict'
import { test } from 'node:test'
import { goesAway, projected, rubber, spring } from './swipeAway.ts'

test('where the throw is heading decides, not where the finger left', () => {
    assert.equal(goesAway(40, 0, 340), false)
    assert.equal(goesAway(200, 0, 340), true)
    assert.equal(goesAway(40, 800, 340), true)
    assert.equal(goesAway(200, -600, 340), false)
    assert.equal(projected(1000), 499)
})

test('the wrong way gives less and less', () => {
    assert.ok(rubber(100, 340) < 100)
    assert.ok(rubber(200, 340) - rubber(100, 340) < rubber(100, 340))
})

test('the let go spring starts at the finger, ends at its edge and never bounces past rest', () => {
    for (const velocity of [-3000, 0, 3000]) {
        const back = spring(100, 0, velocity, 220)
        assert.equal(back[0], 100)
        assert.equal(back.at(-1), 0)
        assert.ok(back.every((v) => v >= 0))
    }
    const still = spring(100, 0, 0, 220)
    assert.ok(still.every((v, i) => i === 0 || v <= still[i - 1]!))
    assert.ok(still.at(-2)! < 2, 'it has arrived by its length')
})
