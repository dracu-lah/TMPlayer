// Which soundtrack and subtitle a video opens with: what is asked of core's TrackRules (in the worker),
// built from the Settings rows and what the series was last watched with.

export interface TrackAsk {
    audio: string
    subtitle: string
    mode: string
    uiLanguage: string
    seriesAudio: string | null
    seriesText: string | null
    seriesSubtitlesOn: boolean
}

/** What a series keeps of the last choice made in the player (the apps' TrackChoice). */
export interface SeriesTracks {
    audioLanguage: string | null
    textLanguage: string | null
    subtitlesOn: boolean
}

export function trackAsk(rows: { audioLanguage: string; subtitleLanguage: string; subtitleMode: string }, uiLanguage: string, series: SeriesTracks | null): TrackAsk {
    return {
        audio: rows.audioLanguage,
        subtitle: rows.subtitleLanguage,
        mode: rows.subtitleMode,
        uiLanguage,
        seriesAudio: series?.audioLanguage ?? null,
        seriesText: series?.textLanguage ?? null,
        seriesSubtitlesOn: series?.subtitlesOn ?? false,
    }
}

const code = (language: string | undefined) => (language && language !== 'und' ? language : null)

/** The choice as it stands: the sound playing and the subtitle showing (null for none). */
export function seriesTracks(audio: string | undefined, subtitle: { language: string } | null): SeriesTracks {
    return { audioLanguage: code(audio), textLanguage: code(subtitle?.language), subtitlesOn: !!subtitle }
}

/** What was stored, or null for nothing or anything else. */
export function storedSeriesTracks(value: unknown): SeriesTracks | null {
    const v = value as Partial<SeriesTracks> | null
    if (!v || typeof v !== 'object' || typeof v.subtitlesOn !== 'boolean') return null
    const word = (x: unknown) => (typeof x === 'string' && x.length <= 35 ? x : null)
    return { audioLanguage: word(v.audioLanguage), textLanguage: word(v.textLanguage), subtitlesOn: v.subtitlesOn }
}
