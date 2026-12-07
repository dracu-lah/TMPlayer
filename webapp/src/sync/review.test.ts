// The fixes for the HX96 sync review on the web, as core's SyncReviewFixesTest checks them: a
// destructive answer confirms with counts and keeps a copy first, the answer is kept until applied,
// a question put off still pulls what loses nothing, a removal carries its own time, an answer given
// during a run is queued, an entry at the clock's limit loses to the answer's removal.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { MAX_SKEW_MS, REMOVAL_DAYS, apply, emptyDoc, keyOf, merge, tdlibMessageId, type SyncDoc } from './format.ts'
import { baseRemovalAt, collect, UNKNOWN_REMOVAL_FLOOR_DAYS, type Lists, type Writer } from './local.ts'
import { check, confirms, pullOnly, removes, resolve, restored, snapshot } from './conflict.ts'
import { freshState, parseAnswer, parseState, runSync, type Deps, type State, type SyncFile } from './run.ts'
import { oneAtATime } from './queue.ts'

const CHAT = -100
const T0 = 1_800_000_000_000
const DAY = 24 * 60 * 60 * 1000

function doc(places: [number, number][], laters: number[] = [], stars: number[] = [], at = T0): SyncDoc {
    const d = emptyDoc(777)
    d.updatedAt = at
    for (const [m, t] of places) d.resume.push({ chat: CHAT, msg: m, file: 1, title: `V${m}`, chatTitle: '', size: 0, durationSec: 600, positionMs: 60_000, durationMs: 600_000, updatedAt: t })
    for (const m of laters) d.later.push({ chat: CHAT, msg: m, file: 0, title: `V${m}`, fileName: '', chatTitle: '', size: 0, durationSec: 0, mime: 'video/mp4', addedAt: at, series: '' })
    for (const s of stars) d.favourites.set(s, at)
    return d
}
const msgs = (d: SyncDoc) => d.resume.map((r) => r.msg).sort((a, b) => a - b)

// ---- 1 -----------------------------------------------------------------------------------------

test('the question counts what each answer takes from every device; only the two that take confirm', () => {
    const asked = check(doc([[1, T0], [2, T0]], [], [9]), doc([[2, T0], [3, T0]], [4]), { resumeKeys: [], favourites: [], at: 0 })
    assert.ok(asked)
    assert.deepEqual(asked.onlyHere, { resume: 1, later: 0, favourites: 1 })
    assert.deepEqual(asked.onlyThere, { resume: 1, later: 1, favourites: 0 })
    assert.deepEqual(removes(asked, 'here'), asked.onlyThere)
    assert.deepEqual(removes(asked, 'there'), asked.onlyHere)
    assert.equal(confirms(asked, 'merge'), false)
    assert.equal(confirms(asked, 'here'), true)
    // A question from before the counts: the whole losing side, never fewer.
    const old = { ...asked, onlyHere: undefined, onlyThere: undefined }
    assert.deepEqual(removes(old, 'there'), asked.here)
})

test('the copy keeps both sides, and put back it beats the removals the answer wrote', () => {
    const local = doc([[1, T0]], [], [9])
    const remote = doc([[2, T0]], [4])
    const copy = snapshot(local, remote, T0 + 10)
    assert.deepEqual(msgs(copy), [1, 2])
    assert.equal(copy.removed.length, 0)
    const s = resolve('here', local, remote, T0 + 10)
    const answered = merge(s.remote, s.local, T0 + 10)
    assert.deepEqual(msgs(answered), [1])
    const back = merge(answered, restored(copy, T0 + 60_000), T0 + 60_000)
    assert.deepEqual(msgs(back), [1, 2])
    assert.equal(back.later.length, 1)
    assert.deepEqual([...back.favourites.keys()], [9])
})

test('a kept answer reads back, and anything else is no answer', () => {
    assert.deepEqual(parseAnswer({ choice: 'there', fileAt: 5, answeredAt: 6 }), { choice: 'there', fileAt: 5, answeredAt: 6 })
    for (const bad of [null, 1, 'here', { choice: 'all', fileAt: 1, answeredAt: 1 }, { choice: 'here', fileAt: -1, answeredAt: 1 }, { choice: 'here', fileAt: 1 }]) assert.equal(parseAnswer(bad), null)
    assert.equal(parseState({ on: true })?.answer, null)
})

// ---- 2 -----------------------------------------------------------------------------------------

