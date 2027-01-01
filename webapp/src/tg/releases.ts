// Worker only: the videos Home and Recently added's See all listed, so the page can read what it keeps
// of them (screens/releases.ts). Also which videos New releases is never to show.
import type { VideoItem } from './types'

/** Videos kept to ask about: See all's own most (recent.ts RECENT_MAX) and Home's rows beside it. */
const LISTED_MAX = 3_000

const listed = new Map<string, VideoItem>()

export function noteListed(items: Iterable<[string, VideoItem]>) {
    for (const [id, item] of items) {
        listed.delete(id)
        listed.set(id, item)
    }
    for (const id of listed.keys()) {
        if (listed.size <= LISTED_MAX) break
        listed.delete(id)
    }
}

export const releaseAsks = (): VideoItem[] => [...listed.values()]

/**
 * The ids of `videos` New releases is to leave out: those marked 18+, and those whose mark is not
 * known. Read from the caller's own items, never from the capped list above, which drops the oldest.
 */
export const heldFromReleases = (videos: Iterable<{ id: string }>, items: ReadonlyMap<string, VideoItem>): string[] =>
    [...videos].flatMap(({ id }) => {
        const item = items.get(id)
        return !item || item.sensitive ? [id] : []
    })

export const forgetListed = () => listed.clear()
