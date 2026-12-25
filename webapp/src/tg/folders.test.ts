// `node --test src/tg/folders.test.ts` (pnpm test:tg): Telegram's folders are outside data, and which chats each holds.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { factsOf, forgetHeld, holdMembers, inFolder, parseFolders, readFolders, wantsArchive, type FolderRules, type Held } from './folders.ts'
import type { ChatItem } from './types.ts'

const chat = (id: number, kind: ChatItem['kind'], archived = false): ChatItem => ({ id, title: `Chat ${id}`, photo: null, pinned: false, kind, forum: false, self: false, archived })
const facts = { contact: false, muted: false, unread: false }
const folder = (extra: Record<string, unknown> = {}) => parseFolders({ filters: [{ _: 'dialogFilter', id: 2, title: { text: 'Shelf' }, ...extra }] })[0] as FolderRules

test('garbage in any shape gives no folder and never throws', () => {
    const huge = 'x'.repeat(100_000)
    for (const answer of [
        null, undefined, 0, 'filters', [], {}, { filters: 'no' }, { filters: [null, 1, 'a', [], {}] },
        { filters: [{ _: 'dialogFilterDefault' }, { _: 'dialogFilter' }, { _: 'dialogFilter', id: '3', title: 'A' }] },
        { filters: [{ _: 'dialogFilter', id: -1, title: 'A' }, { _: 'dialogFilter', id: 2, title: { text: 5 } }, { _: 'dialogFilter', id: 3, title: '  ' }] },
    ]) assert.deepEqual(parseFolders(answer), [])
    const [odd] = parseFolders({
        filters: [{ _: 'dialogFilter', id: 4, title: huge, emoticon: 7, color: 99, includePeers: 'all', pinnedPeers: [null, { _: 'inputPeerUser', userId: 'x' }, { _: 'inputPeerChannel' }], excludeMuted: 'yes' }],
    })
    assert.equal(odd.title.length, 128)
    assert.deepEqual([odd.icon, odd.color, odd.include.size, odd.excludeMuted], ['', -1, 0, false])
    assert.equal(parseFolders({ filters: Array.from({ length: 10_000 }, (_, i) => ({ _: 'dialogFilter', id: i + 1, title: 'A' })) }).length, 100)
})

test('named chats are numbered as the chat list numbers them', () => {
    const f = parseFolders({
        filters: [{
            _: 'dialogFilterChatlist', id: 9, title: 'Shared', color: 0, emoticon: 'x',
            pinnedPeers: [{ _: 'inputPeerChannel', channelId: 5 }],
            includePeers: [{ _: 'inputPeerChat', chatId: 6 }, { _: 'inputPeerUser', userId: 7 }, { _: 'inputPeerSelf' }],
        }],
    })[0]
    assert.deepEqual([...f.include], [-1000000000005, -6, 7, 0])
    assert.equal(inFolder(f, { ...chat(42, 'user'), self: true }, facts), true)
    assert.equal(wantsArchive(f, [chat(-1000000000005, 'channel'), chat(-6, 'group'), chat(7, 'user'), { ...chat(42, 'user'), self: true }]), false)
    assert.deepEqual([f.title, f.color, f.icon], ['Shared', 0, 'x'])
})

test('every rule of a folder', () => {
    const kinds = ['user', 'bot', 'group', 'channel'] as const
    const taken = (f: FolderRules, of = facts) => kinds.filter((k, i) => inFolder(f, chat(i + 1, k), of))
    assert.deepEqual(taken(folder()), [])
    assert.deepEqual(taken(folder({ broadcasts: true })), ['channel'])
    assert.deepEqual(taken(folder({ groups: true })), ['group'])
    assert.deepEqual(taken(folder({ bots: true })), ['bot'])
    assert.deepEqual(taken(folder({ nonContacts: true })), ['user'])
    assert.deepEqual(taken(folder({ contacts: true })), [])
    assert.deepEqual(taken(folder({ contacts: true }), { ...facts, contact: true }), ['user'])
    const channels = { broadcasts: true }
    assert.equal(inFolder(folder({ ...channels, excludeMuted: true }), chat(1, 'channel'), { ...facts, muted: true }), false)
    assert.equal(inFolder(folder({ ...channels, excludeRead: true }), chat(1, 'channel'), facts), false)
    assert.equal(inFolder(folder({ ...channels, excludeRead: true }), chat(1, 'channel'), { ...facts, unread: true }), true)
    assert.equal(inFolder(folder({ ...channels, excludeArchived: true }), chat(1, 'channel', true), facts), false)
    assert.equal(inFolder(folder({ ...channels, excludePeers: [{ _: 'inputPeerChat', chatId: 1 }] }), chat(-1, 'channel'), facts), false)
    // Named, it is in whatever else the rules say.
    const named = folder({ excludeMuted: true, excludeArchived: true, includePeers: [{ _: 'inputPeerChat', chatId: 1 }] })
    assert.equal(inFolder(named, chat(-1, 'group', true), { ...facts, muted: true }), true)
})

