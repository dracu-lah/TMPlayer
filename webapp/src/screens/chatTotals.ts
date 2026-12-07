// The chat's count and length line ("3,904 videos, 120h 05m"), the same words and rules as the
// apps' ChatTotals (core/src/pureMain/kotlin/com/tmplayer/data/ChatTotals.kt): the videos that
// pass the size limits, "N of M" when the limits hide some, "N+ videos so far" and "at least" while
// the chat is still being read, the count alone when no video states a length. Change both sides
// together; chatTotals.test.ts holds the table of the Kotlin test.

type TotalsKey =
    | 'grid.totals_at_least'
    | 'grid.totals_of'
    | 'grid.totals_so_far'
    | 'grid.totals_videos'
    | 'grid.totals_with_length'
    | 'format.hours_minutes'
    | 'format.minutes'

/** `t` of the page, or a stand in a test. */
export type Say = (key: TotalsKey, args?: Record<string, string | number>) => string

/** What the rules count of a chat's loaded videos (`ShelfView.videos`, `seconds`, `unlengthed`). */
export interface Lengths {
    videos: number
    seconds: number
    unlengthed: number
}

/** A count that is a whole number of at least zero; a NaN, an infinity or a negative is none. */
const whole = (n: number): number => (Number.isFinite(n) ? Math.max(0, Math.floor(n)) : 0)

/** A length as the apps write it: `1h 05m`, `42m`, never under a minute, empty when there is none. */
export function lengthText(seconds: number, say: Say, num: (n: number) => string): string {
    if (!(seconds > 0)) return ''
    const total = Math.floor(seconds)
    const hours = Math.floor(total / 3600)
    const minutes = Math.floor((total % 3600) / 60)
    return hours > 0
        ? say('format.hours_minutes', { hours: num(hours), minutes: String(minutes).padStart(2, '0') })
        : say('format.minutes', { minutes: num(Math.max(1, minutes)) })
}

/** The header line, or null for a chat with nothing to count. `hidden` is the videos the size limits left out; `done` is every video loaded. */
export function chatTotalsLine(l: Lengths, hidden: number, done: boolean, say: Say, num: (n: number) => string): string | null {
    const videos = whole(l.videos)
    const left = whole(hidden)
    if (videos <= 0 && left <= 0) return null
    const count = !done
        ? say('grid.totals_so_far', { count: videos })
        : left > 0
          ? say('grid.totals_of', { shown: num(videos), total: videos + left })
          : say('grid.totals_videos', { count: videos })
    const unlengthed = Math.min(videos, whole(l.unlengthed))
    const length = videos - unlengthed > 0 ? lengthText(l.seconds, say, num) : ''
    if (!length) return count
    return say('grid.totals_with_length', { videos: count, length: !done || unlengthed > 0 ? say('grid.totals_at_least', { length }) : length })
}
