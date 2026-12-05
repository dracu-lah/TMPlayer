// "Choose the right poster" (the apps' corrections): the TMDB title picked for a video.
import { createSignal } from 'solid-js'
import { decodeMatch, encodePick, NO_MATCH, type Pick } from '../pick'
import { allEntries, id, remove, write } from './kv'

// One stored line per video as the apps keep a correction (`fix:<chat>:<message>` = `tmdb=film:123`,
// or `wrong` for "No match"), on this device and in the sync file.

const [picks, setPicks] = createSignal<ReadonlyMap<string, Pick>>(new Map())
export { picks, setPicks }

/** The title picked for a video, or undefined for none. Reactive: a pick redraws what read it. */
export const pickOf = (chatId: number, messageId: number): Pick | undefined => picks().get(id(chatId, messageId))

/** "No match" (the apps' Wrong match): the videos that get no poster or overview, by `chat:message`. */
const [noMatch, setNoMatchIds] = createSignal<ReadonlySet<string>>(new Set())
export { noMatch, setNoMatchIds }

/** Whether the viewer said `chatId:messageId` has no match. Reactive. */
export const noMatchOf = (chatId: number, messageId: number): boolean => noMatch().has(id(chatId, messageId))

/**
 * "No match" for each of `videos` (on), or back to automatic (off). On drops a pick, as the apps'
 * withWrongMatch does, so a video never holds both.
 */
export function setNoMatch(videos: readonly { chatId: number; messageId: number }[], on: boolean) {
    const nextPicks = new Map(picks())
    const next = new Set(noMatch())
    for (const v of videos) {
        const key = id(v.chatId, v.messageId)
        if (on) {
            nextPicks.delete(key)
            next.add(key)
            write(`fix:${key}`, NO_MATCH)
            write(`fixat:${key}`, Date.now())
        } else if (next.delete(key)) {
            remove(`fixat:${key}`)
            remove(`fix:${key}`)
        }
    }
    setPicks(nextPicks)
    setNoMatchIds(next)
}

/**
 * Picks `pick` for each of `videos` (the video, its copies, and the others of its title when the
 * viewer asked for them), or takes the picks off with null: back to the name's own match.
 */
export function setPick(videos: readonly { chatId: number; messageId: number }[], pick: Pick | null) {
    const next = new Map(picks())
    // A pick (or back to automatic) lifts "No match", as the apps' withPick does.
    const none = new Set(noMatch())
    for (const v of videos) {
        const key = id(v.chatId, v.messageId)
        const wasNone = none.delete(key)
        if (pick) {
            next.set(key, pick)
            write(`fix:${key}`, encodePick(pick))
            write(`fixat:${key}`, Date.now())
        } else if (next.delete(key) || wasNone) {
            remove(`fixat:${key}`)
            remove(`fix:${key}`)
        }
    }
    setPicks(next)
    setNoMatchIds(none)
}

export async function loadPicks() {
    const stored = await allEntries<unknown>('fix:')
    const found = new Map<string, Pick>()
    const none = new Set<string>()
    for (const [key, text] of stored) {
        const match = decodeMatch(text)
        if (match === 'none') none.add(key.slice('fix:'.length))
        else if (match) found.set(key.slice('fix:'.length), match)
    }
    setPicks(found)
    setNoMatchIds(none)
}
