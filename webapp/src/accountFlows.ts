// What the profiles' buttons do (HX88 phase B3): switch, add, sign one out, remove one, remove all,
// the PIN and the name. A switch never opens a second Telegram client: the page saves what is
// playing, lets nothing else of its profile land, and reloads into the next profile, whose own
// session opens there. Work that has to run in another profile's page (signing a sleeping profile
// out, Remove all) is left as pending work the next page does with no screen shown (accounts.ts).
//
// A profile with a PIN never opens without it: the picker asks it, a switch refuses a PIN profile
// this tab has not unlocked, signing out or removing one asks it first (unless it is the profile open
// and unlocked here), and Remove all asks every locked profile's PIN before anything is wiped.
import { createStore, del } from 'idb-keyval'
import { createSignal } from 'solid-js'
import * as B from './ui/accountBook'
import { createSwitchGuard } from './ui/loadStates'
import {
    activeId,
    activeProfile,
    addingFrom,
    book,
    chooseInTab,
    closeTopLayer,
    handOff,
    closePicker,
    closeWrites,
    freshBook,
    heldElsewhere,
    keepPhoto,
    leaveIntent,
    leavePinGiven,
    markChosen,
    names,
    namesFor,
    openPicker,
    pendingWork,
    photoOf,
    playing,
    relock,
    runBeforeSwitch,
    saveBook,
    setAddingFrom,
    setPending,
    tabChose,
    takeIntent,
    takePinGiven,
    unlock,
    unlockedId,
    writesOpen,
    type Intent,
} from './accounts'
import { api, openSession, sessionOpen, stopSession } from './tg/rpc'
import { clearAll, clearProfileData, flushWrites } from './store'
import { wipeAllPicks } from './player/subpicks-db'
import { forgetDays } from './ui/releaseDays'
import { clearThumbs } from './cacheBounds'
import { clearLogs, sizeText } from './logs'
import { forgetLinks } from './ui/tgLinks'
import { forgetSubmaker } from './submakerBase'
import { askConfirm } from './ui/Confirm'
import { boundedLogOut } from './ui/boundedLogOut'
import { leavingPage } from './ui/modalHistory'
import { onGlobal } from './ui/globalInput'
import { resetLimit, type ResetLimit } from './ui/resetLimit'
import { showToast } from './ui/Toast'
import { failure } from './errors'
import { t } from './i18n'
import type { Me } from './tg/types'

/**
 * The page starts again at its root. The modal history is told first, so the question whose button
 * did this closes without a step back, which in Safari would cancel the page change (leavingPage).
 */
function goHome() {
    leavingPage()
    location.replace('/')
}

/**
 * The page starts again on the profile `id` (null: the picker, or the only one), at Home: an address
 * of one account (a chat, a video) means nothing to another. Leaving the unlocked profile locks it.
 */
const reloadInto = (id: string | null) => {
    // The next page of this tab takes the unlock over only when it is that profile's.
    handOff(id)
    if (unlockedId() !== id) relock()
    closeTopLayer(null, false)
    chooseInTab(id)
    goHome()
}

/** Back to the picker, which asks every PIN again: where pending work could not finish (and says why). */
function toPicker() {
    setPending(null)
    relock()
    leaveIntent({ kind: 'notice', text: 'failed' })
    chooseInTab(null)
    goHome()
}

/** The page lets go of its profile: the player keeps its place, the writes in flight land, nothing after does. */
async function leave() {
    // A menu, a sheet or a question of this profile goes with it (a busy question stays until its work ends).
    closeTopLayer(null, false)
    runBeforeSwitch()
    await flushWrites().catch(() => {})
    closeWrites()
}

/** Asks before leaving a video that plays; true to go on. `closeWhen` takes the question back. */
async function okToLeave(closeWhen?: () => boolean): Promise<boolean> {
    if (!playing()) return true
    return askConfirm({
        title: t('accounts.switch_playing_title'),
        message: t('accounts.switch_playing_message'),
        confirm: t('accounts.switch_confirm'),
        danger: false,
        closeWhen,
    })
}

function deleteDatabase(name: string): Promise<void> {
    return new Promise((resolve) => {
        try {
            const ask = indexedDB.deleteDatabase(name)
            ask.onsuccess = ask.onerror = () => resolve()
            // A connection still open somewhere: the delete goes through once it closes; nothing waits for it.
            ask.onblocked = () => setTimeout(resolve, 1500)
        } catch {
            resolve()
        }
    })
}

