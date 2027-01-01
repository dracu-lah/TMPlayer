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

/** One show's searches for the session: what is left to ask, so a read cut short goes on where it stopped. */
export interface ShowFill {
    /** Pagers with more to read, the next to ask first: each call reads one page, adds its hits to the loaded videos and says whether there is more. */
    pagers: (() => Promise<boolean>)[]
    /** Pages that may still be read, all spellings together. */
    left: number
    /** The run in hand, which a later one waits for. */
    busy?: Promise<unknown>
}

/**
 * The show's name as typed and by its release spellings, always all of them: a chat may name one show both ways, and
 * "Quiet.Hills" is one word to Telegram. `search` makes the pager of one query.
 */
export function showFill(r: Rules, show: string, search: (query: string) => () => Promise<boolean>, pages: number): ShowFill {
    return { pagers: [...new Set([show, ...r.chatSearchReleaseSpellings(show)])].map(search), left: pages }
}

export interface FillShow {
    /** The videos loaded so far. */
    videos(): Video[]
    /** Whether the page that asked is still open. */
    open(): boolean
}

/**
 * For a show's page, the web's smaller SeriesFill: reads `fill` a page of each spelling in turn, to the end or its page
 * limit. The first failure ends it (a flood wait is not asked into again); that page is asked again on the next run.
 * `added` counts from the call, so what an earlier run still brings in is news too.
 */
export function fillShow(from: FillShow, fill: ShowFill): Promise<{ added: boolean; failed: boolean }> {
    const had = from.videos().length
    const run = (fill.busy ?? Promise.resolve()).then(async () => {
        let failed = false
        while (fill.left > 0 && fill.pagers.length && from.open()) {
            const next = fill.pagers.shift()!
            try {
                const more = await next()
                fill.left--
                if (more) fill.pagers.push(next)
            } catch (e) {
                console.warn('[show episodes]', e)
                fill.pagers.unshift(next)
                failed = true
                break
            }
        }
        return { added: from.videos().length > had, failed }
    })
    fill.busy = run
    return run
}
