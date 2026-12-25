// A page that opens (docs/agents/motion.md). Deeper: a video's page grows out of the card that was pressed. Beside: from
// tab to tab it slides 24 px in reading order. Anything else fades. Never on first paint: App.tsx asks on a change of route.
import { onGlobal } from './globalInput'
import { arrive, reducedMotion, roleMs, settle, subtleMotion } from './motion'

/** What is pinned to the window: a translated or clipped parent would take it along, so the move goes around these. */
const PINNED = '.nav, .select-bar, .pull-indicator'

/** The bar's places, in reading order. */
const TABS = ['/', '/chats', '/search', '/history']

/** The largest parts of `page` that hold nothing pinned. */
function parts(page: Element): Element[] {
    return [...page.children].flatMap((el) => (el.matches(PINNED) ? [] : el.querySelector(PINNED) ? parts(el) : [el]))
}

/** The card last pressed: its window bounds, read on the press down. */
let origin: { el: Element; rect: DOMRect; radius: string; at: number } | null = null

function remember(e: Event) {
    if (e instanceof KeyboardEvent && e.key !== 'Enter') return
    const card = e.target instanceof Element ? e.target.closest('a.card, a.wide-card') : null
    const art = card?.querySelector('.card-art, .continue-art, .wide-card-art') ?? card
    origin = card && art ? { el: card, rect: art.getBoundingClientRect(), radius: getComputedStyle(art).borderRadius || '12px', at: performance.now() } : null
}

if (typeof document !== 'undefined') {
    onGlobal(document, 'pointerdown', remember, { capture: true, passive: true })
    onGlobal(document, 'keydown', remember, { capture: true, passive: true })
}

/** How long after the press a change of page still counts as that card's. */
const FRESH_MS = 1000

export function enterPage(from: string, to: string) {
    const page = document.querySelector('main.page')
    if (!page || reducedMotion()) return
    const card = origin && performance.now() - origin.at < FRESH_MS && to.startsWith('/video/') ? origin : null
    // The address changes before the new page is drawn: wait, for as long as the press is fresh, until the pressed card is gone.
    if (card && (page.contains(card.el) || !parts(page).length)) return void requestAnimationFrame(() => enterPage(from, to))
    origin = null
    const still = subtleMotion() || document.documentElement.dataset.form === 'tv'
    if (card && !still) {
        // The page itself where it may be: what it draws a moment later (a skeleton giving way) is inside the window too.
        for (const el of page.querySelector(PINNED) ? parts(page) : [page]) {
            const box = el.getBoundingClientRect()
            const { rect } = card
            const window_ = `inset(${rect.top - box.top}px ${box.right - rect.right}px ${box.bottom - rect.bottom}px ${rect.left - box.left}px round ${card.radius})`
            el.animate?.([{ clipPath: window_, opacity: 0 }, { opacity: 1, offset: 0.35 }, { clipPath: 'inset(0px 0px 0px 0px round 0px)', opacity: 1 }], { duration: roleMs('deeper-in'), easing: settle() })
        }
        return
    }
    const a = TABS.indexOf(from)
    const b = TABS.indexOf(to)
    const beside = a >= 0 && b >= 0 && !still
    const way = beside ? Math.sign(b - a) * (document.documentElement.dir === 'rtl' ? -1 : 1) : 0
    for (const el of parts(page)) arrive(el, way ? { translate: `${way * 24}px 0` } : {}, beside ? 'beside-in' : 'fade-large-in')
}
