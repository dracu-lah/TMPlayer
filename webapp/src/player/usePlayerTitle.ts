// The title line of the player's controls (the apps' PlayerTitle, in the worker): the name the watch page
// has at once, and once more when the rules and the poster lookup have answered. With posters off, only
// what the name says, and nothing is asked.
import { createResource } from 'solid-js'
import { renamedTitle } from '../copies'
import { answer, askOf } from '../screens/posters'
import { pickOf, settings } from '../store'
import { api } from '../tg/rpc'
import type { VideoItem, WatchInfo } from '../tg/types'
import { asksMatch, yearParts } from './yearParts'

export function usePlayerTitle(item: VideoItem, info: () => WatchInfo | null): () => [name: string, year: string] {
    const [line] = createResource(
        () => info() && { show: info()!.episode?.show ?? null, renamed: renamedTitle(item) ?? null, posters: settings().posters },
        async ({ show, renamed, posters }) => {
            const ask = asksMatch(posters, show, renamed, !!pickOf(item.chatId, item.messageId)) ? askOf(item) : null
            const found = ask ? await answer(ask).catch(() => null) : null
            const match = found?.match ? found : null
            return api.playerTitle(item.chatId, item.messageId, show, renamed, match?.title ?? null, match?.year ?? null).catch(() => null)
        },
    )
    return () => yearParts(line.latest ?? info()?.title ?? item.title)
}