/** What names a profile's chats and messages outside the app's database: New releases' days, and the split parts' answers. */
async function forgetSeen(n: ReturnType<typeof namesFor>) {
    try {
        forgetDays(localStorage, n.keyPrefix)
    } catch {}
    // The worker drops its own at a logout; a profile removed with no client running has only this.
    await Promise.resolve()
        .then(() => del(n.worker, createStore('tmplayer-heads', 'kv')))
        .catch(() => {})
}

/** Everything a profile keeps in this browser, for a profile whose client is not running here (or no longer). */
async function wipeLocal(id: string) {
    const n = namesFor(id)
    await clearProfileData(n.keyPrefix)
    // The page's own picks store is open: emptied, and its database deleted once the page has gone.
    if (id === activeId) await wipeAllPicks().catch(() => {})
    await deleteDatabase(n.subpicks)
    await deleteDatabase(n.mtcute)
    try {
        localStorage.removeItem(n.lastPosition)
        localStorage.removeItem(n.syncShared)
        localStorage.removeItem(n.photo)
    } catch {}
    await forgetSeen(n)
    // A cache the others fill again: none of this profile's pictures stays.
    await clearThumbs().catch(() => {})
}

// ---- PINs entered for one step (sign out, remove, Remove all, options): in memory, used once ----

const verified = new Set<string>()
/** The picker's pad took `id`'s PIN for the step the viewer is about to take on it. */
export function pinVerified(id: string) {
    verified.add(id)
    if (id === activeId && sessionOpen()) void noteTwoStepNow()
}
/** The picker closed: a PIN entered for options counts no longer. */
export const forgetVerified = () => verified.clear()
const needsPin = (id: string) => B.needsPinFor(freshBook(), id, activeId, unlockedId(), verified)

/** The PIN was right for opening `id`: this tab may open it now, and only it. */
export function pinOpened(id: string) {
    unlock(id)
    // The note "Forgot the PIN?" keeps is read from the profile's own session: now, or once it is live.
    if (id === activeId && sessionOpen()) void noteTwoStepNow()
    else leavePinGiven(id)
}

// ---- Switching ----

/** The viewer picked the profile this page already runs (the picker at launch, or the one in use). */
function stayHere() {
    if (!B.mayOpen(freshBook(), activeId, unlockedId())) return
    markChosen()
    closePicker()
    openSession()
}

const [switching, setSwitching] = createSignal<string | null>(null)
/** The profile a switch is opening now (the tile says "Opening {name}"), or null. */
export const switchingId = switching
const switchGuard = createSwitchGuard(setSwitching)

/**
 * Opens a profile: this one stays, another reloads the page into it. A PIN profile opens only once this tab unlocked it.
 * One switch at a time (LS-30): a second press while one runs does nothing, so two reloads never start.
 */
export async function switchTo(id: string) {
    const book = freshBook()
    if (!B.find(book, id) || !B.mayOpen(book, id, unlockedId())) return
    if (id === activeId) return stayHere()
    if (!switchGuard.start(id)) return
    try {
        if (!(await okToLeave())) return switchGuard.release()
        await leave()
        saveBook(B.setActive(freshBook(), id))
        // The page reloads: the guard stays held until it has gone, so a late press cannot start a second reload.
        reloadInto(id)
        // A reload that never came lets go after a while (SEC-10), and so does a page the back/forward cache brought back.
        switchGuard.releaseAfter(10_000)
    } catch (e) {
        switchGuard.release()
        throw e
    }
}

if (typeof window !== 'undefined') {
    window.addEventListener('pageshow', (event) => {
        if (event.persisted) switchGuard.release()
    })
}

/** Free bytes for this site, or null when the browser does not say. */
async function freeBytes(): Promise<number | null> {
    try {
        const e = await navigator.storage?.estimate?.()
        if (!e || typeof e.quota !== 'number' || typeof e.usage !== 'number') return null
        return e.quota - e.usage
    } catch {
        return null
    }
}

