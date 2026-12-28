/**
 * The rules of a search inside a chat that decide what stays listed and what is asked next, kept
 * apart from mtcute and the rules so they can be tested (searchKeep.test.ts). The words as typed are
 * trusted, as core's `ChatSearch.answered`: a caption line of tags or links is cut from what is kept
 * of a video, so a video Telegram found by it would otherwise be ranked away.
 */

/** Messages asked per filter of Telegram's search inside a chat. */
export const SEARCH_PAGE = 50
/** An album read back for a search hit (AlbumPosts in core): six albums a page. The photo search asks no more, so no hit is passed over. */
export const ALBUM_READS = 6
/** Pages of the typed words read on while they list nothing (core's RELEASE_PAGES). */
const EMPTY_PAGES = 3

export interface SearchFeed<F> {
    filter: F
    next: number | undefined
    done: boolean
}

/**
 * The next page of every search still open, each from where it stopped; `photo` names the photo
 * search. A failing photo search leaves the others' answer standing and is asked again, and throws
 * when it was the only one left, so an empty page is never taken for an answer.
 */
export async function searchFeeds<F, M>(
    feeds: SearchFeed<F>[],
    photo: F,
    ask: (feed: SearchFeed<F>, limit: number) => Promise<M[] & { next?: number }>,
): Promise<{ hits: M[]; photos: M[] }> {
    const open = feeds.filter((f) => !f.done)
    const pages = await Promise.all(
        open.map(async (f) => {
            try {
                const res = await ask(f, f.filter === photo ? ALBUM_READS : SEARCH_PAGE)
                f.next = res.next
                f.done = res.next === undefined || res.length === 0
                return res as M[]
            } catch (e) {
                if (f.filter !== photo || open.length === 1) throw e
                return [] as M[]
            }
        }),
    )
    return {
        hits: pages.filter((_, i) => open[i].filter !== photo).flat(),
        photos: pages.filter((_, i) => open[i].filter === photo).flat(),
    }
}

/** Reads pages of the typed words until one lists something or they are over, three at most. */
export async function readTyped(page: () => Promise<boolean>, done: () => boolean): Promise<boolean> {
    for (let read = 1; ; read++) {
        if (await page()) return true
        if (done() || read >= EMPTY_PAGES) return false
    }
}

interface Found {
    id: number
    chat: { id: number }
    text: string
    groupedId?: { toString(): string } | null
    media?: { type: string } | null
}

const idOf = (m: Found) => `${m.chat.id}:${m.id}`
const albumOf = (m: Found) => (m.groupedId ? `${m.chat.id}:${m.groupedId.toString()}` : null)

/**
 * The videos ("chatId:messageId") a page of the typed words answers for: what the video and file
 * searches sent, and the videos of a found picture's album that say nothing of their own (no words,
 * or the picture's). A video with other words in the same album stays held to what it says.
 */
export function trustedIds(hits: readonly Found[], photoHits: readonly Found[], neighbours: readonly Found[]): string[] {
    const named = new Map<string, Set<string>>()
    for (const p of photoHits) {
        const album = p.media?.type === 'photo' ? albumOf(p) : null
        if (!album) continue
        if (!named.has(album)) named.set(album, new Set(['']))
        named.get(album)!.add(p.text)
    }
    const members = neighbours.filter((m) => m.media?.type !== 'photo' && named.get(albumOf(m) ?? '')?.has(m.text))
    return [...hits, ...members].map(idOf)
}

interface Tiled {
    video?: { id: string } | null
    copies: readonly string[]
    parts: readonly string[]
    pieces: readonly string[]
    seasons: readonly { episodes: readonly { video: { id: string }; copies: readonly string[] }[] }[]
    packs: readonly { video: { id: string } }[]
}

/** Every video one of the rules' tiles stands for. */
export function tileIds(t: Tiled): string[] {
    return [
        ...(t.video ? [t.video.id] : []),
        ...t.copies,
        ...t.parts,
        ...t.pieces,
        ...t.seasons.flatMap((s) => s.episodes.flatMap((e) => [e.video.id, ...e.copies])),
        ...t.packs.map((p) => p.video.id),
    ]
}

/** Places of `count` cards under words: the ranked ones first, then the other finds of the typed words. */
export function keptOrder(ranked: readonly number[], count: number, trusted: (index: number) => boolean): number[] {
    const placed = new Set(ranked)
    const rest = Array.from({ length: count }, (_, i) => i).filter((i) => !placed.has(i) && trusted(i))
    return [...ranked, ...rest]
}
