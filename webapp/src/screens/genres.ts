// The genres of the viewer's videos on the web (discovery-2026-12-22): read from the poster answers
// this browser already keeps (the cards ask them), never looked up for this, and handed to the
// worker, whose rules filter by them. Posters and details off drops them all.
import { createEffect, createRoot } from 'solid-js'
import { t } from '../i18n'
import { api } from '../tg/rpc'
import { addedView, settings } from '../store'
import { genresIn } from '../ui/libraryBrowse'
import type { GenreRow, VideoItem } from '../tg/types'
import { askOf, keptAnswer } from './posters'

// Switched off, the genres go at once, with the rest of the online data.
createRoot(() => createEffect(() => !settings().posters && void api.noteGenres(null)))

/** Drops every genre read, for when the kept answers are cleared. */
export const dropGenres = () => api.noteGenres(null)

/** A genre's name in the app's words. */
export const genreWord = (key: string) => t(`library.genre_${key}` as Parameters<typeof t>[0])

/** Kept answers read at once. */
const AT_ONCE = 32

async function rowOf(item: VideoItem): Promise<GenreRow> {
    const id = `${item.chatId}:${item.messageId}`
    const ask = askOf(item)
    // "Wrong match" with nothing picked: the genre it had goes too.
    if (!ask) return { id, ids: [], names: [] }
    // No kept answer (expired, or the pictures were cleared): the genre it gave goes with it.
    return { id, ...genresIn(await keptAnswer(ask).catch(() => null)) }
}

/** Reads the genres of one chat's videos, or of every listed one (null). True when any changed. */
export async function learnGenres(chatId: number | null): Promise<boolean> {
    if (!settings().posters) return api.noteGenres(null)
    const items = await api.libraryItems({ added: addedView() }, chatId)
    const rows: GenreRow[] = []
    for (let i = 0; i < items.length; i += AT_ONCE) {
        rows.push(...(await Promise.all(items.slice(i, i + AT_ONCE).map(rowOf))))
    }
    return api.noteGenres(rows)
}
