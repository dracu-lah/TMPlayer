// `node --test src/ui/follows.test.ts` (pnpm test:ui): folders added whole, the page's side.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { applyPicks, freshFollows, NO_FOLLOWS, overStored, readFollows, type Follows } from './follows.ts'

test('a stored value that does not hold up follows no folder, or drops the bad parts', () => {
    for (const bad of [undefined, null, '', 5, {}, ['2'], true]) assert.equal(readFollows(bad, { on: [1] }), NO_FOLLOWS)
    for (const book of [undefined, null, 7, 'x', [], { folders: 'x', on: {}, through: 'y', account: '1' }]) {
        assert.deepEqual(readFollows('text', book), { stored: 'text', account: 0, folders: [], on: [], through: [] })
    }
    const got = readFollows('text', {
        account: 1.5,
        folders: [null, 3, { id: '2', title: 'a' }, { id: 2 }, { id: 3, title: 'b', members: [1, '2', null, NaN] }],
        on: [2, 'x', Infinity],
        through: [-100, {}],
    })
    assert.deepEqual(got, { stored: 'text', account: 0, folders: [{ id: 3, title: 'b', members: [1] }], on: [2], through: [-100] })
})

const followed: Follows = {
    stored: '2\t7\t\tShelf\n3\t7\t-9\tOther',
    account: 7,
    folders: [{ id: 2, title: 'Shelf', members: [-1, -2] }, { id: 3, title: 'Other', members: [-9, -2] }],
    on: [2, 3],
    through: [-1, -2],
}

test('an unticked chat is left out of each folder holding it and leaves the gate at once', () => {
    const next = applyPicks(followed, new Set(), new Set([-2, -55]))
    assert.equal(next.stored, '2\t7\t-2\tShelf\n3\t7\t-9,-2\tOther')
    assert.deepEqual(next.through, [-1])
})

test('a ticked chat is left out no longer, and nothing changed is the same value', () => {
    assert.equal(applyPicks(followed, new Set([-9]), new Set()).stored, '2\t7\t\tShelf\n3\t7\t\tOther')
    assert.equal(applyPicks(followed, new Set([-1]), new Set()), followed)
    assert.equal(applyPicks(NO_FOLLOWS, new Set([-1]), new Set([-2])), NO_FOLLOWS)
})

test('an answer made over what changed meanwhile is asked again over the new value', async () => {
    let disk = followed
    const asked: string[] = []
    const got = await overStored(async () => disk, async (now) => {
        asked.push(now.stored)
        // The first ask is overtaken: the viewer unticks, or another tab switched a folder off.
        if (asked.length === 1) disk = applyPicks(disk, new Set(), new Set([-1]))
        return now.stored
    })
    assert.deepEqual(asked, [followed.stored, disk.stored])
    assert.equal(got, disk.stored)
})

test('follows that never stop changing give up', async () => {
    let n = 0
    await assert.rejects(overStored(async () => ({ ...NO_FOLLOWS, stored: String(n++) }), async () => 0))
})

test('the browser copy is taken over the session one only while storage keeps writes', async () => {
    const old = async (): Promise<[unknown, unknown]> => ['2\t7\t\tShelf', {}]
    const now = applyPicks(followed, new Set(), new Set([-2]))
    assert.equal((await freshFollows(() => now, old, () => true))?.stored, '2\t7\t\tShelf')
    // A full disk: the untick never reached it.
    assert.equal(await freshFollows(() => now, old, () => false), null)
    let works = true
    assert.equal(await freshFollows(() => now, async () => ((works = false), old()), () => works), null)
    // Changed here while reading.
    let mine = now
    assert.equal(await freshFollows(() => mine, async () => ((mine = followed), old()), () => true), null)
})
