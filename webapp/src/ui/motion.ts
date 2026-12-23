// One answer to "may this move?", read where it is used so a change in the system setting counts at once.

/** What html[data-motion] says: on is Off in Settings, auto follows the system (html[data-motion], store.ts). */
export type MotionChoice = 'auto' | 'on' | 'off'

/** What the system and the viewer's choice say together. `system` is the browser's `prefers-reduced-motion: reduce`. */
export const motionReduced = (choice: MotionChoice | string | undefined, system: boolean): boolean => (choice === 'on' ? true : choice === 'off' ? false : system)

/** True where the viewer asked for less motion: in Settings, or of their system. */
export const reducedMotion = () => {
    const choice = typeof document === 'undefined' ? undefined : document.documentElement.dataset.motion
    const system = typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches
    return motionReduced(choice === 'reduce' ? 'on' : choice === 'full' ? 'off' : 'auto', system)
}

/** `behavior` for a scroll the page starts itself: it glides, or jumps where motion is reduced. */
export const scrollBehavior = (): ScrollBehavior => (reducedMotion() ? 'auto' : 'smooth')

/**
 * A part that just changed (a page, a swapped icon) arrives: it fades in and travels from `from`. Off and
 * reduced motion do nothing. Nothing is left on the element afterwards, and it never delays a press.
 */
export function arrive(el: Element, from: Keyframe, ms: number) {
    if (reducedMotion() || typeof el.animate !== 'function') return
    el.animate([{ opacity: 0, ...from }, { opacity: 1, translate: '0 0', scale: '1' }], { duration: ms, easing: 'cubic-bezier(0, 0, 0, 1)' })
}

/** How long a hero holds one page before the next (Motion.HeroAdvanceMs): the web's carousel and its television. */
export const HERO_ADVANCE_MS = 7_000