/** Add account: a profile of its own, then the normal sign in in it; Cancel there comes back here (or to the picker). */
export async function addAccount() {
    const book = freshBook()
    if (!B.canAdd(book)) return showToast({ kind: 'warning', text: t('accounts.limit', { count: B.MAX_PROFILES }) })
    const made = B.addProfile(book, B.newFolder(book, Math.random), Date.now(), await freeBytes())
    if ('full' in made) return showToast({ kind: 'warning', text: t('accounts.limit', { count: B.MAX_PROFILES }) })
    if ('noSpace' in made) return showToast({ kind: 'error', text: t('accounts.no_space', { needed: sizeText(made.noSpace.needed), free: sizeText(made.noSpace.free) }) })
    if (!(await okToLeave())) return
    // Only a profile this tab had open (and unlocked) is somewhere to come back to.
    const from = B.addingFromFor(book, activeId, tabChose(), unlockedId())
    await leave()
    saveBook(made.book)
    setAddingFrom(from)
    relock()
    reloadInto(made.profile.id)
}

/** On the sign in of a profile being added: forget it and go back where the viewer came from; a PIN profile asks again. */
export async function cancelAdding() {
    const from = addingFrom()
    closeWrites()
    stopSession()
    await wipeLocal(activeId)
    saveBook(B.removeProfile(freshBook(), activeId))
    setAddingFrom(null)
    reloadInto(B.backTarget(freshBook(), from))
}

/** Whether this page's profile is still being added (its sign in has Cancel). */
export const addingHere = () => activeProfile()?.state === 'adding' && book().profiles.length > 1

// ---- Signing out ----

/** How long the page waits for the worker's logout (the worker itself waits for Telegram 5 s) before it signs out here only. */
export const LOG_OUT_PAGE_WAIT_MS = 15_000

/**
 * Tells Telegram this session ends, and always comes back (GitHub #25): a worker that does not answer
 * or a line that will not come up ends the wait after [LOG_OUT_PAGE_WAIT_MS], and the sign out goes on
 * here only. True when Telegram confirmed. Never throws.
 */
export async function endTelegramSession(waitMs = LOG_OUT_PAGE_WAIT_MS): Promise<boolean> {
    const told = await boundedLogOut(() => api.logOut(), waitMs)
    if (!told) console.warn('log out was not confirmed; signing out on this device only')
    return told
}

/**
 * Sign out of this profile while others stay: Telegram is told (at most 5 s), then its session,
 * its lists, places, picks and caches go from this browser, and the page opens the picker (or the
 * one profile left, when it has no PIN). The device's settings and every other profile stay.
 */
export async function signOutThisProfile(then?: Intent | null) {
    await leave()
    const told = await endTelegramSession()
    stopSession()
    await wipeLocal(activeId)
    clearLogs()
    forgetLinks()
    const next = B.removeProfile(freshBook(), activeId)
    saveBook(next)
    // Telegram did not confirm: the line after the reload says the account may still be signed in there.
    leaveIntent(then === undefined ? { kind: 'notice', text: told ? 'removed' : 'hereOnly' } : then)
    // Done: the work is no longer pending, and nothing stays unlocked.
    setPending(null)
    relock()
    reloadInto(next.profiles.length === 1 && !next.profiles[0].pin ? next.profiles[0].id : null)
}

/**
 * The last profile signed out (Settings' Sign out with one profile): as before profiles, everything
 * this browser kept goes. Its record stays with the identity emptied: the normal sign in.
 */
export async function signOutLast() {
    const told = await endTelegramSession()
    await clearAll()
    // The remembered online subtitles and their copies are the account's: none stays for the next one (HX25).
    await wipeAllPicks()
    forgetSubmaker()
    keepPhoto(activeId, null)
    await forgetSeen(namesFor(activeId))
    relock()
    saveBook(B.removeProfile(freshBook(), activeId))
    if (!told) showToast({ kind: 'info', text: t('accounts.signed_out_here_only') })
}

/**
 * Signs a profile out from the picker: this one at once; another by starting the page in it with the
 * sign out pending (no screen of it shows, and the tab is never marked as having chosen it). A PIN
 * profile asks its PIN first. False when it was refused.
 */
export async function signOutProfile(id: string): Promise<boolean> {
    if (needsPin(id)) return false
    verified.delete(id)
    // The profile this page runs, with its client open: here and now.
    if (id === activeId && sessionOpen()) {
        await signOutThisProfile()
        return true
    }
    return pendingSignOut(id)
}

