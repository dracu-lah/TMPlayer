import { createEffect, onCleanup } from 'solid-js'
import { factsLine } from './dot'
import { shorterFacts } from './shorterFacts'

const fits = new WeakMap<Element, () => void>()
let sizes: ResizeObserver | null = null

/**
 * Writes a card's line of facts into `el`, dropping whole facts (`leastFirst`) while it does not fit,
 * and again when the card changes size. Call it from the element's ref.
 */
export function fitFacts(el: HTMLElement, line: () => string, leastFirst: () => string[]) {
    const fit = () => {
        el.textContent = factsLine(line())
        for (const shorter of shorterFacts(line(), leastFirst())) {
            if (el.scrollWidth <= el.clientWidth) return
            el.textContent = factsLine(shorter)
        }
    }
    createEffect(fit)
    if (typeof ResizeObserver === 'undefined') return
    sizes ??= new ResizeObserver((entries) => entries.forEach((e) => fits.get(e.target)?.()))
    fits.set(el, fit)
    sizes.observe(el)
    onCleanup(() => sizes!.unobserve(el))
}
