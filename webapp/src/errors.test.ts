// errors.ts imports the bundled catalog, which node cannot load, so its table is read as text.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'

const source = readFileSync(new URL('./errors.ts', import.meta.url), 'utf8')
const wordsFor = (name: string) =>
    [...source.matchAll(/\[\/(.+?)\/i?, '([\w.]+)'\]/g)].find(([, pattern]) => new RegExp(pattern).test(name))?.[2]

test('too many tries and a blocked number are not called a wrong number', () => {
    assert.equal(wordsFor('PHONE_NUMBER_FLOOD'), 'errors.phone_flood')
    assert.equal(wordsFor('PHONE_NUMBER_BANNED'), 'errors.phone_banned')
    assert.equal(wordsFor('PHONE_NUMBER_INVALID'), 'errors.phone_check')
})
