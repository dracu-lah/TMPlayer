import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { CHATS_TAB_KEY, chatsTabOf, effective, inVisit, STORED, wayTo, type ChatsTab } from './chatsTab.ts'

const kotlin = readFileSync(new URL('../../../core/src/pureMain/kotlin/com/tmplayer/data/ChatsTab.kt', import.meta.url), 'utf8')

test('the names are core ChatsTab.kt ones', () => {
    assert.match(kotlin, new RegExp(`KEY = "${CHATS_TAB_KEY}"`))
    const entries = [...kotlin.matchAll(/^ {4}(Shown|Pin|Hidden)\((?:"(\w+)"|null)\)/gm)].map((m) => [m[1].toLowerCase(), m[2]])
    assert.deepEqual(entries, Object.entries(STORED))
})

test('nothing kept or an unknown value is shown', () => {
    for (const v of [undefined, null, '', 'PIN', 'later', 7]) assert.equal(chatsTabOf(v), 'shown')
    assert.equal(chatsTabOf('pin'), 'pin')
    assert.equal(chatsTabOf('hidden'), 'hidden')
})

test('the way to Chats for each choice, PIN and unlock', () => {
    const way = (chosen: ChatsTab, pin: boolean, unlocked: boolean) => wayTo(effective(chosen, pin), unlocked)
    for (const pin of [false, true])
        for (const unlocked of [false, true]) {
            assert.equal(way('shown', pin, unlocked), 'open')
            assert.equal(way('hidden', pin, unlocked), 'away')
        }
    assert.equal(way('pin', false, false), 'open')
    assert.equal(way('pin', true, false), 'ask')
    assert.equal(way('pin', true, true), 'open')
})

test('a visit lasts through Chats and what is opened from it', () => {
    for (const p of ['/chats', '/added-chats', '/chat/-1001', '/chat/-1001/info', '/video/-1001/5', '/watch/-1001/5']) assert.equal(inVisit(p), true, p)
    for (const p of ['/', '/search', '/history', '/downloads', '/settings', '/settings/account', '/folder/3', '/recent', '/signin']) assert.equal(inVisit(p), false, p)
})
