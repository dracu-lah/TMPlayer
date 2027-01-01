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

export interface FillShow {
    /** The videos loaded so far. */
    videos(): Video[]
    /** A pager over Telegram's search of the chat for the query: each call reads the next page, adds its hits to the loaded videos and names them. */
    search(query: string): () => Promise<{ ids: string[]; more: boolean }>
    /** Whether the page that asked is still open. */
    open(): boolean
}

/**
 * For a show's page, the web's smaller SeriesFill: the chat is searched for the show's name to the end, and by its
 * release spellings only when that found nothing new and not even this video ("Quiet.Hills" is one word to Telegram),
 * so a single video costs one search. `pages` bounds all of it. Nothing is asked for a video that is no episode; the
 * first failure ends it (a flood wait is not asked into again). `complete` when it was read as far as it goes.
 */
export async function fillShow(r: Rules, current: Video, from: FillShow, pages: number): Promise<{ added: boolean; failed: boolean; complete: boolean }> {
    const show = r.steps(current, from.videos()).current?.show
    const had = from.videos().length
    const result = (failed: boolean) => ({ added: from.videos().length > had, failed, complete: !failed && from.open() })
    if (!show) return result(false)
    const episodes = () => (r.steps(current, from.videos()).series?.seasons ?? []).reduce((n, s) => n + s.episodes.length, 0)
    const known = episodes()
    let left = pages
    // Reads one spelling to its end; whether this video was among what it found.
    const read = async (query: string) => {
        const next = from.search(query)
        let self = false
        while (left > 0 && from.open()) {
            left--
            const page = await next()
            self ||= page.ids.includes(current.id)
            if (!page.more) break
        }
        return self
    }
    try {
        if (!(await read(show))) {
            for (const spelling of r.chatSearchReleaseSpellings(show)) {
                if (episodes() > known) break
                await read(spelling)
            }
        }
    } catch (e) {
        console.warn('[show episodes]', e)
        return result(true)
    }
    return result(false)
}
