// Sync across my devices (the apps' ResumeSync) for the web: the switch, the schedule, the
// status line and the question Home asks once. The rules are in format.ts, local.ts and run.ts; this
// file joins them to the stores, the worker and the page.
//
// Off by default, and while it is off nothing is read from or written to Saved Messages. Turning
// it on is the viewer's own act: the switch in Settings, Privacy and lock, or "Yes, keep it" on
// the card Home shows once.
import { setSyncedFix } from '../store/copies'
import { createRoot, createSignal } from 'solid-js'
import { api, errorText } from '../tg/rpc'
import { me } from '../session'
import { names, writesOpen } from '../accounts'
import { language, t } from '../i18n'
import { MAX_BYTES, REMOVAL_DAYS, decode, encode, type SyncChats, type SyncDoc } from './format'
import { freshState, lookForFile, parseState, peekChats, runSync, type Deps, type Outcome, type RunOptions, type State } from './run'
import { MIN_GAP_MS, writePace } from './schedule.ts'
import { after, failing, holdUntil, readTiming, scrub, type Timing } from './retry'
import { log } from '../logs'
import type { Choice, Conflict } from './conflict'
import { oneAtATime } from './queue'
import type { Lists, Writer } from './local'
import { ADDED_AT } from '../store/chats'
import type { VideoItem } from '../tg/types'
import {
    kvRead,
    kvRemove,
    kvWrite,
    addedIds,
    addedMode,
    laterList,
    namedListsDoc,
    onListsChanged,
    resumes,
    syncDropLater,
    syncDropResume,
    syncDropStar,
    syncDropWatched,
    syncMergeLists,
    syncPicks,
    syncPutLater,
    syncPutPick,
    syncPutTitle,
    syncPutResume,
    syncPutStar,
    syncPutWatched,
    syncStars,
    syncTitles,
    syncTitleTombs,
    syncTombs,
    syncWrote,
    watchedList,
} from '../store'

const STATE_KEY = 'sync:state'
const STATUS_KEY = 'sync:status'
const CARD_KEY = 'sync:card'
const VISITS_KEY = 'sync:card:visits'
const LOOKED_KEY = 'sync:card:looked'
/** The chats that one look found chosen on the other device. */
const OFFER_KEY = 'sync:card:offer'
/** The visits to Home the question is shown on before it is left to Settings. */
const MAX_VISITS = 3
/** The copy of both sides' main lists taken before a destructive answer (SyncAnswerBackup), in IndexedDB. */
const BACKUP_KEY = 'sync:before'
/** How long that copy is kept. */
export const BACKUP_KEEP_MS = 30 * 24 * 60 * 60 * 1000

/** SyncScheduler's: the first run after the app opens, how long saves settle, the shortest gap between runs. */
export const START_DELAY_MS = 8_000
export const SETTLE_MS = 20_000
export const LEAVE_SETTLE_MS = 2_000
export { MIN_GAP_MS }
export const LEAVE_GAP_MS = 30 * 1000

/** What the last run came to, for the Settings row (SyncStatus), and when it tries again by itself (T11). */
export interface Status extends Timing {
    kind: 'done' | 'noConnection' | 'waitingForFile' | 'twoCopies' | 'failed' | 'unreadable' | 'tooNew' | 'otherAccount' | 'choose'
    at: number
    received: number
    dropped: number
    detail: string
    /** When a run last went through, kept over the failures after it ("Last synced"); 0 before any. */
    lastOk?: number
    /** The step and Telegram's code of a failure, scrubbed, for the log only. */
    cause?: string
}

const [state, setState] = createRoot(() => createSignal<State>(freshState()))
const [status, setStatus] = createRoot(() => createSignal<Status | null>(null))
const [running, setRunning] = createRoot(() => createSignal(false))
const [cardSeen, setCardSeen] = createRoot(() => createSignal(true))
const [loaded, setLoaded] = createRoot(() => createSignal(false))
const [visits, setVisits] = createRoot(() => createSignal(0))
const [found, setFound] = createRoot(() => createSignal(false))
const [foundChats, setFoundChats] = createRoot(() => createSignal<SyncChats | null>(null))
let visitCounted = false

/** The switch: on only once the viewer turned it on. */
export const syncOn = () => state().on
export const syncStatus = status
export const syncRunning = running
/** A file was ever written or its account noted: "Turn off and delete" has something to delete. */
export const syncHasFile = () => state().file !== 0 || state().account !== 0

