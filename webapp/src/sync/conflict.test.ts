// Which lists to keep (HX96), as core's SyncNoLineAndConflictTest checks it: when the question is
// asked, what each answer does to the merge, and the writer's name in the file.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { apply, decode, emptyDoc, encode, keyOf, mergeCounting, type SyncDoc } from './format.ts'

const merge = (a: SyncDoc, b: SyncDoc, now: number) => mergeCounting(a, b, now).doc
import { check, resolve } from './conflict.ts'
import { collect, noBase } from './local.ts'

const CHAT = -100
const T0 = 1_800_000_000_000

function doc(places: number[], laters: number[] = [], stars: number[] = [], at = T0, device?: string): SyncDoc {
    const d = emptyDoc(1)
    d.updatedAt = at
    if (device) d.device = device
    for (const m of places) d.resume.push({ chat: CHAT, msg: m, file: 1, title: `V${m}`, chatTitle: '', size: 0, durationSec: 600, positionMs: 60_000, durationMs: 600_000, updatedAt: at })
    for (const m of laters) d.later.push({ chat: CHAT, msg: m, file: 0, title: `V${m}`, fileName: '', chatTitle: '', size: 0, durationSec: 0, mime: 'video/mp4', addedAt: at, series: '' })
    for (const s of stars) d.favourites.set(s, at)
    return d
}

const resumeKeys = (d: SyncDoc) => new Set(d.resume.map((r) => keyOf(r.chat, r.msg)))

test('the first sync of a browser with its own lists asks only when both sides hold something the other lacks', () => {
    const first = noBase()
    const asked = check(doc([1, 2], [], [5]), doc([3], [9], [], T0 + 10, 'Mi TV'), first)
    assert.ok(asked)
    assert.equal(asked.device, 'Mi TV')
    assert.equal(asked.at, T0 + 10)
    assert.deepEqual(asked.here, { resume: 2, later: 0, favourites: 1 })
    assert.deepEqual(asked.there, { resume: 1, later: 1, favourites: 0 })
    assert.equal(asked.firstSync, true)
    assert.equal(check(doc([1, 2, 3]), doc([1, 2]), first), null)
    assert.equal(check(doc([1]), doc([1, 2]), first), null)
    assert.equal(check(doc([]), doc([1]), first), null)
})

test('a later sync asks only for a big difference on both sides', () => {
    const synced = { resumeKeys: [], favourites: [], at: T0 }
    const range = (from: number, n: number) => Array.from({ length: n }, (_, i) => from + i)
    assert.equal(check(doc(range(1, 9)), doc(range(100, 9)), synced), null)
    assert.ok(check(doc(range(1, 10)), doc(range(100, 10)), synced))
    const removed = doc(range(100, 10))
    removed.removed = range(1, 10).map((m) => ({ list: 'resume' as const, key: keyOf(CHAT, m), at: T0 + 5 }))
    assert.equal(check(doc(range(1, 10)), removed, synced), null)
})

test('each answer does what it says, and the other side follows at its next sync', () => {
    const now = T0 + 1_000
    const here = doc([1, 2], [], [5])
    const there = doc([3], [9], [6], T0 + 10)
    {
        const s = resolve('here', here, there, now)
        const merged = merge(s.remote, s.local, now)
        assert.deepEqual(resumeKeys(merged), new Set([keyOf(CHAT, 1), keyOf(CHAT, 2)]))
        assert.deepEqual([...merged.favourites.keys()], [5])
        assert.equal(merged.later.length, 0)
        const other = apply(there, merged)
        assert.deepEqual([...other.resumeOut.keys()], [keyOf(CHAT, 3)])
    }
    {
        const s = resolve('there', here, there, now)
        const merged = merge(s.remote, s.local, now)
        assert.deepEqual(resumeKeys(merged), new Set([keyOf(CHAT, 3)]))
        const mine = apply(here, merged)
        assert.deepEqual(new Set(mine.resumeOut.keys()), new Set([keyOf(CHAT, 1), keyOf(CHAT, 2)]))
    }
    {
        const s = resolve('merge', here, there, now)
        assert.equal(s.local, here)
        assert.equal(s.remote, there)
    }
})

test('the file carries the writer\'s name, and one without it reads as unknown', async () => {
    const read = await decode((await encode(doc([1], [], [], T0, 'Pixel 8'))).bytes, 1)
    assert.equal(read.kind, 'ok')
    if (read.kind === 'ok') assert.equal(read.doc.device, 'Pixel 8')
    const plain = await decode((await encode(doc([1]))).bytes, 1)
    if (plain.kind === 'ok') assert.equal(plain.doc.device, undefined)
    assert.equal(merge(doc([1], [], [], T0, 'Phone'), doc([2], [], [], T0 + 1, 'TV'), T0 + 2).device, 'TV')
})

test('a place removed here is dated just after the last sync, not now', () => {
    const base = { resumeKeys: [keyOf(CHAT, 1)], favourites: [], at: T0 }
    const lists = { resumes: [], watched: [], later: [], stars: [], picks: [], tombs: [] }
    const local = collect(lists as never, base, emptyDoc(1), 1, T0 + 86_400_000, 'web')
    assert.deepEqual(local.removed.find((r) => r.list === 'resume'), { list: 'resume', key: keyOf(CHAT, 1), at: T0 + 1 })
})
