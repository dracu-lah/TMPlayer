import type { Tile, VideoItem } from '../tg/types'

/**
 * The rows of the screen after the last video (HX107), chosen as the apps' EndScreenRows does
 * (core pureMain), over cards the page already holds: the chat's other cards from the watch page
 * (`WatchInfo.more`) and Home's Recently added row as last drawn. Nothing is asked of Telegram.
 * The web has no per-episode watch state on a show card, so a show counts as unwatched while its
 * card's own video is: the card plays that video.
 */

/** The most cards in one row (EndScreenRows.ROW_MAX). */
export const ROW_MAX = 12

export interface EndRows {
    /** The chat's other unwatched cards, newest first as the worker listed them. */
    more: Tile[]
    /** Home's Recently added, less what is above, watched, or the video itself. */
    recent: Tile[]
    /** The first other show of the chat with something unwatched. */
    nextSeries: Tile | null
    /** The video was an episode and every episode of its show is watched (the one that ended counts). */
    seriesComplete: boolean
}

export const noRows = (): EndRows => ({ more: [], recent: [], nextSeries: null, seriesComplete: false })

const idOf = (v: VideoItem) => `${v.chatId}:${v.messageId}`

export function selectEndRows(input: {
    current: VideoItem
    /** The show's episodes, from the watch page (empty for a film). */
    own: readonly VideoItem[]
    /** The show's name, to leave its own card out. */
    ownTitle: string | null
    chat: readonly Tile[]
    recent: readonly Tile[]
    watched: ReadonlySet<string>
}): EndRows {
    const here = idOf(input.current)
    const seen = (v: VideoItem) => idOf(v) === here || input.watched.has(idOf(v))
    const ownIds = new Set(input.own.map(idOf))
    const ownCard = (t: Tile) => t.kind === 'show' && (ownIds.has(idOf(t.item)) || (input.ownTitle !== null && t.title === input.ownTitle))
    const usable = (t: Tile) => idOf(t.item) !== here && !ownIds.has(idOf(t.item)) && !ownCard(t) && !seen(t.item)

    let nextSeries: Tile | null = null
    const candidates: Tile[] = []
    for (const t of input.chat) {
        if (!usable(t)) continue
        if (t.kind === 'show' && nextSeries === null) nextSeries = t
        else candidates.push(t)
    }
    // One card per video, as the app's row: the same id twice in a cached list shows once.
    const nextId = nextSeries ? idOf(nextSeries.item) : null
    const seenIds = new Set<string>()
    const more = candidates
        .filter((t) => {
            const id = idOf(t.item)
            return id !== nextId && !seenIds.has(id) && !!seenIds.add(id)
        })
        .slice(0, ROW_MAX)
    const offered = new Set(more.map((t) => idOf(t.item)))
    if (nextSeries) offered.add(idOf(nextSeries.item))
    const taken = new Set<string>()
    const recent: Tile[] = []
    for (const t of input.recent) {
        if (recent.length >= ROW_MAX) break
        const id = idOf(t.item)
        if (!usable(t) || offered.has(id) || taken.has(id)) continue
        // A show card in Recently added that is the next-series card's show is not shown twice.
        if (nextSeries && t.kind === 'show' && t.title === nextSeries.title) continue
        taken.add(id)
        recent.push(t)
    }
    const seriesComplete = input.own.length > 0 && input.own.every(seen)
    return { more, recent, nextSeries, seriesComplete }
}
