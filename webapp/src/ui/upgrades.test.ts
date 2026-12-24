import { test } from 'node:test'
import assert from 'node:assert/strict'
import { carryUpgrades, cleanLinks, unmarkRestored, type UpgradeIo } from './upgrades.ts'

const OLD = -500
const NEW = -1_000_000_000_900
const ME = 42

/** A store in memory: `shared` is what every profile of the browser has (the settings and its marks). */
function fake(own: Record<string, unknown> = {}, shared: Record<string, unknown> = {}) {
    const state = { own: new Map(Object.entries(own)), shared: new Map(Object.entries(shared)), fail: false, added: [] as number[], starred: [] as number[], leftOut: [] as number[] }
    const where = (key: string) => (key === 'settings' || key.startsWith('carried:') ? state.shared : state.own)
    const io: UpgradeIo = {
        read: async (key) => where(key).get(key),
        write: async (key, value) => (state.fail ? false : (where(key).set(key, value), true)),
        settings: () => (state.shared.get('settings') ?? {}) as Record<string, unknown>,
        saveSettings: async (patch) => io.write('settings', { ...io.settings(), ...patch }),
        added: (id) => state.added.push(id),
        starred: (id) => state.starred.push(id),
        leftOut: (id) => state.leftOut.push(id),
    }
    const run = (me = ME) => carryUpgrades([[OLD, NEW]], me, io)
    return { state, io, run }
}

const added = { chatId: OLD, title: 'Family', time: 5 }
const star = { chatId: OLD, time: 6 }

test('the choice, the star, the view and Home rows follow, and the old entries stay', async () => {
    const f = fake(
        { [`added:${OLD}`]: added, [`star:${OLD}`]: star, [`view:${OLD}`]: { show: 'x' } },
        { settings: { homeOrder: `chat-${OLD},recent`, homeOff: `chat-${OLD}`, homeChannelOrder: `chat-${OLD},chat-7`, homeChannelsOff: `chat-${OLD}` } },
    )
    await f.run()
    assert.deepEqual(f.state.own.get(`added:${NEW}`), { chatId: NEW, title: 'Family', time: 5 })
    assert.deepEqual(f.state.own.get(`added:${OLD}`), added)
    assert.deepEqual(f.state.own.get(`star:${NEW}`), { chatId: NEW, time: 6 })
    assert.deepEqual(f.state.own.get(`view:${NEW}`), { show: 'x' })
    assert.deepEqual(f.io.settings(), {
        homeOrder: `chat-${OLD},chat-${NEW},recent`,
        homeOff: `chat-${OLD},chat-${NEW}`,
        homeChannelOrder: `chat-${OLD},chat-${NEW},chat-7`,
        homeChannelsOff: `chat-${OLD},chat-${NEW}`,
    })
    assert.deepEqual([f.state.added, f.state.starred], [[NEW], [NEW]])
})

test('nothing chosen for the old chat, nothing written', async () => {
    const f = fake()
    await f.run()
    assert.equal(f.state.own.size + f.state.shared.size, 0)
})

test('an old entry that arrives later is still carried', async () => {
    const f = fake({ [`added:${OLD}`]: added })
    await f.run()
    f.state.own.set(`star:${OLD}`, star)
    f.state.shared.set('settings', { homeOrder: `chat-${OLD}` })
    await f.run()
    assert.ok(f.state.own.has(`star:${NEW}`))
    assert.equal(f.io.settings().homeOrder, `chat-${OLD},chat-${NEW}`)
})

test('what the viewer takes off the new chat stays off', async () => {
    const f = fake({ [`added:${OLD}`]: added, [`star:${OLD}`]: star, [`view:${OLD}`]: { show: 'x' } }, { settings: { homeOff: `chat-${OLD}` } })
    await f.run()
    for (const k of ['added', 'star', 'view']) f.state.own.delete(`${k}:${NEW}`)
    f.state.shared.set('settings', { homeOff: `chat-${OLD}` })
    await f.run()
    await f.run(43)
    for (const k of ['added', 'star', 'view']) assert.equal(f.state.own.has(`${k}:${NEW}`), false, k)
    assert.equal(f.io.settings().homeOff, `chat-${OLD}`)
})

test('an earlier choice for the new chat is never undone', async () => {
    const f = fake({ [`star:${OLD}`]: star, [`xs:${NEW}`]: 9, [`view:${OLD}`]: { show: 'x' }, [`view:${NEW}`]: { show: 'y' } })
    await f.run()
    assert.equal(f.state.own.has(`star:${NEW}`), false)
    assert.deepEqual(f.state.own.get(`view:${NEW}`), { show: 'y' })
})

test('a chat left out of a followed folder is left out under its new id too, for this account only', async () => {
    const stored = `1\t${ME}\t${OLD},7\tWork\n2\t99\t${OLD}\tOther account`
    const f = fake({ added_folders: stored })
    await f.run()
    assert.equal(f.state.own.get('added_folders'), `1\t${ME}\t${OLD},7,${NEW}\tWork\n2\t99\t${OLD}\tOther account`)
    assert.deepEqual(f.state.leftOut, [NEW])
    // Ticked again later: not left out again.
    f.state.own.set('added_folders', stored)
    await f.run()
    assert.equal(f.state.own.get('added_folders'), stored)
})

test('a failed write marks nothing and is tried again', async () => {
    const f = fake({ [`added:${OLD}`]: added }, { settings: { homeOrder: `chat-${OLD}` } })
    f.state.fail = true
    await f.run()
    assert.equal(f.state.own.size, 1)
    assert.deepEqual(f.state.added, [])
    f.state.fail = false
    await f.run()
    assert.ok(f.state.own.has(`added:${NEW}`))
    assert.equal(f.io.settings().homeOrder, `chat-${OLD},chat-${NEW}`)
})

test('a store that throws is caught', async () => {
    const f = fake({ [`added:${OLD}`]: added })
    f.io.write = async () => {
        throw new Error('full')
    }
    await f.run()
})

test('garbage: links, marks and stored values', async () => {
    assert.deepEqual(cleanLinks([[OLD, NEW], [NEW, OLD], [5, NEW], [OLD], null, 'x', [OLD, -900], [OLD, NaN]]), [[OLD, NEW]])
    assert.deepEqual(cleanLinks('nonsense'), [])
    const f = fake({ [`added:${OLD}`]: 7, [`star:${OLD}`]: 'x', [`upg:${OLD}`]: 3, added_folders: 12 }, { settings: { homeOrder: 5 }, [`carried:${OLD}`]: { a: 1 } })
    await f.run()
    assert.equal(f.state.own.has(`added:${NEW}`), false)
    assert.equal(f.state.own.has(`star:${NEW}`), false)
})

test('a restore that brings the old star back carries it again, past an earlier removal', async () => {
    const f = fake({ [`star:${OLD}`]: star })
    await f.run()
    f.state.own.delete(`star:${OLD}`)
    f.state.own.delete(`star:${NEW}`)
    f.state.own.set(`xs:${NEW}`, 7)
    f.state.own.set(`star:${OLD}`, { chatId: OLD, time: 8 })
    await f.run()
    assert.ok(!f.state.own.has(`star:${NEW}`), 'marked done, so still off')
    await unmarkRestored([OLD, 7], f.io)
    await f.run()
    assert.ok(f.state.own.has(`star:${NEW}`))
})
