// Where a Telegram link somebody pasted, shared or typed into the address leads (the apps' LinkFlow). The link
// is read by core's TelegramLinks (rules.tgLink), never here. Only chats the account is already in are opened:
// nothing is joined, and a chat it is not in is left to Telegram itself. It takes its Telegram calls as plain
// functions, so `node --test` runs it against a fake account.
import type { TelegramClient } from '@mtcute/web'
import type { Rules, WebTgLink } from '../rules'
import { toItem } from './media.ts'

export type LinkTarget =
    /** The post's video: its page, to play from `startSec` when the link named a time. */
    | { kind: 'video'; chatId: number; messageId: number; startSec: number }
    /** The post is not a video, or is gone: its chat opens, with the line that says so. */
    | { kind: 'chat'; chatId: number; note: 'link.no_video' | 'link.post_gone' | null }
    /** An invite, or a public chat the account is not in: opened in Telegram if the viewer presses for it. */
    | { kind: 'outside'; url: string; invite: boolean }
    | { kind: 'failed'; why: 'link.private_not_member' }
    | { kind: 'failed'; why: 'link.nobody'; name: string }

/** A chat as the account knows it; `member` is false for a public one it only looks at. */
export interface LinkChat {
    id: number
    member: boolean
}

export interface OpenLook {
    /** The chat with this public name, null when nobody has it. Throws when Telegram cannot be asked. */
    byName(name: string): Promise<LinkChat | null>
    /** The private channel with this Bot API id, null when the account does not know it. */
    byId(chatId: number): Promise<LinkChat | null>
    /** What the message is now; null when it is gone. Throws when Telegram cannot be asked. */
    message(chatId: number, messageId: number): Promise<'video' | 'other' | null>
}

export async function openTarget(look: OpenLook, link: WebTgLink): Promise<LinkTarget> {
    const outside: LinkTarget = { kind: 'outside', url: link.url, invite: link.kind === 'invite' }
    if (link.kind === 'invite') return outside
    const name = link.username
    const chat = name ? await look.byName(name) : await look.byId(link.chatId)
    if (!chat) return name ? { kind: 'failed', why: 'link.nobody', name } : { kind: 'failed', why: 'link.private_not_member' }
    if (!chat.member) return name ? outside : { kind: 'failed', why: 'link.private_not_member' }
    // A comment lives in another chat, which this page does not follow: the post's chat opens, never a video the link did not mean.
    if (link.kind === 'public' || link.comment) return { kind: 'chat', chatId: chat.id, note: null }
    const found = await look.message(chat.id, link.messageId)
    if (found === 'video') return { kind: 'video', chatId: chat.id, messageId: link.messageId, startSec: link.startSec }
    return { kind: 'chat', chatId: chat.id, note: found ? 'link.no_video' : 'link.post_gone' }
}

/** Telegram's own words for a name nobody has, and for a channel this account cannot read. */
const UNKNOWN = /USERNAME_INVALID|USERNAME_NOT_OCCUPIED|CHANNEL_PRIVATE|CHANNEL_INVALID|Peer .* (is )?not found/i

const unknown = (e: unknown) => {
    const err = e as { text?: string; message?: string; name?: string }
    return err.name === 'MtPeerNotFoundError' || UNKNOWN.test(`${err.text ?? ''} ${err.message ?? ''}`)
}

/** The three calls through mtcute. `readList` reads the chat list, which teaches a fresh session its private channels. */
export function openLook(tg: TelegramClient, readList: () => Promise<unknown>): OpenLook {
    const chatOf = (peer: Awaited<ReturnType<TelegramClient['getPeer']>>): LinkChat => ({
        id: peer.id,
        // Of people and bots only the account itself (Saved Messages) counts; the rest are left to Telegram.
        member: peer.type === 'chat' ? peer.isMember : peer.isSelf,
    })
    const orNull = (e: unknown) => {
        if (unknown(e)) return null
        throw e
    }
    return {
        byName: (name) => tg.getPeer(name).then(chatOf, orNull),
        async byId(chatId) {
            const first = await tg.getChat(chatId).then(chatOf, orNull)
            if (first) return first
            await readList()
            return tg.getChat(chatId).then(chatOf, orNull)
        },
        async message(chatId, messageId) {
            const [msg] = await tg.getMessages(chatId, messageId)
            if (!msg) return null
            return toItem(msg) ? 'video' : 'other'
        },
    }
}
