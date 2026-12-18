// The sponsor sheet's rules on the web: when a place may ask, what "Maybe later" and "Don't ask
// again" do, the notches and the UPI link. A TypeScript mirror of core's SponsorPrompt.kt (the web
// page does not load the Kotlin rules module outside its Telegram worker), kept in step by
// sponsorRules.test.ts, which reads the Kotlin file and fails when a number here drifts from it.
// Pure: the clock and the gates come in as parameters, so it runs under `node --test`.
//
// The rule (sponsor plan 2026-12-07): nothing is locked and nothing is ever urgent. One shared clock
// for every place; a shown ask starts a 7 day gap; "Remind me" climbs 7, 14, 30 days and then only
// Settings stays; "Don't ask again" ends it; someone who supported is only ever thanked.

/** The places the web asks from (core SponsorPlace): Web is Home's card, Empty the quiet row, FinishedVideo the sheet after watches. */
export type SponsorPlace = 'Setup' | 'Home' | 'Settings' | 'FinishedVideo' | 'PlayerEnd' | 'Download' | 'Empty' | 'Update' | 'Notification' | 'Thanks' | 'Web'

const PLACES: readonly SponsorPlace[] = ['Setup', 'Home', 'Settings', 'FinishedVideo', 'PlayerEnd', 'Download', 'Empty', 'Update', 'Notification', 'Thanks', 'Web']

/** The slider's notches in rupees; the first is "Maybe later". Rupees, for UPI only. */
export const NOTCHES: readonly number[] = [0, 49, 99, 199, 499]
export const DEFAULT_NOTCH = 99
/** The days each "Remind me" names, by the step it is pressed at. */
export const SNOOZE_DAYS: readonly number[] = [7, 14, 30]
/** The last step: the three reminders were used, only the Settings row remains. */
export const MAX_STEP = 3
export const MIN_WATCHES = 5
export const MIN_DAYS = 3
/** Between two asks, whatever the place and whatever the answer. */
export const SHOWN_GAP_DAYS = 7
/** How long "Undo" is offered after a decline. */
export const UNDO_MS = 10_000

const DAY_MS = 24 * 60 * 60 * 1000
const COUNT_CAP = 1_000_000

export interface PlaceCount {
    shown: number
    tapped: number
    reminded: number
}

export interface SponsorState {
    /** The first launch with the card, or 0. */
    firstSeenAt: number
    /** Videos watched to the end. */
    watches: number
    /** No place but Settings and Thanks may ask before this. */
    snoozedUntil: number
    /** How many "Remind me" were used, 0 to MAX_STEP. */
    step: number
    /** "Don't ask again". */
    never: boolean
    /** Chipped in (the badge): only the thank you, never an ask. */
    supporter: boolean
    /** When the badge was earned, or 0. */
    supporterSince: number
    /** The one honest support note was shown and answered: it never shows by itself again (Settings always has it). */
    noteSeen: boolean
    places: Partial<Record<SponsorPlace, PlaceCount>>
}

export const EMPTY_STATE: SponsorState = { firstSeenAt: 0, watches: 0, snoozedUntil: 0, step: 0, never: false, supporter: false, supporterSince: 0, noteSeen: false, places: {} }

/** What the screen knows right now and the state cannot. */
export interface SponsorGates {
    /** A PIN protected profile (the web has no kids lock): no payment screen anywhere. */
    pinProfile?: boolean
    /** A video is playing. */
    playingVideo?: boolean
    /** A place already asked in this run of the page. */
    sessionAsked?: boolean
}

export interface Decline {
    state: SponsorState
    /** The days named, or null once the ladder is done / for "Don't ask again". */
    days: number | null
    /** The state before, for Undo. */
    undo: SponsorState
}

export const clampStep = (step: number): number => (Number.isFinite(step) ? Math.min(MAX_STEP, Math.max(0, Math.trunc(step))) : 0)
/** The days the button at `step` names, or null once the ladder is done. */
export const daysAt = (step: number): number | null => SNOOZE_DAYS[clampStep(step)] ?? null
const nextStep = (step: number) => clampStep(clampStep(step) + 1)
const plus = (a: number, b: number) => (a > Number.MAX_SAFE_INTEGER - b ? Number.MAX_SAFE_INTEGER : a + b)

/** Nothing may ask any more (the Settings row and the thank you stay). */
export const silent = (s: SponsorState): boolean => s.never || s.supporter || s.step >= MAX_STEP

const countOf = (s: SponsorState, place: SponsorPlace): PlaceCount => s.places[place] ?? { shown: 0, tapped: 0, reminded: 0 }

function daysOfUse(s: SponsorState, now: number, days: number): boolean {
    return s.firstSeenAt > 0 && now >= s.firstSeenAt && now - s.firstSeenAt >= days * DAY_MS
}

