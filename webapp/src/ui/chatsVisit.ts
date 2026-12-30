// The Chats page's folder and its video kind last one visit: after the tab was hidden for more than two minutes
// (the search's own rule) the page is on All chats and All again, as the apps' is. An address opened directly
// (`?folder=`) still opens that folder. Back to an entry from before the absence does not: each folder entry is
// stamped with the count of absences it was seen at.
import { createSignal } from 'solid-js'
import { keepsSearch } from './searchLifetime.ts'

const [expiries, setExpiries] = createSignal(0)
export { expiries }

let hiddenAt: number | null = null

/** The page was hidden or shown at `now`. */
export function seen(hidden: boolean, now: number) {
    if (hidden) {
        hiddenAt ??= now
        return
    }
    const was = hiddenAt
    hiddenAt = null
    if (!keepsSearch(was, now)) setExpiries((n) => n + 1)
}

/** Whether a history entry stamped with `stamp` was last seen before an absence. One never stamped is a new visit. */
export const staleEntry = (stamp: unknown, now: number = expiries()) => typeof stamp === 'number' && stamp < now

if (typeof document !== 'undefined') document.addEventListener('visibilitychange', () => seen(document.visibilityState === 'hidden', Date.now()))
