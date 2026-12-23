// A dialog that is closing stays on screen while it fades (styles.css): what it shows must stay with it.
import { createComputed, createSignal, onCleanup, type Accessor } from 'solid-js'

/** As long as a closing dialog's fade, --dur-fast. */
export const LEAVE_MS = 100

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
