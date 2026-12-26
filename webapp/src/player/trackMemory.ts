// The track choice for one video: the question for core's TrackRules, and the series' memory kept from the player.
import { language } from '../i18n'
import { readSeriesTracks, writeSeriesTracks } from '../store/playerPrefs'
import { settings } from '../store/settings'
import { api } from '../tg/rpc'
import type { VideoItem } from '../tg/types'
import { speedScopes } from './extras'
import { seriesTracks, trackAsk } from './trackPrefs'

/** The series of the file, read from its name alone, so it is known before the chat's episodes are. */
const scopesOf = async (item: VideoItem) => speedScopes(item.chatId, await api.showOf(item.fileName || item.title))

export function trackMemory(item: VideoItem) {
    let scopes: ReturnType<typeof scopesOf> | undefined
    const series = () => (scopes ??= scopesOf(item))
    return {
        ask: async () => trackAsk(settings(), language(), await readSeriesTracks(await series())),
        remember: (audio: string | undefined, subtitle: { language: string } | null) =>
            void series().then((s) => writeSeriesTracks(s, seriesTracks(audio, subtitle)), () => {}),
    }
}
