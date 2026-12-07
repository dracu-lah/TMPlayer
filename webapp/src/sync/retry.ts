// When a sync that did not go through is tried again by itself (core's SyncRetry, T11). Pure, so
// the rules are tested with a fake clock and a fixed random; index.ts keeps the timer. Change both
// sides together.
//
// - A failure waits a minute doubled for each failure in a row, at most an hour, and a random half
//   of it is taken off (jitter), so devices that failed together do not all come back at once.
// - A flood wait Telegram asked for is honoured: no try by itself before it ends (at most a day).
// - No connection, or a new file Telegram has not shown yet: looked at again after five minutes
//   (and at once when the browser is back online, which index.ts asks for anyway).
// - A file that needs the viewer, or a run that went through: no timed try.

export const BASE_MS = 60_000
export const CAP_MS = 60 * 60_000
export const IDLE_MS = 5 * 60_000
export const MAX_FLOOD_MS = 24 * 60 * 60_000
/** From this many failures in a row the line says the sync keeps failing (SyncStreak.SHOW_AFTER). */
export const SHOW_AFTER = 3
export const COUNT_MAX = 99
export const CAUSE_MAX = 120
const FLOOD_MARGIN_MS = 1_000

export type Kind = 'done' | 'noConnection' | 'waitingForFile' | 'twoCopies' | 'failed' | 'unreadable' | 'tooNew' | 'otherAccount' | 'choose'

/** What a run came to and what happens next: the parts of the status these rules read and write. */
export interface Timing {
    kind: Kind
    at: number
    /** Failed runs in a row; a run that did not try keeps it, one that went through clears it. */
    failures?: number
    /** When this tab tries again by itself; 0 for no timed try. */
    retryAt?: number
    /** Until when Telegram asked to wait; 0 for none. */
    floodUntil?: number
}

const floodMs = (seconds: number): number => (Number.isFinite(seconds) && seconds > 0 ? Math.min(seconds * 1000 + FLOOD_MARGIN_MS, MAX_FLOOD_MS) : 0)

/** The wait after `failures` failed runs in a row, `random` in 0..1 picking the jitter; at least the flood wait. */
export function delayMs(failures: number, floodWaitS: number, random: number): number {
    const flood = floodMs(floodWaitS)
    if (!(failures > 0)) return flood
    const step = Math.min(CAP_MS, BASE_MS * 2 ** Math.min(failures - 1, 20))
    const half = step / 2
    const r = Number.isFinite(random) ? Math.min(1, Math.max(0, random)) : 0
    return Math.max(Math.floor(half + half * r), flood)
}

/** The count to keep after a run of `kind`, given the one before. */
export function nextCount(previous: number | undefined, kind: Kind): number {
    const before = Number.isFinite(previous) && (previous as number) > 0 ? Math.min(previous as number, COUNT_MAX) : 0
    switch (kind) {
        case 'failed':
            return Math.min(before + 1, COUNT_MAX)
        case 'noConnection':
        case 'waitingForFile':
        // A question waiting for the viewer (HX96) neither adds nor clears, as in the apps' SyncStreak.
        case 'choose':
            return before
        default:
            return 0
    }
}

/** `now`, the run that just ended, with its count and its next try by itself, given the status before it. */
export function after<T extends Timing>(previous: Timing | null | undefined, now: T, floodWaitS: number, random: number): T {
    const failures = nextCount(previous?.failures, now.kind)
    const flood = floodMs(floodWaitS)
    const floodUntil = flood > 0 ? now.at + flood : 0
    const retryAt = now.kind === 'failed' ? now.at + delayMs(failures, floodWaitS, random) : now.kind === 'noConnection' || now.kind === 'waitingForFile' ? now.at + Math.max(IDLE_MS, flood) : 0
    return { ...now, failures, retryAt, floodUntil }
}

/** Until when a run nobody pressed for waits; a start or the line back waits only for a flood wait. */
export function holdUntil(status: Timing | null | undefined, forStart: boolean): number {
    if (!status) return 0
    const flood = num(status.floodUntil)
    return forStart ? flood : Math.max(num(status.retryAt), flood)
}

/** True from SHOW_AFTER failed runs in a row. */
export const failing = (status: Timing | null | undefined): boolean => num(status?.failures) >= SHOW_AFTER

/** A stored status's timing as kept: numbers only, times held to what a run at `at` could have set. */
export function readTiming(saved: Partial<Timing> | null | undefined): { failures: number; retryAt: number; floodUntil: number } {
    const at = num(saved?.at)
    const until = (v: unknown, most: number) => (at > 0 && num(v) > 0 ? Math.min(num(v), at + most) : 0)
    return {
        failures: Math.min(Math.floor(num(saved?.failures)), COUNT_MAX),
        retryAt: until(saved?.retryAt, CAP_MS + MAX_FLOOD_MS),
        floodUntil: until(saved?.floodUntil, MAX_FLOOD_MS),
    }
}

const num = (v: unknown): number => (typeof v === 'number' && Number.isFinite(v) && v > 0 ? v : 0)

/** The seconds of a FLOOD_WAIT in an error, 0 for any other. */
export function floodSeconds(e: unknown): number {
    const err = e as { text?: string; message?: string; seconds?: number } | null
    if (typeof err?.seconds === 'number' && err.seconds > 0 && /FLOOD/.test(String(err.text ?? err.message ?? ''))) return err.seconds
    const raw = String(err?.text ?? err?.message ?? e ?? '')
    const m = /(?:FLOOD_WAIT_|retry after )(\d+)/i.exec(raw)
    return m ? Number(m[1]) : 0
}

/** An error's raw words for a log line: links, paths and long numbers (ids) out, plain characters only, short. */
export function scrub(raw: unknown): string {
    if (raw === null || raw === undefined) return ''
    return String(raw)
        .replace(/\b\w+:\/\/\S+/g, '<link>')
        .replace(/(?<![\w])(?:[A-Za-z]:)?[\\/][^\s:]+/g, '<path>')
        .replace(/-?\d{4,}/g, '#')
        .replace(/[^A-Za-z0-9 _:.,'()<>#=-]/g, '')
        .replace(/\s+/g, ' ')
        .trim()
        .slice(0, CAUSE_MAX)
}
