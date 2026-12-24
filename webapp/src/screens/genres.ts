// The genres of the viewer's videos on the web (discovery-2026-12-22): read from the poster answers
// this browser already keeps (the cards ask them), never looked up for this, and handed to the
// worker, whose rules filter by them. Posters and details off drops them all.
import { t } from '../i18n'
import { api } from '../tg/rpc'
import { addedView, settings } from '../store'
import { genresIn } from '../ui/libraryBrowse'
import type { GenreRow, VideoItem } from '../tg/types'
import { askOf, keptAnswer } from './posters'

/** A genre's name in the app's words. */
export const genreWord = (key: string) => t(`library.genre_${key}` as Parameters<typeof t>[0])

/** Kept answers read at once. */
const AT_ONCE = 32

async function rowOf(item: VideoItem): Promise<GenreRow | null> {
    const id = `${item.chatId}:${item.messageId}`
    const ask = askOf(item)
    // "Wrong match" with nothing picked: the genre it had goes too.
    if (!ask) return { id, ids: [], names: [] }
    const found = await keptAnswer(ask).catch(() => null)
    return found ? { id, ...genresIn(found) } : null
}

/** Reads the genres of one chat's videos, or of every listed one (null). True when any changed. */
export async function learnGenres(chatId: number | null): Promise<boolean> {
    if (!settings().posters) return api.noteGenres(null)
    const items = await api.libraryItems({ added: addedView() }, chatId)
    const rows: GenreRow[] = []
    for (let i = 0; i < items.length; i += AT_ONCE) {
        rows.push(...(await Promise.all(items.slice(i, i + AT_ONCE).map(rowOf))).flatMap((row) => row ?? []))
    }
    return api.noteGenres(rows)
}
