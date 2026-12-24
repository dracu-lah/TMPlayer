// The choice of chats in the sync file (EG2-2): an old file, a garbled field and a newer choice.
import test from 'node:test'
import assert from 'node:assert/strict'
import { decodeJson, merge, offers, toJson, type SyncChats, type SyncDoc } from './format.ts'

const base = { format: 'tmplayer-sync', version: 1, account: 7 }
const read = (extra: object): SyncDoc => {
    const r = decodeJson({ ...base, ...extra })
    assert.ok('doc' in r)
    return r.doc
}
const chats = (at: number, ids: number[]): SyncChats => ({ all: false, ids, at, device: 'TV', folders: [] })

test('a file without the field says nothing, never an empty choice', () => {
    assert.equal(read({}).chats, undefined)
    assert.equal(toJson(read({})).chats, undefined)
})

test('garbage in the field is read past', () => {
    for (const bad of [null, 1, 'x', [], {}, { all: 'yes', at: 3 }, { all: true }, { all: true, at: -1 }]) assert.equal(read({ chats: bad }).chats, undefined)
    const got = read({ chats: { all: false, at: 3, ids: [5, '6', 0, null, 5, {}], folders: [{ id: 'a' }, { id: 2, name: 'F', out: 'no' }, 4] } }).chats
    assert.deepEqual(got, { all: false, ids: [5], at: 3, device: '', folders: [{ id: 2, name: 'F', out: [] }] })
})

test('the newest choice wins either way round, and a missing one never erases it', () => {
    const a = read({ chats: chats(10, [1]) })
    const b = read({ chats: chats(20, [2]) })
    for (const m of [merge(a, b, 100), merge(b, a, 100), merge(merge(a, b, 100), read({}), 100)]) assert.deepEqual(m.chats?.ids, [2])
    assert.deepEqual(read(toJson(a)).chats, a.chats)
})

test('an empty pick offers nothing', () => {
    assert.equal(offers(chats(1, [])), false)
    assert.equal(offers({ ...chats(1, []), all: true }), true)
})
