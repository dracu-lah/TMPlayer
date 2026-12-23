// Worker only: a folder's newest videos (folderFeed.ts). One search across the account, then eight members an ask,
// three at a time, each the first page newestOf keeps (shared with Home and the chat's page). Kept three minutes.
// Reads only: nothing is written to Telegram.
import type { Message, TelegramClient } from '@mtcute/web'
import { rules, type Video } from '../rules'
import { folderChats } from './dialogs'
import { lanesOf, nextLanes, olderInChats, readLane, shownVideos, type Lane } from './folderFeed'
import { addedSetOf, DOC_FILTER, newestOf, PAGE, tilesOf, VIDEO_FILTER } from './library'
import { chatProtects, itemOf, rawOf, videoId } from './media'
import type { FolderPage, ListView, VideoItem } from './types'

const KEEP_MS = 3 * 60_000
const CHATS_PER_ASK = 8
const AT_ONCE = 3
const VIDEOS_MAX = 2_000

interface State {
    lanes: Lane[]
    videos: Map<string, Video>
    items: Map<string, VideoItem>
    failed: number
    time: number
}

const states = new Map<string, State>()

export const forgetFolderPages = () => states.clear()

/** The window: the newest videos and video files of every chat, and how far back both were read. */
async function open(tg: TelegramClient, members: number[]): Promise<State> {
    const r = await rules()
    const ids = new Set(members)
    const byId = new Map<string, Message>()
    const raws = []
    let horizon: number | null = null
    for (const res of await Promise.all([VIDEO_FILTER, DOC_FILTER].map((filter) => tg.searchGlobal({ query: '', filter, limit: PAGE })))) {
        const msgs = res as Message[]
        if (res.next && msgs.length) {
            const oldest = msgs.reduce((a, m) => Math.min(a, m.date instanceof Date ? Math.floor(m.date.getTime() / 1000) || a : a), Infinity)
            // A page whose dates cannot be read settles nothing: every member is then read.
            horizon = Math.max(horizon ?? -Infinity, oldest)
        }
        for (const msg of msgs) {
            if (!ids.has(msg.chat?.id)) continue
            const raw = rawOf(msg, chatProtects(msg))
            if (!raw) continue
            byId.set(videoId(raw), msg)
            raws.push(raw)
        }
    }
    const s: State = { lanes: lanesOf(members, horizon), videos: new Map(), items: new Map(), failed: 0, time: Date.now() }
    for (const v of r.screen(raws).videos) {
        const msg = byId.get(v.id)
        const item = msg && itemOf(msg, v.title, r.posterAsk(v), r.continueTitle(v), undefined, r.tileTag(v))
        if (!item) continue
        s.videos.set(v.id, v)
        s.items.set(v.id, item)
    }
    return s
}

async function readOn(tg: TelegramClient, s: State, signal: AbortSignal): Promise<void> {
    const queue = nextLanes(s.lanes, CHATS_PER_ASK)
    const work = async () => {
        for (let lane = queue.shift(); lane && !signal.aborted; lane = queue.shift()) {
            const at = s.lanes.findIndex((l) => l.chatId === lane!.chatId)
            try {
                const got = await newestOf(tg, lane.chatId)
                for (const v of got.videos) if (s.videos.size < VIDEOS_MAX) s.videos.set(v.id, v)
                for (const [k, item] of got.items) if (s.videos.has(k)) s.items.set(k, item)
                s.lanes[at] = readLane(lane, got.videos.map((v) => v.date), got.complete)
            } catch {
                // What the other chats gave stays; this one is counted and asked again with the next visit.
                s.failed++
                s.lanes[at] = { ...lane, read: true, done: true }
            }
        }
    }
    await Promise.all(Array.from({ length: AT_ONCE }, work))
}

/**
 * A folder's page: null when Telegram has no such folder. `open` reads afresh after three minutes, `more` reads the next
 * eight chats, `view` only arranges again. Only chats the viewer added are read or shown (HX27).
 */
export async function folderPage(tg: TelegramClient, id: number, view: ListView, mode: 'open' | 'more' | 'view', unwatched: boolean, signal: AbortSignal): Promise<FolderPage | null> {
    const found = await folderChats(tg, id)
    if (!found) return null
    const r = await rules()
    const gate = addedSetOf(view)
    const members = found.chats.filter((c) => !gate || gate.has(c.id)).map((c) => c.id)
    const key = `${id}:${members.join()}`
    let s = states.get(key)
    if (!s || (mode === 'open' && Date.now() - s.time > KEEP_MS)) {
        s = await open(tg, members)
        if (signal.aborted) return null
        states.set(key, s)
        mode = 'more'
    }
    if (mode === 'more') await readOn(tg, s, signal)
    const watched = new Set(view.watched)
    const final = shownVideos([...s.videos.values()], s.lanes)
    const shown = unwatched ? final.filter((v) => !watched.has(v.id)) : final
    const shelf = r.shelf(shown, 'Newest', r.sizeHomeMin(view.minBytes), view.maxBytes, view.watched, view.started)
    const sized = final.filter((v) => r.sizeMatches(v.size, r.sizeHomeMin(view.minBytes), view.maxBytes))
    const play = sized.find((v) => !watched.has(v.id)) ?? sized[0]
    const state = s
    return {
        folder: found.folder,
        chats: members.length,
        held: found.chats.length,
        tiles: tilesOf(shelf, s.items, view, { r, videoOf: (v) => state.videos.get(v) }),
        play: (play && s.items.get(play.id)) ?? null,
        done: !nextLanes(s.lanes, 1).length,
        older: olderInChats(s.lanes),
        failed: s.failed,
    }
}
