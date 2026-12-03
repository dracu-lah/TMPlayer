// When this browser's lists and the sync file disagree on the main things, the viewer is asked which
// to keep (HX96), as core's SyncConflicts does: the first sync of a browser with lists of its own,
// when each side holds something the other lacks, or any later sync with BIG or more such entries
// on each side. Asked about: Continue watching, Watch later and favourite chats. Watched marks,
// bookmarks and corrections always merge.
import { MAX_SKEW_MS, NAME_MAX, keyOf, laterId, type Removal, type SyncDoc, type SyncList } from './format.ts'
import type { Base } from './local.ts'

export type Choice = 'merge' | 'here' | 'there'

export interface Side {
    resume: number
    later: number
    favourites: number
}

export interface Conflict {
    /** The device that wrote the file last; '' when not known. */
    device: string
    /** When it did. */
    at: number
    here: Side
    there: Side
    firstSync: boolean
}

/** Entries only one side has, on each side, for a later sync to ask. */
export const BIG = 10

const keys = (d: SyncDoc): Set<string> => {
    const out = new Set<string>()
    for (const r of d.resume) out.add(`resume|${keyOf(r.chat, r.msg)}`)
    for (const l of d.later) out.add(`later|${laterId(l)}`)
    for (const id of d.favourites.keys()) out.add(`favourite|${id}`)
    return out
}

const side = (d: SyncDoc): Side => ({ resume: d.resume.length, later: d.later.length, favourites: d.favourites.size })

export function check(local: SyncDoc, remote: SyncDoc, base: Base): Conflict | null {
    const here = keys(local)
    const there = keys(remote)
    if (here.size === 0 || there.size === 0) return null
    const removedThere = new Set(remote.removed.map((r) => `${r.list}|${r.key}`))
    const removedHere = new Set(local.removed.map((r) => `${r.list}|${r.key}`))
    const onlyHere = [...here].filter((k) => !there.has(k) && !removedThere.has(k)).length
    const onlyThere = [...there].filter((k) => !here.has(k) && !removedHere.has(k)).length
    const firstSync = !(base.at > 0)
    const ask = firstSync ? onlyHere > 0 && onlyThere > 0 : onlyHere >= BIG && onlyThere >= BIG
    if (!ask) return null
    return { device: (remote.device ?? '').trim().slice(0, NAME_MAX), at: Math.max(0, remote.updatedAt), here: side(local), there: side(remote), firstSync }
}

/** A removal for every main entry of `doc` whose key is not in `keep`, newer than the entry, never past the clock's slack. */
function removalsFor(doc: SyncDoc, keep: Set<string>, now: number): Removal[] {
    const limit = now + MAX_SKEW_MS
    const at = (entry: number) => Math.min(Math.max(now, entry + 1), limit)
    const out: Removal[] = []
    const add = (list: SyncList, key: string, entry: number) => {
        if (!keep.has(`${list}|${key}`)) out.push({ list, key, at: at(entry) })
    }
    for (const r of doc.resume) add('resume', keyOf(r.chat, r.msg), r.updatedAt)
    for (const l of doc.later) add('later', laterId(l), l.addedAt)
    for (const [id, starred] of doc.favourites) add('favourite', String(id), starred)
    return out
}

/** The two sides as the merge is to see them for `choice` (SyncConflicts.resolve). */
export function resolve(choice: Choice, local: SyncDoc, remote: SyncDoc, now: number): { local: SyncDoc; remote: SyncDoc } {
    if (choice === 'here') return { local, remote: { ...remote, removed: [...remote.removed, ...removalsFor(remote, keys(local), now)] } }
    if (choice === 'there') return { local: { ...local, removed: [...local.removed, ...removalsFor(local, keys(remote), now)] }, remote }
    return { local, remote }
}