/**
 * A sign out done in the profile's own page, with no screen of it shown: for a sleeping profile, and
 * for the one this page would run but has not opened (the picker at launch, where no client runs).
 */
async function pendingSignOut(id: string): Promise<boolean> {
    if (await heldElsewhere(id, true)) {
        showToast({ kind: 'warning', text: t('accounts.open_elsewhere') })
        return false
    }
    if (!(await okToLeave())) return false
    await leave()
    setPending({ kind: 'signout', id })
    relock()
    goHome()
    return true
}

/** Forgets a profile without reaching Telegram: one whose session is missing or broken, or one never signed in. A PIN profile asks its PIN first. */
export async function removeProfile(id: string): Promise<boolean> {
    if (needsPin(id)) return false
    verified.delete(id)
    if (id === activeId && sessionOpen()) {
        await signOutThisProfile()
        return true
    }
    // The profile this page would run, its client never opened (the picker at launch; its session may
    // not even be readable): removed here, from this browser only, and said so.
    if (id === activeId) {
        if (await heldElsewhere(id, true)) {
            showToast({ kind: 'warning', text: t('accounts.open_elsewhere') })
            return false
        }
        closeWrites()
        await wipeLocal(id)
        const next = B.removeProfile(freshBook(), id)
        saveBook(next)
        leaveIntent({ kind: 'notice', text: 'deleted' })
        relock()
        reloadInto(next.profiles.length === 1 && !next.profiles[0].pin ? next.profiles[0].id : null)
        return true
    }
    if (await heldElsewhere(id)) {
        showToast({ kind: 'warning', text: t('accounts.open_elsewhere') })
        return false
    }
    await wipeLocal(id)
    saveBook(B.removeProfile(freshBook(), id))
    showToast({ kind: 'success', text: t('accounts.removed_toast') })
    return true
}

/** Sign in again on a profile that needs attention: its broken session goes, its lists stay, and its sign in opens. */
export async function signInAgain(id: string) {
    if (needsPin(id)) return
    verified.delete(id)
    if (id === activeId && sessionOpen()) {
        closePicker()
        return
    }
    if (await heldElsewhere(id, true)) return showToast({ kind: 'warning', text: t('accounts.open_elsewhere') })
    if (B.find(freshBook(), id)?.pin) unlock(id)
    if (id === activeId) {
        // Not opened yet (the picker at launch): its session alone goes (it may be unreadable), its lists
        // stay, and the client opens on the normal sign in.
        await deleteDatabase(names.mtcute)
        leaveIntent({ kind: 'signinAgain' })
        markChosen()
        closePicker()
        openSession()
        return
    }
    await deleteDatabase(namesFor(id).mtcute)
    leaveIntent({ kind: 'signinAgain' })
    await switchTo(id)
}

/** The profiles whose PIN Remove all still needs (each asked by the pad before anything is wiped). */
export const removeAllNeeds = (): B.Profile[] => B.pinsForRemoveAll(freshBook(), activeId, unlockedId()).filter((p) => !verified.has(p.id))

/** Remove all accounts: every profile signed out in turn (each in its own page, no screen shown), then one empty profile on the browser's own storage. */
export async function removeAll(): Promise<boolean> {
    // Every locked profile's PIN first: one missing and nothing goes.
    if (removeAllNeeds().length) return false
    if (!(await removeAllClear())) return false
    const ok = await askConfirm({
        title: t('accounts.remove_all_title'),
        message: t('accounts.remove_all_message'),
        confirm: t('accounts.remove_all_confirm'),
        busy: t('settings.signing_out'),
        // Checked again right before anything is wiped: a tab opened, a profile added or a PIN set while the question was up stops it.
        run: async () => {
            if (await removeAllClear()) await continueRemoveAll()
        },
    })
    verified.clear()
    return ok
}

/**
 * Whether Remove all may wipe now: every locked profile's PIN entered (this picker's), and none of the
 * other profiles open in another tab (it would stop half way on the other-tab card). Says why not.
 */
async function removeAllClear(): Promise<boolean> {
    if (removeAllNeeds().length) return false
    for (const p of freshBook().profiles) {
        if (p.id !== activeId && (await heldElsewhere(p.id))) {
            showToast({ kind: 'warning', text: t('accounts.remove_all_elsewhere') })
            return false
        }
    }
    return true
}

