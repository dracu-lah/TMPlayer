// How far apart writes of the sync file come (core's SyncScheduler): quick while little was written
// lately, stretching to a few minutes for a busy stretch, and back when quiet. Change both sides together.

export const MIN_GAP_MS = 3 * 60 * 1000
export const QUICK_GAP_MS = 30 * 1000
export const QUICK_WRITES = 3
export const COOL_MS = 4 * 60 * 1000
const MAX_LEVEL = 5

export function writePace() {
    let level = 0
    let wroteAt = 0
    const levelAt = (now: number) => (wroteAt > 0 && now >= wroteAt ? Math.max(0, level - Math.floor((now - wroteAt) / COOL_MS)) : 0)
    return {
        wrote(now: number) {
            level = Math.min(levelAt(now) + 1, MAX_LEVEL)
            wroteAt = now
        },
        gap(now: number): number {
            const at = levelAt(now)
            return at < QUICK_WRITES ? QUICK_GAP_MS : Math.min(MIN_GAP_MS, QUICK_GAP_MS * 2 ** (at - QUICK_WRITES + 1))
        },
        reset() {
            level = 0
            wroteAt = 0
        },
    }
}

/** Whether a run stretches the gap as a write does: a write, or an outcome that stays until the viewer acts. */
export const stretches = (o: { kind: string; wrote?: boolean }): boolean =>
    (o.kind === 'done' && !!o.wrote) || ['choose', 'tooNew', 'unreadable', 'otherAccount'].includes(o.kind)