/** Reads what was kept: the switch, the last status, whether Home asked already. Called once at start. */
export async function loadSync(): Promise<void> {
    const saved = readShared() ?? parseState(await kvRead<State>(STATE_KEY))
    if (saved) setState(saved)
    const last = await kvRead<Status>(STATUS_KEY)
    if (last && typeof last === 'object' && typeof last.at === 'number') {
        // Times and counts as a run could have set them: a garbage record never holds the sync for long.
        const kept: Status = { ...last, ...readTiming(last), cause: scrub(last.cause) }
        setStatus(kept)
        if (kept.kind !== 'done') logStatus('stored', kept)
    }
    setCardSeen((await kvRead<boolean>(CARD_KEY)) === true)
    const seen = await kvRead<number>(VISITS_KEY)
    setVisits(typeof seen === 'number' && seen > 0 ? seen : 0)
    setFound((await kvRead<string>(LOOKED_KEY)) === 'found')
    const offer = await kvRead<SyncChats>(OFFER_KEY)
    setFoundChats(offer && Array.isArray(offer.ids) && Array.isArray(offer.folders) ? offer : null)
    setLoaded(true)
}

/**
 * The state is also kept in localStorage, which every tab of this site shares: the switch and the
 * file a tab last used are read from there before each run, and a change in another tab arrives as
 * a `storage` event, so a tab that was open when the switch was turned off does not sync on.
 */
// Per profile (HX88): the adopted profile's keeps its name.
const SHARED_KEY = names.syncShared
function readShared(): State | null {
    try {
        return parseState(JSON.parse(localStorage.getItem(SHARED_KEY) ?? 'null'))
    } catch {
        return null
    }
}

async function patch(p: Partial<State>) {
    // A run that ends after the page began leaving its profile (HX88) writes nothing of it.
    if (!writesOpen()) return
    const next = { ...(readShared() ?? state()), ...p }
    setState(next)
    kvWrite(STATE_KEY, next)
    try {
        localStorage.setItem(SHARED_KEY, JSON.stringify(next))
    } catch {}
}

/** The state as it is now, across tabs. */
function currentState(): State {
    const shared = readShared()
    if (shared) setState(shared)
    return state()
}

function note(s: Status | null) {
    setStatus(s)
    if (s) kvWrite(STATUS_KEY, s)
}

// ---- the stores, as the sync reads and writes them ---------------------------------------------

async function lists(): Promise<Lists> {
    const since = Date.now() - REMOVAL_DAYS * 24 * 60 * 60 * 1000
    const [left, done, later, stars, picks, titles, tombs, titleTombs] = await Promise.all([resumes(), watchedList(), laterList(), syncStars(), syncPicks(), syncTitles(), syncTombs(since), syncTitleTombs(since)])
    return {
        resumes: left.map((r) => ({ chatId: r.chatId, messageId: r.messageId, position: r.position, length: r.length, time: r.time })),
        watched: done.map((w) => ({ chatId: w.chatId, messageId: w.messageId, time: w.time })),
        // A whole show saved is the apps' own line (its key is theirs): only single videos travel.
        later: later.filter((l) => !l.show).map((l) => ({ chatId: l.item.chatId, messageId: l.item.messageId, time: l.time, title: l.item.title, size: l.item.size, duration: l.item.duration })),
        stars: stars.map((s) => ({ chatId: s.chatId, time: s.time })),
        named: namedListsDoc(),
        ...(addedMode() === 'unanswered' ? {} : { chosen: { all: addedMode() === 'all', ids: [...(addedIds() ?? [])], at: (await kvRead<number>(ADDED_AT)) ?? 0 } }),
        picks: picks.map((p) => ({ chatId: p.chatId, messageId: p.messageId, text: p.text, at: p.at })),
        titles,
        tombs,
        titleTombs,
    }
}

