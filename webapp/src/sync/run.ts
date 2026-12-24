// One sync, as core's ResumeSync.run does it: read every copy of the file, merge it with this
// device's lists, take in what is newer, put the merge back in the same message. Pure over the
// things it needs (the file in Saved Messages, the stores, the clock), so the rules are tested
// with two fake devices; index.ts hands it the real ones.
//
// Opt in and nothing before: with the switch off a sync does nothing at all, it neither reads nor
// writes Saved Messages. A file this build cannot read, or that a newer TMPlayer wrote, is left
// alone and this device's lists are kept. More than one copy (two devices started at once) is read
// and merged in, but only the apps put it right: they merge what the web does not read (the named
// lists) before one message is left.
import { MAX_READ_BYTES, apply, clamped, decode, droppedTotal, emptyDoc, encode, merge, mergeCounting, sameLists, offers, type SyncChats, type SyncDoc } from './format.ts'
import { applyLocal, collect, earlyBase, nextBase, noBase, type Base, type Lists, type Writer } from './local.ts'
import { floodSeconds, scrub } from './retry.ts'
import { check, pullOnly, resolve, restored, snapshot, type Answer, type Choice, type Conflict } from './conflict.ts'

/** What a sync keeps between runs. */
export interface State {
    on: boolean
    /** The account the file belongs to; 0 before the first sync. */
    account: number
    /** The message the last sync used. */
    file: number
    /** When a new file was last sent: another is not sent within RESEND_GUARD_MS (Telegram may not have shown it yet). */
    sentAt: number
    base: Base
    /** The viewer's answer to the question, kept until the sync that applies it goes through (HX96 review). */
    answer?: Answer | null
}
export const freshState = (): State => ({ on: false, account: 0, file: 0, sentAt: 0, base: noBase() })

/** What a sync did, for the Settings row (ResumeSync.Outcome). */
export type Outcome =
    | { kind: 'off' }
    | { kind: 'noConnection' }
    | { kind: 'otherAccount' }
    | { kind: 'tooNew'; version: number }
    | { kind: 'unreadable' }
    | { kind: 'waitingForFile' }
    | { kind: 'twoCopies' }
    | { kind: 'done'; received: number; wrote: boolean; dropped: number }
    /** This browser and the file disagree on the main things: nothing taken in or written, the viewer is asked (HX96). */
    | { kind: 'choose'; conflict: Conflict }
    /** `where` and `code` (the step and Telegram's own words) are for the log only; `floodWaitS` a flood wait the next try waits out. */
    | { kind: 'failed'; reason: string; where?: string; code?: string; floodWaitS?: number }

export interface SyncFile {
    id: number
    date: number
    bytes: ArrayBuffer | null
    failed?: 'large' | 'download'
}

export interface Transport {
    /** `strict`: a search that fails throws rather than reading as no file. */
    files(known: number, strict?: boolean): Promise<SyncFile[]>
    write(target: number | null, bytes: Uint8Array, caption: string): Promise<{ id: number } | { gone: true }>
    remove(ids: number[]): Promise<void>
}

export interface Deps {
    now(): number
    /** This session's Telegram account. */
    account: number
    appVersion: string
    /** The words the file's caption carries after its tag. */
    caption: string
    /** This device's name as the file carries it (HX96); '' to leave it out. */
    device?: string
    state: { get(): Promise<State>; set(patch: Partial<State>): Promise<void> }
    transport: Transport
    lists(): Promise<Lists>
    writer: Writer
    /** True when the browser knows it has no connection. */
    offline(): boolean
    /** A failure in plain words. */
    humanise(e: unknown): string
    /**
     * Where the copy taken before a destructive answer is kept (SyncAnswerBackup, HX96 review): both
     * sides' main lists, put back by "Restore my lists from before". Absent keeps none.
     */
    backup?: { load(): Promise<SyncDoc | null>; save(doc: SyncDoc): Promise<void> }
}

/** A file sent within this long and not shown yet is waited for, never sent twice (ResumeSync.RESEND_GUARD_MS). */
export const RESEND_GUARD_MS = 15 * 60 * 1000
const FILE_TAG = '#TMPlayerSyncFile'

/** What one run is asked to do. */
export interface RunOptions {
    push?: boolean
    /** Writes this device's lists over a file that could not be read, which only the viewer asks for. */
    replace?: boolean
    /** The viewer's answer to the question; absent asks it when it applies. */
    choice?: Choice
    /** "Restore my lists from before": the copy taken before a destructive answer, put back. */
    restore?: SyncDoc
}

