import { test } from 'node:test'
import assert from 'node:assert/strict'
import * as phone from './screens/phone.ts'
import type { Country } from './tg/types'

// SI-1: the app's PhoneEntryTest, for the web's copy of the rules. All numbers are made up.
const sent = (dial: string, typed: string) => phone.sentNational(phone.national(phone.digits(typed), dial), dial)

test('a calling code repeated without its plus is sent once', () => {
    assert.equal(sent('880', '8801700000000'), '1700000000')
    assert.equal(sent('880', '88001700000000'), '1700000000')
    assert.equal(sent('880', '\u200f\u09ee\u09ee\u09e6\u09e7\u09ed\u09e6\u09e6\u09e6\u09e6\u09e6\u09e6\u09e6\u09e6\u200e'), '1700000000')
    assert.equal(sent('91', '919000000000'), '9000000000')
    assert.equal(sent('44', '447700900123'), '7700900123')
    assert.equal(sent('1', '12025550123'), '2025550123')
    assert.equal(sent('7', '79000000000'), '9000000000')
    assert.equal(sent('7', '89000000000'), '9000000000')
    assert.equal(sent('55', '5511900000000'), '11900000000')
})

test('digits that may be real are never removed', () => {
    for (const [dial, nat] of [['91', '9100000000'], ['7', '7000000000'], ['7', '8000000000'], ['55', '55900000000'], ['39', '3900000000'], ['39', '393900000000'], ['49', '493000000000'], ['880', '880170000'], ['880', '880200000000']]) {
        assert.equal(sent(dial, nat), nat, `+${dial} ${nat}`)
    }
})

test('a full width plus is a plus', () => {
    const bd: Country = { iso: 'BD', name: 'Bangladesh', codes: [{ code: '880', prefixes: [], patterns: [] }] }
    assert.deepEqual(phone.splitInternational('\u200f\uff0b880 1700 000000', [bd]), ['880', '1700000000'])
})

test('garbage gives digits or nothing', () => {
    for (const junk of ['', '+', '++++', 'abc', '\u0000\ud800', '9'.repeat(10_000)]) {
        for (const dial of ['', '880', '7']) assert.match(phone.sentNational(phone.national(phone.digits(junk), dial), dial), /^\d{0,15}$/)
    }
})

test('a length hint only where the usual length is known', () => {
    assert.equal(phone.lengthHint('880', '170000000'), -1)
    assert.equal(phone.lengthHint('880', '1700000000'), 0)
    assert.equal(phone.lengthHint('880', '17000000000'), 1)
    assert.equal(phone.lengthHint('91', '90'), 0)
    assert.equal(phone.lengthHint('49', '170000000000'), 0)
})

test('too short waits for a quiet number, too long does not', (t) => {
    t.mock.timers.enable({ apis: ['setTimeout'] })
    let settled = false
    phone.afterQuiet(() => (settled = true))
    assert.equal(phone.shownHint(-1, settled), 0)
    assert.equal(phone.shownHint(1, settled), 1)
    t.mock.timers.tick(phone.SHORT_HINT_MS - 1)
    assert.equal(phone.shownHint(-1, settled), 0)
    t.mock.timers.tick(1)
    assert.equal(phone.shownHint(-1, settled), -1)
})
