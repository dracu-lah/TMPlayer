import assert from 'node:assert/strict'
import { test } from 'node:test'
import { faultLine, onceMore, ownFault } from './startFault.ts'

const died = Object.assign(new Error('Telegram worker restarted'), { code: -1 })

test('a dead worker, storage and wasm are this browser\'s fault, an answer of Telegram\'s is not', () => {
    assert.equal(ownFault(died), true)
    assert.equal(ownFault({ kind: 'UnknownError', message: 'The user denied permission to access the database.' }), true)
    assert.equal(ownFault({ message: 'API_ID_INVALID', text: 'API_ID_INVALID', code: 400 }), false)
    for (const junk of [null, undefined, '', 7, {}]) assert.equal(ownFault(junk), true)
})

test('the line names the error, stays short and carries no account or phone number', () => {
    assert.equal(faultLine({ kind: 'CompileError', message: 'wasm\n  refused' }), 'CompileError: wasm refused')
    assert.equal(faultLine(died), 'Telegram worker restarted')
    assert.equal(faultLine({ message: 'user 123456789 gone' }), 'user # gone')
    assert.ok(faultLine(new Error('x'.repeat(5000))).length <= 163)
    for (const junk of [null, undefined, '', 7, {}]) assert.equal(typeof faultLine(junk), 'string')
})

test('a call the worker died under is asked once more, and only that one', async () => {
    let asked = 0
    assert.equal(await onceMore(async () => { if (++asked === 1) throw died; return 'ok' }), 'ok')
    asked = 0
    await assert.rejects(onceMore(async () => { asked++; throw died }), /restarted/)
    assert.equal(asked, 2)
    asked = 0
    await assert.rejects(onceMore(async () => { asked++; throw new Error('storage') }), /storage/)
    assert.equal(asked, 1)
})
