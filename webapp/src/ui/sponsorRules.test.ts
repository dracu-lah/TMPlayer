import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import {
    DEFAULT_NOTCH,
    EMPTY_STATE,
    MAX_STEP,
    MIN_DAYS,
    MIN_WATCHES,
    NOTCHES,
    SHOWN_GAP_DAYS,
    SNOOZE_DAYS,
    UNDO_MS,
    daysAt,
    decodePlaces,
    dontAskAgain,
    encodePlaces,
    isIndia,
    markNoteSeen,
    markSupporter,
    noteDue,
    noteFirstSeen,
    noteWatch,
    remindLater,
    shouldAsk,
    shown,
    silent,
    stateOf,
    tapped,
    textOf,
    undoDecline,
    upiAmount,
    upiLink,
    type SponsorState,
} from './sponsorRules.ts'

const DAY = 86_400_000
const T0 = 1_800_000_000_000
const UPI = 'upi://pay?pa=a@b&pn=TMPlayer&cu=INR&tn=TMPlayer%20support'

/** A device that has been used for `days`, with `watches` finished videos. */
const used = (days: number, watches = 0, extra: Partial<SponsorState> = {}): { s: SponsorState; now: number } => ({
    s: { ...EMPTY_STATE, firstSeenAt: T0, watches, ...extra },
    now: T0 + days * DAY,
})

// ---- the numbers match core's SponsorPrompt.kt ------------------------------------------------

const kotlin = readFileSync(new URL('../../../core/src/pureMain/kotlin/com/tmplayer/data/SponsorPrompt.kt', import.meta.url), 'utf8')

test('the notches, the ladder and the thresholds are the Kotlin ones', () => {
    const list = (name: string) => {
        const m = new RegExp(`val ${name}: List<Int> = listOf\\(([^)]*)\\)`).exec(kotlin)
        assert.ok(m, name)
        return m![1].split(',').map((x) => Number(x.trim()))
    }
    const constant = (name: string) => {
        const m = new RegExp(`const val ${name}(?:: Int| *: Long)? = ([\\d_]+)`).exec(kotlin)
        assert.ok(m, name)
        return Number(m![1].replace(/_/g, ''))
    }
    assert.deepEqual(list('NOTCHES'), [...NOTCHES])
    assert.deepEqual(list('DAYS'), [...SNOOZE_DAYS])
    assert.equal(constant('DEFAULT_NOTCH'), DEFAULT_NOTCH)
    assert.equal(constant('MAX_STEP'), MAX_STEP)
    assert.equal(constant('MIN_WATCHES'), MIN_WATCHES)
    assert.equal(constant('MIN_DAYS'), MIN_DAYS)
    assert.equal(constant('SHOWN_GAP_DAYS'), SHOWN_GAP_DAYS)
    assert.equal(constant('UNDO_MS'), UNDO_MS)
})

test('every place the web names exists in Kotlin', () => {
    for (const p of ['Setup', 'Home', 'Settings', 'FinishedVideo', 'PlayerEnd', 'Download', 'Empty', 'Update', 'Notification', 'Thanks', 'Web']) {
        assert.match(kotlin, new RegExp(`\\b${p},?\\n`), p)
    }
})

// ---- the show rule ----------------------------------------------------------------------------

test('Home and the quiet row wait for 3 days of use; the sheet after watches waits for real use', () => {
    const two = used(2)
    assert.equal(shouldAsk('Web', two.now, two.s), false)
    const three = used(3)
    assert.equal(shouldAsk('Web', three.now, three.s), true)
    assert.equal(shouldAsk('Empty', three.now, three.s), true)
    assert.equal(shouldAsk('FinishedVideo', three.now, three.s), false, 'no finished video yet')
    const watched = used(3, 1)
    assert.equal(shouldAsk('FinishedVideo', watched.now, watched.s), true)
    const five = used(1, MIN_WATCHES)
    assert.equal(shouldAsk('FinishedVideo', five.now, five.s), true)
    const fresh = used(0.5, 9)
    assert.equal(shouldAsk('FinishedVideo', fresh.now, fresh.s), false, 'never in the first day')
})