export async function runSync(d: Deps, o: RunOptions = {}): Promise<Outcome> {
    const push = o.push ?? true
    const state = await d.state.get()
    if (!state.on) return { kind: 'off' }
    if (d.offline()) return { kind: 'noConnection' }
    try {
        // Never one account's lists into another's file: off until turned on again here.
        if (state.account !== 0 && d.account !== 0 && state.account !== d.account) {
            await d.state.set({ on: false })
            return { kind: 'otherAccount' }
        }
        const now = d.now()
        const found = await d.transport.files(state.file)
        let remote: SyncDoc = emptyDoc(d.account)
        let unreadable = false
        let newest = 0
        for (const file of found) {
            if (!file.bytes || file.failed || file.bytes.byteLength > MAX_READ_BYTES) {
                if (file.failed === 'download') return { kind: 'failed', reason: d.humanise(new Error('download')), where: 'download', code: 'no bytes' }
                unreadable = true
                continue
            }
            const read = await decode(new Uint8Array(file.bytes), d.account)
            if (read.kind === 'ok') remote = mergeCounting(remote, read.doc, now).doc
            else if (read.kind === 'tooNew') newest = Math.max(newest, read.version)
            else unreadable = true
        }
        if (newest > 0) return { kind: 'tooNew', version: newest }
        if (unreadable && !o.replace) return { kind: 'unreadable' }
        // The file as read, for telling whether the write below changes it.
        const read = remote
        // "Restore my lists from before" (HX96 review): the copy joins the file as if made now.
        const putBack = o.restore && (o.restore.account === 0 || o.restore.account === d.account) ? o.restore : null
        if (putBack) remote = merge(remote, restored(putBack, now), now)

        const lists = await d.lists()
        const local = collect(lists, state.base, remote, d.account, now, d.appVersion, d.device)
        // While a question waits, what loses nothing still comes in: the newest of the entries both
        // sides hold and the marks; no removal, no write, the base as it was (HX96 review).
        const pullWhileAsked = async (): Promise<number> => {
            const sides = pullOnly(local, remote)
            const joined = merge(sides.remote, sides.local, now)
            return (await applyLocal(apply(clamped(local, now), joined), d.writer)).changes
        }
        // An answer kept from a try that did not go through stands while the file is the one it
        // answered; once another device has written it since, the question is asked again.
        const kept = state.answer ?? null
        const keptFits = kept && kept.fileAt === Math.max(0, read.updatedAt) ? kept : null
        if (kept && !keptFits && !o.choice) await d.state.set({ answer: null })
        const answer = o.choice ?? keptFits?.choice
        // The main lists differ (HX96): nothing is taken away or written until the viewer says which to keep.
        if (!answer && !putBack) {
            const conflict = check(local, remote, state.base)
            if (conflict) {
                await pullWhileAsked()
                return { kind: 'choose', conflict }
            }
        }
        const destructive = answer === 'here' || answer === 'there'
        // A pull alone never applies an answer that takes entries away: the next full sync does, with its copy first.
        if (destructive && !push) return { kind: 'done', received: await pullWhileAsked(), wrote: false, dropped: 0 }
        if (destructive && d.backup) {
            // Both sides' main lists, kept before anything goes, by the first try of this answer only.
            const answeredAt = keptFits?.answeredAt ?? now
            const before = await d.backup.load().catch(() => null)
            if (!before || before.updatedAt < answeredAt) await d.backup.save(snapshot(local, remote, now)).catch(() => {})
        }
        const sides = resolve(answer ?? 'merge', local, remote, now)
        const { doc: merged, dropped } = mergeCounting(sides.remote, sides.local, now)
        // The local times compared are the clamped ones, as in the merge and in the apps.
        const change = apply(clamped(local, now), merged)
        const applied = await applyLocal(change, d.writer)
        // The named lists the file holds (the apps' and other tabs'), joined into this device's.
        if (merged.lists !== undefined && d.writer.mergeLists) applied.changes += await d.writer.mergeLists(merged.lists)
        // What changed here because of the file, and nothing else, until the write below goes through:
        // a removal made here since the last push is still told then.
        await d.state.set({ base: earlyBase(state.base, change, applied.resumed) })
        const received = applied.changes
        if (!push) return { kind: 'done', received, wrote: false, dropped: 0 }

        const encoded = await encode({ ...merged, account: d.account, updatedAt: now, appVersion: d.appVersion, ...(d.device ? { device: d.device } : {}) })
        // One copy is the apps' to tidy up; a file that reads and says what it said is not written again.
        const changed = found.length === 0 || unreadable || !sameLists(read, encoded.doc)
        const caption = `${FILE_TAG}\n${d.caption}`
        let wrote = false
        // The switch may have been turned off (or the file deleted) since this sync began: nothing is written then.
        if (changed && !(await d.state.get()).on) return { kind: 'off' }
        if (found.length > 1 && !o.replace) {
            // Taken in, but not written: the apps merge what the web does not read before one copy is left.
            await d.state.set({ base: nextBase(local, change, applied.resumed, now), account: d.account })
            return { kind: 'twoCopies' }
        }
        if (changed && found.length <= 1) {
            const target = found[0]?.id ?? null
            let id: number | null = null
            if (target !== null) {
                const edited = await d.transport.write(target, encoded.bytes, caption)
                if ('id' in edited) id = edited.id
            }
            // No file yet, or deleted since it was read: sent once, and not again until Telegram has shown it.
            if (id === null) {
                const fresh = await d.state.get()
                if (!fresh.on) return { kind: 'off' }
                if (now - fresh.sentAt >= 0 && now - state.sentAt < RESEND_GUARD_MS) return { kind: 'waitingForFile' }
                await d.state.set({ sentAt: now, file: 0 })
                const sent = await d.transport.write(null, encoded.bytes, caption)
                if ('id' in sent) id = sent.id
            }
            if (id !== null) {
                await d.state.set({ file: id })
                wrote = true
            }
        } else if (changed && o.replace) {
            // The viewer asked to replace what could not be read: this device's lists go over the first copy, the rest go.
            await d.transport.write(found[0].id, encoded.bytes, `${FILE_TAG}\n${d.caption}`)
            await d.transport.remove(found.slice(1).map((f) => f.id))
            await d.state.set({ file: found[0].id })
            wrote = true
        }
        // What this device held as the file was read, as changed by the file; the answer kept for a retry has done its work.
        await d.state.set({ base: nextBase(local, change, applied.resumed, now), account: d.account, ...(kept ? { answer: null } : {}) })
        return { kind: 'done', received, wrote, dropped: droppedTotal(dropped) + droppedTotal(encoded.dropped) }
    } catch (e) {
        if (d.offline()) return { kind: 'noConnection' }
        const err = e as { text?: string; message?: string } | null
        return { kind: 'failed', reason: d.humanise(e), where: 'run', code: scrub(err?.text ?? err?.message ?? e), floodWaitS: floodSeconds(e) }
    }
}

