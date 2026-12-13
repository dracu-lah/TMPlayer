// State machine behind TitleLogo.tsx: holds the logo's box height while a logo is shown or may
// still arrive, swaps the skeleton for NameMark after CEILING_MS even while lookup is pending,
// resets the timer per slide title when reused across slides, and swaps in a late logo without
// changing the slot's reserved class. Pure, timers and loader injected for node:test.

/** How long the name's place is held for a logo still on its way: the apps' LOGO_WAIT_MS. */
export const CEILING_MS = 2_500

export interface LogoTimers {
    set(fn: () => void, ms: number): unknown
    clear(handle: unknown): void
}

export interface LogoSlotView {
    /** Decoded logo URL when ready, else null. */
    readonly src: string | null
    /** True while `.title-logo-skeleton` should stand in for the name. */
    readonly waiting: boolean
    /** True while `.title-logo-slot` should reserve `--logo-h` so a late logo does not jump layout. */
    readonly slot: boolean
}

const realTimers: LogoTimers = {
    set: (fn, ms) => setTimeout(fn, ms),
    clear: (h) => clearTimeout(h as ReturnType<typeof setTimeout>),
}

export function createLogoSlot<E extends { readonly logo?: string | null }>(
    onChange: (view: LogoSlotView) => void,
    load: (extras: E) => Promise<string | null>,
    timers: LogoTimers = realTimers,
) {
    let currentName: string | null = null
    let currentPath: string | null = null
    let pending = false
    let src: string | null = null
    let settled = true
    let late = false
    let timer: unknown = undefined
    let run = 0

    const clearTimer = () => {
        if (timer !== undefined) {
            timers.clear(timer)
            timer = undefined
        }
    }

    const view = (): LogoSlotView => {
        const mayArrive = !src && (pending || !settled)
        return {
            src,
            waiting: mayArrive && !late,
            slot: !!src || mayArrive,
        }
    }

    const emit = () => onChange(view())

    return {
        update(next: { name: string; pending: boolean; extras: E | null | undefined }) {
            const path = next.extras?.logo ?? null
            const nameChanged = next.name !== currentName
            const pathChanged = path !== currentPath
            pending = next.pending
            if (nameChanged) {
                currentName = next.name
                late = false
                clearTimer()
                timer = timers.set(() => {
                    timer = undefined
                    late = true
                    emit()
                }, CEILING_MS)
            }
            if (nameChanged || pathChanged) {
                currentPath = path
                const mine = ++run
                src = null
                const extras = next.extras
                settled = !path || !extras
                if (path && extras) {
                    load(extras).then(
                        (u) => {
                            if (mine !== run) return
                            src = u
                            settled = !u
                            emit()
                        },
                        () => {
                            if (mine !== run) return
                            settled = true
                            emit()
                        },
                    )
                }
            }
            emit()
        },
        fail() {
            run++
            src = null
            settled = true
            emit()
        },
        dispose() {
            run++
            clearTimer()
        },
        view,
    }
}
