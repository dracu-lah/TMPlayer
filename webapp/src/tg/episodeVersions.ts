// The quality versions of one episode (issue #43), read off the rules the apps run (WebRules'
// `episodeVersions`, the Kotlin EpisodeVersions): which files are one episode is the shelf's grouping
// (`episode.copies`), the order and the labels are the rules'. Pure over the rules and the state's two
// maps, so episodeVersions.test.ts runs it on plain data and on the real rules alike.
import type { Rules, Video } from '../rules'
import type { EpisodeRef, EpisodeVersionRef, VideoItem } from './types'

/** The most versions one episode lists: a post forwarded a thousand times is not a thousand choices. */
export const MAX_VERSIONS = 60

type VersionRules = Pick<Rules, 'episodeVersions'> & Partial<Pick<Rules, 'copyFacts'>>

/**
 * The versions of the episode whose files are `copies` (their ids, the listed one first), best
 * first, each with its file. Empty for one file or none, and for a rule that throws or answers
 * garbage: the row then plays its listed file as it always did, never an error.
 */
export function versionsOf(r: VersionRules, videos: ReadonlyMap<string, Video>, items: ReadonlyMap<string, VideoItem>, episode: { copies: readonly string[] }): EpisodeVersionRef[] {
    const ids = Array.isArray(episode.copies) ? episode.copies : []
    if (ids.length < 2) return []
    const files: Video[] = []
    const seen = new Set<string>()
    for (const id of ids) {
        const v = typeof id === 'string' && !seen.has(id) ? videos.get(id) : undefined
        if (v) (seen.add(v.id), files.push(v))
        if (files.length >= MAX_VERSIONS) break
    }
    if (files.length < 2) return []
    let ordered: ReturnType<VersionRules['episodeVersions']>
    try {
        ordered = r.episodeVersions(files)
    } catch {
        return []
    }
    if (!Array.isArray(ordered)) return []
    const out: EpisodeVersionRef[] = []
    for (const v of ordered) {
        const item = typeof v?.id === 'string' ? items.get(v.id) : undefined
        if (!item) continue
        let facts: string[] = []
        try {
            facts = r.copyFacts?.(videos.get(v.id)!) ?? []
        } catch {
            // No meanings for this one; the version itself is still offered.
        }
        out.push({ ...(Array.isArray(facts) && facts.length ? { facts } : {}), item, label: typeof v.label === 'string' && v.label ? v.label : '?', height: typeof v.height === 'number' ? v.height : null, otherLanguage: v.otherLanguage === true })
    }
    return out.length < 2 ? [] : out
}

/** How many versions the chip says: those in the lead's audio language (a dub is listed in the picker, never counted); 1 means no chip. */
export function versionCount(versions: readonly EpisodeVersionRef[] | undefined): number {
    if (!versions || versions.length < 2) return 1
    return Math.max(1, versions.filter((v) => !v.otherLanguage).length)
}

const keyOf = (v: { chatId: number; messageId: number }) => `${v.chatId}:${v.messageId}`

/**
 * The version a row plays and its picker marks: the one the viewer chose for this episode on this
 * browser (`chosen` is their choices, newest first, as the store keeps them), else the listed file
 * (`episode.item`, the show's own choice). A choice gone from the versions (a deleted post) falls
 * through.
 */
export function playing(episode: Pick<EpisodeRef, 'item' | 'versions'>, chosen: readonly string[]): VideoItem {
    if (!episode.versions || episode.versions.length < 2 || !chosen.length) return episode.item
    const byKey = new Map(episode.versions.map((v) => [keyOf(v.item), v.item]))
    for (const key of chosen) {
        const hit = byKey.get(key)
        if (hit) return hit
    }
    return episode.item
}

/** The label of `item` among the versions, "" where it is not one of them. */
export function labelOf(versions: readonly EpisodeVersionRef[] | undefined, item: VideoItem): string {
    const key = keyOf(item)
    return versions?.find((v) => keyOf(v.item) === key)?.label ?? ''
}

/**
 * The episodes as the list shows them. Grouped (the setting "Group versions of an episode", on by
 * default) they are as they are; ungrouped every version is a row of its own, the best first, each
 * holding only itself, so no chip is drawn and its label still shows.
 */
export function rowsOf(episodes: readonly EpisodeRef[], group: boolean): EpisodeRef[] {
    if (group || !episodes.some((e) => (e.versions?.length ?? 0) > 1)) return [...episodes]
    return episodes.flatMap((e) => ((e.versions?.length ?? 0) > 1 ? e.versions.map((v) => ({ ...e, item: v.item, versions: [v] })) : [e]))
}

/**
 * Every file the episode is watched or marked in: its versions, or just its own file. Marking an
 * episode watched, by hand or at the end of playback, writes all of them, so each version shows
 * watched; deleting is no business of the web page, and never goes by this list.
 */
export function wholeEpisode(episode: Pick<EpisodeRef, 'item' | 'versions'>): VideoItem[] {
    return episode.versions && episode.versions.length > 1 ? episode.versions.map((v) => v.item) : [episode.item]
}

/** Whether the episode shows watched: any of its versions is. */
export function watchedAny(episode: Pick<EpisodeRef, 'item' | 'versions'>, watched: ReadonlySet<string>): boolean {
    return wholeEpisode(episode).some((v) => watched.has(keyOf(v)))
}

/** The furthest any version of the episode got, 0 to 1 (undefined for none started), as the apps' pointOf. */
export function furthest(episode: Pick<EpisodeRef, 'item' | 'versions'>, progress: (v: VideoItem) => number | undefined): number | undefined {
    let best: number | undefined
    for (const v of wholeEpisode(episode)) {
        const p = progress(v)
        if (typeof p === 'number' && Number.isFinite(p) && (best === undefined || p > best)) best = p
    }
    return best
}

/**
 * The other versions of the episode `item` is a version of, found in the watch page's seasons; empty
 * where `item` is not a version of an episode with others. Walks the seasons once, so the caller keeps
 * the answer.
 */
export function siblingsOf(info: { seasons: readonly { episodes: readonly Pick<EpisodeRef, 'item' | 'versions'>[] }[] } | null | undefined, item: Pick<VideoItem, 'chatId' | 'messageId'>): VideoItem[] {
    const mine = keyOf(item)
    for (const season of info?.seasons ?? []) {
        for (const e of season.episodes) {
            if ((e.versions?.length ?? 0) < 2) continue
            if (e.versions.some((v) => keyOf(v.item) === mine)) return e.versions.map((v) => v.item).filter((v) => keyOf(v) !== mine)
        }
    }
    return []
}
