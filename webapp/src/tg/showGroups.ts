// A show card made of several chats' files, so its page lists what the card counted: the apps' search
// opens the show arranged from the card's own files (SeriesShelf over the group's copies), whichever
// chats they are in. Pure over the shelf tile and the states handed in; nothing is asked of Telegram.
import type { ShelfTile, Video } from '../rules'
import type { VideoItem } from './types'

interface ShowGroup {
    videos: Map<string, Video>
    items: Map<string, VideoItem>
    /** The one chat searched for the rest of the show ([claimFill]). */
    filled?: number
}

/** What a chat has listed (a ChatState). */
export interface Listed {
    id: number
    title: string
    version: number
    videos: Map<string, Video>
    items: Map<string, VideoItem>
}

/** The most files remembered; the oldest go first. */
const MAX_FILES = 4_000

const groups = new Map<string, ShowGroup>()

export function clearShows() {
    groups.clear()
}

/** Videos deleted from Telegram leave the remembered shows ("chatId:messageId"). */
export function forgetShowFiles(ids: readonly string[]) {
    for (const g of groups.values()) for (const id of ids) g.videos.delete(id)
}

const chatOf = (id: string) => id.slice(0, id.indexOf(':'))

/** Remembers a show tile whose files are in more than one chat, by each file's id. */
export function rememberShow(t: Pick<ShelfTile, 'seasons' | 'packs'>, items: ReadonlyMap<string, VideoItem>, videoOf: (id: string) => Video | undefined) {
    const ids = [...t.seasons.flatMap((season) => season.episodes.flatMap((e) => [e.video.id, ...e.copies])), ...t.packs.map((p) => p.video.id)]
    if (!ids.some((id) => chatOf(id) !== chatOf(ids[0]))) return
    const group: ShowGroup = { videos: new Map(), items: new Map() }
    for (const id of ids) {
        const v = videoOf(id)
        const item = items.get(id)
        if (!v || !item) continue
        group.videos.set(id, v)
        group.items.set(id, item)
        group.filled ??= groups.get(id)?.filled
    }
    for (const id of group.videos.keys()) {
        groups.delete(id)
        groups.set(id, group)
    }
    while (groups.size > MAX_FILES) groups.delete(groups.keys().next().value!)
}

/**
 * Files the page listed for the show `pageId` is in, beyond the card's own (listed since): playing
 * one, or stepping to it, keeps the whole show and its one searched chat.
 */
export function joinShow(pageId: string, ids: readonly string[], videos: ReadonlyMap<string, Video>, items: ReadonlyMap<string, VideoItem>) {
    const group = groups.get(pageId)
    if (!group) return
    for (const id of ids) {
        const v = videos.get(id)
        const item = items.get(id)
        if (!v || !item) continue
        group.videos.set(id, v)
        group.items.set(id, item)
        groups.set(id, group)
    }
    while (groups.size > MAX_FILES) groups.delete(groups.keys().next().value!)
}

/**
 * Whether a chat other than the page's own may add to it: only one that is among the added chats
 * now (`added`, null for every chat). Nothing else lets it in.
 */
export const mayJoin = (chatId: number, own: number, added: ReadonlySet<number> | null) => chatId === own || !added || added.has(chatId)

/**
 * The videos a show's page is arranged from: the chat's own (`s`) and, for a show a card counted
 * across chats, the other chats' files of that card and what those chats have listed since. Another
 * chat adds only while it is added ([mayJoin]); the one searched for the show gives that place up
 * when it is not. `key` changes whenever the answer may.
 */
export function showPool(s: Listed, id: string, added: ReadonlySet<number> | null, stateOf: (chatId: number) => Listed | undefined) {
    const group = groups.get(id)
    const titles = new Map<number, string>()
    if (!group) return { videos: s.videos, items: s.items, titles, key: '' }
    if (group.filled !== undefined && !mayJoin(group.filled, s.id, added)) group.filled = undefined
    const others = new Set([...group.videos.values()].map((v) => v.chatId).filter((chat) => chat !== s.id && mayJoin(chat, s.id, added)))
    const videos = new Map(s.videos)
    const items = new Map(s.items)
    const add = (vid: string, v: Video, item: VideoItem | undefined) => {
        if (videos.has(vid) || !item) return
        videos.set(vid, v)
        items.set(vid, item)
    }
    // The card's files of this chat too: Search found some the pages read here do not hold.
    for (const [vid, v] of group.videos) if (v.chatId === s.id) add(vid, v, group.items.get(vid))
    let key = ''
    for (const chat of others) {
        const other = stateOf(chat)
        if (other) {
            titles.set(chat, other.title)
            for (const [vid, v] of other.videos) add(vid, v, other.items.get(vid))
        }
        for (const [vid, v] of group.videos) if (v.chatId === chat) add(vid, v, group.items.get(vid))
        key += `${chat}:${other?.version ?? ''},`
    }
    return { videos, items, titles, key: `${key}${videos.size}` }
}

/**
 * Whether `chatId` may be searched for the rest of the show `id` is in: one chat per show listed
 * from several, so the requests stay one show's, however many chats hold it.
 */
export function claimFill(id: string, chatId: number): boolean {
    const group = groups.get(id)
    return !group || (group.filled ??= chatId) === chatId
}
