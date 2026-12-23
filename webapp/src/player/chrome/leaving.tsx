// What closes leaves the way it came: it stays on screen, taking no input, while the stylesheet's
// transition (or a thrown panel's animation) runs out. Opened again on the way, it turns round from
// where it is (docs/agents/motion.md). The length is the stylesheet's.
import { createComputed, createSignal, on, Show, type Accessor, type JSX } from 'solid-js'

/** How long past its own end a move is waited for, where the page draws no frames. */
const LATE_MS = 200

/** The moves under `el` still on their way to an end: spinners, shimmer and paused ones are left out. */
const running = (el: Element): Animation[] =>
    typeof el.getAnimations === 'function'
        ? el.getAnimations({ subtree: true }).filter((a) => a.playState === 'running' && a.effect?.getTiming().iterations !== Infinity)
        : []

/** Resolves once nothing under `el` is moving: a move cancelled for another is waited for again, and a hidden tab's, which never finishes, is not waited for past its length. */
async function moved(el: Element, wanted: () => boolean) {
    for (let late = false; !late && wanted(); ) {
        const moves = running(el)
        if (!moves.length) return
        const left = Math.max(...moves.map((a) => Number(a.effect!.getComputedTiming().endTime) - Number(a.currentTime ?? 0)))
        let timer: ReturnType<typeof setTimeout> | undefined
        late = await Promise.race([
            Promise.allSettled(moves.map((a) => a.finished)).then(() => false),
            new Promise<boolean>((done) => (timer = setTimeout(done, left + LATE_MS, true))),
        ])
        clearTimeout(timer)
    }
}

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
                    void moved(el, () => mine === turn).then(() => mine === turn && setHeld(undefined))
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
