import type { SponsoredItem } from '../tg/types'

/**
 * Telegram's spacing for sponsored messages (the apps' placeSponsored): at least `between` cards
 * before each, each message once; zero means one after all of them. A message due mid row waits for
 * the row's end (`cols` cards across), as it takes a row of its own and would leave a hole.
 */
export function placeSponsored<T>(cards: T[], ads: SponsoredItem[], between: number, cols = 1): (T | SponsoredItem)[] {
    if (!ads.length) return cards
    if (between <= 0) return [...cards, ads[0]]
    const out: (T | SponsoredItem)[] = []
    let next = 0
    let since = 0
    cards.forEach((card, i) => {
        out.push(card)
        since++
        // Every message before this one stood at a row's end, so rows count from the first card.
        if (since >= between && next < ads.length && ((i + 1) % cols === 0 || i === cards.length - 1)) {
            out.push(ads[next++])
            since = 0
        }
    })
    return out
}
