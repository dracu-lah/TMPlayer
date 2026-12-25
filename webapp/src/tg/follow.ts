// Worker only: folders added whole. Telegram's folders and chats are read here, and what they let through is
// core's answer (WebRules followFolders: the apps' AddedFolders).
import type { TelegramClient } from '@mtcute/web'
import { rules } from '../rules'
import type { Follows } from '../store/chats'
import type { SyncChats } from '../sync/format'
import { withOffered } from '../ui/follows'
import { folderMembers } from './dialogs'

/** What the viewer just did: a folder's switch, and the picker's Done. */
export interface FollowEdit {
    add?: number
    drop?: number
    ticked?: number[]
    unticked?: number[]
    /** The folders another device followed whole. */
    offer?: SyncChats['folders']
}

export interface FollowAsk extends Follows {
    /** The signed in Telegram user id. */
    me: number
    edit: FollowEdit
}

export interface Followed extends Follows {
    /** The names of the folders that stopped being followed just now. */
    stopped: string[]
}

export async function followed(tg: TelegramClient, ask: FollowAsk): Promise<Followed | null> {
    const r = await rules()
    // The follows are a line per folder, its id first (AddedFolders.encode).
    const wanted = new Set(ask.stored.split('\n').map((line) => parseInt(line, 10)).filter(Boolean))
    if (ask.edit.add) wanted.add(ask.edit.add)
    for (const f of ask.edit.offer ?? []) wanted.add(f.id)
    let now = null
    try {
        now = await folderMembers(tg, wanted)
    } catch (e) {
        if (ask.edit.add || ask.edit.offer) throw e
    }
    // No fresh read: a switch off and the picker's ticks still count, from what was read before.
    const fresh = !!now
    if (!now && (ask.edit.add || ask.edit.offer || !(ask.edit.drop || ask.edit.unticked || ask.edit.ticked))) return null
    const members = now ?? ask.folders
    const { offer, ...edit } = ask.edit
    const stored = offer && now ? withOffered(ask.stored, ask.me, offer, now) : ask.stored
    const got = r.followFolders(stored, ask.me, ask.folders, ask.account, members, fresh, edit)
    const on = new Set(got.on)
    const kept = new Set(got.stored.split('\n').map((line) => parseInt(line, 10)))
    return {
        stored: got.stored,
        account: ask.me,
        // Only the followed ones are kept, with the name they were read under.
        folders: members.filter((f) => kept.has(f.id)).map((f) => ({ id: f.id, title: f.title, ...(f.members ? { members: [...f.members] } : {}) })),
        on: [...on],
        through: [...got.through],
        stopped: [...got.stopped],
    }
}