async function continueRemoveAll() {
    const book = freshBook()
    if (book.profiles.length <= 1) {
        await leave()
        await signOutLast()
        stopSession()
        // A profile with a folder of its own goes with its storage: the browser's own names take over again.
        if (names.keyPrefix) await wipeLocal(activeId)
        saveBook(B.defaultBook())
        leaveIntent(null)
        setAddingFrom(null)
        setPending(null)
        relock()
        reloadInto(null)
        return
    }
    const rest = book.profiles.filter((p) => p.id !== activeId)
    await leave()
    await endTelegramSession()
    stopSession()
    await wipeLocal(activeId)
    clearLogs()
    forgetLinks()
    saveBook(B.setActive(B.removeProfile(freshBook(), activeId), rest[0].id))
    setPending({ kind: 'removeAll', id: rest[0].id })
    relock()
    goHome()
}

// ---- What the page does once it runs its profile ----

let noticeShown = false
/** A line a reload carried over (the same account twice, a profile signed out): shown once the page is up. */
export function showCarriedNotice() {
    if (noticeShown) return
    noticeShown = true
    const intent = peekIntent()
    if (intent?.kind !== 'notice') return
    takeIntent()
    const text = { same: t('accounts.same_account'), removed: t('accounts.signed_out_toast'), hereOnly: t('accounts.signed_out_here_only'), cancelled: t('accounts.add_cancelled'), failed: t('accounts.signout_failed'), deleted: t('accounts.removed_toast'), pinSet: t('accounts.pin_set_toast') }[intent.text]
    // A line a reload carried over: the removals are done things, a failure is an error, the rest are notes.
    showToast({ kind: intent.text === 'failed' ? 'error' : intent.text === 'removed' || intent.text === 'deleted' || intent.text === 'pinSet' ? 'success' : 'info', text })
}

function peekIntent(): Intent | null {
    const intent = takeIntent()
    leaveIntent(intent)
    return intent
}

/**
 * The page's profile answered who it is (or that it has no session). Does the work pending for it (a
 * sign out, a step of Remove all), with no screen of it shown; anything that fails there goes back
 * to the picker, which asks every PIN again. Returns 'leaving' when the page is about to go.
 */
export async function afterSessionRead(user: Me | null): Promise<'ok' | 'leaving' | 'signedOut'> {
    if (pendingWork?.kind === 'pinReset') {
        showPinReset(!!user)
        return 'leaving'
    }
    if (pendingWork) {
        try {
            if (pendingWork.kind === 'removeAll') await continueRemoveAll()
            else if (freshBook().profiles.length > 1) await signOutThisProfile()
            else {
                await signOutLast()
                setPending(null)
                reloadInto(activeId)
            }
        } catch (e) {
            console.warn('[accounts] pending work failed', e)
            toPicker()
        }
        return 'leaving'
    }
    const intent = peekIntent()
    if (intent?.kind === 'signinAgain') takeIntent()
    if (!user) {
        const p = activeProfile()
        // A profile that was signed in has lost its session: the picker says so, the others are untouched.
        if (p && p.userId !== null && p.state !== 'adding' && freshBook().profiles.length > 1 && intent?.kind !== 'signinAgain') {
            saveBook(B.markAttention(freshBook(), activeId))
            openPicker()
        }
        return 'ok'
    }
    markChosen()
    return 'ok'
}

/** Profiles a tab left half added (closed during the sign in) go once they are stale, unless a tab still has them open. */
export async function cleanStaleProfiles() {
    if (pendingWork) return
    for (const p of B.staleAdding(freshBook(), Date.now(), activeId)) {
        if (await heldElsewhere(p.id)) continue
        await wipeLocal(p.id)
        saveBook(B.removeProfile(freshBook(), p.id))
    }
}

/** The session could not be read at all (a broken store): with other profiles, this one needs attention. */
export function sessionUnreadable(): boolean {
    if (pendingWork?.kind === 'pinReset') {
        showPinReset(false)
        return true
    }
    if (pendingWork) {
        toPicker()
        return true
    }
    if (freshBook().profiles.length < 2) return false
    saveBook(B.markAttention(freshBook(), activeId))
    openPicker()
    return true
}

