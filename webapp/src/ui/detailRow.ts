// What a detail row (the Details layout) writes about a video, cleaned: the apps' DetailRowFacts.
// Everything here comes from outside (a file name, TMDB's answer kept in the browser), so each value
// is checked and a bad one is left out, never drawn as a gap or a placeholder. Pure, so it runs under `node --test`.

export const MAX_GENRES = 3
export const GENRE_CHARS = 24
export const STORY_CHARS = 600
export const CERTIFICATION_CHARS = 8

/** A release year in a range a film can have, else null. */
export function cleanYear(year: unknown): number | null {
    return typeof year === 'number' && Number.isInteger(year) && year >= 1888 && year <= 2100 ? year : null
}

/** A story as one tidy paragraph: control characters and runs of blanks folded, capped, or null when nothing is left. */
export function cleanStory(story: unknown): string | null {
    if (typeof story !== 'string') return null
    // Only the head is looked at: a caption of a million characters is cut before it is folded.
    // eslint-disable-next-line no-control-regex
    const text = story.slice(0, STORY_CHARS * 4).replace(/[\u0000-\u001f\u007f]+/g, ' ').replace(/\s+/g, ' ').trim()
    return text ? text.slice(0, STORY_CHARS).trimEnd() : null
}

/** Up to three genres, each trimmed and short, none twice; anything that is not text is skipped. */
export function cleanGenres(genres: unknown): string[] {
    if (!Array.isArray(genres)) return []
    const out: string[] = []
    for (const g of genres.slice(0, 50)) {
        if (typeof g !== 'string') continue
        const name = g.replace(/\s+/g, ' ').trim()
        if (!name || name.length > GENRE_CHARS || out.some((o) => o.toLowerCase() === name.toLowerCase())) continue
        out.push(name)
        if (out.length === MAX_GENRES) break
    }
    return out
}

/** A rating out of ten as "7.8", or null for none: zero, negative, beyond ten and not-a-number are no score. */
export function scoreText(score: unknown, locale = 'en'): string | null {
    return typeof score === 'number' && Number.isFinite(score) && score > 0 && score <= 10 ? new Intl.NumberFormat(locale, { minimumFractionDigits: 1, maximumFractionDigits: 1 }).format(score) : null
}

/** A certification ("PG-13") as short text, or null. */
export function cleanCertification(c: unknown): string | null {
    if (typeof c !== 'string') return null
    const text = c.trim()
    return text && text.length <= CERTIFICATION_CHARS ? text : null
}

/** A runtime in minutes, whole and plausible (under a day), else null. */
export function cleanRuntime(minutes: unknown): number | null {
    return typeof minutes === 'number' && Number.isFinite(minutes) && minutes >= 1 && minutes < 24 * 60 ? Math.round(minutes) : null
}

/** A fraction of a video watched, from 0 to 1; anything else is "not started". */
export function cleanFraction(f: unknown): number {
    return typeof f === 'number' && Number.isFinite(f) ? Math.min(1, Math.max(0, f)) : 0
}

/** The row's progress chip: none when not started, "watched" from 97%, else the percent. */
export function progressChip(fraction: unknown): { kind: 'none' } | { kind: 'watched' } | { kind: 'left'; percent: number } {
    const f = cleanFraction(fraction)
    if (f <= 0.005) return { kind: 'none' }
    if (f >= 0.97) return { kind: 'watched' }
    return { kind: 'left', percent: Math.round(f * 100) }
}

/** How many rows go across `width` px: a row is never narrower than `min`, and three is the most. */
export function rowColumns(width: number, min: number, gap: number): number {
    if (!Number.isFinite(width) || width <= 0) return 1
    return Math.min(3, Math.max(1, Math.floor((width + gap) / (min + gap))))
}
