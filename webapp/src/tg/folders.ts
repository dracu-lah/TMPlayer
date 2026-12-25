// The viewer's Telegram folders, read only: `messages.getDialogFilters` once, and which chats each holds, worked out here
// from the folder's rules, since Telegram only hands the rules over. Pure, so it runs under `node --test`.
import type { ChatItem } from './types'

/** A folder as the page draws it. `title`, `icon` and `color` are the account's own words and numbers. */
export interface ChatFolder {
    id: number
    title: string
    /** Telegram's emoji for the folder's icon, or ''. */
    icon: string
    /** 0 to 6, or -1 for none (only Premium accounts pick one). */
    color: number
}

/** A folder's rules: the chats named in it, and the kinds it takes. */
export interface FolderRules extends ChatFolder {
    include: Set<number>
    exclude: Set<number>
    contacts: boolean
    nonContacts: boolean
    groups: boolean
    channels: boolean
    bots: boolean
    excludeMuted: boolean
    excludeRead: boolean
    excludeArchived: boolean
}

/** What a chat's list entry says that a folder's rules ask about. */
export interface DialogFacts {
    contact: boolean
    muted: boolean
    unread: boolean
}

/** Telegram allows 30 folders and 200 named chats; anything far past that is not a real answer. */
const MAX_FOLDERS = 100
const MAX_PEERS = 2000
const MAX_TEXT = 128

const field = (o: unknown, key: string): unknown => (o && typeof o === 'object' ? (o as Record<string, unknown>)[key] : undefined)
const list = (o: unknown, max: number): unknown[] => (Array.isArray(o) ? o.slice(0, max) : [])
const words = (o: unknown) => (typeof o === 'string' ? o.slice(0, MAX_TEXT) : '')

/** Saved Messages, named as `inputPeerSelf`: no chat has this id. */
const SELF = 0

/** A named peer as the chat list numbers it (mtcute's marked ids), or null. */
function peerId(peer: unknown): number | null {
    const kind = field(peer, '_')
    if (kind === 'inputPeerSelf') return SELF
    const id = (key: string) => {
        const n = field(peer, key)
        return typeof n === 'number' && Number.isSafeInteger(n) && n > 0 ? n : null
    }
    const user = kind === 'inputPeerUser' || kind === 'inputPeerUserFromMessage' ? id('userId') : null
    if (user) return user
    const chat = kind === 'inputPeerChat' ? id('chatId') : null
    if (chat) return -chat
    const channel = kind === 'inputPeerChannel' || kind === 'inputPeerChannelFromMessage' ? id('channelId') : null
    return channel ? -1_000_000_000_000 - channel : null
}

/** Telegram's answer as folders, in its order. An entry that is not a folder is left out, never thrown on. */
export function parseFolders(answer: unknown): FolderRules[] {
    const out = new Map<number, FolderRules>()
    for (const f of list(Array.isArray(answer) ? answer : field(answer, 'filters'), MAX_FOLDERS)) {
        const kind = field(f, '_')
        // `dialogFilterDefault` is "All chats", no folder.
        if (kind !== 'dialogFilter' && kind !== 'dialogFilterChatlist') continue
        const id = field(f, 'id')
        const title = words(typeof field(f, 'title') === 'string' ? field(f, 'title') : field(field(f, 'title'), 'text')).trim()
        if (typeof id !== 'number' || !Number.isSafeInteger(id) || id <= 0 || !title || out.has(id)) continue
        const peers = (key: string) =>
            list(field(f, key), MAX_PEERS).flatMap((p) => peerId(p) ?? [])
        const color = field(f, 'color')
        const rule = (key: string) => field(f, key) === true
        out.set(id, {
            id,
            title,
            icon: words(field(f, 'emoticon')),
            color: typeof color === 'number' && Number.isInteger(color) && color >= 0 && color <= 6 ? color : -1,
            include: new Set([...peers('pinnedPeers'), ...peers('includePeers')]),
            exclude: new Set(peers('excludePeers')),
            contacts: rule('contacts'),
            nonContacts: rule('nonContacts'),
            groups: rule('groups'),
            channels: rule('broadcasts'),
            bots: rule('bots'),
            excludeMuted: rule('excludeMuted'),
            excludeRead: rule('excludeRead'),
            excludeArchived: rule('excludeArchived'),
        })
    }
    return [...out.values()]
}

