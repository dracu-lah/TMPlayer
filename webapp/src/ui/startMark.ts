// Where this start and the last unfinished one got to, kept past the tab so that a start which killed
// the page (#80) says where it stopped: public/check.html shows the words. Fixed words only, never
// anything of the person's. main.tsx imports this first, so it runs before the app's modules do.
// Every read and write is guarded: with storage blocked the start is as without it.

/** The start's steps in order. A word means all before it that happen at all have happened. */
export const MARKS = ['load', 'script', 'language', 'shown', 'drawn', 'routed', 'painted', 'session', 'connected', 'done'] as const
export type Mark = (typeof MARKS)[number]
/** The TV layout's own parts, kept beside: its chunk loads whenever it loads, so they have no place in the order above. */
export const TV_MARKS = ['code', 'bar', 'keys', 'focus'] as const

const KEY = 'tmplayer-start'
const LAST_KEY = 'tmplayer-start-last'
const TV_KEY = 'tmplayer-start-tv'
const TV_LAST_KEY = 'tmplayer-start-tv-last'
/** How long after the loader left a visible page counts as started. No connection is waited for. */
export const DONE_MS = 10_000

const DRAWN = MARKS.indexOf('drawn')
const PAINTED = MARKS.indexOf('painted')
let at = -1
/** `session` or `connected` reached before the page was painted: written once it is. */
let held = -1
/** The route was chosen before the first frame: written once that is drawn. */
let routed = false
/** Where the start before this one stopped, when it never finished. */
let died: string | null = null

/** Writes this start's step. Never backwards. */
export function mark(name: Mark) {
    const to = MARKS.indexOf(name)
    if (at < PAINTED && (name === 'session' || name === 'connected')) {
        held = Math.max(held, to)
        return
    }
    if (at < DRAWN && name === 'routed') {
        routed = true
        return
    }
    if (to <= at) return
    at = to
    // index.html's late words name it.
    if (typeof window !== 'undefined') window.tmStep = name
    if (name === 'script' && died) console.warn(`[start] the last start never finished: it stopped after "${died}"`)
    try {
        localStorage.setItem(KEY, name)
    } catch {
        // No storage (private mode): nothing to say next time.
    }
    if (name === 'drawn' && routed) mark('routed')
    if (name !== 'painted') return
    if (held > at) mark(MARKS[held])
    setTimeout(settled, DONE_MS)
}

function settled() {
    if (document.visibilityState !== 'hidden') return mark('done')
    document.addEventListener('visibilitychange', settled, { once: true })
}

/** A part of the TV layout is up. */
export function tvMark(name: (typeof TV_MARKS)[number]) {
    try {
        const kept = localStorage.getItem(TV_KEY)
        const words = kept ? kept.split(' ') : []
        if (words.indexOf(name) < 0) localStorage.setItem(TV_KEY, words.concat(name).join(' '))
    } catch {}
}

/** Keeps what an unfinished start left, then marks this one. A word this build does not know counts as finished. */
export function begin() {
    try {
        const was = localStorage.getItem(KEY)
        if (was && was !== 'done' && (MARKS as readonly string[]).indexOf(was) >= 0) {
            died = was
            localStorage.setItem(LAST_KEY, was)
            localStorage.setItem(TV_LAST_KEY, localStorage.getItem(TV_KEY) ?? '')
        }
        localStorage.removeItem(TV_KEY)
    } catch {}
    mark('load')
}

// A browser index.html found too old starts nothing more.
if (typeof document !== 'undefined' && !document.documentElement?.dataset.old) begin()
