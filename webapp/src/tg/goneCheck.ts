// Listed videos deleted from Telegram since they were read. The page gets no delete updates, so
// the Unwatched lists ask for their messages, the lookup Continue watching already makes (HX21).
// No page or client code in here, so node --test runs it.
import { chatGone } from '../goneRules.ts'

export interface Ref {
    chatId: number
    messageId: number
}

/** Messages Telegram answers in one call. */
const PER_CALL = 100
/** A message seen a moment ago is not asked again. */
const KEEP_MS = 3 * 60_000

/**
 * `read` answers a chat's messages in order, null for a deleted one. `gone` returns the
 * "chatId:messageId" of those of `refs` that are deleted and hands them to `forget`. A lookup
 * that fails (offline, a flood wait) keeps the video.
 */
export function createGoneCheck(read: (chatId: number, ids: number[]) => Promise<readonly unknown[]>, forget: (refs: Ref[]) => void, now = Date.now) {
    const alive = new Map<string, number>()
    return async function gone(refs: readonly Ref[]): Promise<Set<string>> {
        const byChat = new Map<number, number[]>()
        for (const r of refs) {
            if (now() - (alive.get(`${r.chatId}:${r.messageId}`) ?? -Infinity) < KEEP_MS) continue
            const ids = byChat.get(r.chatId) ?? []
            ids.push(r.messageId)
            byChat.set(r.chatId, ids)
        }
        const out: Ref[] = []
        await Promise.all(
            [...byChat].map(async ([chatId, all]) => {
                for (let i = 0; i < all.length; i += PER_CALL) {
                    const ids = all.slice(i, i + PER_CALL)
                    let found: readonly unknown[]
                    try {
                        found = await read(chatId, ids)
                    } catch (e) {
                        if (chatGone(e)) out.push(...ids.map((messageId) => ({ chatId, messageId })))
                        continue
                    }
                    ids.forEach((messageId, n) => {
                        if (found[n] === null) out.push({ chatId, messageId })
                        else if (found[n]) alive.set(`${chatId}:${messageId}`, now())
                    })
                }
            }),
        )
        for (const r of out) alive.delete(`${r.chatId}:${r.messageId}`)
        if (out.length) forget(out)
        return new Set(out.map((r) => `${r.chatId}:${r.messageId}`))
    }
}
