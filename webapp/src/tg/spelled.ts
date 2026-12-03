// The release spellings of a search ("harbour.notes", "harbour_notes", HX98), asked after the first
// answer is on screen, as the apps do (GlobalSearchViewModel.alsoSpelled, commit 89cc4a79b): a
// release-named file is one word to Telegram, so the words as typed find the small captioned copies
// and only a spelling finds the large files. Asked beside the words, they held the first results
// until the slowest of up to four more requests came back (HX96 review, finding 7).

/** What a search lists now, and whether its spellings are still to be asked (a second call brings them). */
export interface TwoStage<M> {
    messages: M[]
    /** The words found something and the spellings have not been asked yet: ask again with `withSpellings`. */
    pending: boolean
}

/**
 * The first answer at once, the spellings' after it. `spelled` is asked only when the spellings are
 * wanted now: with `withSpellings` (the second call), or when the words found nothing (there is
 * no first answer to show, so the spellings are the answer). A failure of the spellings leaves the
 * first answer standing. The caller keeps `spelled` once per search, so the second call does not
 * ask Telegram again.
 */
export async function firstThenSpelled<M>(opts: {
    first: Promise<M[]>
    spelled: () => Promise<M[]>
    spellings: number
    withSpellings: boolean
    key: (m: M) => string
}): Promise<TwoStage<M>> {
    const messages = await opts.first
    if (opts.spellings <= 0) return { messages, pending: false }
    if (!opts.withSpellings && messages.length > 0) return { messages, pending: true }
    const extra = await opts.spelled().catch(() => [] as M[])
    return { messages: addSpelled(messages, extra, opts.key), pending: false }
}

/** [spelled] added under [first], each message once (by `key`): what was listed stays where it is. */
export function addSpelled<M>(first: M[], spelled: M[], key: (m: M) => string): M[] {
    if (!spelled.length) return first
    const seen = new Set(first.map(key))
    const fresh = spelled.filter((m) => {
        const k = key(m)
        if (seen.has(k)) return false
        seen.add(k)
        return true
    })
    return fresh.length ? [...first, ...fresh] : first
}
