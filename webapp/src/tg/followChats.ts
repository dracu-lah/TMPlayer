// The ticked chats' own searches after the one search across the account (which may miss an archived
// or small chat): only the chats it showed nothing of, one request each, gently. Kept apart from
// mtcute so `node --test` runs it.
import { streamAddedChats } from './addedSearch.ts'

/** Chats asked at once, and the rest a place takes before its next one: a burst is what Telegram answers with a wait. */
const AT_ONCE = 2
export const GAP_MS = 250
/** How long what one chat answered for some words is kept. */
export const KEPT_MS = 5 * 60_000
const KEPT_MOST = 500

/** The chats of `chats` the search across the account found nothing of, at most `most`. */
export function unheard(chats: Iterable<number>, found: Iterable<number | undefined>, most: number): number[] {
    const heard = new Set(found)
    return [...chats].filter((c) => !heard.has(c)).slice(0, most)
}

export interface FollowOptions {
    /** True once Telegram has asked for a wait: no further chat is asked. */
    waiting: () => boolean
    signal?: AbortSignal
    gapMs?: number
    onProgress?: (read: number, total: number) => void
}

export function createFollow<M>(now: () => number = Date.now) {
    const kept = new Map<string, { time: number; messages: M[] }>()
    return {
        clear: () => kept.clear(),
        /** `ask(chat)` once for each chat not already answered for `words`. */
        async chats(chats: readonly number[], words: string, ask: (chatId: number) => Promise<M[]>, opts: FollowOptions) {
            let sent = 0
            const read = await streamAddedChats<M[]>(
                chats,
                async (chatId) => {
                    const key = `${chatId}\n${words}`
                    const held = kept.get(key)
                    if (held && now() - held.time < KEPT_MS) return held.messages
                    if (opts.waiting()) return null
                    if (sent++ >= AT_ONCE) await new Promise((r) => setTimeout(r, opts.gapMs ?? GAP_MS))
                    opts.signal?.throwIfAborted()
                    if (opts.waiting()) return null
                    const messages = await ask(chatId)
                    // An answer cut short by a wait is not this chat's answer.
                    if (!opts.waiting()) {
                        kept.delete(key)
                        kept.set(key, { time: now(), messages })
                        while (kept.size > KEPT_MOST) kept.delete(kept.keys().next().value!)
                    }
                    return messages
                },
                { atOnce: AT_ONCE, signal: opts.signal, onProgress: opts.onProgress },
            )
            if (read.failed > 0 && read.answered === 0 && read.slow === 0) throw read.firstError
            return { messages: read.answers.flat(), slow: read.slow }
        },
    }
}
