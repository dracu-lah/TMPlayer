// The start's loader on the web (SL-1): the twin of the apps' StartFill.kt. index.html paints the
// logo's card and takes its slider to SPLASH_TO in SPLASH_MS; real steps take it on, and finish()
// fills it while the ground fades. startLoader.test.ts holds these numbers to the Kotlin file.

import { settle } from './motion.ts'

export const SPLASH_TO = 0.15
export const SPLASH_MS = 700
export const FILL_MS = 160
export const FADE_FROM = 120
export const FADE_MS = 160

/** The knob's travel from one end of the slider to the other, in the mark's own units. */
const TRAVEL = 768
const FLOORS = { script: 0.3, language: 0.45, session: 0.6 } as const
const STEP_MS = 300

let shown = SPLASH_TO
let over = false

const boot = () => (typeof document === 'undefined' ? null : document.getElementById('boot'))

const still = () => {
    const choice = document.documentElement.dataset.motion
    return choice === 'reduce' || (choice !== 'full' && matchMedia('(prefers-reduced-motion: reduce)').matches)
}

/** Moves the slider to `to`, from wherever it now is on screen. */
function slide(root: HTMLElement, to: number, ms: number) {
    const parts: [string, (v: number) => string][] = [
        ['.boot-knob', (v) => `translateX(${v * TRAVEL}px)`],
        ['.boot-line', (v) => `scaleX(${v})`],
    ]
    for (const [name, at] of parts) {
        const el = root.querySelector<SVGElement>(name)
        try {
            el?.animate?.([{ transform: getComputedStyle(el).transform }, { transform: at(to) }], { duration: ms, easing: settle(), fill: 'forwards' })
        } catch {
            // An engine that refuses the frames or the curve: the slider stays, the start goes on.
        }
    }
}

/** Where the last start got to, kept past the tab so that one which killed the page (#80) says where it stopped. */
const STEP_KEY = 'tmplayer-start'

/** Writes this start's step; on its first, says in the log where the one before it stopped, if it never finished. Fixed words only. */
function mark(name: keyof typeof FLOORS | 'done') {
    // index.html's late words name it.
    if (typeof window !== 'undefined') window.tmStep = name
    try {
        if (name === 'script') {
            const last = localStorage.getItem(STEP_KEY)
            if (last && Object.prototype.hasOwnProperty.call(FLOORS, last)) console.warn(`[start] the last start never finished: it stopped after "${last}"`)
        }
        localStorage.setItem(STEP_KEY, name)
    } catch {
        // No storage (private mode): nothing to say next time.
    }
}

/** A real step of the start is done. Never backwards. */
export function step(name: keyof typeof FLOORS) {
    // A slow language or session can come in after the page is up: that start did finish.
    if (!over) mark(name)
    const root = boot()
    const to = FLOORS[name]
    if (over || !root || to <= shown || still()) return
    shown = to
    slide(root, to, STEP_MS)
}

/** Something is there to see: fill, fade, and take the loader out of the page. Once. */
export function finish() {
    const root = boot()
    if (over || !root) return
    over = true
    mark('done')
    // The page is up under the loader, so the loader goes whatever the engine makes of the fade: one that
    // throws on it, or never says it finished, would leave the logo over a working page for good.
    const gone = () => root.remove()
    setTimeout(gone, FADE_FROM + FADE_MS + 300)
    if (!root.animate) return gone()
    try {
        if (!still()) slide(root, 1, FILL_MS)
        root.animate([{ opacity: 1 }, { opacity: 0 }], { delay: FADE_FROM, duration: FADE_MS, easing: settle(), fill: 'forwards' }).onfinish = gone
    } catch {
        gone()
    }
}