/**
 * The page's profile is signed in as `user` (a sign in just now, or the session checked at start).
 * The same Telegram account on another profile is refused: this sign in is undone and the page goes
 * back. Returns false then.
 */
export async function attachSignedIn(user: Me): Promise<boolean> {
    if (pendingWork) return false
    const result = B.attach(freshBook(), activeId, { id: user.id, name: user.name ?? null })
    if ('stale' in result) return true
    if ('same' in result) {
        await refuseSame()
        return false
    }
    saveBook(B.setActive(result.book, activeId))
    markChosen()
    setAddingFrom(null)
    if (takePinGiven()) void noteTwoStepNow()
    if (!photoOf(activeId) && freshBook().profiles.length > 1) void fetchPhoto()
    return true
}

async function refuseSame() {
    const from = addingFrom()
    const wasNew = activeProfile()?.userId == null
    closeWrites()
    await endTelegramSession()
    stopSession()
    if (activeProfile()?.state === 'adding') {
        await wipeLocal(activeId)
        saveBook(B.removeProfile(freshBook(), activeId))
    } else if (wasNew) {
        // Signed in again as an account another profile already is: the profile keeps its lists and asks again.
        await deleteDatabase(names.mtcute)
    }
    setAddingFrom(null)
    leaveIntent({ kind: 'notice', text: 'same' })
    // A PIN profile is never gone back to without its PIN: the picker asks.
    reloadInto(B.backTarget(freshBook(), from))
}

/** The account's small Telegram photo, kept for the picker. */
export async function fetchPhoto() {
    try {
        const bytes = await api.myPhoto()
        if (!bytes) return
        const url = await new Promise<string | null>((resolve) => {
            const reader = new FileReader()
            reader.onload = () => resolve(typeof reader.result === 'string' ? reader.result : null)
            reader.onerror = () => resolve(null)
            reader.readAsDataURL(new Blob([bytes], { type: 'image/jpeg' }))
        })
        if (url) keepPhoto(activeId, url)
    } catch {}
}

// ---- PIN and name ----

export const pinsWork = () => typeof crypto !== 'undefined' && !!crypto.subtle

export async function tryPin(id: string, pin: string): Promise<B.PinAnswer> {
    // Counted on the book as it is once the PIN is derived: tries in another tab meanwhile still count.
    return B.checkPinIn(freshBook, saveBook, id, pin, Date.now(), crypto)
}

/** Sets or clears a PIN: only on the profile open and unlocked here, or one whose PIN was just entered. */
export async function changePin(id: string, pin: string | null): Promise<boolean> {
    if (needsPin(id)) return false
    saveBook(B.setPin(freshBook(), id, pin ? await B.makePin(pin, crypto) : null))
    // A PIN just set on the open profile: this tab keeps it open. One removed takes its unlock with it.
    if (id === activeId) {
        if (!pin) relock()
        else {
            unlock(id)
            if (sessionOpen()) void noteTwoStepNow()
        }
    }
    return true
}

/** Renames a profile; a PIN profile only once its PIN was entered (or it is open and unlocked here). */
export function renameProfile(id: string, name: string) {
    if (needsPin(id)) return
    saveBook(B.rename(freshBook(), id, name))
}

// ---- A forgotten PIN (forgotten-pin.md) ----
//
// The PIN is reset with the account's Telegram two-step password, asked on the profile's own session,
// and only where two-step verification was on when the PIN was last known (the `reset` note). Every
// doubt is a no. Nothing is deleted.

/**
 * Keeps the note from the open profile's session. Called only where its PIN was just given or set:
 * a note taken without the PIN would let whoever turns two-step verification on reset it. No answer
 * leaves the note as it was.
 */
async function noteTwoStepNow() {
    const p = B.find(freshBook(), activeId)
    if (pendingWork || !sessionOpen() || !p?.pin || p.userId === null) return
    try {
        const answer = await api.twoStepOn()
        // The PIN changed or the page left its profile meanwhile: the answer is dropped.
        if (!answer || !writesOpen() || B.find(freshBook(), activeId)?.pin?.hash !== p.pin.hash) return
        saveBook(B.noteTwoStep(freshBook(), activeId, answer.on, answer.id))
    } catch {}
}

/**
 * "Forgot the PIN?": whatever the PIN was asked for is given up, and the profile's own page starts
 * with the reset pending, showing nothing of the profile (as a pending sign out does).
 */
