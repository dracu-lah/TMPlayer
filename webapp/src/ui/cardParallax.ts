// The picture inside a Continue watching card glides while the card scrolls (sideways in its row, up
// and down with the page), the card's frame still: the same figures as the apps' ParallaxArt. The
// picture is enlarged by 1 + `--parallax` x 0.3 (1.12) so it can slide without showing an edge.
import { onCleanup } from 'solid-js'
import { subtleMotion, reducedMotion } from './motion'
import { parallaxShift, parallaxTravel } from './cardParallaxMath'

const arts = new Set<HTMLElement>()
let frame = 0
let listening = false

/** The picture's enlargement: 1 + `--parallax` (Motion.Parallax) x 0.3, set on the art as `--ps`. */
const scale = () => 1 + (parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--parallax')) || 0.4) * 0.3

function update() {
    frame = 0
    const still = reducedMotion() || subtleMotion()
    const k = still ? 1 : scale()
    for (const art of arts) {
        if (still) {
            art.style.removeProperty('--px')
            art.style.removeProperty('--py')
            art.style.removeProperty('--ps')
            continue
        }
        const r = art.getBoundingClientRect()
        if (r.bottom < 0 || r.top > innerHeight || r.right < 0 || r.left > innerWidth) continue
        art.style.setProperty('--ps', String(k))
        art.style.setProperty('--px', `${parallaxShift(parallaxTravel(r.left + r.width / 2, innerWidth), r.width, k).toFixed(1)}px`)
        art.style.setProperty('--py', `${parallaxShift(parallaxTravel(r.top + r.height / 2, innerHeight), r.height, k).toFixed(1)}px`)
    }
}

function schedule() {
    if (!frame) frame = requestAnimationFrame(update)
}

/** Tracks one card's art frame (`.continue-art`) for as long as the calling component lives. */
export function trackCardParallax(art: HTMLElement) {
    arts.add(art)
    if (!listening) {
        listening = true
        // Capture: a row scrolls inside its own element, which does not bubble a scroll event.
        addEventListener('scroll', schedule, { capture: true, passive: true })
        addEventListener('resize', schedule, { passive: true })
        // Reduce motion turned on or off while the page is open.
        matchMedia('(prefers-reduced-motion: reduce)').addEventListener('change', schedule)
    }
    schedule()
    onCleanup(() => arts.delete(art))
}
