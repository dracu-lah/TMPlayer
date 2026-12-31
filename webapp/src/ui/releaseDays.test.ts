import assert from 'node:assert/strict'
import { test } from 'node:test'
import { daysKey, encodeDays, forgetDays, KEPT_MAX, parseDays } from './releaseDays.ts'

const row = (i: number) => ({ id: `1:${i}`, show: false, released: '2026-01-02', seasons: [] })

test('release days are capped, the newest kept', () => {
    const kept = parseDays(encodeDays(Array.from({ length: KEPT_MAX + 5 }, (_, i) => row(i))))
    assert.equal(kept.length, KEPT_MAX)
    assert.equal(kept[0].id, '1:5')
})

test('garbage reads as no days, and a bad row is dropped alone', () => {
    for (const bad of [null, '', '{', '7', '{"a":1}', 'x'.repeat(3_000_000)]) assert.deepEqual(parseDays(bad), [])
    assert.deepEqual(parseDays(JSON.stringify([null, 'x', { id: 1 }, row(1)])), [row(1)])
})

test('each profile has its own days, and signing one out removes only its own', () => {
    assert.notEqual(daysKey(''), daysKey('@work:'))
    const kept = new Map([[daysKey(''), 'a'], [daysKey('@work:'), 'b']])
    forgetDays({ removeItem: (k) => void kept.delete(k) }, '@work:')
    assert.deepEqual([...kept.values()], ['a'])
})
