/** How long a pill that has just appeared under a finger takes no press: the second tap of a double tap, or a thumb already there. */
export const EARLY_MS = 500

/**
 * Whether a press on a button shown since `since` counts at `now`. Only a finger's press is held
 * back; a keyboard's or a screen reader's click (`detail` 0) always counts.
 */
export function mayPress(since: number, now: number, touch: boolean, detail: number): boolean {
    return !touch || detail === 0 || now - since >= EARLY_MS
}