export async function forgotPin(id: string) {
    if (!B.find(freshBook(), id)?.pin) return
    verified.clear()
    const run: ResetRun = { from: tabChose() ? activeId : null, torn: false, handed: false }
    setGoing(run)
    // This page's own client holds the profile's lock; any other holder is another tab.
    if (!(id === activeId && sessionOpen()) && (await heldElsewhere(id, true))) return showToast({ kind: 'warning', text: t('accounts.open_elsewhere') })
    if (going() !== run) return
    if (!(await okToLeave(() => going() !== run))) return
    if (going() !== run) return
    run.torn = true
    await leave()
    // Left meanwhile: the page is already on its way back.
    if (going() !== run) return
    setPending({ kind: 'pinReset', id, ...(run.from ? { from: run.from } : {}) })
    relock()
    run.handed = true
    goHome()
}

/** A "Forgot the PIN?" this page is on its way to: `torn` once it lets go of its profile, `handed` once the next page is asked for. */
interface ResetRun {
    from: string | null
    torn: boolean
    handed: boolean
}
const [going, setGoing] = createSignal<ResetRun | null>(null)

/** How long the reset waits for Telegram before saying it cannot be reached. */
const RESET_WAIT_MS = 20_000

/** Set once this page, holding a pending reset, has read its session: the dialog shows over nothing of the profile. */
const [resetting, setResetting] = createSignal<{ signedIn: boolean } | null>(null)
export const pinResetting = resetting
/** A right password, for this page's profile and one new PIN: in memory only. */
let pass: string | null = null
export const dropPass = () => void (pass = null)
/** How long that lasts (ui/resetLimit.ts), and the timer that ends it on screen. */
let limit: ResetLimit | null = null
let limitTimer: ReturnType<typeof setTimeout> | undefined

/** False once the time a right password gave is over: the reset is left then. */
function inTime(): boolean {
    if (!limit || limit.left()) return true
    leaveReset()
    return false
}
function watchLimit() {
    clearTimeout(limitTimer)
    if (limit && inTime()) limitTimer = setTimeout(watchLimit, limit.left())
}
function startLimit() {
    limit = resetLimit()
    watchLimit()
}
/** Read before the page takes a key, a click or a touch: one after the time is over does nothing. */
function onResetInput(e: Event) {
    if (!limit) return
    if (limit.input()) return watchLimit()
    e.preventDefault()
    e.stopImmediatePropagation()
    leaveReset()
}

function showPinReset(signedIn: boolean) {
    if (resetOver) return
    // The PIN went meanwhile (another tab): nothing to reset.
    if (!B.find(freshBook(), activeId)?.pin) return cancelPinReset()
    setResetting({ signedIn })
}

/** The reset was finished or given up and the page is leaving: its dialogs closing on the way say nothing more. */
let resetOver = false

/** Back to the picker's locked pad: the old PIN stays. */
export function cancelPinReset() {
    if (resetOver) return
    dropReset(null)
    goHome()
}

/** The reset given up: nothing of it stays, and the tab's next page is on `from` (null: the picker). */
function dropReset(from: string | null) {
    resetOver = true
    dropPass()
    verified.clear()
    clearTimeout(limitTimer)
    setPending(null)
    relock()
    // A PIN profile opens locked, whichever it is: the unlock went above.
    chooseInTab(from)
}

/**
 * The reset was left rather than cancelled (the tab hidden, the page closed or reloaded, its time
 * over): the question goes, and the profile that was live before is live again. `gone`: the page is
 * unloading, so no other one is asked for.
 */
function leaveReset(gone = false) {
    const run = going()
    const here = pendingWork?.kind === 'pinReset'
    if (!here && !run) return
    if (!here && run) {
        // This page's own step to the reset page is not the viewer leaving.
        if (gone && run.handed) return
        setGoing(null)
        // Still on its profile (the question before the switch): it just stays.
        if (!run.torn) return
    } else if (resetOver) return
    dropReset(here ? (pendingWork?.from ?? null) : run!.from)
    if (!gone) goHome()
}

export type ResetNo = 'off' | 'ended' | 'offline' | { problem: string }

function within<T>(call: Promise<T>): Promise<T> {
    return new Promise((resolve, reject) => {
        const timer = setTimeout(() => reject(new Error('no answer')), RESET_WAIT_MS)
        call.then(resolve, reject).finally(() => clearTimeout(timer))
    })
}

