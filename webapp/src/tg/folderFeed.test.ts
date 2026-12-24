// `node --test src/tg/folderFeed.test.ts` (pnpm test:tg): a folder's videos never jump while members are read.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { lanesOf, nextLanes, olderInChats, readLane, shownVideos, stateKey } from './folderFeed.ts'

const v = (date: number) => ({ date, messageId: date })
const dates = (list: { date: number }[]) => list.map((x) => x.date)

test('unread members hold back what is older than they may hold, and the list only grows at its end', () => {
    let lanes = lanesOf([1, 2, 2, 3], 50)
    assert.equal(lanes.length, 3)
    const videos = [v(90), v(40)]
    assert.deepEqual(dates(shownVideos(videos, lanes)), [90])
    assert.deepEqual(nextLanes(lanes, 2).map((l) => l.chatId), [1, 2])
    lanes = [readLane(lanes[0], [40, 30], false), readLane(lanes[1], [], true), lanes[2]]
    assert.deepEqual(dates(shownVideos([...videos, v(30)], lanes)), [90])
    lanes = [lanes[0], lanes[1], readLane(lanes[2], [20], true)]
    assert.deepEqual(dates(shownVideos([...videos, v(30), v(20)], lanes)), [90, 40, 30, 20])
    assert.equal(olderInChats(lanes), true)
})

test('a window that reached the end of the account needs no member read', () => {
    const lanes = lanesOf([1], null)
    assert.deepEqual(nextLanes(lanes, 8), [])
    assert.deepEqual(dates(shownVideos([v(1), v(2)], lanes)), [2, 1])
    assert.equal(olderInChats(lanes), false)
})

test('a folder keeps its read when a new message only reorders its chats', () => {
    assert.equal(stateKey(5, [3, 1, -2]), stateKey(5, [-2, 3, 1]))
    assert.notEqual(stateKey(5, [1, 2]), stateKey(5, [1, 2, 3]))
    assert.notEqual(stateKey(5, [1, 2]), stateKey(6, [1, 2]))
})
