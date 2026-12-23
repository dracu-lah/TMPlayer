// A panel or sheet can be pushed away with a finger (IX-1): it follows one to one, gives way less and
// less the wrong way, and on letting go keeps the finger's speed. Where the throw is heading decides.
// Its Close button, Back and a tap outside do the same, so nothing needs the gesture.

/** Finger travel before the drag is taken, so a tap and a list's scroll are left alone. */
const SLOP = 10

/** How much further a throw at `velocity` px/s would carry (the scroll's own deceleration, 0.998). */
export const projected = (velocity: number): number => velocity * 0.499

/** Past the edge it gives way less and less. */
export const rubber = (over: number, size: number): number => (over * size * 0.55) / (size + 0.55 * over)

/** Whether a panel `size` px long, `offset` px out and moving at `velocity` px/s is being sent away. */
export const goesAway = (offset: number, velocity: number, size: number): boolean => offset + projected(velocity) > size / 2

/** The critically damped spring from `from` to `to` at `velocity` px/s, arriving in `ms`, sampled. */
export function spring(from: number, to: number, velocity: number, ms: number, steps = 24): number[] {
    const w = 6640 / ms
    const d = from - to
    return Array.from({ length: steps + 1 }, (_, i) => {
        if (i === steps) return to
        const t = ((i / steps) * ms) / 1000
        // Never past the resting edge: no bounce, after a throw either.
        return Math.max(0, to + (d + (velocity + w * d) * t) * Math.exp(-w * t))
    })
}

export interface SwipeAway {
    /** The way it leaves, read as a finger lands: along x or y, and which sign is out. Null: not this time. */
    way: (e: PointerEvent) => { axis: 'x' | 'y'; sign: 1 | -1 } | null
    onAway: () => void
}

export function swipeAway(el: HTMLElement, s: SwipeAway) {
    type Drag = { id: number; x: number; y: number; axis: 'x' | 'y'; sign: 1 | -1; size: number; from: number; taken: boolean; trail: { at: number; p: number }[] }
    let drag: Drag | null = null
    let glide: Animation | undefined
    let swallow = false
    const place = (axis: 'x' | 'y', v: number) => (axis === 'x' ? `${v}px 0px` : `0px ${v}px`)
    const shown = (axis: 'x' | 'y', sign: number) => {
        const [x, y = '0'] = getComputedStyle(el).translate.split(' ')
        const v = parseFloat((axis === 'x' ? x : y) ?? '0')
        return Number.isFinite(v) ? v * sign : 0
    }
    const length = (name: string) => parseFloat(getComputedStyle(el).getPropertyValue(name)) || 0
    const offset = (d: Drag, e: PointerEvent) => {
        const raw = d.from + ((d.axis === 'x' ? e.clientX - d.x : e.clientY - d.y) * d.sign)
        return raw >= 0 ? raw : -rubber(-raw, d.size)
    }
    const release = (e: PointerEvent, cancelled: boolean) => {
        const d = drag
        if (!d || e.pointerId !== d.id) return
        drag = null
        if (!d.taken) return
        const at = offset(d, e)
        const first = d.trail[0]!
        const velocity = e.timeStamp > first.at ? ((at - first.p) / (e.timeStamp - first.at)) * 1000 : 0
        const away = !cancelled && goesAway(at, velocity, d.size)
        // The state changes now; the move only catches up.
        if (away) s.onAway()
        const ms = length(away ? '--let-go-out' : '--let-go-in')
        el.style.transition = ''
        el.style.translate = ''
        if (ms > 0 && typeof el.animate === 'function') {
            glide = el.animate(
                spring(at, away ? d.size : 0, velocity, ms).map((v) => ({ translate: place(d.axis, v * d.sign) })),
                { duration: ms, easing: 'linear' },
            )
        }
    }
    el.addEventListener('pointerdown', (e) => {
        swallow = false
        if (e.pointerType !== 'touch' || drag) return
        const way = s.way(e)
        if (!way) return
        const size = way.axis === 'x' ? el.offsetWidth : el.offsetHeight
        drag = { id: e.pointerId, x: e.clientX, y: e.clientY, ...way, size, from: 0, taken: false, trail: [] }
    })
    el.addEventListener('pointermove', (e) => {
        const d = drag
        if (!d || e.pointerId !== d.id) return
        if (!d.taken) {
            const along = Math.abs(d.axis === 'x' ? e.clientX - d.x : e.clientY - d.y)
            const across = Math.abs(d.axis === 'x' ? e.clientY - d.y : e.clientX - d.x)
            if (Math.max(along, across) < SLOP) return
            if (across > along) return void (drag = null)
            d.taken = true
            // Caught on its way back: it goes on from where it is.
            d.from = shown(d.axis, d.sign)
            glide?.cancel()
            d.x = e.clientX
            d.y = e.clientY
            try {
                el.setPointerCapture(e.pointerId)
            } catch {}
            el.style.transition = 'none'
        }
        const at = offset(d, e)
        d.trail.push({ at: e.timeStamp, p: at })
        while (d.trail.length > 1 && e.timeStamp - d.trail[0]!.at > 100) d.trail.shift()
        el.style.translate = place(d.axis, at * d.sign)
    })
    el.addEventListener('pointerup', (e) => {
        swallow = !!drag?.taken
        release(e, false)
    })
    el.addEventListener('pointercancel', (e) => release(e, true))
    // The finger that dragged does not also press what it lifted on.
    el.addEventListener('click', (e) => swallow && (e.stopPropagation(), e.preventDefault(), (swallow = false)), true)
}
