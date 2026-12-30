import assert from 'node:assert/strict'
import { test } from 'node:test'
import { openTarget, type OpenLook } from './openLink.ts'
import type { WebTgLink } from '../rules'

const link = (over: Partial<WebTgLink> = {}): WebTgLink => ({ kind: 'post', url: 'https://t.me/chan_name/8', username: 'chan_name', chatId: 0, messageId: 8, startSec: 0, comment: false, ...over })

const account = (over: Partial<OpenLook> = {}): OpenLook => ({
    byName: async () => ({ id: -1001, member: true }),
    byId: async () => ({ id: -1002, member: true }),
    message: async () => 'video',
    ...over,
})

test('a post with a video in a chat the account is in opens its page, at the link time', async () => {
    assert.deepEqual(await openTarget(account(), link({ startSec: 90 })), { kind: 'video', chatId: -1001, messageId: 8, startSec: 90 })
    assert.deepEqual(await openTarget(account(), link({ username: null, chatId: -1002 })), { kind: 'video', chatId: -1002, messageId: 8, startSec: 0 })
})

test('a post with no video, a gone one, a comment and a bare chat open the chat', async () => {
    assert.deepEqual(await openTarget(account({ message: async () => 'other' }), link()), { kind: 'chat', chatId: -1001, note: 'link.no_video' })
    assert.deepEqual(await openTarget(account({ message: async () => null }), link()), { kind: 'chat', chatId: -1001, note: 'link.post_gone' })
    assert.deepEqual(await openTarget(account(), link({ comment: true })), { kind: 'chat', chatId: -1001, note: null })
    assert.deepEqual(await openTarget(account(), link({ kind: 'public' })), { kind: 'chat', chatId: -1001, note: null })
})

test('nothing is read from a chat the account is not in, and an invite is never opened here', async () => {
    let read = 0
    const look = account({ byName: async () => ({ id: -1001, member: false }), byId: async () => ({ id: -1002, member: false }), message: async () => (read++, 'video') })
    assert.deepEqual(await openTarget(look, link()), { kind: 'outside', url: 'https://t.me/chan_name/8', invite: false })
    assert.deepEqual(await openTarget(look, link({ username: null, chatId: -1002 })), { kind: 'failed', why: 'link.private_not_member' })
    assert.deepEqual(await openTarget(look, link({ kind: 'invite', url: 'https://t.me/+AbCdEf123456', username: null })), { kind: 'outside', url: 'https://t.me/+AbCdEf123456', invite: true })
    assert.equal(read, 0)
})

test('a name nobody has and a channel this account does not know say so', async () => {
    assert.deepEqual(await openTarget(account({ byName: async () => null }), link()), { kind: 'failed', why: 'link.nobody', name: 'chan_name' })
    assert.deepEqual(await openTarget(account({ byId: async () => null }), link({ username: null, chatId: -1002 })), { kind: 'failed', why: 'link.private_not_member' })
})
