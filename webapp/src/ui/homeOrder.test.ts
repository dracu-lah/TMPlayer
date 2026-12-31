import { test } from 'node:test'
import assert from 'node:assert/strict'
import { arrangeOrder, editorRows, encodeOrder, encodeRowNames, folderKey, folderOf, FOLDERS_MAX, mergeOrder, moveKey, myChannels, NAME_MAX, OPTIONAL, orderedChannels, parseOrder, parseRowNames, rowName, steadyChannels } from './homeOrder.ts'

/** The editor's rows without the ones every Home has, so a test reads what it is about. */
const own = (rows: { key: string }[]) => rows.map((e) => e.key).filter((k) => !['carousel', 'my-channels', 'folders', 'unwatched', 'watch-later', 'hints'].includes(k))

const defaults = ['continue', 'recent', 'chat-1', 'chat-2', 'chat-3']

test('no stored order is the default one, a stored one is followed', () => {
    assert.deepEqual(arrangeOrder(defaults, []), defaults)
    const stored = ['chat-3', 'continue', 'chat-1', 'recent', 'chat-2']
    assert.deepEqual(arrangeOrder(defaults, stored), stored)
})

test('a key from a newer version is ignored and a new row stands at its default place', () => {
    assert.deepEqual(arrangeOrder(defaults, ['future', 'chat-3', 'chat-1', 'continue', 'recent']), ['chat-3', 'chat-1', 'chat-2', 'continue', 'recent'])
})

test('an unstarred chat drops out of the list Settings shows', () => {
    const listed = editorRows([{ chatId: 1, title: 'One' }, { chatId: 3, title: 'Three' }], ['chat-3', 'chat-2', 'continue', 'recent', 'chat-1'])
    assert.deepEqual(own(listed), ['chat-3', 'continue', 'new-releases', 'recent', 'chat-1'])
    assert.equal(listed.find((e) => e.key === 'chat-3')!.chatTitle, 'Three')
})

test('move stops at the ends and ignores a key that is not there', () => {
    assert.deepEqual(moveKey(['a', 'b', 'c'], 'b', -1), ['b', 'a', 'c'])
    assert.deepEqual(moveKey(['a', 'b', 'c'], 'a', -1), ['a', 'b', 'c'])
    assert.deepEqual(moveKey(['a', 'b', 'c'], 'c', 1), ['a', 'b', 'c'])
    assert.deepEqual(moveKey(['a', 'b', 'c'], 'z', 1), ['a', 'b', 'c'])
})

test('garbage: only keys survive, whatever the stored value is', () => {
    assert.deepEqual(parseOrder('chat-3,,Bad Key, ,recent,chat-3,\u0000,' + 'x'.repeat(100)), ['chat-3', 'recent'])
    for (const bad of [null, undefined, 5, {}, [], true, '', ',,,', '\u0000\u0001']) assert.deepEqual(parseOrder(bad), [])
    assert.equal(parseOrder(Array.from({ length: 10_000 }, (_, i) => `chat-${i}`).join(',')).length, 2000)
    assert.deepEqual(parseOrder(encodeOrder(['continue', 'chat-9'])), ['continue', 'chat-9'])
})

test('a named list on Home is a row of its own after the chats, moved like any other', () => {
    const lists = [{ id: 'abcd1234', name: 'Weekend' }]
    const listed = editorRows([{ chatId: 1, title: 'One' }], [], lists)
    assert.deepEqual(own(listed), ['continue', 'new-releases', 'recent', 'chat-1', 'list-abcd1234'])
    assert.equal(listed.find((e) => e.key === 'list-abcd1234')!.listName, 'Weekend')
    assert.deepEqual(own(editorRows([{ chatId: 1, title: 'One' }], ['list-abcd1234', 'continue'], lists)), ['list-abcd1234', 'continue', 'new-releases', 'recent', 'chat-1'])
    assert.deepEqual(parseOrder('list-abcd1234,chat-1'), ['list-abcd1234', 'chat-1'])
})

