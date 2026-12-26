// A show card's line under its name (VideoList.tileCard). Plain TypeScript, so it is testable.

type Translate = (key: 'series.summary' | 'series.episodes_so_far', args: Record<string, number>) => string

/** `allRead` false: the chat is not read to its start, so both counts are floors and one "37+ episodes" is said. */
export function showFacts(seasons: number, episodes: number, allRead: boolean, t: Translate): string {
    return allRead ? t('series.summary', { seasons, episodes }) : t('series.episodes_so_far', { count: episodes })
}