test('the archive is read only when the folder can hold something in it', () => {
    const main = [chat(-1, 'group')]
    const named = { includePeers: [{ _: 'inputPeerChat', chatId: 1 }] }
    assert.equal(wantsArchive(folder(named), main), false)
    assert.equal(wantsArchive(folder(named), []), true)
    assert.equal(wantsArchive(folder({ broadcasts: true }), main), true)
    assert.equal(wantsArchive(folder({ broadcasts: true, excludeArchived: true }), main), false)
})

test('facts of a list entry, however little it says', () => {
    assert.deepEqual(factsOf(null), facts)
    assert.deepEqual(factsOf({ raw: { notifySettings: { muteUntil: 'soon' }, unreadCount: 'many' } }), facts)
    assert.deepEqual(factsOf({ peer: { isContact: true }, raw: { notifySettings: { muteUntil: 2_000 }, unreadMark: true } }, 1_000_000), { contact: true, muted: true, unread: true })
    assert.equal(factsOf({ raw: { notifySettings: { muteUntil: 1 } } }, 1_000_000).muted, false)
})

test('a table of every rule flag against one chat', () => {
    const c = chat(1, 'channel')
    const table: [string, Record<string, unknown>, Partial<ChatItem>, Partial<typeof facts>, boolean][] = [
        ['no rule', {}, {}, {}, false],
        ['broadcasts', { broadcasts: true }, {}, {}, true],
        ['another kind', { groups: true, bots: true, contacts: true, nonContacts: true }, {}, {}, false],
        ['named in', { includePeers: [{ _: 'inputPeerUser', userId: 1 }] }, {}, {}, true],
        ['pinned', { pinnedPeers: [{ _: 'inputPeerUser', userId: 1 }] }, {}, {}, true],
        ['named in beats named out', { includePeers: [{ _: 'inputPeerUser', userId: 1 }], excludePeers: [{ _: 'inputPeerUser', userId: 1 }] }, {}, {}, true],
        ['named out', { broadcasts: true, excludePeers: [{ _: 'inputPeerUser', userId: 1 }] }, {}, {}, false],
        ['muted, excluded', { broadcasts: true, excludeMuted: true }, {}, { muted: true }, false],
        ['not muted', { broadcasts: true, excludeMuted: true }, {}, {}, true],
        ['read, excluded', { broadcasts: true, excludeRead: true }, {}, {}, false],
        ['unread', { broadcasts: true, excludeRead: true }, {}, { unread: true }, true],
        ['archived, excluded', { broadcasts: true, excludeArchived: true }, { archived: true }, {}, false],
        ['archived, let in', { broadcasts: true }, { archived: true }, {}, true],
    ]
    for (const [name, rules, over, known, want] of table) assert.equal(inFolder(folder(rules), { ...c, ...over }, { ...facts, ...known }), want, name)
})

test('a bad or half answer is a failure, not an account without folders', () => {
    for (const answer of [null, {}, { filters: 'no' }, { filters: [null] }, { filters: [{ _: 'dialogFilter', id: 'x' }] }]) assert.throws(() => readFolders(answer))
    assert.deepEqual(readFolders({ filters: [{ _: 'dialogFilterDefault' }] }), [])
    assert.deepEqual(readFolders([]), [])
})

test('what a rule folder held goes with its name or its number, else it stays', () => {
    const held: Held = new Map()
    const unread = { id: 5, title: 'Unread' }
    holdMembers(held, unread, [-1, -2])
    forgetHeld(held, [unread])
    assert.deepEqual(holdMembers(held, unread, [-3]), [-1, -2, -3])
    // The number under another name: nothing of the old folder is handed to it.
    const other = { id: 5, title: 'Crates' }
    forgetHeld(held, [other])
    assert.deepEqual(holdMembers(held, other, [-8]), [-8])
    forgetHeld(held, [])
    assert.equal(held.size, 0)
})
