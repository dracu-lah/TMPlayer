// How long a right two-step password allows a new PIN (forgotten-pin.md, the apps' two limits): two
// minutes without a key, a click or a touch, and five minutes whatever is pressed. A hidden tab's
// timers slow down and a computer sleeps, so the time is read again at every input rather than trusted
// to a timer. Both clocks are read and the longer time counts: the wall clock goes on through a sleep,
// the page's own does not go back. A wall clock set back ends it.

export const RESET_IDLE_MS = 2 * 60_000
export const RESET_MAX_MS = 5 * 60_000
/** A time sync may step a clock back this far without ending a reset. */
const SET_BACK_MS = 2_000

export interface ResetLimit {
    /** Milliseconds it still has; 0 once it is over, for good. */
    left(): number
    /** A key, a click or a touch: false when it is over (and the input is not to be taken), else the two minutes start again. */
    input(): boolean
}

export function resetLimit(wall: () => number = Date.now, mono: () => number = () => performance.now()): ResetLimit {
    const start = { wall: wall(), mono: mono() }
    let last = start
    let seen = start.wall
    let over = false
    const left = () => {
        const now = { wall: wall(), mono: mono() }
        const since = (then: typeof start) => Math.max(now.wall - then.wall, now.mono - then.mono)
        if (now.wall < seen - SET_BACK_MS) over = true
        seen = Math.max(seen, now.wall)
        const ms = Math.min(RESET_IDLE_MS - since(last), RESET_MAX_MS - since(start))
        if (ms <= 0) over = true
        return over ? 0 : ms
    }
    return {
        left,
        input() {
            if (!left()) return false
            last = { wall: wall(), mono: mono() }
            return true
        },
    }
}
