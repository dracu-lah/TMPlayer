// `node --test src/tg/twoStep.test.ts`: the proof of the account's two-step password behind "Forgot the PIN?".
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { provePassword, twoStepOn, type TwoStepClient } from './twoStep.ts'

interface Fake {
    ids?: number[]
    /** `hasPassword`, one answer per getPassword. */
    has?: boolean[]
    /** Errors the checks throw, in turn. */
    fail?: string[]
}

/** Telegram as the proof sees it, saying yes to any password unless told to fail, as it does without two-step verification. */
function fake(f: Fake = {}) {
    const calls: string[] = []
    const ids = [...(f.ids ?? [1])]
    const has = [...(f.has ?? [true])]
    const fail = [...(f.fail ?? [])]
    const next = <T>(list: T[]) => (list.length > 1 ? list.shift()! : list[0])
    const tg: TwoStepClient = {
        getMe: async () => ({ id: next(ids) }),
        call: async (q) => {
            calls.push(q._)
            if (q._ === 'account.getPassword') return { _: 'account.password', hasPassword: next(has) }
            const error = fail.shift()
            if (error) throw Object.assign(new Error(error), { text: error, code: 400 })
            return { _: 'account.passwordSettings' }
        },
    }
    return { tg, calls }
}
const srp = async (_: unknown, password: string) => ({ _: 'inputCheckPasswordSRP' as const, password })

test('an account with no two-step password never proves anything, whatever is typed', async () => {
    const { tg, calls } = fake({ has: [false] })
    assert.equal(await provePassword(tg, srp, 'anything at all', 1), 'notOn')
    assert.ok(!calls.includes('account.getPasswordSettings'))
})

test('two-step verification gone between the two reads is a no', async () => {
    assert.equal(await provePassword(fake({ has: [true, false] }).tg, srp, 'x', 1), 'notOn')
})

test('the right password of the right account, asked in order', async () => {
    const { tg, calls } = fake()
    assert.equal(await provePassword(tg, srp, ' pass word ', 1), 'right')
    assert.deepEqual(calls, ['account.getPassword', 'account.getPasswordSettings', 'account.getPassword'])
})

test('another account, before or after the check, is a no', async () => {
    assert.equal(await provePassword(fake({ ids: [2] }).tg, srp, 'x', 1), 'other')
    assert.equal(await provePassword(fake({ ids: [1, 2] }).tg, srp, 'x', 1), 'other')
})

test('a wrong password, a stale SRP id tried once again, and every other error thrown', async () => {
    assert.equal(await provePassword(fake({ fail: ['PASSWORD_HASH_INVALID'] }).tg, srp, 'x', 1), 'wrong')
    assert.equal(await provePassword(fake({ fail: ['SRP_ID_INVALID'] }).tg, srp, 'x', 1), 'right')
    await assert.rejects(provePassword(fake({ fail: ['SRP_ID_INVALID', 'SRP_ID_INVALID'] }).tg, srp, 'x', 1), /SRP_ID_INVALID/)
    await assert.rejects(provePassword(fake({ fail: ['FLOOD_WAIT_30'] }).tg, srp, 'x', 1), /FLOOD_WAIT_30/)
    await assert.rejects(provePassword(fake({ fail: ['AUTH_KEY_UNREGISTERED'] }).tg, srp, 'x', 1), /AUTH_KEY/)
})

test('the password is never logged', async (t) => {
    const lines: unknown[] = []
    for (const level of ['log', 'info', 'warn', 'error', 'debug'] as const) t.mock.method(console, level, (...a: unknown[]) => void lines.push(a))
    await provePassword(fake({ fail: ['PASSWORD_HASH_INVALID'] }).tg, srp, 'hunter2', 1)
    await provePassword(fake({ fail: ['FLOOD_WAIT_3'] }).tg, srp, 'hunter2', 1).catch(() => {})
    assert.ok(!JSON.stringify(lines).includes('hunter2'))
})

test('whether two-step verification is on, and for whom', async () => {
    assert.deepEqual(await twoStepOn(fake({ has: [true] }).tg), { id: 1, on: true })
    assert.deepEqual(await twoStepOn(fake({ has: [false] }).tg), { id: 1, on: false })
    // The session changed under the question: no answer.
    assert.equal(await twoStepOn(fake({ ids: [1, 2] }).tg), null)
})
