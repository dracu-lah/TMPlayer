// A dialog that is closing stays on screen while it fades (styles.css): what it shows must stay with it.
import { createComputed, createSignal, onCleanup, type Accessor } from 'solid-js'

/** As long as a closing dialog's fade, --part-out. */
export const LEAVE_MS = 160

/** `value` while it is there; once it is gone, the last one until the fade has ended. A new one takes its place at once. */
export function linger<T>(value: Accessor<T | null | undefined>): Accessor<T | null | undefined> {
    const [held, setHeld] = createSignal<T | null | undefined>(value())
    createComputed(() => {
        const next = value()
        if (next != null) return void setHeld(() => next)
        const timer = setTimeout(() => setHeld(undefined), LEAVE_MS)
        onCleanup(() => clearTimeout(timer))
    })
    return held
}

/**
 * Keeps what is closing on screen while it goes: `mounted` stays for `ms` after `open` is false, `leaving` says it is on its
 * way out (inert, and the CSS fades it). Opened again meanwhile it is the same element, which turns round from where it is.
 */
export function presence(open: Accessor<boolean>, ms: () => number) {
    const [mounted, setMounted] = createSignal(open())
    createComputed(() => {
        if (open()) return void setMounted(true)
        const timer = setTimeout(() => setMounted(false), ms())
        onCleanup(() => clearTimeout(timer))
    })
    return { mounted, leaving: () => mounted() && !open() }
}