test('Edit Home lists every row, Folders only where there is a row of them, the tips at the foot', () => {
    assert.deepEqual(editorRows([], []).map((e) => e.key), ['carousel', 'continue', 'new-releases', 'recent', 'my-channels', 'unwatched', 'watch-later', 'hints'])
    assert.deepEqual(editorRows([], ['hints', 'folders', 'carousel'], [], true).map((e) => e.key), ['folders', 'unwatched', 'watch-later', 'carousel', 'continue', 'new-releases', 'recent', 'my-channels', 'hints'])
})

test('a key the new order does not name is kept, and a row name is one short line', () => {
    assert.deepEqual(mergeOrder(['chat-9', 'recent', 'continue'], ['continue', 'recent']), ['continue', 'recent', 'chat-9'])
    assert.equal(rowName('  Films\n and \u0000more  '), 'Films and more')
    assert.equal(rowName('x'.repeat(10_000)).length, 40)
    for (const bad of [null, undefined, 5, {}, [], '   ']) assert.equal(rowName(bad), '')
})

test('My channels: added channels, not archived or 18+, owned first, then the newest', () => {
    const chats = [
        { id: -1, kind: 'channel' },
        { id: -2, kind: 'channel' },
        { id: -3, kind: 'channel', archived: true },
        { id: -4, kind: 'channel', sensitive: true },
        { id: -5, kind: 'group' },
        { id: -6, kind: 'channel', owned: true },
        { id: -7, kind: 'channel' },
    ]
    const newest = new Map([[-2, 10]])
    const listed = myChannels(chats, (id) => id !== -7, false, newest)
    assert.deepEqual(listed.map((c) => c.id), [-6, -2, -1])
    assert.ok(myChannels(chats, () => true, true).some((c) => c.id === -4))
    // News never moves a tile: the first drawn order holds, a new channel joins at the end.
    assert.deepEqual(steadyChannels(listed, [-1, -6]).map((c) => c.id), [-1, -6, -2])
    assert.deepEqual(orderedChannels(listed, ['chat--1', 'chat--2']).map((c) => c.id).filter((id) => id !== -6), [-1, -2])
})

test('a folder added to Home is a row Edit Home lists, after the Folders row', () => {
    const rows = editorRows([{ chatId: 5, title: 'Workshop' }], [], [], true, [{ id: 3, title: 'Recipes' }])
    assert.deepEqual(rows.map((r) => r.key), ['carousel', 'continue', 'new-releases', 'recent', 'my-channels', 'folders', 'folder-3', 'unwatched', 'watch-later', 'chat-5', 'hints'])
    assert.equal(rows[6].folderName, 'Recipes')
})

test("folder rows' own names survive a round trip, and garbage does not", () => {
    const names = new Map([[folderKey(3), 'Dinner'], [folderKey(9), 'Shop']])
    assert.deepEqual(parseRowNames(encodeRowNames(names)), names)
    assert.equal(folderOf('folder-3'), 3)
    assert.equal(folderOf('folder-'), null)
    for (const bad of [null, 7, {}, '', '\t', 'folder-3', 'chat-1\tNo', 'folder-x\tNo', 'folder-4\t \u0007 ']) assert.equal(parseRowNames(bad).size, 0, String(bad))
    assert.equal(parseRowNames(`folder-1\t${'x'.repeat(500)}`).get('folder-1')!.length, NAME_MAX)
    assert.equal(parseRowNames(Array.from({ length: 5000 }, (_, i) => `folder-${i + 1}\tn`).join('\n')).size, FOLDERS_MAX)
})

test('Edit Home offers Unwatched videos and Watch later, after the folders and before the chats (DSC-F)', () => {
    assert.deepEqual(OPTIONAL, ['unwatched', 'watch-later'])
    const listed = editorRows([{ chatId: 1, title: 'One' }], []).map((e) => e.key)
    assert.deepEqual(listed, ['carousel', 'continue', 'new-releases', 'recent', 'my-channels', 'unwatched', 'watch-later', 'chat-1', 'hints'])
})

test('a starred group is listed with the channels, an unstarred one is not', () => {
    const chats = [{ id: -1, kind: 'channel' }, { id: -2, kind: 'group' }, { id: -3, kind: 'group' }]
    assert.deepEqual(myChannels(chats, () => true, false, new Map(), (id) => id === -2).map((c) => c.id), [-1, -2])
})
