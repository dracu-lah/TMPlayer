// Back and Forward return to the place in a list (UX T1, 30 Dec 2026). The browser puts the place back
// while the page is still one screen high, and the list is drawn a moment later, so the place is kept
// here instead: per history entry (the router stamps its `_depth`), written at each scroll, and put back
// once the page is tall enough again. A push starts at the top and drops the places ahead of it. Not
// written as the page is left: the router draws the next page before it writes history, so the old
// page is gone (and at the top) by then. The next page's own scroll events come after that write.
// Sideways rows (`ul.strip[data-strip]`) are kept the same way. Not on a TV: tv/focus.ts keeps its own.
//
// The rules live here without a page so `node --test` can run them; `installScrollPlace()` at the bottom
// wires them to `history`, `popstate` and the frames.

export const STORE_KEY = 'tmplayer-places'
/** How long a place waits for its page to be tall enough. */
export const WAIT_MS = 4000
/** History entries kept. */
const MAX_PLACES = 60

export interface Place {
    path: string
    y: number
    /** Sideways scroll of each row that was not at its start. */
    rows: Record<string, number>
    /** The first video fully on screen and its distance from the top, so videos added above do not move it. */
    anchor: { href: string; top: number } | null
}

const num = (v: unknown): v is number => typeof v === 'number' && Number.isFinite(v)

/** A stored place, or null: it comes from storage, so it is outside data. */
function placeOf(raw: unknown): Place | null {
    if (!raw || typeof raw !== 'object') return null
    const p = raw as Record<string, unknown>
    if (typeof p.path !== 'string' || !num(p.y)) return null
    const rows: Record<string, number> = {}
    if (p.rows && typeof p.rows === 'object') for (const [k, v] of Object.entries(p.rows)) if (num(v)) rows[k] = v
    const a = p.anchor as Record<string, unknown> | null | undefined
    return { path: p.path, y: p.y, rows, anchor: a && typeof a.href === 'string' && num(a.top) ? { href: a.href, top: a.top } : null }
}

export class Places {
    private places = new Map<number, Place>()

    constructor(stored?: string | null) {
        try {
            for (const [depth, raw] of Object.entries(JSON.parse(stored || '{}') ?? {})) {
                const place = placeOf(raw)
                if (place && num(Number(depth))) this.places.set(Number(depth), place)
            }
        } catch {}
    }

    save(depth: number, place: Place) {
        this.places.delete(depth)
        this.places.set(depth, place)
        while (this.places.size > MAX_PLACES) this.places.delete(this.places.keys().next().value!)
    }

    /** The place of this entry, only while it still shows the same page. */
    get(depth: number, path: string): Place | null {
        const p = this.places.get(depth)
        return p && p.path === path ? p : null
    }

    /** A push: the entries from this depth on are gone. */
    drop(from: number) {
        for (const d of [...this.places.keys()]) if (d >= from) this.places.delete(d)
    }

    text() {
        return JSON.stringify(Object.fromEntries(this.places))
    }
}

/** What a waiting place does this frame: the page reaches far enough (or the time is up), or wait on. */
export const ready = (y: number, pageHeight: number, viewHeight: number, waited: number) => y <= pageHeight - viewHeight + 1 || waited >= WAIT_MS

const depthNow = (): number | null => {
    const d = (window.history.state as { _depth?: unknown } | null)?._depth
    return num(d) ? d : null
}
const pathNow = () => location.pathname + location.search
const onTv = () => document.documentElement.dataset.form === 'tv'
const strips = () => document.querySelectorAll<HTMLElement>('ul.strip[data-strip]')

function here(): Place {
    const rows: Record<string, number> = {}
    for (const s of strips()) if (s.scrollLeft) rows[s.dataset.strip!] = s.scrollLeft
    let anchor: Place['anchor'] = null
    for (const a of document.querySelectorAll('.vgrid a[href]')) {
        const top = a.getBoundingClientRect().top
        if (top < 0 || top >= window.innerHeight) continue
        anchor = { href: a.getAttribute('href')!, top }
        break
    }
    return { path: pathNow(), y: window.scrollY, rows, anchor }
}

/** The router still has the page being left on screen (a page that waits for its data): said by App.tsx. */
let drawing = false
export const routing = (on: boolean) => (drawing = on)

/** A PIN pad stands where the page will be (ChatsGate.tsx): the place waits for it, its keys and taps included. */
let held = false
export const holdPlace = (on: boolean) => (held = on)

