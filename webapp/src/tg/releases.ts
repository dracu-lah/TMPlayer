// Worker only: the videos Home and Recently added's See all listed, so the page can read what it keeps
// of them (screens/releases.ts), and which of them are 18+, which New releases never shows.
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

export const sensitiveListed = (): string[] => [...listed].flatMap(([id, item]) => (item.sensitive ? [id] : []))

export const forgetListed = () => listed.clear()
