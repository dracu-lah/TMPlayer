// The sponsor flow's state on the page: the shared clock (sponsorRules), kept on this device
// (sponsorKeep), as one signal every card, row and the sheet read. A place asks only through
// `claim`, which checks the rule and spends the clock in one step, so two places cannot both pass.
// The web page has no kids lock; a PIN profile means no payment screen anywhere.
import { createSignal } from 'solid-js'
import { activeProfile } from '../accounts'
import { form } from '../form'
import { t } from '../i18n'
import { showToast } from './Toast'
import { keeper } from './sponsorKeep'
import * as R from './sponsorRules'
import './sponsor.css'

const keep = keeper(() => localStorage)

const [state, setState] = createSignal<R.SponsorState>(keep.read())
export const sponsorState = state

/** Another tab changed the record: this one follows (never the other way round). */
if (typeof window !== 'undefined') {
    window.addEventListener('storage', (e) => {
        if (e.key === R.RECORD_KEY) setState(keep.read())
    })
}

/** One edit: read the record fresh (another tab may have moved the clock), change it, keep it. */
export function edit(change: (s: R.SponsorState) => R.SponsorState): R.SponsorState {
    const next = change(keep.read())
    keep.write(next)
    setState(next)
    return next
}

/** True while a video plays (the layer sets it from the address): nothing asks over it. */
const [playing, setPlaying] = createSignal(false)
export { setPlaying }

/** A place already asked in this run of the page: one ask per run. */
let sessionAsked = false

/** No payment screen at all: a PIN protected profile (the web has no kids lock). */
export const paymentsOff = (): boolean => !!activeProfile()?.pin

/** The sheet and its cards are for the phone and desktop skins: the TV's remote walk has no sheet yet (the apps' TV gets its own, S4c). */
export const sheetHere = (): boolean => form() !== 'tv' && !paymentsOff()

function gates(): R.SponsorGates {
    return { pinProfile: !!activeProfile()?.pin, playingVideo: playing(), sessionAsked }
}

/** May `place` ask now? (No side effect.) */
export function mayAsk(place: R.SponsorPlace): boolean {
    return sheetHere() && R.shouldAsk(place, Date.now(), keep.read(), gates())
}

/** Asks from `place` if the rule allows: counts it shown, starts the 7 day gap and uses this run's one ask. */
export function claim(place: R.SponsorPlace): boolean {
    if (!mayAsk(place)) return false
    sessionAsked = true
    edit((s) => R.shown(s, place, Date.now()))
    return true
}

/** The page was opened: the first launch is noted once. */
export function noteLaunch() {
    if (keep.read().firstSeenAt > 0) return
    edit((s) => R.noteFirstSeen(s, Date.now()))
}

/** Videos counted this run, by key: a video near its end saves again every few seconds. */
const counted = new Set<string>()
const [finishedWatch, setFinishedWatch] = createSignal(0)
/** Bumped when a video was watched to the end: the layer then looks for a moment to ask. */
export { finishedWatch }

/** A video watched to the end, counted once per run (the same video again after a reload counts again, as the apps count a replay). */
export function noteWatchFinished(key: string) {
    if (counted.has(key) || counted.size > 5_000) return
    counted.add(key)
    edit((s) => R.noteWatch(s, Date.now()))
    setFinishedWatch((n) => n + 1)
}

export const isSupporter = (): boolean => state().supporter

// ---- the sheet's open state -----------------------------------------------------------------

/** The sheet on screen and where it was opened from, or null. The layer (SponsorLayer.tsx) draws it. */
export interface Open {
    place: R.SponsorPlace
    /** Starts on the thank you (a supporter opens it from Settings). */
    thanks: boolean
}
const [open, setOpen] = createSignal<Open | null>(null)
export { open as sponsorOpen }

/** Opens the sheet from `place` (a card's Sponsor, a row, the moment after a watch). A PIN profile and the TV get nothing. */
export function openSponsor(place: R.SponsorPlace, tap = true) {
    if (!sheetHere() || open()) return
    if (tap) edit((s) => R.tapped(s, place))
    setOpen({ place, thanks: keep.read().supporter })
}
export function closeSponsor() {
    setOpen(null)
}

// ---- the answers ---------------------------------------------------------------------------

/** What a decline says, warmly, with the days named when there are some. */
export function declineText(d: R.Decline): string {
    if (d.state.never) return t('support.decline_never')
    return d.days ? t('support.decline_later_days', { days: d.days }) : t('support.decline_later')
}

/** Says a decline and offers Undo for 10 seconds. */
export function announceDecline(d: R.Decline) {
    showToast({
        kind: 'info',
        text: declineText(d),
        ms: R.UNDO_MS,
        action: { label: t('support.decline_undo'), run: () => void edit((s) => R.undoDecline(s, d)) },
    })
}

/** "Remind me" as one step: Back, Escape, a press outside and the card's Maybe later all end here. */
export function remindMe(place: R.SponsorPlace): R.Decline {
    let made!: R.Decline
    edit((s) => (made = R.remindLater(s, Date.now(), place)).state)
    return made
}

export function neverAgain(): R.Decline {
    let made!: R.Decline
    edit((s) => (made = R.dontAskAgain(s)).state)
    return made
}

