/**
 * The chats-one-by-one half of the search inside the viewer's added chats (HX62), kept apart from
 * mtcute so its rules can be tested, as the apps' `AddedChatsSearch`: one chat that cannot be
 * searched never hides what the others found, and every chat failing is a failed search (Retry),
 * not "Nothing found".
 */

/** A chat that has not answered in this long is let go and counted as slow, as the apps' CHAT_TIMEOUT_MS. */
export const CHAT_TIMEOUT_MS = 6_000

export interface StreamOptions<T> {
    /** Chats asked at once; a free place takes the next chat at once, rather than a batch waiting for its slowest. */
    atOnce: number
    /** Checked before each new chat: true stops taking chats, the ones under way finish. */
    enough?: (answers: T[]) => boolean
    timeoutMs?: number
    /** Chats finished (answered, failed or slow) of all of them, after each one. */
    onProgress?: (read: number, total: number) => void
    /** Aborted (other words typed, the page left): no new chat is asked, and the read throws. */
    signal?: AbortSignal
}

export interface Streamed<T> {
    answers: T[]
    /** Chats that answered, with something or with nothing. */
    answered: number
    failed: number
    /** Chats that did not answer within the timeout. */
    slow: number
    /** Chats finished. */
    read: number
    firstError?: unknown
}

/**
 * `ask` for each chat in order, `atOnce` at a time (2026-12-06: the batches waited for their
 * slowest chat, and a chat that never answered held the whole search). A chat that throws is
 * counted in `failed`, one that does not answer in `timeoutMs` in `slow`, and the rest go on.
 */
export async function streamAddedChats<T>(chats: readonly number[], ask: (chatId: number) => Promise<T | null>, opts: StreamOptions<T>): Promise<Streamed<T>> {
    const out: Streamed<T> = { answers: [], answered: 0, failed: 0, slow: 0, read: 0 }
    const timeout = Math.max(1, opts.timeoutMs ?? CHAT_TIMEOUT_MS)
    let next = 0
    const place = async () => {
        while (next < chats.length && !opts.signal?.aborted && !(opts.enough?.(out.answers) ?? false)) {
            const chatId = chats[next++]
            let timer: ReturnType<typeof setTimeout> | undefined
            const outcome = await Promise.race([
                Promise.resolve()
                    .then(() => ask(chatId))
                    .then(
                        (value) => ({ value }) as const,
                        (error: unknown) => ({ error }) as const,
                    ),
                new Promise<{ slow: true }>((resolve) => {
                    timer = setTimeout(() => resolve({ slow: true }), timeout)
                }),
            ])
            clearTimeout(timer)
            out.read++
            if ('slow' in outcome) out.slow++
            else if ('error' in outcome) {
                if (out.failed++ === 0) out.firstError = outcome.error
            } else {
                out.answered++
                if (outcome.value !== null) out.answers.push(outcome.value)
            }
            opts.onProgress?.(out.read, chats.length)
        }
    }
    await Promise.all(Array.from({ length: Math.max(1, Math.min(Math.max(1, opts.atOnce), chats.length)) }, place))
    opts.signal?.throwIfAborted()
    return out
}

/**
 * `ask` for each chat, `atOnce` at a time, in order. A chat that throws is skipped; when every chat
 * that was asked threw, the first refusal is thrown. Stops taking chats once `enough` answers came
 * (a huge choice reads on only while the list is thin); the ones under way finish.
 */
export async function readAddedChats<T>(
    chats: readonly number[],
    atOnce: number,
    ask: (chatId: number) => Promise<T | null>,
    enough: (answers: T[]) => boolean = () => false,
): Promise<T[]> {
    const read = await streamAddedChats(chats, ask, { atOnce, enough })
    if (read.failed > 0 && read.answered === 0 && read.slow === 0) throw read.firstError
    return read.answers
}

/** The most spellings of a query one search asks: the typed one, then the ones that find release names. */
export const SPELLINGS_MAX = 4
