import { test } from 'node:test'
import assert from 'node:assert/strict'
import { upgradeLinks } from './upgrades.ts'

const group = (chatId: number, to?: object) => ({ id: -chatId, raw: { _: 'chat', id: chatId, title: 'Same name', ...(to ? { migratedTo: to } : {}) } })
const supergroup = (channelId: number, raw: object = {}) => ({ id: -1_000_000_000_000 - channelId, raw: { _: 'channel', id: channelId, title: 'Same name', ...raw } })
const channel = (channelId: number) => ({ _: 'inputChannel', channelId, accessHash: 1 })

test('the link is read from migratedTo, once the supergroup is listed', () => {
    const u = upgradeLinks()
    u.note(group(500, channel(900)))
    assert.deepEqual(u.links(), [])
    u.note(supergroup(900))
    assert.deepEqual(u.links(), [[-500, -1_000_000_000_900]])
})

test('a name alone never links, and a group the viewer cannot open is ignored', () => {
    const u = upgradeLinks()
    u.note(group(500))
    u.note(supergroup(900))
    u.note(group(501, channel(901)))
    u.note(supergroup(901, { left: true }))
    u.note(group(502, channel(902)))
    u.note({ id: -1_000_000_000_902, raw: { _: 'channelForbidden', id: 902 } })
    assert.deepEqual(u.links(), [])
})

test('garbage links nothing', () => {
    const u = upgradeLinks()
    u.note(supergroup(900))
    for (const to of [{ _: 'inputChannelEmpty' }, channel(0), channel(-900), channel(1.5), channel(NaN), { _: 'inputChannel', channelId: '900' }]) u.note(group(500, to))
    for (const peer of [null, {}, { id: 5 }, { id: 500, raw: { _: 'chat', migratedTo: channel(900) } }]) u.note(peer)
    assert.deepEqual(u.links(), [])
})

test('a sign out forgets the account\'s links', () => {
    const u = upgradeLinks()
    u.note(group(500, channel(900)))
    u.note(supergroup(900))
    u.clear()
    assert.deepEqual(u.links(), [])
})
