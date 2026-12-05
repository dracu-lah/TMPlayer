// What the player keeps on this device: bookmarks (BookmarkCodec's limits), the autoplay switch and
// the subtitle look, through the page's own storage, so signing out clears them too.
import { kvRead, kvRemove, kvWrite } from '../store'
import { DEFAULT_LOOK, sanitiseLook, type SubtitleLook } from './look'

// ---- bookmarks -----------------------------------------------------------------------------

export interface Bookmark {
    id: number
    /** Seconds. */
    at: number
    note: string
}

const MAX_BOOKMARKS = 200
export const MAX_NOTE = 120
const SAME_MOMENT = 1

/** BookmarkCodec.cleanNote: one line, trimmed, cut to 120. */
export const cleanNote = (note: string) => note.replace(/[\u0000-\u001f\u007f]/g, ' ').replace(/\s+/g, ' ').trim().slice(0, MAX_NOTE).trim()

const bookmarkKey = (chatId: number, messageId: number) => `b:${chatId}:${messageId}`

export async function loadBookmarks(chatId: number, messageId: number): Promise<Bookmark[]> {
    const list = await kvRead<Bookmark[]>(bookmarkKey(chatId, messageId))
    return Array.isArray(list) ? [...list].sort((a, b) => a.at - b.at || a.id - b.id) : []
}

function keep(chatId: number, messageId: number, list: Bookmark[]): Bookmark[] {
    const sorted = [...list].sort((a, b) => a.at - b.at || a.id - b.id)
    if (sorted.length) kvWrite(bookmarkKey(chatId, messageId), sorted)
    else kvRemove(bookmarkKey(chatId, messageId))
    return sorted
}

/** BookmarkBook.add: one bookmark per moment, 200 a video; a second press at a moment only adds its note. */
export function addBookmark(chatId: number, messageId: number, list: Bookmark[], at: number, note = ''): { list: Bookmark[]; saved: Bookmark } {
    const clean = cleanNote(note)
    const next = [...list]
    const near = next.findIndex((b) => Math.abs(b.at - at) < SAME_MOMENT)
    let saved: Bookmark
    if (near >= 0) {
        if (clean) next[near] = { ...next[near], note: clean }
        saved = next[near]
    } else {
        saved = { id: Math.max(Date.now(), Math.max(0, ...next.map((b) => b.id)) + 1), at: Math.max(0, at), note: clean }
        next.push(saved)
        if (next.length > MAX_BOOKMARKS) next.splice(next.indexOf(next.reduce((a, b) => (b.id < a.id ? b : a))), 1)
    }
    return { list: keep(chatId, messageId, next), saved }
}

export const renameBookmark = (chatId: number, messageId: number, list: Bookmark[], id: number, note: string) =>
    keep(chatId, messageId, list.map((b) => (b.id === id ? { ...b, note: cleanNote(note) } : b)))

export const deleteBookmark = (chatId: number, messageId: number, list: Bookmark[], id: number) => keep(chatId, messageId, list.filter((b) => b.id !== id))

// ---- the switches this device keeps ---------------------------------------------------------

/** Autoplay the next episode: on unless turned off (Settings: "Play the next episode automatically"). */
export const AUTOPLAY_KEY = 'player:autoplay'
export async function readAutoplay(): Promise<boolean> {
    return (await kvRead<boolean>(AUTOPLAY_KEY)) !== false
}
export function writeAutoplay(on: boolean) {
    if (on) kvRemove(AUTOPLAY_KEY)
    else kvWrite(AUTOPLAY_KEY, false)
}

/** After a video that is not an episode: play the next one in the chat's order (the apps' "play_chat_order"); off unless turned on. */
export const CHAT_ORDER_KEY = 'player:chat-order'
export async function readChatOrder(): Promise<boolean> {
    return (await kvRead<boolean>(CHAT_ORDER_KEY)) === true
}
export function writeChatOrder(on: boolean) {
    if (on) kvWrite(CHAT_ORDER_KEY, true)
    else kvRemove(CHAT_ORDER_KEY)
}

/** Keep Repeat on for the next video (the apps' "keep_repeat"); off unless turned on. */
export const KEEP_REPEAT_KEY = 'player:keep-repeat'
export async function readKeepRepeat(): Promise<boolean> {
    return (await kvRead<boolean>(KEEP_REPEAT_KEY)) === true
}
export function writeKeepRepeat(on: boolean) {
    if (on) kvWrite(KEEP_REPEAT_KEY, true)
    else kvRemove(KEEP_REPEAT_KEY)
}

// How subtitles look and what the look comes to in sizes and colours is look.ts (pure, so it is tested alone).
export { BOTTOM_FRACTION, COLOUR_HEX, DEFAULT_LOOK, SIZE_FRACTION, type SubtitleLook } from './look'
const LOOK_KEY = 'player:subtitle-look'
/** The stored look, with anything missing, wrong typed or out of range read as the default (look.ts sanitiseLook). */
export async function readLook(): Promise<SubtitleLook> {
    return sanitiseLook(await kvRead<unknown>(LOOK_KEY))
}
export function writeLook(look: SubtitleLook) {
    if (JSON.stringify(look) === JSON.stringify(DEFAULT_LOOK)) kvRemove(LOOK_KEY)
    else kvWrite(LOOK_KEY, look)
}