test('no first launch, or a clock before it, asks nothing', () => {
    assert.equal(shouldAsk('Web', T0, EMPTY_STATE), false)
    assert.equal(shouldAsk('Web', T0 - 1, { ...EMPTY_STATE, firstSeenAt: T0 }), false)
})

test('Settings and Thanks always answer yes, except in a PIN profile', () => {
    for (const s of [EMPTY_STATE, { ...EMPTY_STATE, never: true }, { ...EMPTY_STATE, supporter: true }, { ...EMPTY_STATE, step: MAX_STEP }]) {
        assert.equal(shouldAsk('Settings', T0, s), true)
        assert.equal(shouldAsk('Thanks', T0, s), true)
    }
    assert.equal(shouldAsk('Settings', T0, EMPTY_STATE, { pinProfile: true }), false)
    assert.equal(shouldAsk('Thanks', T0, EMPTY_STATE, { pinProfile: true }), false)
    const u = used(10, 9)
    assert.equal(shouldAsk('Web', u.now, u.s, { pinProfile: true }), false)
})

test('never, a supporter and the last step silence every ask', () => {
    for (const extra of [{ never: true }, { supporter: true }, { step: MAX_STEP }]) {
        const u = used(30, 20, extra)
        assert.equal(silent(u.s), true)
        for (const p of ['Web', 'Empty', 'FinishedVideo'] as const) assert.equal(shouldAsk(p, u.now, u.s), false, `${p} ${JSON.stringify(extra)}`)
    }
})

test('nothing asks over a playing video or twice in one run', () => {
    const u = used(10, 9)
    assert.equal(shouldAsk('FinishedVideo', u.now, u.s, { playingVideo: true }), false)
    assert.equal(shouldAsk('Web', u.now, u.s, { sessionAsked: true }), false)
    assert.equal(shouldAsk('Web', u.now, u.s, { sessionAsked: false, playingVideo: false }), true)
})

test('the web keeps no downloads, so the download place never asks', () => {
    const u = used(10, 9)
    assert.equal(shouldAsk('Download', u.now, u.s), false)
})

// ---- the shared clock -------------------------------------------------------------------------

test('a shown ask starts a 7 day gap for every place; Settings does not', () => {
    const u = used(5, 6)
    const after = shown(u.s, 'Web', u.now)
    assert.equal(after.snoozedUntil, u.now + 7 * DAY)
    assert.equal(after.places.Web?.shown, 1)
    assert.equal(shouldAsk('FinishedVideo', u.now + 6 * DAY, after), false)
    assert.equal(shouldAsk('FinishedVideo', u.now + 7 * DAY, after), true)
    assert.equal(shown(u.s, 'Settings', u.now).snoozedUntil, 0)
    assert.equal(shown(u.s, 'Settings', u.now).places.Settings?.shown, 1)
})

test('the gap never shortens a longer snooze', () => {
    const u = used(5, 6, { snoozedUntil: T0 + 5 * DAY + 30 * DAY })
    assert.equal(shown(u.s, 'Web', u.now).snoozedUntil, T0 + 35 * DAY)
})

// ---- the ladder -------------------------------------------------------------------------------

test('Remind me climbs 7, 14, 30 days and then no ask comes back', () => {
    let s: SponsorState = used(5, 6).s
    let now = T0 + 5 * DAY
    const named: (number | null)[] = []
    for (let i = 0; i < 4; i++) {
        assert.equal(daysAt(s.step), SNOOZE_DAYS[i] ?? null)
        const d = remindLater(s, now, 'Web')
        named.push(d.days)
        s = d.state
        if (d.days) {
            assert.equal(s.snoozedUntil, now + d.days * DAY)
            now = s.snoozedUntil
        }
    }
    assert.deepEqual(named, [7, 14, 30, null])
    assert.equal(s.step, MAX_STEP, 'the step stops at the last')
    assert.equal(silent(s), true)
    assert.equal(shouldAsk('Web', now + 365 * DAY, s), false)
    assert.equal(shouldAsk('Settings', now, s), true)
    assert.equal(s.places.Web?.reminded, 4)
})

test('Remind me counts the place and hands back the state before', () => {
    const u = used(5, 6)
    const d = remindLater(u.s, u.now, 'Empty')
    assert.equal(d.undo, u.s)
    assert.equal(d.state.places.Empty?.reminded, 1)
})