/** Browser wiring. Call once, after installModalHistory (a Back that only closes a window never gets here) and before the router. */
export function installScrollPlace() {
    if (typeof window === 'undefined') return
    const h = window.history
    let stored: string | null = null
    try {
        stored = sessionStorage.getItem(STORE_KEY)
    } catch {}
    const places = new Places(stored)
    let at = depthNow()
    let path = pathNow()
    let frame = 0
    /** A place is being put back: what is on screen is not the person's place yet. */
    let waiting = false

    const stop = () => {
        cancelAnimationFrame(frame)
        waiting = false
    }
    const tookOver = () => !held && stop()
    const keep = () => {
        if (at !== null && !waiting && !onTv()) places.save(at, { ...here(), path })
    }
    /** A new entry, or another page on this one: it starts where it stands. */
    const begin = (y: number) => at !== null && !onTv() && places.save(at, { path, y, rows: {}, anchor: null })
    const moved = () => {
        at = depthNow()
        path = pathNow()
        h.scrollRestoration = onTv() ? 'auto' : 'manual'
    }

    const restore = (place: Place) => {
        stop()
        waiting = true
        let start = performance.now()
        const rows = new Map(Object.entries(place.rows))
        let scrolled = false
        let anchorIn = 2
        const step = () => {
            // The wait is counted from when the page is let through.
            if (held) {
                start = performance.now()
                return void (frame = requestAnimationFrame(step))
            }
            const waited = performance.now() - start
            // Nothing is put on the page being left, however tall it is.
            if (drawing && waited < WAIT_MS) return void (frame = requestAnimationFrame(step))
            for (const s of strips()) {
                const x = rows.get(s.dataset.strip!)
                if (x === undefined || (Math.abs(x) > s.scrollWidth - s.clientWidth + 1 && waited < WAIT_MS)) continue
                s.scrollTo({ left: x, behavior: 'instant' })
                rows.delete(s.dataset.strip!)
            }
            if (!scrolled && ready(place.y, document.documentElement.scrollHeight, window.innerHeight, waited)) {
                window.scrollTo({ top: place.y, behavior: 'instant' })
                scrolled = true
            } else if (scrolled && anchorIn > 0 && --anchorIn === 0 && place.anchor) {
                // The list changed while away (new videos on top, another width): the same video goes back where it was.
                const a = document.querySelector(`.vgrid a[href="${CSS.escape(place.anchor.href)}"]`)
                const off = a ? a.getBoundingClientRect().top - place.anchor.top : 0
                if (Math.abs(off) > 2) window.scrollBy({ top: off, behavior: 'instant' })
            }
            if (waited < WAIT_MS && (!scrolled || anchorIn > 0 || rows.size)) frame = requestAnimationFrame(step)
            else waiting = false
        }
        // A frame on: the page being left is still drawn now, and may well be tall enough.
        frame = requestAnimationFrame(step)
    }

    const push = h.pushState
    const replace = h.replaceState
    h.pushState = function (state: unknown, title: string, url?: string | URL | null) {
        stop()
        push.call(h, state, title, url)
        moved()
        if (at !== null) places.drop(at)
        begin(0)
    }
    h.replaceState = function (state: unknown, title: string, url?: string | URL | null) {
        replace.call(h, state, title, url)
        const other = pathNow() !== path
        if (other) stop()
        moved()
        if (other) begin(window.scrollY)
    }
    window.addEventListener('popstate', () => {
        stop()
        moved()
        const place = !onTv() && at !== null ? places.get(at, path) : null
        if (place) restore(place)
    })
    // The page's scroll and, caught on the way down, a row's.
    window.addEventListener('scroll', keep, { capture: true, passive: true })
    // The person took over: the wait ends where they are.
    for (const type of ['wheel', 'touchstart', 'pointerdown', 'keydown'] as const) window.addEventListener(type, tookOver, { capture: true, passive: true })
    window.addEventListener('pagehide', () => {
        try {
            sessionStorage.setItem(STORE_KEY, places.text())
        } catch {}
    })
    h.scrollRestoration = onTv() ? 'auto' : 'manual'
    // A reload, or the browser coming back to the site, lands on an entry that has a place.
    const [nav] = performance.getEntriesByType('navigation') as PerformanceNavigationTiming[]
    const place = nav && nav.type !== 'navigate' && !onTv() && at !== null ? places.get(at, path) : null
    if (place) restore(place)
}
