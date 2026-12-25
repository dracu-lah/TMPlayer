// When a screen may give a final answer ("nothing here", "no videos", "not in this chat"): only
// once its source has really finished. Loading, a failed read and a part read are said as such.
// Pure, so `node --test src/ui/finalWords.test.ts` drives it without a page.

/** A list read for one tab: the answer of another tab, still held while this one loads, is not this one's. */
export function tabList(o: { loading: boolean; failed: boolean; answeredFor: string | null; tab: string; count: number }): 'loading' | 'failed' | 'empty' | 'list' {
    if (o.failed) return 'failed'
    const mine = o.answeredFor === o.tab
    if (mine && o.count > 0) return 'list'
    return mine && !o.loading ? 'empty' : 'loading'
}

/** Nothing came back and at least one ask failed: "could not check", never "nothing there". */
export const couldNotCheck = (found: number, failures: readonly unknown[]): boolean => found === 0 && failures.length > 0

/** A folder's page says "No videos yet" only once every page was read and every chat answered. */
export const folderIsEmpty = (page: { done: boolean; failed: number; tiles: readonly unknown[] } | null): boolean => !!page && page.done && !page.failed && !page.tiles.length

/** The chat list says it is empty only once the list, and the archive where it is wanted, have answered. */
export const chatListAnswered = (o: { loading: boolean; failed: boolean; archiveLoading: boolean }): boolean => !o.loading && !o.failed && !o.archiveLoading

/** A chat's words found nothing: not said while a read runs or after one failed. `partial` when older videos are still unread. */
export function chatNoMatch(o: { done: boolean; busy: boolean; failed: boolean; found: number }): 'no' | 'partial' | 'none' {
    if (o.busy || o.failed || o.found > 0) return 'no'
    return o.done ? 'none' : 'partial'
}

/** The player's sound list while the file is still being opened is loading, not "no tracks". */
export const soundList = (count: number, opening: boolean): 'list' | 'loading' | 'none' => (count > 0 ? 'list' : opening ? 'loading' : 'none')
