import { test } from 'node:test'
import assert from 'node:assert/strict'
import { keeper } from './sponsorKeep.ts'
import { EMPTY_STATE, RECORD_KEY, markSupporter } from './sponsorRules.ts'

const fake = () => {
    const data = new Map<string, string>()
    return { data, getItem: (k: string) => data.get(k) ?? null, setItem: (k: string, v: string) => void data.set(k, v) }
}

test('a state written is the state read, under the record key', () => {
    const store = fake()
    const k = keeper(() => store)
    const s = markSupporter(EMPTY_STATE, 1_800_000_000_000)
    k.write(s)
    assert.ok(store.data.has(RECORD_KEY))
    assert.deepEqual(k.read(), s)
})

test('storage that throws on open, read or write never throws and the session keeps the state', () => {
    for (const open of [
        () => {
            throw new Error('SecurityError')
        },
        () => ({
            getItem: () => {
                throw new Error('blocked')
            },
            setItem: () => {
                throw new Error('QuotaExceededError')
            },
        }),
        () => null,
    ]) {
        const k = keeper(open)
        assert.deepEqual(k.read(), EMPTY_STATE)
        const s = markSupporter(EMPTY_STATE, 5)
        k.write(s)
        assert.deepEqual(k.read(), s, 'held in memory')
    }
})

test('garbage already in storage reads as the defaults', () => {
    const store = fake()
    store.data.set(RECORD_KEY, '{"support_never":')
    assert.deepEqual(keeper(() => store).read(), EMPTY_STATE)
})
