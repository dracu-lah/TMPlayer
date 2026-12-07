// When this browser's lists and the sync file disagree on the main things, the viewer is asked which
// to keep (HX96), as core's SyncConflicts does: the first sync of a browser with lists of its own,
// when each side holds something the other lacks, or any later sync with BIG or more such entries
// on each side. Asked about: Continue watching, Watch later and favourite chats. Watched marks,
// bookmarks and corrections always merge.
import { MAX_SKEW_MS, NAME_MAX, emptyDoc, keyOf, laterId, merge, type Removal, type SyncDoc, type SyncList } from './format.ts'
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
    /** What only this browser holds and what only the file holds: what each destructive answer takes from every device (HX96 review). */
    onlyHere?: Side
    onlyThere?: Side
}

/** The viewer's answer kept until the sync that applies it goes through (SyncAnswer): `fileAt` is the time of the file it answered. */
export interface Answer {
    choice: Choice
    fileAt: number
    answeredAt: number
}

/** What `choice` takes away from every device: the side that loses, counted, or that whole side when the count is not known. */
export function removes(c: Conflict, choice: Choice): Side {
    if (choice === 'here') return c.onlyThere ?? c.there
    if (choice === 'there') return c.onlyHere ?? c.here
    return { resume: 0, later: 0, favourites: 0 }
}

/** Whether `choice` asks once more before it is done: it takes something from every device. */
export const confirms = (c: Conflict, choice: Choice): boolean => {
    const s = removes(c, choice)
    return choice !== 'merge' && s.resume + s.later + s.favourites > 0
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
const sideOf = (keys: string[]): Side => ({
    resume: keys.filter((k) => k.startsWith('resume|')).length,
    later: keys.filter((k) => k.startsWith('later|')).length,
    favourites: keys.filter((k) => k.startsWith('favourite|')).length,
})

export function check(local: SyncDoc, remote: SyncDoc, base: Base): Conflict | null {
    const here = keys(local)
    const there = keys(remote)
    if (here.size === 0 || there.size === 0) return null
    const removedThere = new Set(remote.removed.map((r) => `${r.list}|${r.key}`))
    const removedHere = new Set(local.removed.map((r) => `${r.list}|${r.key}`))
    const onlyHere = [...here].filter((k) => !there.has(k) && !removedThere.has(k))
    const onlyThere = [...there].filter((k) => !here.has(k) && !removedHere.has(k))
    const firstSync = !(base.at > 0)
    const ask = firstSync ? onlyHere.length > 0 && onlyThere.length > 0 : onlyHere.length >= BIG && onlyThere.length >= BIG
    if (!ask) return null
    return {
        device: (remote.device ?? '').trim().slice(0, NAME_MAX),
        at: Math.max(0, remote.updatedAt),
        here: side(local),
        there: side(remote),
        firstSync,
        onlyHere: sideOf(onlyHere),
        onlyThere: sideOf(onlyThere),
    }
}

/**
 * The two sides for a sync while a question waits (SyncConflicts.pullOnly): of the main lists only the
 * entries both hold (the newest wins), every other list joins, no removal is taken in or written.
 */
export function pullOnly(local: SyncDoc, remote: SyncDoc): { local: SyncDoc; remote: SyncDoc } {
    const here = keys(local)
    return {
        local: { ...local, removed: [] },
        remote: {
            ...remote,
            resume: remote.resume.filter((r) => here.has(`resume|${keyOf(r.chat, r.msg)}`)),
            later: remote.later.filter((l) => here.has(`later|${laterId(l)}`)),
            favourites: new Map([...remote.favourites].filter(([id]) => here.has(`favourite|${id}`))),
            removed: [],
        },
    }
}

/** The main lists of both sides, the newest of each, no removals: the copy kept before a destructive answer (SyncConflicts.snapshot). */
export function snapshot(local: SyncDoc, remote: SyncDoc, now: number): SyncDoc {
    const main = (d: SyncDoc): SyncDoc => ({ ...emptyDoc(d.account), resume: d.resume, later: d.later, favourites: d.favourites })
    return { ...merge(main(local), main(remote), now), account: local.account, updatedAt: now }
}

/** The copy as a restore offers it to the merge: every entry dated just now, the order kept (SyncConflicts.restored). */
export function restored(copy: SyncDoc, now: number): SyncDoc {
    return {
        ...emptyDoc(copy.account),
        updatedAt: now,
        resume: [...copy.resume].sort((a, b) => b.updatedAt - a.updatedAt).map((r, i) => ({ ...r, updatedAt: now - i })),
        later: [...copy.later].sort((a, b) => b.addedAt - a.addedAt).map((l, i) => ({ ...l, addedAt: now - i })),
        favourites: new Map([...copy.favourites.keys()].map((id) => [id, now] as const)),
    }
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
