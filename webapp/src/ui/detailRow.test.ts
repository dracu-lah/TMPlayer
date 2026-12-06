import { test } from 'node:test'
import assert from 'node:assert/strict'
import { cleanFraction, cleanGenres, cleanRuntime, cleanStory, cleanYear, progressChip, rowColumns, scoreText } from './detailRow.ts'

const GARBAGE: unknown[] = [undefined, null, 0, -1, 1e999, NaN, '', ' ', true, false, [], {}, () => 1, 'x'.repeat(2_000_000)]

test('a year is a whole number in a film\'s range', () => {
    assert.equal(cleanYear(2008), 2008)
    for (const bad of [1887, 2101, 2008.5, '2008', NaN, Infinity, null, undefined, -5]) assert.equal(cleanYear(bad), null)
})

test('a story is one folded paragraph, capped, or nothing', () => {
    assert.equal(cleanStory('  A  gentle\n\ngiant\t of a rabbit.  '), 'A gentle giant of a rabbit.')
    assert.equal(cleanStory('x'.repeat(5000))!.length, 600)
    assert.equal(cleanStory('a\u0000b\u0007c'), 'a b c')
    for (const bad of GARBAGE) {
        const out = cleanStory(bad)
        assert.ok(out === null || (typeof out === 'string' && out.length > 0 && out.length <= 600), String(bad).slice(0, 10))
    }
    assert.equal(cleanStory('   \n\t '), null)
})

test('at most three genres, short, none twice, text only', () => {
    assert.deepEqual(cleanGenres(['Animation', 'Comedy', 'Family', 'Drama']), ['Animation', 'Comedy', 'Family'])
    assert.deepEqual(cleanGenres(['Drama', 'drama', ' Drama ', 5, null, '', 'x'.repeat(40), 'War']), ['Drama', 'War'])
    for (const bad of GARBAGE) assert.ok(Array.isArray(cleanGenres(bad)))
    assert.deepEqual(cleanGenres(Array.from({ length: 100000 }, (_, i) => `g${i}`)), ['g0', 'g1', 'g2'])
})

test('a score is out of ten and positive, else none', () => {
    assert.equal(scoreText(7.84), '7.8')
    assert.equal(scoreText(10), '10.0')
    for (const bad of [0, -1, 10.1, 100, NaN, Infinity, '7', null, undefined]) assert.equal(scoreText(bad), null)
})

test('a runtime is whole minutes under a day', () => {
    assert.equal(cleanRuntime(96.4), 96)
    for (const bad of [0, 0.4, -5, 1440, 1e9, NaN, '90', null]) assert.equal(cleanRuntime(bad), null)
})

test('progress: none, a percent, watched; garbage is not started', () => {
    assert.deepEqual(progressChip(0), { kind: 'none' })
    assert.deepEqual(progressChip(0.5), { kind: 'left', percent: 50 })
    assert.deepEqual(progressChip(1), { kind: 'watched' })
    assert.deepEqual(progressChip(1.7), { kind: 'watched' })
    assert.deepEqual(progressChip(-3), { kind: 'none' })
    for (const bad of [NaN, '0.5', null, undefined, {}]) assert.deepEqual(progressChip(bad), { kind: 'none' })
    assert.equal(cleanFraction(Infinity), 0)
})

test('rows across: one on a phone, up to three on a wide screen, never none', () => {
    assert.equal(rowColumns(390, 340, 12), 1)
    assert.equal(rowColumns(834, 340, 12), 2)
    assert.equal(rowColumns(1920, 340, 12), 3)
    assert.equal(rowColumns(1920, 520, 12), 3)
    for (const bad of [0, -5, NaN, Infinity]) assert.ok(rowColumns(bad, 340, 12) >= 1 && rowColumns(bad, 340, 12) <= 3)
})