test('a removal noted by the viewer carries its own time, so a device away 120 days does not lose it', () => {
    const now = T0 + 120 * DAY
    const key1 = keyOf(CHAT, tdlibMessageId(1))
    const key2 = keyOf(CHAT, tdlibMessageId(2))
    const lists: Lists = { resumes: [], watched: [], later: [], stars: [], picks: [], tombs: [{ list: 'resume', key: key1, at: now - DAY }, { list: 'favourite', key: '9', at: now - DAY }] }
    const base = { resumeKeys: [key1, key2], favourites: [9], at: T0 }
    const local = collect(lists, base, emptyDoc(777), 777, now, 'web')
    const at = new Map(local.removed.map((r) => [`${r.list}|${r.key}`, r.at]))
    assert.equal(at.get(`resume|${key1}`), now - DAY)
    assert.equal(at.get('favourite|9'), now - DAY)
    assert.equal(at.get(`resume|${key2}`), now - UNKNOWN_REMOVAL_FLOOR_DAYS * DAY)
    // A tomb of a place is a time, never a removal by itself.
    assert.equal(local.removed.length, 3)
    const file = emptyDoc(777)
    file.resume.push({ chat: CHAT, msg: tdlibMessageId(1), file: 1, title: 'V', chatTitle: '', size: 0, durationSec: 1, positionMs: 1, durationMs: 1, updatedAt: T0 - 10 })
    file.favourites.set(9, T0 - 10)
    const merged = merge(file, local, now)
    assert.equal(merged.resume.length, 0)
    assert.equal(merged.favourites.size, 0)
    assert.ok(REMOVAL_DAYS < 120)
    assert.equal(baseRemovalAt(T0 - 5, T0, now), T0 + 1)
    assert.equal(baseRemovalAt(now + DAY, T0, now), now)
})

// ---- 10 ----------------------------------------------------------------------------------------

test('an answer\'s removal of an entry at or past the clock\'s limit wins', () => {
    const limit = T0 + MAX_SKEW_MS
    for (const at of [limit - 1, limit, limit + 1, limit + 30 * DAY]) {
        const s = resolve('here', doc([[1, T0]]), doc([[2, at]]), T0)
        assert.deepEqual(msgs(merge(s.remote, s.local, T0)), [1], `entry at ${at - T0}`)
    }
})

// ---- 4 -----------------------------------------------------------------------------------------

test('while a question waits only entries both hold move, and no removal is taken in', () => {
    const local = doc([[1, T0], [2, T0]])
    const remote = doc([[2, T0 + 50], [3, T0]], [], [9])
    remote.removed.push({ list: 'resume', key: keyOf(CHAT, 1), at: T0 + 100 })
    const s = pullOnly(local, remote)
    const joined = merge(s.remote, s.local, T0 + 200)
    const change = apply(local, joined)
    assert.deepEqual(change.resumeIn.map((r) => r.msg), [2])
    assert.equal(change.resumeOut.size, 0)
    assert.equal(change.favouritesIn.size + change.favouritesOut.size, 0)
    assert.deepEqual(msgs(joined), [1, 2])
})

// ---- end to end over a fake Saved Messages -------------------------------------------------------

function cloud() {
    const messages: { id: number; bytes: Uint8Array }[] = []
    let next = 100
    let failWrites = 0
    return {
        messages,
        failNext(n: number) {
            failWrites = n
        },
        transport: {
            async files(): Promise<SyncFile[]> {
                return messages.map((m) => ({ id: m.id, date: 1, bytes: m.bytes.slice().buffer as ArrayBuffer }))
            },
            async write(target: number | null, bytes: Uint8Array) {
                if (failWrites > 0) {
                    failWrites--
                    throw new Error('line down')
                }
                if (target !== null) {
                    const m = messages.find((x) => x.id === target)
                    if (!m) return { gone: true as const }
                    m.bytes = bytes.slice()
                    return { id: m.id }
                }
                messages.push({ id: next++, bytes: bytes.slice() })
                return { id: messages[messages.length - 1].id }
            },
            async remove() {},
        },
    }
}

function device(c: ReturnType<typeof cloud>, clock: { t: number }) {
    const lists: Lists = { resumes: [], watched: [], later: [], stars: [], picks: [], tombs: [] }
    let state: State = { ...freshState(), on: true }
    let kept: SyncDoc | null = null
    let saves = 0
    const writer: Writer = {
        putResume: (r) => void (lists.resumes = [...lists.resumes.filter((x) => x.messageId !== r.messageId), r]),
        dropResume: (_c, m) => void (lists.resumes = lists.resumes.filter((x) => x.messageId !== m)),
        putWatched: (c2, m, t) => void lists.watched.push({ chatId: c2, messageId: m, time: t }),
        dropWatched: () => {},
        video: async (c2, m) => ({ chatId: c2, messageId: m, title: `V${m}`, size: 1, duration: 2 }) as never,
        putLater: () => {},
        dropLater: () => {},
        putStar: (c2, t) => void lists.stars.push({ chatId: c2, time: t }),
        dropStar: (c2) => void (lists.stars = lists.stars.filter((x) => x.chatId !== c2)),
        putPick: () => {},
        putTitle: () => {},
    }
    const deps = (): Deps => ({
        now: () => clock.t,
        account: 777,
        appVersion: 'web',
        caption: 'x',
        state: { get: async () => state, set: async (p) => void (state = { ...state, ...p }) },
        transport: c.transport,
        lists: async () => lists,
        writer,
        offline: () => false,
        humanise: (e) => String((e as Error).message ?? e),
        backup: { load: async () => kept, save: async (d) => void ((kept = d), saves++) },
    })
    return {
        lists,
        deps,
        get state() {
            return state
        },
        patch(p: Partial<State>) {
            state = { ...state, ...p }
        },
        get kept() {
            return kept
        },
        get saves() {
            return saves
        },
    }
}
const place = (m: number, time: number) => ({ chatId: CHAT, messageId: m, position: 60, length: 600, time })
const held = (d: ReturnType<typeof device>) => d.lists.resumes.map((r) => r.messageId).sort((a, b) => a - b)

