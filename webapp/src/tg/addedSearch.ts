/**
 * The chats-one-by-one half of the search inside the viewer's added chats (HX62), kept apart from
 * mtcute so its rules can be tested, as the apps' `AddedChatsSearch`: one chat that cannot be
 * searched never hides what the others found, and every chat failing is a failed search (Retry),
 * not "Nothing found".
 */

/**
 * `ask` for each chat, `atOnce` at a time, in order. A chat that throws is skipped; when every chat
 * that was asked threw, the first refusal is thrown. Stops after the batch that brought `enough`
 * answers (a huge choice reads on only while the list is thin), never part way through a batch.
 */
export async function readAddedChats<T>(
    chats: readonly number[],
    atOnce: number,
    ask: (chatId: number) => Promise<T | null>,
    enough: (answers: T[]) => boolean = () => false,
): Promise<T[]> {
    const answers: T[] = []
    let failed = 0
    let answered = 0
    let first: unknown
    for (let i = 0; i < chats.length; i += Math.max(1, atOnce)) {
        const batch = chats.slice(i, i + Math.max(1, atOnce))
        const settled = await Promise.allSettled(batch.map((chatId) => ask(chatId)))
        for (const r of settled) {
            if (r.status === 'rejected') {
                if (failed++ === 0) first = r.reason
            } else {
                answered++
                if (r.value !== null) answers.push(r.value)
            }
        }
        if (enough(answers)) break
    }
    if (failed > 0 && answered === 0) throw first
    return answers
}

/** The most spellings of a query one search asks: the typed one, then the ones that find release names. */
export const SPELLINGS_MAX = 4
