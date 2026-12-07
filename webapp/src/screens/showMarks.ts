// A show's Mark as watched (HX20), the web twin of core's ShowMarks: what the episodes list offers
// for the season shown and the whole show, each line naming how many episodes it changes.

export interface MarkEpisode {
    chatId: number
    messageId: number
}

export interface MarkSeason<E extends MarkEpisode> {
    number: number
    episodes: readonly E[]
}

export interface MarkChoice<E extends MarkEpisode> {
    scope: 'season' | 'show' | 'through' | 'following'
    watched: boolean
    /** The season's number for a season's line, else null. */
    season: number | null
    episodes: E[]
}

const key = (e: MarkEpisode) => `${e.chatId}:${e.messageId}`

/**
 * The lines for [season] of [seasons], in the order the apps offer them: the season first, then
 * the whole show when it has more than that season; each only when it would change something
 * (watched while some is unwatched, unwatched while some is watched).
 */
export function showChoices<E extends MarkEpisode>(seasons: readonly MarkSeason<E>[], season: MarkSeason<E> | undefined, watched: ReadonlySet<string>): MarkChoice<E>[] {
    const whole = seasons.flatMap((s) => [...s.episodes])
    const isWatched = (e: E) => watched.has(key(e))
    const wholeTodo = whole.filter((e) => !isWatched(e))
    const wholeDone = whole.filter(isWatched)
    const several = !season || seasons.length > 1
    const out: MarkChoice<E>[] = []
    if (season) {
        const todo = season.episodes.filter((e) => !isWatched(e))
        const done = season.episodes.filter(isWatched)
        if (todo.length) out.push({ scope: 'season', watched: true, season: season.number, episodes: todo })
        if (several && wholeTodo.length) out.push({ scope: 'show', watched: true, season: null, episodes: wholeTodo })
        if (done.length) out.push({ scope: 'season', watched: false, season: season.number, episodes: done })
        if (several && wholeDone.length) out.push({ scope: 'show', watched: false, season: null, episodes: wholeDone })
    } else {
        if (wholeTodo.length) out.push({ scope: 'show', watched: true, season: null, episodes: wholeTodo })
        if (wholeDone.length) out.push({ scope: 'show', watched: false, season: null, episodes: wholeDone })
    }
    return out
}

/** The season specials are filed under, a run of their own for an episode's lines. */
const SPECIALS = 0

/**
 * An episode's own lines (HX108), the twin of core's ShowMarks.around: Mark this and earlier as
 * watched and Mark following as watched, each only when it would change something and each naming
 * its episodes. The order is the page's: the seasons as given, an episode list in its own order.
 * Episodes already watched are left out, so their day is not touched. Specials are a run of their
 * own; a show of one episode, or the first episode's "earlier", offers nothing.
 */
export function episodeChoices<E extends MarkEpisode>(seasons: readonly MarkSeason<E>[], anchor: E, watched: ReadonlySet<string>): MarkChoice<E>[] {
    const special = seasons.find((s) => s.episodes.some((e) => key(e) === key(anchor)))?.number === SPECIALS
    const run = seasons.filter((s) => (s.number === SPECIALS) === special).flatMap((s) => [...s.episodes])
    const at = run.findIndex((e) => key(e) === key(anchor))
    if (run.length < 2 || at < 0) return []
    const todo = (list: E[]) => list.filter((e) => !watched.has(key(e)))
    const before = todo(run.slice(0, at))
    const through = [...before, ...todo([run[at]])]
    const following = todo(run.slice(at + 1))
    const out: MarkChoice<E>[] = []
    if (before.length) out.push({ scope: 'through', watched: true, season: null, episodes: through })
    if (following.length) out.push({ scope: 'following', watched: true, season: null, episodes: following })
    return out
}