function resetFailed(e: unknown): ResetNo {
    if ((e as { code?: number }).code === 401) return 'ended'
    // Telegram's own wait is said as it is; anything else is "cannot be reached".
    const said = failure(e)
    return said?.wait ? { problem: said.text } : 'offline'
}

/** Whether to ask the password: two-step verification is on now, and was on when the PIN was last known. */
export async function askPinReset(): Promise<'ask' | ResetNo> {
    if (!resetting()?.signedIn) return 'ended'
    // Only the note taken with the PIN counts: nothing is noted here, where no PIN was given.
    const noted = B.find(freshBook(), activeId)
    if (!noted || !B.canReset(noted)) return 'off'
    if (navigator.onLine === false) return 'offline'
    try {
        const answer = await within(api.twoStepOn())
        // Off is saved as soon as it is seen, so that the right PIN is needed again: left noted as on,
        // a password someone else switches on later would reset this PIN.
        if (answer && !answer.on) noteOff(answer.id)
        const p = B.find(freshBook(), activeId)
        if (!answer || !p?.pin) return 'offline'
        if (answer.id !== p.userId) return 'ended'
        return answer.on && B.canReset(p) ? 'ask' : 'off'
    } catch (e) {
        return resetFailed(e)
    }
}

const noteOff = (userId: number) => saveBook(B.noteTwoStep(freshBook(), activeId, false, userId))

/** Checks the password with Telegram; 'right' lets this page set one new PIN. */
export async function proveForPinReset(password: string): Promise<'right' | 'wrong' | ResetNo> {
    dropPass()
    const p = B.find(freshBook(), activeId)
    if (!resetting() || !p?.pin || !B.canReset(p)) return 'off'
    if (navigator.onLine === false) return 'offline'
    try {
        const proof = await within(api.provePassword(password, p.userId!))
        if (proof === 'notOn') noteOff(p.userId!)
        const now = B.find(freshBook(), activeId)
        if (!now?.pin || now.userId !== p.userId || !B.canReset(now)) return 'off'
        if (proof === 'wrong') return 'wrong'
        if (proof !== 'right') return proof === 'other' ? 'ended' : 'off'
        // Given up while Telegram was asked: the answer allows nothing.
        if (resetOver) return 'off'
        pass = activeId
        startLimit()
        return 'right'
    } catch (e) {
        return resetFailed(e)
    }
}

/** The new PIN, taken only with the pass of a right password; the profile then opens. */
export async function resetPin(pin: string): Promise<boolean> {
    if (!inTime() || pass !== activeId || pendingWork?.kind !== 'pinReset') return false
    const made = await B.makePin(pin, crypto)
    const book = freshBook()
    const p = B.find(book, activeId)
    // The pass ended while the PIN was hashed, the profile went, or another tab saw two-step verification off.
    if (!inTime() || pass !== activeId || !p?.pin || p.userId === null || !B.canReset(p)) return false
    saveBook(B.setActive(B.noteTwoStep(B.setPin(book, activeId, made), activeId, true, p.userId), activeId))
    resetOver = true
    dropPass()
    limit = null
    clearTimeout(limitTimer)
    setPending(null)
    unlock(activeId)
    leaveIntent({ kind: 'notice', text: 'pinSet' })
    reloadInto(activeId)
    return true
}

// ---- Leaving a reset: a child or a guest may be the next one at this browser ----

if (typeof document !== 'undefined') {
    // The unload hides the tab after `pagehide`: that is not the viewer switching away.
    let unloading = false
    window.addEventListener('pagehide', () => {
        unloading = true
        leaveReset(true)
    })
    window.addEventListener('pageshow', (event) => {
        unloading = false
        // Back from the back/forward cache with a reset that was dropped as the page went.
        if (event.persisted && resetOver) goHome()
    })
    document.addEventListener('visibilitychange', () => {
        if (document.visibilityState === 'hidden' && !unloading) leaveReset()
    })
    // The reset's own page loaded in a hidden tab: it was left during the switch.
    if (document.visibilityState === 'hidden') leaveReset()
    for (const type of ['keydown', 'pointerdown', 'touchstart', 'click']) onGlobal(window, type, onResetInput, { capture: true, passive: false })
}