const writer: Writer = {
    putResume: (r) => syncPutResume(r),
    dropResume: (c, m) => syncDropResume(c, m),
    putWatched: (c, m, at) => syncPutWatched(c, m, at),
    dropWatched: (c, m) => syncDropWatched(c, m),
    video: (c, m) => api.video(c, m),
    putLater: (item, at) => syncPutLater(item as VideoItem, at),
    dropLater: (c, m) => syncDropLater(c, m),
    putStar: (c, at) => syncPutStar(c, at),
    dropStar: (c) => syncDropStar(c),
    putPick: (c, m, pick, at) => syncPutPick(c, m, pick, at),
    putTitle: (c, m, title, at) => syncPutTitle(c, m, title, at),
    putFix: (c, m, lines) => setSyncedFix(c, m, lines),
    mergeLists: (raw) => syncMergeLists(raw, (c, m) => api.video(c, m)),
}

/** What the backup reads and writes (backupFlow.ts): the same lists and writer a sync uses. */
export const localLists = lists
export const localWriter = writer

// ---- the copy kept before a destructive answer (HX96 review) -------------------------------------

const [backupAt, setBackupAt] = createRoot(() => createSignal(0))
/** When the copy was taken, 0 for none: Settings shows "Restore my lists from before" while it is kept. */
export const syncBackupAt = backupAt

/** Whether a copy taken at `at` is still kept at `now`. */
export const backupFresh = (at: number, now: number = Date.now()) => at > 0 && now - at >= 0 && now - at < BACKUP_KEEP_MS

async function loadBackup(): Promise<SyncDoc | null> {
    const kept = await kvRead<{ at: number; bytes: Uint8Array }>(BACKUP_KEY).catch(() => undefined)
    if (!kept || typeof kept !== 'object' || !(kept.bytes instanceof Uint8Array) || kept.bytes.byteLength > MAX_BYTES) return null
    const read = await decode(kept.bytes, me()?.id ?? 0).catch(() => null)
    if (!read || read.kind !== 'ok' || !backupFresh(read.doc.updatedAt)) {
        clearBackup()
        return null
    }
    setBackupAt(read.doc.updatedAt)
    return read.doc
}

async function saveBackup(doc: SyncDoc): Promise<void> {
    // The file's own cut keeps it under MAX_BYTES; the store is never handed more than that.
    const encoded = await encode(doc)
    if (encoded.bytes.byteLength > MAX_BYTES) return
    kvWrite(BACKUP_KEY, { at: doc.updatedAt, bytes: encoded.bytes })
    setBackupAt(doc.updatedAt)
}

function clearBackup() {
    kvRemove(BACKUP_KEY, true)
    setBackupAt(0)
}

function deps(): Deps {
    return {
        now: () => Date.now(),
        account: me()?.id ?? 0,
        appVersion: 'web',
        device: browserName(),
        caption: t('settings.resume_sync_caption'),
        state: { get: async () => currentState(), set: patch },
        transport: {
            files: (known, strict = false) => api.syncFiles(known, strict),
            write: (target, bytes, caption) => api.syncWrite(target, bytes, caption),
            remove: (ids) => api.syncDelete(ids),
        },
        lists,
        writer,
        offline: () => typeof navigator !== 'undefined' && navigator.onLine === false,
        humanise: (e) => errorText(e) || String((e as Error)?.message ?? e),
        backup: { load: loadBackup, save: saveBackup },
    }
}

const statusOf = (o: Outcome, at: number): Status | null => {
    switch (o.kind) {
        case 'off':
            return null
        case 'done':
            return { kind: 'done', at, received: o.received, dropped: o.dropped, detail: '' }
        case 'failed':
            return { kind: 'failed', at, received: 0, dropped: 0, detail: o.reason, cause: scrub([o.where, o.code].filter(Boolean).join(': ')) }
        case 'tooNew':
        case 'unreadable':
        case 'otherAccount':
        case 'choose':
        case 'noConnection':
        case 'waitingForFile':
        case 'twoCopies':
            return { kind: o.kind, at, received: 0, dropped: 0, detail: '' }
    }
}

let lastRunAt = 0
const pace = writePace()

// ---- the question when this browser and the file disagree (HX96, SyncConflicts) -------------------

const [conflict, setConflict] = createRoot(() => createSignal<Conflict | null>(null))
/** Put off by the viewer: asked again when the app opens next, or at once on Sync now. */
let conflictDeferred = false

/** The question waiting for the viewer, or null. */
export const syncConflict = conflict

/**
 * The viewer's answer: the question goes and a sync runs with it, after the one under way if one is
 * (HX96 review). The answer is kept with the state until a sync applies it, so a failed try does not
 * lose it and a run that was already going does not put the question back.
 */