/** A state as kept: the switch is on only when it says `true`, anything missing or of another type reads as the default. */
export function parseState(saved: unknown): State | null {
    if (!saved || typeof saved !== 'object') return null
    const s = saved as Partial<State>
    const fresh = freshState()
    const nums = (v: unknown) => (Array.isArray(v) ? v.filter((x): x is number => typeof x === 'number') : [])
    const keys = (v: unknown) => (Array.isArray(v) ? v.filter((x): x is string => typeof x === 'string') : [])
    return {
        on: s.on === true,
        account: typeof s.account === 'number' ? s.account : fresh.account,
        file: typeof s.file === 'number' ? s.file : fresh.file,
        sentAt: typeof s.sentAt === 'number' ? s.sentAt : fresh.sentAt,
        base: { resumeKeys: keys(s.base?.resumeKeys), favourites: nums(s.base?.favourites), at: typeof s.base?.at === 'number' ? s.base.at : 0 },
        answer: parseAnswer(s.answer),
    }
}

/** A kept answer, or null for anything that is not one this build wrote. */
export function parseAnswer(v: unknown): Answer | null {
    if (!v || typeof v !== 'object') return null
    const a = v as Partial<Answer>
    if (a.choice !== 'merge' && a.choice !== 'here' && a.choice !== 'there') return null
    const time = (n: unknown) => typeof n === 'number' && Number.isFinite(n) && n >= 0
    if (!time(a.fileAt) || !time(a.answeredAt)) return null
    return { choice: a.choice, fileAt: a.fileAt as number, answeredAt: a.answeredAt as number }
}

/**
 * Home's one look for another device's sync file (UX-C): whether there is one, and the chats chosen
 * in it. Reads only. Null when any read failed: nothing is kept, and it is looked for again.
 */
export async function lookForFile(d: Pick<Deps, 'account' | 'now' | 'transport'>): Promise<{ found: boolean; chats: SyncChats | null } | null> {
    try {
        const files = await d.transport.files(0, true)
        if (files.some((f) => f.failed === 'download')) return null
        let remote: SyncDoc = emptyDoc(d.account)
        let found = false
        for (const file of files) {
            if (!file.bytes || file.failed || file.bytes.byteLength > MAX_READ_BYTES) continue
            const read = await decode(new Uint8Array(file.bytes), d.account)
            // A newer format: nothing of this account's files is offered.
            if (read.kind === 'tooNew') return { found: false, chats: null }
            if (read.kind === 'ok') {
                found = true
                remote = merge(remote, read.doc, d.now())
            }
        }
        return { found, chats: remote.chats && offers(remote.chats) ? remote.chats : null }
    } catch {
        return null
    }
}

/**
 * The choice of chats another device put in the file, for the offer at the chat question
 * (ResumeSync.offeredChats). Reads only, sync on or off. Null on anything that goes wrong.
 */
export async function peekChats(d: Pick<Deps, 'account' | 'now' | 'transport'>): Promise<SyncChats | null> {
    try {
        let remote: SyncDoc = emptyDoc(d.account)
        for (const file of await d.transport.files(0)) {
            if (!file.bytes || file.failed || file.bytes.byteLength > MAX_READ_BYTES) continue
            const read = await decode(new Uint8Array(file.bytes), d.account)
            if (read.kind === 'tooNew') return null
            if (read.kind === 'ok') remote = merge(remote, read.doc, d.now())
        }
        return remote.chats && offers(remote.chats) ? remote.chats : null
    } catch {
        return null
    }
}
