// The volume above 100 per cent on the web player: its one colour, the class logic and the rule for the
// warning line. The twin of core's VolumeWarning.kt and VolumeWarningRule (same numbers, same cases), so a
// level means the same thing on every platform. Pure, tested in volumeWarning.test.ts.

/** Material yellow A700: AA 3:1 against the player's dark surfaces (about 13:1), the one token for every platform. */
export const VOLUME_YELLOW = '#FFD600'

/** 100 per cent is the file's own level; above it the sound is boosted. */
export const VOLUME_LIMIT = 100
export const VOLUME_MAX_PERCENT = 200

/** The colour crossfade at 100, in milliseconds (none under reduce motion: the stylesheet drops it). */
export const VOLUME_CROSSFADE_MS = 150

/** How long the line stays, the first time on a device, and the least time between two lines. */
export const WARNING_MS = 2_500
export const WARNING_FIRST_MS = 4_000
export const WARNING_GAP_MS = 10_000

/** A level in per cent as a whole figure from 0 to 200: garbage (NaN, text, negative) is 0 or the ends. */
export function clampPercent(value: unknown): number {
    if (typeof value !== 'number' || Number.isNaN(value)) return 0
    return Math.round(Math.min(VOLUME_MAX_PERCENT, Math.max(0, value)))
}

/** Whether a level is in the yellow zone: 101 and up, never 100. */
export const aboveLimit = (percent: unknown): boolean => clampPercent(percent) > VOLUME_LIMIT

/** The class a figure or a row carries: `pc-above` exactly when it is above 100 per cent. */
export const aboveClass = (percent: unknown): string => (aboveLimit(percent) ? 'pc-above' : '')

export interface Warning {
    show: boolean
    holdMs: number
}

/**
 * When the warning shows: when a level first passes 100 (not at 100, not while it stays above), again only after it
 * was back at 100 or below, at most once per gap. `enabled` false (the player's switch) or `applied` false shows
 * nothing, but the level is still followed. A level observed with no start is not judged.
 */
export function volumeWarningRule(gapMs = WARNING_GAP_MS) {
    let last: number | null = null
    let shownAt: number | null = null
    return {
        sync(percent: unknown) {
            last = clampPercent(percent)
        },
        observe(percent: unknown, nowMs: number, options: { enabled?: boolean; applied?: boolean; firstTime?: boolean } = {}): Warning {
            const now = clampPercent(percent)
            const before = last ?? now
            last = now
            const none = { show: false, holdMs: 0 }
            const crossed = before <= VOLUME_LIMIT && now > VOLUME_LIMIT
            if (!crossed || options.enabled === false || options.applied === false) return none
            const since = shownAt === null ? null : nowMs - shownAt
            // A clock that went backwards counts as long ago, never as a lock for ever.
            if (since !== null && since >= 0 && since < gapMs) return none
            shownAt = nowMs
            return { show: true, holdMs: options.firstTime ? WARNING_FIRST_MS : WARNING_MS }
        },
    }
}
