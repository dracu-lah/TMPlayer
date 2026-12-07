import { test } from 'node:test'
import assert from 'node:assert/strict'
import { boundedLogOut } from './boundedLogOut.ts'

test('a logout that never answers ends in false after the wait, not a hang', async () => {
    const started = Date.now()
    assert.equal(await boundedLogOut(() => new Promise(() => {}), 50), false)
    assert.ok(Date.now() - started < 2000)
})

test('an answer in time is true', async () => {
    assert.equal(await boundedLogOut(async () => true, 1000), true)
    assert.equal(await boundedLogOut(async () => undefined, 1000), true)
})

test('Telegram saying no, a rejection and a throw are false', async () => {
    assert.equal(await boundedLogOut(async () => false, 1000), false)
    assert.equal(await boundedLogOut(() => Promise.reject(new Error('RPC_CALL_FAIL')), 1000), false)
    assert.equal(
        await boundedLogOut(() => {
            throw new Error('worker gone')
        }, 1000),
        false,
    )
})

test('an answer that comes late changes nothing', async () => {
    let late = false
    const told = await boundedLogOut(
        () =>
            new Promise((resolve) =>
                setTimeout(() => {
                    late = true
                    resolve(true)
                }, 200),
            ),
        20,
    )
    assert.equal(told, false)
    await new Promise((r) => setTimeout(r, 300))
    assert.equal(late, true)
})

test('garbage waits never hang or throw', async () => {
    assert.equal(await boundedLogOut(() => new Promise(() => {}), Number.NaN), false)
    assert.equal(await boundedLogOut(() => new Promise(() => {}), -5), false)
    assert.equal(await boundedLogOut(() => new Promise(() => {}), Number.POSITIVE_INFINITY), false)
})
