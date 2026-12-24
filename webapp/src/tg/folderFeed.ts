// Which of a folder's videos are already in their final place (core's FolderFeed.kt and FeedMerge): Telegram cannot
// search a folder, so one search across the account is followed by a first page of one member at a time. Pure.

/** One member: nothing it has not shown yet is newer than `oldest` (seconds), unless `done`. */
export interface Lane {
    chatId: number
    oldest: number
    done: boolean
    read: boolean
}

export const lanesOf = (members: readonly number[], horizon: number | null): Lane[] =>
    [...new Set(members)].map((chatId) => ({ chatId, oldest: horizon ?? -Infinity, done: horizon === null, read: horizon === null }))

/** The members to read next, in the folder's order. */
export const nextLanes = (lanes: readonly Lane[], count: number) => lanes.filter((l) => !l.read && !l.done).slice(0, count)

/** A lane after its first page came: all it has, or only back to the page's oldest. A page is never asked twice. */
export function readLane(lane: Lane, dates: readonly number[], complete: boolean): Lane {
    const oldest = dates.reduce((a, b) => Math.min(a, b), lane.oldest)
    return { ...lane, oldest, done: complete || !dates.length, read: true }
}

/**
 * Newest first. While members are still unread only videos nothing unread can precede, so cards are only ever added at
 * the end; once every member is read, everything found.
 */
export function shownVideos<T extends { date: number; messageId: number }>(videos: readonly T[], lanes: readonly Lane[]): T[] {
    const unread = lanes.some((l) => !l.read && !l.done)
    const edge = unread ? Math.max(...lanes.filter((l) => !l.done).map((l) => l.oldest)) : -Infinity
    return videos.filter((v) => v.date >= edge).sort((a, b) => b.date - a.date || b.messageId - a.messageId)
}

/** Some chat holds videos older than the page read of it: the page says to open a chat for those. */
export const olderInChats = (lanes: readonly Lane[]) => lanes.every((l) => l.read || l.done) && lanes.some((l) => !l.done)

/** What a folder page's read is kept under. The order of the chats is not part of it: a new message reorders them. */
export const stateKey = (id: number, members: readonly number[]) => `${id}:${[...members].sort((a, b) => a - b).join()}`