export async function answerConflict(choice: Choice): Promise<Outcome> {
    const asked = conflict()
    setConflict(null)
    conflictDeferred = false
    await patch({ answer: { choice, fileAt: asked?.at ?? 0, answeredAt: Date.now() } })
    return syncNow({ choice })
}

/** "Restore my lists from before": the copy goes into a sync, and is forgotten once that sync went through. */
export async function restoreBefore(): Promise<Outcome> {
    const copy = await loadBackup()
    if (!copy) return { kind: 'off' }
    const outcome = await syncNow({ restore: copy, manual: true })
    if (outcome.kind === 'done') clearBackup()
    return outcome
}

/** Ask me next time: this browser's lists stay as they are until the app opens again. */
export function deferConflict() {
    conflictDeferred = true
    setConflict(null)
}

type SyncOptions = RunOptions & { manual?: boolean }

/** One sync now. [manual] is "Sync now"; [replace] writes this device's lists over a file that could not be read, which only the viewer asks for. */
export function syncNow(o: SyncOptions = {}): Promise<Outcome> {
    // One at a time; the viewer's own act asked during a run goes right after it (queue.ts, HX96 review).
    return runs.ask(o)
}

const runs = oneAtATime<SyncOptions, Outcome>(
    async (o) => {
        if (o.manual) conflictDeferred = false
        setRunning(true)
        try {
            const outcome = await runSync(deps(), o)
            if (outcome.kind === 'choose') {
                // Not while an answer waits to be applied, nor once the switch went off during the run.
                const now = currentState()
                if (!conflictDeferred && !now.answer && now.on) setConflict(outcome.conflict)
            } else if (outcome.kind !== 'off') setConflict(null)
            if (outcome.kind === 'done' && outcome.received > 0) syncWrote()
            lastRunAt = Date.now()
            if (outcome.kind === 'done' && outcome.wrote) pace.wrote(lastRunAt)
            const fresh = statusOf(outcome, lastRunAt)
            if (fresh) {
                const before = status()
                const s = after(before, { ...fresh, lastOk: fresh.kind === 'done' ? fresh.at : (before?.lastOk ?? (before?.kind === 'done' ? before.at : 0)) }, outcome.kind === 'failed' ? (outcome.floodWaitS ?? 0) : 0, Math.random())
                note(s)
                if (s.kind !== 'done' || (before && before.kind !== 'done')) logStatus(o.push === false ? 'pull' : 'run', s)
                // Did not go through: tried again by itself once the wait is over (T11).
                if ((s.retryAt ?? 0) > 0) ask('retry')
            }
            return outcome
        } finally {
            setRunning(false)
        }
    },
    (o) => !!(o.choice || o.restore || o.replace || o.manual),
)

/** For an Undo (`undoTimes`): waits out a run under way, then when the last one that wrote began; 0 with sync off. */
export async function syncedAt(): Promise<number> {
    await runs.busy()?.catch(() => null)
    return syncOn() ? currentState().base.at : 0
}

// ---- the schedule (SyncScheduler) ---------------------------------------------------------------

/** 'place': the player's own saves, which keep the full gap so nothing extra goes out during playback. */
type Why = 'turnedOn' | 'start' | 'settled' | 'place' | 'left' | 'retry'
let timer = 0
let due = 0

/** One line per run that did not go through (and the first that did after one): the kind, the step and code, the count and the next try. No names or ids. */
function logStatus(source: string, s: Status) {
    const now = Date.now()
    const next = Math.max(s.retryAt ?? 0, s.floodUntil ?? 0)
    const flood = (s.floodUntil ?? 0) > now ? ` flood ${Math.ceil(((s.floodUntil ?? 0) - now) / 1000)} s` : ''
    log('I', 'sync', `sync ${source}: ${s.kind} x${s.failures ?? 0} cause=${s.cause || '-'}${flood}, ${next > now ? `retry in ${Math.ceil((next - now) / 1000)} s` : 'no timed retry'}`)
}