/**
 * The folders in an answer, or a throw when it is not one (nothing like a list, or a list of folders none of which
 * reads): the folders on screen then stay. An account without folders answers "All chats" alone, which is none.
 */
export function readFolders(answer: unknown): FolderRules[] {
    const raw = Array.isArray(answer) ? answer : field(answer, 'filters')
    if (!Array.isArray(raw)) throw new Error('bad folder list')
    const read = parseFolders(raw)
    if (!read.length && raw.some((f) => field(f, '_') !== 'dialogFilterDefault')) throw new Error('bad folder list')
    return read
}

/** The icon Telegram's own apps give a folder nobody picked one for, from its rules (TDLib's get_default_icon_name); '' for none. */
function ruleIcon(f: FolderRules): string {
    if (f.include.size || f.exclude.size) return ''
    const people = f.contacts || f.nonContacts
    if (people && !f.bots && !f.groups && !f.channels) return '\u{1F464}'
    if (!people && !f.bots && !f.channels && f.groups) return '\u{1F465}'
    if (!people && !f.bots && !f.groups && f.channels) return '\u{1F4E2}'
    if (!people && !f.groups && !f.channels && f.bots) return '\u{1F916}'
    if (f.excludeRead && !f.excludeMuted) return '\u2705'
    if (f.excludeMuted && !f.excludeRead) return '\u{1F514}'
    return ''
}

export const folderSummary = (f: FolderRules): ChatFolder => ({ id: f.id, title: f.title, icon: f.icon || ruleIcon(f), color: f.color })

/** Whether the folder holds the chat. A chat named in the folder is in whatever the rules say. */
export function inFolder(f: FolderRules, chat: ChatItem, facts: DialogFacts): boolean {
    const named = (peers: Set<number>) => peers.has(chat.id) || (chat.self && peers.has(SELF))
    if (named(f.include)) return true
    if (named(f.exclude)) return false
    if ((f.excludeMuted && facts.muted) || (f.excludeRead && !facts.unread) || (f.excludeArchived && chat.archived)) return false
    if (chat.kind === 'channel') return f.channels
    if (chat.kind === 'group') return f.groups
    if (chat.kind === 'bot') return f.bots
    return facts.contact ? f.contacts : f.nonContacts
}

/** The facts in a list entry (mtcute's Dialog); a muting left at the account's default counts as not muted. */
export function factsOf(dialog: unknown, now = Date.now()): DialogFacts {
    const raw = field(dialog, 'raw')
    const until = field(field(raw, 'notifySettings'), 'muteUntil')
    const count = (key: string) => (field(raw, key) as number) > 0
    return {
        contact: field(field(dialog, 'peer'), 'isContact') === true,
        muted: typeof until === 'number' && until * 1000 > now,
        unread: count('unreadCount') || count('unreadMentionsCount') || field(raw, 'unreadMark') === true,
    }
}

/**
 * Whether the archive has to be read to answer for this folder: it names a chat the main list lacks,
 * or takes chats by kind and lets archived ones in.
 */
export function wantsArchive(f: FolderRules, main: readonly ChatItem[]): boolean {
    const byKind = f.contacts || f.nonContacts || f.groups || f.channels || f.bots
    if (byKind && !f.excludeArchived) return true
    const here = new Set(main.flatMap((c) => (c.self ? [c.id, SELF] : [c.id])))
    return [...f.include].some((id) => !here.has(id))
}

/** What each rule folder ("Unread") has added since the page opened, under the name it had then. */
export type Held = Map<number, { title: string; members: Set<number> }>

/** A folder gone or under another name starts from nothing: its number may be another folder's now. */
export function forgetHeld(held: Held, listed: readonly { id: number; title: string }[]) {
    const titles = new Map(listed.map((f) => [f.id, f.title]))
    for (const [id, h] of held) if (titles.get(id) !== h.title) held.delete(id)
}

/** `now` beside what the folder held before: a chat that leaves it by its rules stays until the page goes. */
export function holdMembers(held: Held, folder: { id: number; title: string }, now: readonly number[]): number[] {
    const members = held.get(folder.id)?.members ?? new Set<number>()
    for (const id of now) members.add(id)
    held.set(folder.id, { title: folder.title, members })
    return [...members]
}
