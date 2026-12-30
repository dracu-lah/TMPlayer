import assert from 'node:assert/strict'
import { test } from 'node:test'
import { mayBeLink, sharedWords } from './linkWords.ts'
import { armStart, takeStart } from './linkStart.ts'

test('only text that could hold a Telegram link is sent to the parser, and never a huge one', () => {
    assert.ok(mayBeLink('https://t.me/chan_name/8'))
    assert.ok(mayBeLink('tg://join?invite=AbCdEf123456'))
    assert.ok(!mayBeLink('a walk in the park'))
    assert.ok(!mayBeLink(`t.me/${'a'.repeat(9_000)}`))
})

test('the share address is one bounded text, the url first', () => {
    assert.equal(sharedWords({ title: 'T', url: 'u', text: 'x' }), 'u x T')
    assert.equal(sharedWords({}), '')
    assert.equal(sharedWords({ text: 'a'.repeat(20_000) }).length, 8_000)
})

test('a link time is taken once, by its own video only', () => {
    armStart(1, 2, 90)
    assert.equal(takeStart(1, 3), 0)
    armStart(1, 2, 90)
    assert.equal(takeStart(1, 2), 90)
    assert.equal(takeStart(1, 2), 0)
})
