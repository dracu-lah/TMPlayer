// A chat's grid is two searches (videos, files), each a hundred a page from its own place. A page of files reaches
// further back than one of videos, so the grid lists only what every open search has been read back past (core's
// PageHorizon, as the apps' chat grid): newest message first, and a later page only adds at the foot. Worker only.

import type { Rules, Video } from '../rules'
import { floodSeconds } from './flood.ts'

export interface PageFeed {
    /** Where the search's next page starts, as Telegram said it. */
    next: number | undefined
    done: boolean
    /** The oldest message id read so far; none before the first page. */
    reached?: number
    /** When the oldest of those was posted, in seconds. */
    reachedAt?: number
    /** Its last ask failed: asked again with the next page, holding nothing back meanwhile. */
    failed?: boolean
    /** Telegram told it to wait: not asked before this time (ms). */
    waitUntil?: number
}

/** Rounds one page reads at most while it lists nothing new (newer files that are no videos). */
export const PAGE_ROUNDS = 5

const lanes = (feeds: readonly PageFeed[]) => [feeds.map((f) => f.reached ?? 0), feeds.map((f) => f.done), feeds.map((f) => !!f.failed)] as const

/** The videos the grid may list (without words), newest message first. */
export function listedOf(r: Rules, videos: Iterable<Video>, feeds: readonly PageFeed[]): Video[] {
    const edge = feeds.every((f) => f.done) ? 0 : r.pageHorizon(...lanes(feeds))
    const out: Video[] = []
    for (const v of videos) if (v.messageId >= edge) out.push(v)
    return newestFirst(out)
}

export const newestFirst = (videos: Video[]) => videos.sort((a, b) => b.messageId - a.messageId)

export interface FeedAnswer<M> {
    messages: M[]
    next: number | undefined
}

/**
 * One round: asks the searches that hold the listing back, and hands what they sent to `take` before
 * their places move, so the listing never reaches further than the videos it has. Throws when every
 * search asked for failed. A search sitting out a flood wait is not asked, nor one in `skip`, which
 * collects those that fail: one page asks a failing search once. False when there was none to ask.
 */
export async function readRound<F extends PageFeed, M extends { id: number; date?: Date }>(
    r: Rules,
    feeds: readonly F[],
    ask: (feed: F) => Promise<FeedAnswer<M>>,
    take: (messages: M[]) => Promise<void>,
    skip: Set<PageFeed> = new Set(),
    now: () => number = Date.now,
): Promise<boolean> {
    const wanted = r.pageToAsk(...lanes(feeds))
    const asked = feeds.filter((f, i) => wanted[i] && !skip.has(f) && !((f.waitUntil ?? 0) > now()))
    if (!asked.length) return false
    const answers = await Promise.allSettled(asked.map(ask))
    const failure = answers.find((a) => a.status === 'rejected')
    asked.forEach((f, i) => {
        const a = answers[i]
        f.failed = a.status === 'rejected'
        f.waitUntil = undefined
        if (a.status !== 'rejected') return
        skip.add(f)
        const seconds = floodSeconds(a.reason)
        if (seconds) f.waitUntil = now() + seconds * 1000
    })
    if (failure && answers.every((a) => a.status === 'rejected')) throw failure.reason
    await take(answers.flatMap((a) => (a.status === 'fulfilled' ? a.value.messages : [])))
    asked.forEach((f, i) => {
        const a = answers[i]
        if (a.status !== 'fulfilled') return
        f.next = a.value.next
        f.done = a.value.next === undefined || a.value.messages.length === 0
        for (const m of a.value.messages) {
            f.reached = Math.min(f.reached ?? m.id, m.id)
            if (m.date) f.reachedAt = Math.min(f.reachedAt ?? Infinity, m.date.getTime() / 1000)
        }
    })
    return true
}

/** What the listing is missing: a search that failed, with the seconds of its wait left (0 for none). */
export function missingOf(feeds: readonly PageFeed[], now = Date.now()): { wait: number } | undefined {
    const failed = feeds.filter((f) => f.failed && !f.done)
    if (!failed.length) return undefined
    return { wait: Math.max(0, ...failed.map((f) => Math.ceil(((f.waitUntil ?? 0) - now) / 1000))) }
}

/** One page of the chat: rounds until the listing grew, every search ran out, or [PAGE_ROUNDS]. */
export async function readPage(feeds: readonly PageFeed[], listed: () => number, round: (skip: Set<PageFeed>) => Promise<unknown>): Promise<void> {
    const had = listed()
    const skip = new Set<PageFeed>()
    for (let i = 0; i < PAGE_ROUNDS && !feeds.every((f) => f.done); i++) {
        try {
            if ((await round(skip)) === false) return
        } catch (e) {
            // A later round failing leaves the page with what the first ones brought.
            if (i === 0) throw e
            return
        }
        if (listed() > had) return
    }
}

/** Every search has been read back past `since` (seconds, an Added filter's edge): Telegram answers newest first, so nothing older can match. */
export const readPast = (feeds: readonly PageFeed[], since: number) => since > 0 && feeds.every((f) => f.done || (f.reachedAt ?? Infinity) < since)

/** The page for a read that was not given up: a large chat is not arranged for an answer nobody waits for. */
export function arrangedFor<T>(signal: AbortSignal | undefined, arrange: () => T): T {
    signal?.throwIfAborted()
    return arrange()
}
