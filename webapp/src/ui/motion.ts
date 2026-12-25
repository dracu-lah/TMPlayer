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

/** "Animations and effects" at Subtle: what moves by itself or grows stays put; short fades remain (styles.css). */
export const subtleMotion = () => typeof document !== 'undefined' && document.documentElement.dataset.motion === 'subtle'

/** `behavior` for a scroll the page starts itself: it glides, or jumps where motion is reduced. */
export const scrollBehavior = (): ScrollBehavior => (reducedMotion() || subtleMotion() ? 'auto' : 'smooth')

/** A role's length from the CSS ("small-in", "deeper-in"): the television, Subtle and Off set their own under the same name. */
export function roleMs(name: string): number {
    if (typeof document === 'undefined') return 0
    return parseFloat(getComputedStyle(document.documentElement).getPropertyValue(`--${name}`)) || 0
}

/** The system's one curve. */
export const settle = (): string => getComputedStyle(document.documentElement).getPropertyValue('--settle').trim() || 'linear'

/**
 * A part that just changed (a page, a swapped icon) arrives: it fades in and travels from `from`. Subtle fades only, Off and
 * reduced motion do nothing. Nothing is left on the element afterwards, and it never delays a press.
 */
export function arrive(el: Element, from: Keyframe, role: string) {
    if (reducedMotion() || typeof el.animate !== 'function') return
    el.animate([subtleMotion() ? { opacity: 0 } : { opacity: 0, ...from }, { opacity: 1, translate: '0 0', scale: '1' }], { duration: roleMs(role), easing: settle() })
}

/** One light shake for a wrong PIN, code or password. Nothing at Subtle, Off or under reduced motion. */
export function shake(el: Element) {
    if (reducedMotion() || subtleMotion() || typeof el.animate !== 'function') return
    el.animate([{ translate: '0' }, { translate: '-10px' }, { translate: '7px' }, { translate: '-3px' }, { translate: '0' }], { duration: roleMs('deeper-in'), easing: settle() })
}

/** `Motion.Role`'s spring: critically damped, stiffness 911 (a 220 ms settle). */
const OMEGA = Math.sqrt(911)

/**
 * Where a spring that never overshoots stands, `ms` after being let go `from` px short of its place with `velocity` px/s
 * (towards larger values). Exported for its test.
 */
export function springAt(from: number, velocity: number, ms: number): number {
    const s = ms / 1000
    return (from + (velocity + OMEGA * from) * s) * Math.exp(-OMEGA * s)
}

/**
 * After a finger: `el` goes from `from` px to `to` px down the page, starting at the finger's speed. Nothing moves at Off
 * or under reduced motion; there the caller's own style is the last word at once.
 */
export function letGo(el: Element, from: number, to: number, velocity: number): Animation | null {
    if (reducedMotion() || !roleMs('let-go-in') || typeof el.animate !== 'function') return null
    const frames: Keyframe[] = []
    const away = from - to
    let ms = 0
    for (; ms < 600; ms += 16) {
        // A throw past the place stops on it: no bounce.
        let left = springAt(away, velocity, ms)
        if (left * away < 0) left = 0
        frames.push({ transform: `translateY(${(to + left).toFixed(1)}px)` })
        if (ms > 0 && Math.abs(left) < 0.5) break
    }
    frames.push({ transform: `translateY(${to}px)` })
    return el.animate(frames, { duration: ms + 16 })
}

/** A menu in the middle of the window grows out of `owner`, the card or heading it was asked from, and goes back there. */
export function growFrom(menu: HTMLElement, owner: Element | null | undefined) {
    if (!owner?.isConnected) return void (menu.style.transformOrigin = '')
    const r = owner.getBoundingClientRect()
    const within = (v: number, max: number) => Math.round(Math.max(0, Math.min(max, v)))
    // offset*: the menu's own place, before the scale it starts at.
    menu.style.transformOrigin = `${within(r.left + r.width / 2 - menu.offsetLeft, menu.offsetWidth)}px ${within(r.top + r.height / 2 - menu.offsetTop, menu.offsetHeight)}px`
}

/** How long a hero holds one page before the next (Motion.HeroAdvanceMs): the web's carousel and its television. */
export const HERO_ADVANCE_MS = 7_000
