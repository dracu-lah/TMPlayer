// A page that opens fades in with a small slide (docs/agents/motion.md). Never on first paint: App.tsx asks on a change of route.
import { arrive, reducedMotion } from './motion'

/** What is pinned to the window: a translated parent would drag it along, so the slide goes around these. */
const PINNED = '.nav, .select-bar, .pull-indicator'

/** The largest parts of `page` that hold nothing pinned. */
function parts(page: Element): Element[] {
    return [...page.children].flatMap((el) => (el.matches(PINNED) ? [] : el.querySelector(PINNED) ? parts(el) : [el]))
}

export function enterPage() {
    const page = document.querySelector('main.page')
    if (!page || reducedMotion()) return
    for (const el of parts(page)) arrive(el, { translate: '0 8px' }, 200)
}
