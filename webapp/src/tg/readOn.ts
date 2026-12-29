// The web's half of the apps' EpisodeNeighbours.lookUp: an episode whose next one is not among the
// videos loaded has the chat searched for its show, then read on a few pages.
import type { Rules, Video } from '../rules'

export interface ReadOn {
    /** The videos loaded so far. */
    videos(): Video[]
    /** Telegram's search of the chat for the query, its hits added to the loaded videos. */
    search(query: string): Promise<void>
    /** Reads the next page of the chat; false when there is none. */
    more(): Promise<boolean>
    /** Whether the page that asked is still open. */
    open(): boolean
}

/** Whether the next episode known is the one straight after, so nothing unread can come before it. */
function straight(r: Rules, current: Video, videos: Video[]): boolean {
    const steps = r.steps(current, videos)
    const here = steps.current
    const next = steps.nextLabel
    if (!steps.next) return false
    if (!here || !next || here.episode === 0 || next.episode === 0) return true
    return next.season === here.season && next.episode === here.episode + 1
}

/**
 * The show's name and its two release spellings are searched, then up to `pages` more pages are read,
 * until the next episode is straight after this one. Nothing is asked for a video that is no episode
 * or whose next one is known. The first failure ends it (a flood wait is not asked into again), and
 * what is loaded stands.
 */
export async function readOn(r: Rules, current: Video, from: ReadOn, pages: number): Promise<void> {
    const show = r.steps(current, from.videos()).current?.show
    if (!show) return
    const wanted = () => from.open() && !straight(r, current, from.videos())
    try {
        for (const query of [show, ...r.chatSearchReleaseSpellings(show)]) {
            if (!wanted()) return
            await from.search(query)
        }
        for (let page = 0; page < pages && wanted(); page++) {
            if (!(await from.more())) return
        }
    } catch (e) {
        console.warn('[next episode]', e)
    }
}
