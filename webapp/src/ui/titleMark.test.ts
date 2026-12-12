// The title mark's rules, the same cases as TitleMarkTest.kt, and garbage.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { markable, markPlain, markStep, markText } from './titleMark.ts'

test('the step follows the length in four steps, a wide script counting twice', () => {
    assert.deepEqual(['Up', 'A Quiet Place Part Two', 'The Lord of the Rings: The Fellowship', 'x'.repeat(80)].map(markStep), [0, 1, 2, 3])
    assert.ok(markStep('千と千尋の神隠しと') > markStep('Spirited'))
})

test('the name is as written, a bracketed year left off', () => {
    assert.equal(markText('  Spirited   Away (2001) '), 'Spirited Away')
    assert.equal(markText('Blade Runner 2049'), 'Blade Runner 2049')
    assert.equal(markText('the quiet one [1999]'), 'the quiet one')
})

test('emoji alone and an empty name have nothing to set; a 300 character name still has a step', () => {
    assert.equal(markable('🎬🎬'), false)
    assert.equal(markable(''), false)
    assert.equal(markable('  (2019) '), false)
    assert.equal(markable('300'), true)
    assert.equal(markStep('x'.repeat(300)), 3)
})

test('joined, Indic and CJK titles take no tracking', () => {
    assert.equal(markPlain('لوكي'), true)
    assert.equal(markPlain('लोकी'), true)
    assert.equal(markPlain('ロキ'), true)
    assert.equal(markPlain('Loki'), false)
    assert.equal(markPlain('Локи'), false)
})