/** Past the first day, and either MIN_WATCHES finished videos or MIN_DAYS days with one. */
export function realUse(s: SponsorState, now: number): boolean {
    if (s.firstSeenAt <= 0 || now < s.firstSeenAt) return false
    const age = now - s.firstSeenAt
    if (age < DAY_MS) return false
    return s.watches >= MIN_WATCHES || (age >= MIN_DAYS * DAY_MS && s.watches >= 1)
}

function ready(place: SponsorPlace, now: number, s: SponsorState): boolean {
    switch (place) {
        case 'Home':
        case 'Empty':
        case 'Update':
        case 'Web':
            return daysOfUse(s, now, MIN_DAYS)
        case 'FinishedVideo':
        case 'PlayerEnd':
        case 'Notification':
            return realUse(s, now)
        case 'Download':
            return false // the web app keeps no downloads
        default:
            return true
    }
}

/** Whether `place` may ask at `now`. Total: any input gives an answer. */
export function shouldAsk(place: SponsorPlace, now: number, s: SponsorState, gates: SponsorGates = {}): boolean {
    if (gates.pinProfile) return false
    if (place === 'Settings' || place === 'Thanks') return true
    if (silent(s)) return false
    if (gates.playingVideo) return false
    if (place === 'Setup') return countOf(s, 'Setup').shown === 0
    if (gates.sessionAsked) return false
    if (now < s.snoozedUntil) return false
    return ready(place, now, s)
}

function bump(s: SponsorState, place: SponsorPlace, change: (c: PlaceCount) => PlaceCount): SponsorState['places'] {
    const c = change(countOf(s, place))
    const cap = (n: number) => Math.min(COUNT_CAP, Math.max(0, n))
    return { ...s.places, [place]: { shown: cap(c.shown), tapped: cap(c.tapped), reminded: cap(c.reminded) } }
}

/** The state after `place` was shown: every place but Settings and Thanks starts the 7 day gap. */
export function shown(s: SponsorState, place: SponsorPlace, now: number): SponsorState {
    const counted = { ...s, places: bump(s, place, (c) => ({ ...c, shown: c.shown + 1 })) }
    if (place === 'Settings' || place === 'Thanks' || place === 'Setup') return counted
    return { ...counted, snoozedUntil: Math.max(counted.snoozedUntil, plus(now, SHOWN_GAP_DAYS * DAY_MS)) }
}

/** The sheet was opened from `place` (the Sponsor button or a tap on its card). */
export function tapped(s: SponsorState, place: SponsorPlace): SponsorState {
    return { ...s, places: bump(s, place, (c) => ({ ...c, tapped: c.tapped + 1 })) }
}

/** "Remind me in N days", Back, a close, Escape: the next step, every place snoozed for the days that step names. */
export function remindLater(s: SponsorState, now: number, place?: SponsorPlace): Decline {
    const days = daysAt(s.step)
    let next: SponsorState = { ...s, step: nextStep(s.step) }
    if (days !== null) next = { ...next, snoozedUntil: plus(now, days * DAY_MS) }
    if (place) next = { ...next, places: bump(next, place, (c) => ({ ...c, reminded: c.reminded + 1 })) }
    return { state: next, days, undo: s }
}

/** "Don't ask again": every place. Only Settings and Thanks stay. */
export function dontAskAgain(s: SponsorState): Decline {
    return { state: { ...s, never: true }, days: null, undo: s }
}

/** The support note was seen (dismissed or acted on): no ask shows it again. */
export const markNoteSeen = (s: SponsorState): SponsorState => (s.noteSeen ? s : { ...s, noteSeen: true })

/** Whether the sheet shows the support note: Settings and Thanks always, an ask until it was seen once. */
export const noteDue = (asks: boolean, s: SponsorState): boolean => !asks || !s.noteSeen

/** "Yes, I supported": the badge, kept once with its date, and never an ask again. */
export function markSupporter(s: SponsorState, now: number): SponsorState {
    return { ...s, supporter: true, never: false, supporterSince: s.supporterSince > 0 ? s.supporterSince : now }
}

/** The first launch, noted once. */
export function noteFirstSeen(s: SponsorState, now: number): SponsorState {
    return s.firstSeenAt > 0 ? s : { ...s, firstSeenAt: now }
}

/** A video watched to the end. */
export function noteWatch(s: SponsorState, now: number): SponsorState {
    return { ...noteFirstSeen(s, now), watches: Math.min(COUNT_CAP, s.watches + 1) }
}

/** Undo after a decline: the state before, keeping a badge earned meanwhile. */
export function undoDecline(current: SponsorState, d: Decline): SponsorState {
    return current.supporter ? { ...d.undo, supporter: true, never: false, supporterSince: current.supporterSince } : d.undo
}

// ---- the slider and the UPI link ----------------------------------------------------------

