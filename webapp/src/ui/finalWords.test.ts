import { test } from 'node:test'
import assert from 'node:assert/strict'
import { chatListAnswered, chatNoMatch, couldNotCheck, folderIsEmpty, soundList, tabList } from './finalWords.ts'

test('a tab switch never shows the empty words of the tab it has not read', () => {
    assert.equal(tabList({ loading: true, failed: false, answeredFor: 'recent', tab: 'later', count: 0 }), 'loading')
    assert.equal(tabList({ loading: true, failed: false, answeredFor: 'later', tab: 'later', count: 0 }), 'loading')
    assert.equal(tabList({ loading: false, failed: false, answeredFor: 'later', tab: 'later', count: 0 }), 'empty')
    // Read again with cards on screen: they stay.
    assert.equal(tabList({ loading: true, failed: false, answeredFor: 'later', tab: 'later', count: 2 }), 'list')
    assert.equal(tabList({ loading: false, failed: true, answeredFor: null, tab: 'later', count: 0 }), 'failed')
})

test('nothing found with a failed ask is not an empty list', () => {
    assert.equal(couldNotCheck(0, [new Error('offline')]), true)
    assert.equal(couldNotCheck(2, [new Error('offline')]), false)
    assert.equal(couldNotCheck(0, []), false)
})

test('a folder with a chat that did not answer is not empty', () => {
    assert.equal(folderIsEmpty({ done: true, failed: 1, tiles: [] }), false)
    assert.equal(folderIsEmpty({ done: false, failed: 0, tiles: [] }), false)
    assert.equal(folderIsEmpty({ done: true, failed: 0, tiles: [] }), true)
    assert.equal(folderIsEmpty(null), false)
})

test('the chat list waits for the archive before it says it is empty', () => {
    assert.equal(chatListAnswered({ loading: false, failed: false, archiveLoading: true }), false)
    assert.equal(chatListAnswered({ loading: false, failed: false, archiveLoading: false }), true)
    assert.equal(chatListAnswered({ loading: false, failed: true, archiveLoading: false }), false)
})

test('a chat search says none only for what it read', () => {
    assert.equal(chatNoMatch({ done: false, busy: false, failed: true, found: 0 }), 'no')
    assert.equal(chatNoMatch({ done: false, busy: false, failed: false, found: 0 }), 'partial')
    assert.equal(chatNoMatch({ done: true, busy: false, failed: false, found: 0 }), 'none')
})

test('no audio tracks is not said while the file is opening', () => {
    assert.equal(soundList(0, true), 'loading')
    assert.equal(soundList(0, false), 'none')
    assert.equal(soundList(2, true), 'list')
})
