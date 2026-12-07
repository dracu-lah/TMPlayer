// Where the sponsor sheet is asked from on the page, besides Settings and the moment after a watch
// (ui/SponsorLayer.tsx): Home's card (the web's own place, "Web") and the quiet line on an empty
// Downloads and at the top of Chats ("Empty"). Both go through the one shared clock (ui/sponsor.ts):
// a place that asks counts as shown, starts the 7 day gap for every place and uses this run's one
// ask, and what it decided stays until the page is reloaded, so the card never pops in or out while
// Home draws its rows again. Maybe later is the same size as Sponsor, says so warmly and offers Undo
// for 10 seconds; no countdown, nothing disabled, nothing locked.
import { createEffect, createSignal, onCleanup, Show } from 'solid-js'
import { t } from '../i18n'
import { keepPlacePending } from '../sync'
import { keepCardOpen } from './KeepPlaceCard'
import { claim, declineText, edit, openSponsor, remindMe, sheetHere, sponsorState } from '../ui/sponsor'
import { ClayArt } from '../ui/ClayArt'
import * as R from '../ui/sponsorRules'

type CardState = 'off' | 'ask' | 'declined'
const [card, setCard] = createSignal<CardState>('off')
let homeDecided = false
/** Home asked the sync question this visit: the sponsor card waits for a later one, never two questions at once. */
let yielded = false
let homeDecline: R.Decline | null = null

/**
 * Home's card under its first row. `eligible` is false until Home has rows (never over a first run
 * or an empty page); the one question about keeping the place on every device goes first.
 */
export function SponsorHomeCard(props: { eligible: boolean }) {
    createEffect(() => {
        if (homeDecided || !props.eligible || !sheetHere()) return
        if (keepPlacePending() || keepCardOpen()) {
            yielded = true
            return
        }
        homeDecided = true
        if (yielded) return
        if (claim('Web')) setCard('ask')
    })
    let undoTimer = 0
    onCleanup(() => clearTimeout(undoTimer))
    const later = () => {
        homeDecline = remindMe('Web')
        setCard('declined')
        undoTimer = window.setTimeout(() => setCard('off'), R.UNDO_MS)
        queueMicrotask(() => document.querySelector<HTMLElement>('[data-sponsor-undo]')?.focus())
    }
    const undo = () => {
        clearTimeout(undoTimer)
        const d = homeDecline
        if (d) edit((s) => R.undoDecline(s, d))
        setCard('ask')
        queueMicrotask(() => document.querySelector<HTMLElement>('[data-sponsor-later]')?.focus())
    }
    return (
        <Show when={card() !== 'off' && sheetHere() && !sponsorState().supporter}>
            <section class="sponsor-card" aria-labelledby="sponsor-card-title">
                <ClayArt name="sponsor" size={64} />
                <div>
                    <h2 id="sponsor-card-title">{t('support.sheet_title')}</h2>
                    <p role="status" aria-live="polite">
                        {card() === 'declined' && homeDecline ? declineText(homeDecline) : t('support.place_card')}
                    </p>
                </div>
                <div class="sponsor-card-actions">
                    <Show
                        when={card() === 'ask'}
                        fallback={
                            <button type="button" class="outline-button" data-sponsor-undo onClick={undo}>
                                {t('support.decline_undo')}
                            </button>
                        }
                    >
                        <button type="button" class="primary" onClick={() => openSponsor('Web')}>
                            {t('support.sponsor_button')}
                        </button>
                        <button type="button" class="outline-button" data-sponsor-later onClick={later}>
                            {t('support.maybe_later')}
                        </button>
                    </Show>
                </div>
            </section>
        </Show>
    )
}

let quietDecided = false
const [quiet, setQuiet] = createSignal(false)

/** The quiet line (Downloads empty, Chats top): one sentence and one button. Closing the sheet counts as Remind me. */
export function SponsorQuiet() {
    createEffect(() => {
        if (quietDecided || !sheetHere()) return
        quietDecided = true
        if (claim('Empty')) setQuiet(true)
    })
    return (
        <Show when={quiet() && sheetHere() && !sponsorState().supporter}>
            <p class="sponsor-quiet">
                <span>{t('support.place_empty')}</span>
                <button type="button" class="link" onClick={() => openSponsor('Empty')}>
                    {t('support.sponsor_button')}
                </button>
            </p>
        </Show>
    )
}