function ask(why: Why) {
    if (!state().on || !me()) return
    const delay = why === 'turnedOn' ? 0 : why === 'start' ? START_DELAY_MS : why === 'left' ? LEAVE_SETTLE_MS : why === 'retry' ? 0 : SETTLE_MS
    const gap = why === 'turnedOn' ? 0 : why === 'left' ? LEAVE_GAP_MS : why === 'place' || why === 'retry' ? MIN_GAP_MS : pace.gap(Date.now())
    // After a failure: the back off, and a flood wait; a start or the line back waits only for the flood wait (T11).
    const hold = why === 'turnedOn' ? 0 : holdUntil(status(), why === 'start')
    const at = Math.max(Date.now() + delay, lastRunAt + gap, hold)
    // A sooner ask takes the timer; a later one waits behind it.
    if (timer && due <= at) return
    clearTimeout(timer)
    due = at
    timer = window.setTimeout(() => {
        timer = 0
        due = 0
        if (document.visibilityState === 'hidden' && why !== 'left') return
        // A run that failed since this was set moves it back to the end of its wait.
        if (why !== 'turnedOn' && holdUntil(status(), why === 'start') > Date.now()) return ask(why)
        void syncNow()
    }, Math.max(0, at - Date.now()))
}

/** The app opened signed in: a sync soon, if the viewer turned it on. */
export const syncSoon = () => ask('start')

let hooked = false
/** Once, when the app is signed in: a change to a list is pushed after it settles, leaving the page pushes at once. */
export function startSync() {
    if (!hooked) {
        hooked = true
        onListsChanged((place) => {
            // What a sync writes itself is not a reason for another.
            if (!running()) ask(place ? 'place' : 'settled')
        })
        document.addEventListener('visibilitychange', () => {
            if (document.visibilityState === 'hidden') ask('left')
            else if (Date.now() - lastRunAt > MIN_GAP_MS) ask('start')
        })
        window.addEventListener('online', () => ask('start'))
        // The switch or the file changed in another tab.
        window.addEventListener('storage', (e) => {
            if (e.key !== SHARED_KEY) return
            const now = readShared()
            if (now) setState(now)
            if (!now?.on) (clearTimeout(timer), (timer = 0), (due = 0))
        })
    }
    syncSoon()
}

/** Signed in: what was kept is read (the switch, the last line, whether Home asked), then the first sync is scheduled if the viewer turned it on. */
export function openSync() {
    void loadSync().then(startSync, () => {})
}

/** Another device's choice of chats, or null: read for the chat question only, nothing written. */
export const offeredChats = () => peekChats(deps())

/** The switch. Turning on is the viewer's act and syncs at once; turning off leaves the file where it is (Delete takes it away). */
export async function setSyncOn(on: boolean): Promise<void> {
    // Off forgets a question and an answer that wait: neither comes up when it is turned on again (HX96 review).
    await patch(on ? { on } : { on, answer: null })
    if (!on) setConflict(null)
    if (on) {
        setCardSeen(true)
        kvWrite(CARD_KEY, true)
        ask('turnedOn')
    } else {
        clearTimeout(timer)
        timer = 0
        due = 0
    }
}

/** "Turn off and delete the sync file": off here, and the file (and an older TMPlayer's message) out of Saved Messages. True when it is gone. */
export async function turnOffAndDelete(): Promise<boolean> {
    // Off first, so a sync under way writes nothing more, then it is waited for: no edit of the file meets its deletion.
    await setSyncOn(false)
    await runs.busy()?.catch(() => {})
    const known = currentState().file
    try {
        const gone = await api.syncDeleteAll(known)
        if (gone) await patch({ file: 0, sentAt: 0 })
        return gone
    } catch {
        return false
    }
}

/** Sign out or a session ended: nothing in memory outlives the account (what is kept is cleared with the rest). */
export function stopSync() {
    clearTimeout(timer)
    timer = 0
    due = 0
    lastRunAt = 0
    pace.reset()
    try {
        localStorage.removeItem(SHARED_KEY)
    } catch {}
    setState(freshState())
    setStatus(null)
    setCardSeen(true)
    setLoaded(false)
}

// ---- Home's question ---------------------------------------------------------------------------

/** Whether Home asks now: never asked and sync not already on (a switch turned on in Settings, or by an earlier visit, never shows it). */
export const keepPlacePending = () => loaded() && !cardSeen() && !state().on && visits() < MAX_VISITS
/** Another device already syncs: the card asks to use it here. */
export const keepPlaceFound = found

