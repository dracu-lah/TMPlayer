// What closes leaves the way it came: it stays on screen, taking no input, while the stylesheet's
// transition (or a thrown panel's animation) runs out. Opened again on the way, it turns round from
// where it is (docs/agents/motion.md). The length is the stylesheet's; no timer here.
import { createComputed, createSignal, on, Show, type Accessor, type JSX } from 'solid-js'

/** The moves under `el` that end: spinners and shimmer are left out. */
const running = (el: Element): Promise<unknown>[] =>
    typeof el.getAnimations === 'function'
        ? el.getAnimations({ subtree: true }).filter((a) => a.effect?.getTiming().iterations !== Infinity).map((a) => a.finished)
        : []

export function Leaving<T>(props: { when: T | null | undefined | false; children: (value: Accessor<T>) => JSX.Element }) {
    const [held, setHeld] = createSignal<{ value: T }>()
    const [leaving, setLeaving] = createSignal(false)
    let el: HTMLDivElement | undefined
    let turn = 0
    createComputed(
        on(
            () => props.when,
            (next) => {
                const mine = ++turn
                if (next !== null && next !== undefined && next !== false) {
                    setLeaving(false)
                    setHeld(() => ({ value: next as T }))
                    return
                }
                if (!held()) return
                setLeaving(true)
                queueMicrotask(() => {
                    if (mine !== turn || !el) return
                    // A box with no layout of its own does not have the leaving styles worked out yet: ask the page.
                    void el.ownerDocument.documentElement.offsetWidth
                    void Promise.allSettled(running(el)).then(() => mine === turn && setHeld(undefined))
                })
            },
        ),
    )
    return (
        <Show when={held()}>
            <div ref={el} class="pc-up" classList={{ leaving: leaving() }} inert={leaving()}>
                {props.children(() => held()!.value)}
            </div>
        </Show>
    )
}