test('put off, a run still takes in the newer place both hold, and writes nothing', async () => {
    const c = cloud()
    const clock = { t: T0 }
    const tv = device(c, clock)
    tv.lists.resumes.push(place(1, T0), place(3, T0 + 5))
    await runSync(tv.deps())
    const phone = device(c, clock)
    phone.lists.resumes.push(place(2, T0), { ...place(3, T0), position: 10 })
    const before = c.messages[0].bytes
    clock.t += 1_000
    const out = await runSync(phone.deps())
    assert.equal(out.kind, 'choose')
    assert.deepEqual(held(phone), [2, 3])
    assert.equal(phone.lists.resumes.find((r) => r.messageId === 3)?.position, 60)
    assert.equal(c.messages[0].bytes, before)
})

test('an answer survives a failed write, its copy is taken once, and restoring it brings everything back', async () => {
    const c = cloud()
    const clock = { t: T0 }
    const tv = device(c, clock)
    tv.lists.resumes.push(place(1, T0))
    await runSync(tv.deps())
    const phone = device(c, clock)
    phone.lists.resumes.push(place(2, T0))
    clock.t += 1_000
    const asked = await runSync(phone.deps())
    assert.equal(asked.kind, 'choose')
    const fileAt = asked.kind === 'choose' ? asked.conflict.at : 0
    // The viewer answers "Use this device"; the write fails.
    phone.patch({ answer: { choice: 'here', fileAt, answeredAt: clock.t } })
    c.failNext(1)
    clock.t += 1_000
    assert.equal((await runSync(phone.deps(), { choice: 'here' })).kind, 'failed')
    assert.equal(phone.saves, 1)
    assert.ok(phone.state.answer, 'the answer is kept')
    // The next plain run applies the kept answer, without asking, and keeps the first copy.
    clock.t += 1_000
    assert.equal((await runSync(phone.deps())).kind, 'done')
    assert.equal(phone.saves, 1)
    assert.equal(phone.state.answer, null)
    clock.t += 1_000
    await runSync(tv.deps())
    assert.deepEqual(held(tv), [2])
    // Put back.
    clock.t += 1_000
    assert.equal((await runSync(phone.deps(), { restore: phone.kept! })).kind, 'done')
    clock.t += 1_000
    await runSync(tv.deps())
    assert.deepEqual(held(phone), [1, 2])
    assert.deepEqual(held(tv), [1, 2])
})

test('a kept answer for a file another device has written since is dropped and the question asked again', async () => {
    const c = cloud()
    const clock = { t: T0 }
    const tv = device(c, clock)
    tv.lists.resumes.push(place(1, T0))
    await runSync(tv.deps())
    const phone = device(c, clock)
    phone.lists.resumes.push(place(2, T0))
    phone.patch({ answer: { choice: 'there', fileAt: 12345, answeredAt: T0 } })
    clock.t += 1_000
    assert.equal((await runSync(phone.deps())).kind, 'choose')
    assert.equal(phone.state.answer, null)
    assert.deepEqual(held(phone), [2])
})

// ---- 5 -----------------------------------------------------------------------------------------

test('an answer given while a run goes is run right after it, never dropped', async () => {
    const ran: string[] = []
    let release!: () => void
    const gate = new Promise<void>((r) => (release = r))
    const runs = oneAtATime<{ choice?: string; manual?: boolean }, string>(
        async (o) => {
            ran.push(o.choice ?? 'plain')
            if (ran.length === 1) await gate
            return o.choice ?? 'plain'
        },
        (o) => !!(o.choice || o.manual),
    )
    const first = runs.ask({})
    const plain = runs.ask({})
    const answered = runs.ask({ choice: 'here' })
    const again = runs.ask({ choice: 'there' })
    assert.equal(plain, first, 'a plain ask waits for the run under way')
    assert.equal(again, answered, 'later acts join the queued one')
    release()
    assert.equal(await first, 'plain')
    assert.equal(await answered, 'there', 'the later answer wins')
    assert.deepEqual(ran, ['plain', 'there'])
    assert.equal(runs.busy(), null)
})