test("Don't ask again ends every ask and Undo brings the state back", () => {
    const u = used(5, 6)
    const d = dontAskAgain(u.s)
    assert.equal(d.state.never, true)
    assert.equal(d.days, null)
    assert.equal(shouldAsk('Web', u.now + 99 * DAY, d.state), false)
    assert.deepEqual(undoDecline(d.state, d), u.s)
})

test('Undo keeps a badge earned in the meantime', () => {
    const u = used(5, 6)
    const d = remindLater(u.s, u.now)
    const supported = markSupporter(d.state, u.now + 1000)
    const back = undoDecline(supported, d)
    assert.equal(back.supporter, true)
    assert.equal(back.supporterSince, u.now + 1000)
    assert.equal(back.never, false)
    assert.equal(back.step, 0)
})

test('the badge is kept once with its first date and ends every ask', () => {
    const a = markSupporter({ ...EMPTY_STATE, never: true }, T0)
    assert.equal(a.supporter, true)
    assert.equal(a.never, false)
    assert.equal(a.supporterSince, T0)
    assert.equal(markSupporter(a, T0 + 5 * DAY).supporterSince, T0)
    assert.equal(silent(a), true)
})

test('tapped counts only the tap; first seen and watches are noted once and capped', () => {
    assert.equal(tapped(EMPTY_STATE, 'Web').places.Web?.tapped, 1)
    assert.equal(noteFirstSeen(noteFirstSeen(EMPTY_STATE, 5), 9).firstSeenAt, 5)
    const w = noteWatch(EMPTY_STATE, T0)
    assert.equal(w.watches, 1)
    assert.equal(w.firstSeenAt, T0)
    assert.equal(noteWatch({ ...EMPTY_STATE, watches: 1_000_000 }, T0).watches, 1_000_000)
})

// ---- the slider and the UPI link --------------------------------------------------------------

test('UPI amounts: two decimals, nothing at 0 or off a notch', () => {
    assert.equal(upiAmount(99), '99.00')
    assert.equal(upiAmount(499), '499.00')
    assert.equal(upiAmount(0), null)
    assert.equal(upiAmount(100), null)
    assert.equal(upiAmount(-5), null)
    assert.equal(upiAmount(NaN), null)
})

test('the UPI link carries am and cu once, whatever the base had', () => {
    assert.equal(upiLink(UPI, 99), 'upi://pay?pa=a@b&pn=TMPlayer&tn=TMPlayer%20support&am=99.00&cu=INR')
    assert.equal(upiLink('upi://pay?pa=a@b&am=5.00&cu=USD', 199), 'upi://pay?pa=a@b&am=199.00&cu=INR')
    assert.equal(upiLink(UPI, 0), UPI)
    assert.equal(upiLink(UPI, 12), UPI)
    assert.equal(upiLink('upi://pay', 49), 'upi://pay?am=49.00&cu=INR')
})

// ---- region ----------------------------------------------------------------------------------

test('India by the time zone or a -IN language; the rest of the world otherwise', () => {
    assert.equal(isIndia('Asia/Kolkata', ['en-US']), true)
    assert.equal(isIndia('Asia/Calcutta', []), true)
    assert.equal(isIndia('Europe/Berlin', ['de-DE', 'en-IN']), true)
    assert.equal(isIndia('Europe/Berlin', ['en-in']), true)
    assert.equal(isIndia('Europe/Berlin', ['en-GB', 'fr']), false)
    assert.equal(isIndia(undefined, []), false)
    assert.equal(isIndia(null, ['hi']), false, 'a bare hi is not a region')
    assert.equal(isIndia('Asia/Kolkata', [], 'world'), false)
    assert.equal(isIndia('Europe/Paris', [], 'in'), true)
    assert.equal(isIndia('Asia/Kolkata', [], 'nonsense'), true)
})

// ---- what is kept, and garbage ----------------------------------------------------------------

