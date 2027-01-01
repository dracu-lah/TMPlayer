// `node --test src/tg/showGroups.test.ts` (pnpm test:tg): a show in two chats is one card, and its page lists both, never a chat kept out.
import assert from 'node:assert/strict'
import { afterEach, test } from 'node:test'
import { claimFill, clearShows, forgetShowFiles, joinShow, rememberShow, showPool, type Listed } from './showGroups.ts'

const video = (id: string) => ({ id, chatId: Number(id.split(':')[0]) }) as never
const item = (id: string) => ({ chatId: Number(id.split(':')[0]), messageId: Number(id.split(':')[1]) }) as never
const state = (chat: number, ...ids: string[]): Listed => ({
    id: chat,
    title: `Chat ${chat}`,
    version: 1,
    videos: new Map(ids.map((id) => [id, video(id)])),
    items: new Map(ids.map((id) => [id, item(id)])),
})
const tile = (...episodes: string[][]) => ({
    seasons: [{ episodes: episodes.map(([lead, ...rest]) => ({ video: { id: lead }, copies: [lead, ...rest] })) }],
    packs: [],
}) as never

function remember(t: never, ids: string[]) {
    rememberShow(t, new Map(ids.map((id) => [id, item(id)])), (id) => video(id))
}

const none = () => undefined
const listed = (pool: { videos: Map<string, unknown> }) => [...pool.videos.keys()].sort()

afterEach(clearShows)

test('the page of a show in two chats lists both, from either chat', () => {
    remember(tile(['1:1', '2:1'], ['2:2']), ['1:1', '2:1', '2:2'])
    assert.deepEqual(listed(showPool(state(1, '1:1'), '1:1', null, none)), ['1:1', '2:1', '2:2'])
    assert.deepEqual(listed(showPool(state(2, '2:2'), '2:2', new Set([1, 2]), none)), ['1:1', '2:1', '2:2'])
})

test('a chat kept out of the lists adds nothing', () => {
    remember(tile(['1:1'], ['2:2'], ['3:9']), ['1:1', '2:2', '3:9'])
    assert.deepEqual(listed(showPool(state(1, '1:1'), '1:1', new Set([1, 2]), (chat) => (chat === 3 ? state(3, '3:9') : undefined))), ['1:1', '2:2'])
})

test('what the other chat has listed since joins the page', () => {
    remember(tile(['1:1'], ['2:2']), ['1:1', '2:2'])
    const pool = showPool(state(1, '1:1'), '1:1', null, (chat) => (chat === 2 ? state(2, '2:2', '2:3') : undefined))
    assert.deepEqual(listed(pool), ['1:1', '2:2', '2:3'])
    assert.equal(pool.titles.get(2), 'Chat 2')
})

test('a show of one chat, and a deleted file, add nothing', () => {
    remember(tile(['1:1'], ['1:2']), ['1:1', '1:2'])
    const s = state(1, '1:1')
    assert.deepEqual(listed(showPool(s, '1:1', null, none)), ['1:1'])
    remember(tile(['1:1'], ['2:2']), ['1:1', '2:2'])
    forgetShowFiles(['2:2'])
    assert.deepEqual(listed(showPool(s, '1:1', null, none)), ['1:1'])
})

test('one chat is searched for a show, however many hold it, and stays it when the card is made again', () => {
    remember(tile(['1:1'], ['2:2']), ['1:1', '2:2'])
    assert.equal(claimFill('1:1', 1), true)
    assert.equal(claimFill('2:2', 2), false)
    remember(tile(['1:1'], ['2:2']), ['1:1', '2:2'])
    assert.equal(claimFill('2:2', 2), false)
    assert.equal(claimFill('1:1', 1), true)
    assert.equal(claimFill('7:1', 7), true)
})

test('a chat removed after the card was made adds nothing, also on the page of a chat that is not added', () => {
    remember(tile(['1:1'], ['2:2']), ['1:1', '2:2'])
    const states = (chat: number) => state(chat, chat === 1 ? '1:1' : '2:2')
    // Both removed, then chat 2's episode opened from the Chats tab or Continue watching.
    const pool = showPool(state(2, '2:2'), '2:2', new Set<number>(), states)
    assert.deepEqual(listed(pool), ['2:2'])
    assert.equal(pool.titles.size, 0)
    assert.deepEqual(listed(showPool(state(2, '2:2'), '2:2', new Set([3]), states)), ['2:2'])
})

test('a chat taken out while the page is open leaves it at the next ask', () => {
    remember(tile(['1:1'], ['2:2']), ['1:1', '2:2'])
    const s = state(1, '1:1')
    const before = showPool(s, '1:1', new Set([1, 2]), none)
    const after = showPool(s, '1:1', new Set([1]), none)
    assert.deepEqual(listed(before), ['1:1', '2:2'])
    assert.deepEqual(listed(after), ['1:1'])
    assert.notEqual(before.key, after.key)
})

test('an episode listed after the card belongs to the show once the page holds it', () => {
    remember(tile(['1:1'], ['2:2']), ['1:1', '2:2'])
    const pool = showPool(state(1, '1:1', '1:5'), '1:1', null, none)
    joinShow('1:1', ['1:1', '2:2', '1:5'], pool.videos, pool.items)
    assert.deepEqual(listed(showPool(state(1, '1:5'), '1:5', null, none)), ['1:1', '1:5', '2:2'])
    assert.equal(claimFill('1:1', 1), true)
    assert.equal(claimFill('1:5', 2), false)
})

test('the chat searched for a show gives its place up when it is taken out', () => {
    remember(tile(['1:1'], ['2:2']), ['1:1', '2:2'])
    assert.equal(claimFill('1:1', 1), true)
    showPool(state(2, '2:2'), '2:2', new Set([2]), none)
    assert.equal(claimFill('2:2', 2), true)
})
