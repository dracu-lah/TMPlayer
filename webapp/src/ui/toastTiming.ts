// How long a toast stays (HX117): the same rule as the apps' ToastTiming.kt, so no toast waits to
// be clicked. 4 s for a plain line, 4 s plus 70 ms for each character past 40 when it is long, 8 s
// at least with an action (Undo), 10 s for an error with an action (Retry), 10 s the most; a TV is
// read from the sofa: 1.5 times as long, 12 s the most.
export const TOAST_BASE_MS = 4000
export const TOAST_WITH_ACTION_MS = 8000
export const TOAST_ERROR_ACTION_MS = 10000
export const TOAST_CAP_MS = 10000
export const TOAST_REMOTE_CAP_MS = 12000
const FREE_CHARS = 40
const PER_CHAR_MS = 70

export function toastDurationMs(text: string, hasAction: boolean, kind: string = 'info', remote = false): number {
    const length = TOAST_BASE_MS + Math.max(0, (text?.length ?? 0) - FREE_CHARS) * PER_CHAR_MS
    const ms = Math.min(
        TOAST_CAP_MS,
        hasAction && kind === 'error' ? TOAST_ERROR_ACTION_MS : hasAction ? Math.max(TOAST_WITH_ACTION_MS, length) : length,
    )
    return remote ? Math.min(TOAST_REMOTE_CAP_MS, Math.floor((ms * 3) / 2)) : ms
}