test('a state survives its own text', () => {
    const s: SponsorState = {
        firstSeenAt: T0,
        watches: 7,
        snoozedUntil: T0 + DAY,
        step: 2,
        never: false,
        supporter: true,
        supporterSince: T0 + 5,
        noteSeen: true,
        places: { Web: { shown: 2, tapped: 1, reminded: 1 }, Empty: { shown: 1, tapped: 0, reminded: 0 } },
    }
    assert.deepEqual(stateOf(textOf(s)), s)
})

test('the record uses the apps\' key names', () => {
    const keys = Object.keys(JSON.parse(textOf(EMPTY_STATE)))
    for (const k of keys) assert.match(kotlin + readFileSync(new URL('../../../core/src/commonMain/kotlin/com/tmplayer/data/SettingsStore.kt', import.meta.url), 'utf8'), new RegExp(`"${k}"`), k)
})

test('places encode like Kotlin and drop unknown, short and non number parts', () => {
    assert.equal(encodePlaces({ Home: { shown: 2, tapped: 1, reminded: 0 }, Setup: { shown: 1, tapped: 0, reminded: 0 } }), 'Setup=1,0,0;Home=2,1,0')
    assert.equal(encodePlaces({ Web: { shown: 0, tapped: 0, reminded: 0 } }), '')
    assert.deepEqual(decodePlaces('Nope=1,1,1;Web=1,2;Home=a,b,c;Empty=3,2,1;Web=9,9,9;=;;'), { Empty: { shown: 3, tapped: 2, reminded: 1 }, Web: { shown: 9, tapped: 9, reminded: 9 } })
    assert.deepEqual(decodePlaces('Web=99999999999,0,0'), {})
    assert.deepEqual(decodePlaces('x'.repeat(5000)), {})
    assert.deepEqual(decodePlaces(null), {})
    assert.deepEqual(decodePlaces(12), {})
})

test('garbage in storage gives the defaults and never throws', () => {
    const garbage = [
        null,
        undefined,
        '',
        'not json',
        '{',
        '[]',
        '[1,2,3]',
        'null',
        '"text"',
        '42',
        '{"support_never":"yes","support_step":-3,"support_first_seen":"x"}',
        '{"support_snooze_step":99,"support_watches":-5,"support_first_seen":-1,"support_snoozed_until":1e400}',
        '{"support_supporter":1,"support_never":null,"support_places":{"a":1}}',
        JSON.stringify({ support_watches: 1e300, support_snoozed_until: 1e300, support_first_seen: Number.MAX_VALUE }),
        'x'.repeat(100_000),
        '{"__proto__":{"support_never":true}}',
    ]
    for (const g of garbage) {
        const s = stateOf(g)
        assert.ok(s.step >= 0 && s.step <= MAX_STEP, String(g).slice(0, 30))
        assert.ok(s.watches >= 0 && Number.isFinite(s.watches))
        assert.ok(s.snoozedUntil >= 0 && Number.isFinite(s.snoozedUntil))
        assert.equal(typeof s.never, 'boolean')
        assert.equal(typeof s.supporter, 'boolean')
    }
    assert.deepEqual(stateOf('nonsense'), EMPTY_STATE)
    assert.equal(stateOf('{"support_snooze_step":99}').step, MAX_STEP)
    assert.equal(stateOf('{"support_never":"yes"}').never, false)
    assert.equal(stateOf('{"__proto__":{"support_never":true}}').never, false)
})

test('random bytes in storage never throw', () => {
    let seed = 7
    const next = () => (seed = (seed * 1103515245 + 12345) % 2147483648)
    for (let i = 0; i < 200; i++) {
        let text = ''
        for (let n = next() % 80; n > 0; n--) text += String.fromCharCode(next() % 0x2fff)
        stateOf(text)
        decodePlaces(text)
    }
})

test('the support note shows once in an ask, not again once seen, and always from Settings', () => {
    assert.equal(noteDue(true, EMPTY_STATE), true)
    const seen = stateOf(textOf(markNoteSeen(EMPTY_STATE)))
    assert.equal(seen.noteSeen, true, 'kept on the device record')
    assert.equal(noteDue(true, seen), false)
    assert.equal(noteDue(false, seen), true)
    assert.equal(markNoteSeen(seen), seen)
    assert.equal(stateOf('{"support_note_seen":"yes"}').noteSeen, false)
})