/** Seen on this visit: one count however often Home is drawn again. */
export function keepPlaceShown() {
    if (visitCounted || cardSeen()) return
    visitCounted = true
    const next = visits() + 1
    // Only what is kept: the signal stays, so the card does not leave under the viewer.
    kvWrite(VISITS_KEY, next)
}

/** "Not now": counted as answered, for good. */
export function keepPlaceNotNow() {
    setCardSeen(true)
    kvWrite(CARD_KEY, true)
}

/** The chats another device chose, offered on the card; null when there is nothing to change. */
export const keepPlaceOffer = () => {
    const o = foundChats()
    return !o || (o.all && addedMode() === 'all') ? null : o
}

/**
 * The one look for another device's sync file: once per device, never on mobile data, reading only.
 * False when there was no answer (offline, mobile data, a failed read): it is to be looked again.
 */
export async function lookForSync(): Promise<boolean> {
    const line = (navigator as { connection?: { type?: string } }).connection?.type
    if (await kvRead<string>(LOOKED_KEY)) return true
    if (line === 'cellular' || !navigator.onLine) return false
    const answer = await lookForFile(deps())
    if (!answer) return false
    kvWrite(LOOKED_KEY, answer.found ? 'found' : 'none')
    if (answer.chats) kvWrite(OFFER_KEY, answer.chats)
    setFound(answer.found)
    setFoundChats(answer.chats)
    return true
}

/** "Yes, keep it": the switch on and a first sync at once. */
export const keepPlaceYes = () => setSyncOn(true)

// ---- the Settings row's words (SyncStatus.text) -------------------------------------------------

const when = (at: number) => new Intl.DateTimeFormat(language(), { dateStyle: 'medium', timeStyle: 'short' }).format(at)

/** The status line under the switch. */
export function statusLine(): string {
    if (running()) return t('settings.resume_sync_syncing')
    const s = status()
    if (!s) return t('settings.resume_sync_never')
    switch (s.kind) {
        case 'done': {
            const done = t('settings.resume_sync_done', { time: when(s.at), count: s.received })
            return s.dropped > 0 ? `${done} ${t('settings.resume_sync_dropped', { count: s.dropped })}` : done
        }
        case 'noConnection':
            return t('settings.resume_sync_offline')
        case 'waitingForFile':
            return t('settings.resume_sync_pending')
        case 'twoCopies':
            return t('settings.resume_sync_two_copies')
        case 'failed': {
            const reason = s.detail || '?'
            const line = failing(s) ? t('settings.resume_sync_failing', { reason }) : t('settings.resume_sync_failed', { reason })
            const next = Math.max(s.retryAt ?? 0, s.floodUntil ?? 0)
            const again = next > Date.now() ? t('settings.resume_sync_retry_at', { time: when(next) }) : t('settings.resume_sync_retry_soon')
            const last = s.lastOk ? t('settings.resume_sync_last', { time: when(s.lastOk) }) : t('settings.resume_sync_never')
            return `${line} ${again} ${last}`
        }
        case 'unreadable':
            return t('settings.resume_sync_unreadable')
        case 'tooNew':
            return t('settings.resume_sync_too_new')
        case 'otherAccount':
            return t('settings.resume_sync_other_account')
        case 'choose':
            return t('syncplace.conflict_pending')
    }
}

/** The Settings button's words: "Choose which lists to keep" while a question waits (it asks at once), else "Sync now". */
export function syncAction(): string {
    return !running() && status()?.kind === 'choose' ? t('syncplace.conflict_choose') : t('settings.resume_sync_now')
}

/** Reads whether a copy from before a destructive answer is kept, for the Settings row. */
export function refreshBackup() {
    void loadBackup().catch(() => {})
}

/** What the other devices call this browser when they ask which lists to keep (HX96): its system, never more. */
export function browserName(ua: string = typeof navigator !== 'undefined' ? navigator.userAgent : ''): string {
    const system = /iPhone/.test(ua) ? 'iPhone' : /iPad/.test(ua) ? 'iPad' : /Android/.test(ua) ? 'Android' : /Mac OS X|Macintosh/.test(ua) ? 'Mac' : /Windows/.test(ua) ? 'Windows' : /CrOS/.test(ua) ? 'Chromebook' : /Linux/.test(ua) ? 'Linux' : ''
    return system ? `Web app, ${system}` : 'Web app'
}