/** A slider value made safe: one of the NOTCHES, else the default. */
export const notchOrDefault = (n: number): number => (NOTCHES.includes(n) ? n : DEFAULT_NOTCH)

/** The rupee amount for UPI's `am=` ("99.00"), or null for "Maybe later" and any other value. */
export const upiAmount = (n: number): string | null => (n > 0 && NOTCHES.includes(n) ? `${n}.00` : null)

/** `base` with the notch's amount filled in: any `am=` and `cu=` it had are replaced; unchanged at 0 and for a non notch. */
export function upiLink(base: string, notch: number): string {
    const amount = upiAmount(notch)
    if (amount === null) return base
    const cut = base.indexOf('?')
    const head = cut < 0 ? base : base.slice(0, cut)
    const kept = cut < 0 ? [] : base.slice(cut + 1).split('&').filter((p) => p !== '' && !p.startsWith('am=') && !p.startsWith('cu='))
    return `${head}?${[...kept, `am=${amount}`, 'cu=INR'].join('&')}`
}

/**
 * India, as core's SupportRegion decides it from what the browser already says (nothing is sent
 * anywhere): the time zone Asia/Kolkata (or Calcutta), or a language tagged -IN. `forced` is a test's
 * word ("in" or "world").
 */
export function isIndia(zone: string | null | undefined, languages: readonly string[], forced?: string | null): boolean {
    if (forced === 'in') return true
    if (forced === 'world') return false
    if (zone && /^Asia\/(Kolkata|Calcutta)$/.test(zone)) return true
    return languages.some((l) => /-IN$/i.test(String(l)))
}

// ---- what is kept ------------------------------------------------------------------------

/**
 * The record in localStorage, under the apps' own key names (SettingsStore SUPPORT_*): this device's
 * state, never synced (the apps keep theirs device only as well, BackupCoverageTest), and kept when
 * signing out. Anything read back is outside data: a wrong type, a negative number or a cut string
 * leaves that field at its default and keeps the rest.
 */
export const RECORD_KEY = 'tmplayer-support'

const num = (v: unknown): number => (typeof v === 'number' && Number.isFinite(v) && v > 0 ? Math.min(v, Number.MAX_SAFE_INTEGER) : 0)
const flag = (v: unknown): boolean => v === true

/** "Home=2,1,0;Setup=1,0,0": places never shown are left out. */
export function encodePlaces(places: SponsorState['places']): string {
    return PLACES.flatMap((p) => {
        const c = places[p]
        return c && (c.shown || c.tapped || c.reminded) ? [`${p}=${c.shown},${c.tapped},${c.reminded}`] : []
    }).join(';')
}

/** The reverse: unknown places, wrong shapes and non numbers are skipped; counts stay in range. */
export function decodePlaces(text: unknown): SponsorState['places'] {
    const out: SponsorState['places'] = {}
    if (typeof text !== 'string' || text.length === 0 || text.length > 2_000) return out
    for (const part of text.split(';')) {
        const eq = part.split('=')
        if (eq.length !== 2) continue
        const place = PLACES.find((p) => p === eq[0])
        if (!place) continue
        const n = eq[1].split(',')
        if (n.length !== 3) continue
        const v = n.map((x) => (/^\d{1,9}$/.test(x) ? Math.min(COUNT_CAP, Number(x)) : NaN))
        if (v.some(Number.isNaN)) continue
        out[place] = { shown: v[0], tapped: v[1], reminded: v[2] }
    }
    return out
}

export function recordOf(s: SponsorState): Record<string, unknown> {
    return {
        support_first_seen: s.firstSeenAt,
        support_snoozed_until: s.snoozedUntil,
        support_snooze_step: s.step,
        support_never: s.never,
        support_supporter: s.supporter,
        support_supporter_since: s.supporterSince,
        support_watches: s.watches,
        support_note_seen: s.noteSeen,
        support_places: encodePlaces(s.places),
    }
}

/** The state a stored text says; any text, even garbage, gives a state. */
export function stateOf(text: string | null | undefined): SponsorState {
    let raw: unknown = null
    try {
        raw = typeof text === 'string' && text.length <= 20_000 ? JSON.parse(text) : null
    } catch {
        raw = null
    }
    const r = raw !== null && typeof raw === 'object' && !Array.isArray(raw) ? (raw as Record<string, unknown>) : {}
    return {
        firstSeenAt: num(r.support_first_seen),
        watches: Math.trunc(num(r.support_watches)),
        snoozedUntil: num(r.support_snoozed_until),
        step: clampStep(num(r.support_snooze_step)),
        never: flag(r.support_never),
        supporter: flag(r.support_supporter),
        supporterSince: num(r.support_supporter_since),
        noteSeen: flag(r.support_note_seen),
        places: decodePlaces(r.support_places),
    }
}

export const textOf = (s: SponsorState): string => JSON.stringify(recordOf(s))
