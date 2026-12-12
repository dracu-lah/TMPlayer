// `node --test src/screens/continueWords.test.ts`
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { continueWords } from './continueWords.ts'

const sample = 'S0 E0'

test('a file of several episodes keeps its range on the line', () => {
    const range = 'S0 E0 to E0'
    assert.deepEqual(continueWords('S5 E4 to E6  ·  Panchayat', sample, range), { title: 'Panchayat', line: 'S5 E4 to E6' })
    assert.deepEqual(continueWords('S5 E4 to E6  ·  ', sample, range), { title: 'S5 E4 to E6  ·  ', line: null })
})

test('an episode is its show with the code on the line, a split half keeping its letter', () => {
    assert.deepEqual(continueWords('S2 E4  ·  Harbour Notes', sample), { title: 'Harbour Notes', line: 'S2 E4' })
    assert.deepEqual(continueWords('S18 E6b  ·  Die Bergretter', sample), { title: 'Die Bergretter', line: 'S18 E6b' })
})

test('a film, a lesson and an episode named by its number alone keep their name whole', () => {
    assert.deepEqual(continueWords('Quiet Harbour', sample), { title: 'Quiet Harbour', line: null })
    assert.deepEqual(continueWords('Part 4  ·  Small shelf', sample), { title: 'Part 4  ·  Small shelf', line: null })
    assert.deepEqual(continueWords('S1 E3', sample), { title: 'S1 E3', line: null })
    assert.deepEqual(continueWords('', sample), { title: '', line: null })
})

test('a name with a code that is not the label, or a label with no show, is left alone', () => {
    assert.deepEqual(continueWords('S2 E4  ·  ', sample), { title: 'S2 E4  ·  ', line: null })
    assert.deepEqual(continueWords('Season 2  ·  Harbour', sample), { title: 'Season 2  ·  Harbour', line: null })
})

test('a catalog whose label is written another way is read by its own sample', () => {
    assert.deepEqual(continueWords('T2 Ep4  ·  Puerto', 'T0 Ep0'), { title: 'Puerto', line: 'T2 Ep4' })
})
