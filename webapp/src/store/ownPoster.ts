// "Choose your own picture" on the web (issue 37): the pictures viewers chose as a video's poster,
// kept in this browser only (IndexedDB, under the profile's own keys). Never uploaded and never in
// the sync file: another device gets no picture from here, and the apps' `poster=own` line is not
// read or written on the web. At most MAX_COUNT are kept; none is evicted to make room.
import { createSignal } from 'solid-js'
import { del, get, set } from 'idb-keyval'
import { fits, putAll, VIDEO } from '../ownPoster'
import { id, raw, read, stor, write } from './kv'

const INDEX = 'ownposters'
const IMAGE = 'ownposter:'

const [ids, setIds] = createSignal<ReadonlySet<string>>(new Set())

/** Whether this browser holds the viewer's own picture for the video. Reactive. */
export const hasOwnPoster = (chatId: number, messageId: number): boolean => ids().has(id(chatId, messageId))

/** How many pictures are kept. */
export const ownPosterCount = (): number => ids().size

/** Whether `videos`' pictures fit under the limit (a replacement does not count twice). */
export const ownPosterFits = (videos: readonly { chatId: number; messageId: number }[]): boolean =>
    fits(ids().size, videos.filter((v) => !ids().has(id(v.chatId, v.messageId))).length)

const keep = (next: ReadonlySet<string>) => {
    setIds(next)
    write(INDEX, [...next])
}

/** Reads which pictures are kept; what storage holds is outside data, so only well formed keys count. */
export async function loadOwnPosters() {
    const list = await read<unknown>(INDEX)
    const found = new Set<string>()
    if (Array.isArray(list)) for (const key of list) if (typeof key === 'string' && VIDEO.test(key) && found.size < 5_000) found.add(key)
    setIds(found)
}

/** The blob URLs handed out: bounded, the oldest revoked, so a long list does not hold every picture in memory. */
const urls = new Map<string, string>()
const URLS_MAX = 80

function forgetUrl(key: string) {
    const url = urls.get(key)
    if (url) URL.revokeObjectURL(url)
    urls.delete(key)
}

/**
 * Keeps `jpeg` for each of `videos` (the video and its copies), all or none: 'full' past the limit,
 * 'failed' when the browser would not keep it (a full disk, a private window).
 */
export async function putOwnPosters(videos: readonly { chatId: number; messageId: number }[], jpeg: Blob): Promise<'done' | 'full' | 'failed'> {
    if (!ownPosterFits(videos)) return 'full'
    try {
        const bytes = await jpeg.arrayBuffer()
        const next = new Set(ids())
        const keys = videos.map((v) => id(v.chatId, v.messageId))
        await putAll(keys, ids(), (key) => raw((db) => set(stor(IMAGE + key), bytes, db)), (key) => raw((db) => del(stor(IMAGE + key), db)))
        for (const key of keys) {
            forgetUrl(key)
            next.add(key)
        }
        keep(next)
        return 'done'
    } catch {
        return 'failed'
    }
}

/** Takes the pictures of `videos` away: "Remove your picture". */
export function removeOwnPosters(videos: readonly { chatId: number; messageId: number }[]) {
    const next = new Set(ids())
    for (const v of videos) {
        const key = id(v.chatId, v.messageId)
        if (!next.delete(key)) continue
        forgetUrl(key)
        raw((db) => del(stor(IMAGE + key), db)).catch(() => {})
    }
    keep(next)
}

/** A URL for the video's picture, or null when there is none or it cannot be read (the card then keeps its poster or frame). */
export async function ownPosterUrl(chatId: number, messageId: number): Promise<string | null> {
    const key = id(chatId, messageId)
    const have = urls.get(key)
    if (have) return have
    try {
        const bytes = await raw((db) => get<unknown>(stor(IMAGE + key), db))
        if (!(bytes instanceof ArrayBuffer) || bytes.byteLength === 0) return null
        const url = URL.createObjectURL(new Blob([bytes], { type: 'image/jpeg' }))
        urls.set(key, url)
        while (urls.size > URLS_MAX) forgetUrl(urls.keys().next().value as string)
        return url
    } catch {
        return null
    }
}
