// The held finger's speed rail (HX105), the web's copy of core's HoldRail: a finger or button held on
// the picture plays fast, and sliding it up or down while it is held steps 1.5x, 2x, 3x, 4x, one step
// per STEP_PX of travel. holdRail.test.ts reads the Kotlin source so the two cannot drift.

/** The rail, slowest first. */
export const SPEEDS = [1.5, 2, 3, 4] as const

/** A still finger arms the hold after this, sooner than a phone's long press (400 to 500 ms). */
export const ARM_MS = 250

/** A mouse button waits longer: a slow click is still a click. */
export const ARM_MOUSE_MS = 400

/** Vertical travel per step, in CSS pixels (the app's 48 dp). */
export const STEP_PX = 48

/** The step a hold starts on: the given speed or the nearest rail speed to it. */
export function startIndex(speed: number): number {
    let best = 0
    SPEEDS.forEach((s, i) => {
        if (Math.abs(s - speed) < Math.abs(SPEEDS[best] - speed)) best = i
    })
    return best
}

/**
 * Follows one hold's vertical travel (up positive, from where the hold armed). A step is taken each
 * time the finger has gone a full STEP_PX from where the current step was reached, so going back needs
 * a full step too; past either end the anchor moves with the finger, so the first move back counts.
 */
export class HoldRailTracker {
    index: number
    private anchor = 0

    constructor(start: number) {
        this.index = Math.max(0, Math.min(SPEEDS.length - 1, start))
    }

    get speed(): number {
        return SPEEDS[this.index]
    }

    /** The finger is `travelUp` pixels above where the hold armed; true when that changed the step. */
    move(travelUp: number): boolean {
        if (!Number.isFinite(travelUp)) return false
        const steps = Math.trunc((travelUp - this.anchor) / STEP_PX)
        if (steps === 0) return false
        const wanted = this.index + steps
        const next = Math.max(0, Math.min(SPEEDS.length - 1, wanted))
        this.anchor = next !== wanted ? travelUp : this.anchor + steps * STEP_PX
        if (next === this.index) return false
        this.index = next
        return true
    }
}
