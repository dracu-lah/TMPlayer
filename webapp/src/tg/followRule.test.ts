// `node --test src/tg/followRule.test.ts` (pnpm test:tg): folders added whole over the real rules (core's WebRules).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import * as core from '../rules/core/tmplayer-rules.mjs'
import type { Rules } from '../rules'
import { applyPicks, type BookFolder, type Follows } from '../ui/follows.ts'

const r = core as unknown as Rules
const ME = 7
const shelf = (title: string, ...members: number[]): BookFolder[] => [{ id: 2, title, members }]
const none = {}
const pass = (was: Follows, now: BookFolder[], edit: Parameters<Rules['followFolders']>[6] = none) => {
    const got = r.followFolders(was.stored, ME, was.folders, was.account, now, true, edit)
    const next: Follows = { stored: got.stored, account: ME, folders: got.stored ? now : [], on: [...got.on], through: [...got.through] }
    return { next, stopped: [...got.stopped] }
}
const added = () => pass({ stored: '', account: 0, folders: [], on: [], through: [] }, shelf('Shelf', -1, -2), { add: 2 }).next

test('a rename keeps being followed, with what joined', () => {
    const { next, stopped } = pass(added(), shelf('Reels', -1, -2, -3))
    assert.deepEqual([next.on, next.through, stopped], [[2], [-1, -2, -3], []])
})

test('the same number with another name and none of the chats is another folder', () => {
    const { next, stopped } = pass(added(), shelf('Crates', -8))
    assert.deepEqual([next.stored, next.on, next.through, stopped], ['', [], [], ['Shelf']])
})

test('an untick saved at once stays out after the next read, and a tick takes it back', () => {
    const unticked = applyPicks(added(), new Set(), new Set([-2]))
    assert.deepEqual(unticked.through, [-1])
    const read = pass(unticked, shelf('Shelf', -1, -2)).next
    assert.deepEqual(read.through, [-1])
    assert.deepEqual(pass(applyPicks(read, new Set([-2]), new Set()), shelf('Shelf', -1, -2)).next.through, [-1, -2])
})
