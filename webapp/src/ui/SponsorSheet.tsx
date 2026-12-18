// The sponsor sheet (sponsor plan 2026-12-08): the apps' one portrait card, on the web. One native
// modal <dialog>, one view at a time: the ask (art, title, one body line, "Sponsor", "Maybe later"),
// "How do you want to sponsor?" (the ways: UPI in India, Buy Me a Coffee, GitHub Sponsors), the UPI
// step (the amount slider lives inside it), "Did it go through?" (after a pay was started: honour
// system, nothing is checked) and the thanks (the picture, "Thank you", "Done"). A bottom sheet on a
// phone, a window from 600 px. Drawn by SponsorLayer when something opens it, as a chunk of its own,
// so the page that never asks never loads it.
//
// The rule, as the apps keep it: every place shares one clock; Maybe later climbs 7, 14, 30 days, then
// only Settings remains; Back, Escape and a press outside count as Maybe later; each decline says so
// warmly and offers Undo for 10 seconds. No countdown, no fake urgency, nothing locked, nothing
// disabled. Focus starts on the quiet exit, which is as large as Sponsor, so a stray Enter pays
// nothing. The amount (0, 49, 99, 199, 499 rupees, 99 marked Suggested) exists only in India, inside
// the UPI step; Buy Me a Coffee and GitHub Sponsors take any amount on their own page.
import { createSignal, onMount, Show, For } from 'solid-js'
import { t } from '../i18n'
import { announceDecline, closeSponsor, edit, remindMe, sponsorState, type Open } from './sponsor'
import { ClayArt } from './ClayArt'
import * as R from './sponsorRules'
import { openUpi, UPI_LINK } from './UpiDialog'

export const BMC_URL = 'https://buymeacoffee.com/nevil.dev'
export const GITHUB_SPONSORS_URL = 'https://github.com/sponsors/dracu-lah'

type View = 'ask' | 'ways' | 'upi' | 'return' | 'thanks'

/** India as core's SupportRegion says it, from the browser's own time zone and languages (nothing is sent). `?sup-region=in|world` forces it while developing. */
function region(): boolean {
    let zone: string | undefined
    try {
        zone = Intl.DateTimeFormat().resolvedOptions().timeZone
    } catch {
        zone = undefined
    }
    let langs: readonly string[] = []
    try {
        langs = navigator.languages?.length ? navigator.languages : [navigator.language ?? '']
    } catch {
        langs = []
    }
    let forced: string | null = null
    if (import.meta.env.DEV) {
        try {
            forced = new URLSearchParams(location.search).get('sup-region')
        } catch {
            forced = null
        }
    }
    return R.isIndia(zone, langs, forced)
}

export default function SponsorSheet(props: { open: Open }) {
    let dialog!: HTMLDialogElement
    let exit: HTMLButtonElement | undefined
    let askTitle: HTMLHeadingElement | undefined
    const asks = props.open.place !== 'Settings' && props.open.place !== 'Thanks'
    const india = region()
    // The one honest support note: an ask shows it until it was seen once, Settings always. Fixed when the sheet opens.
    const note = R.noteDue(asks, sponsorState())
    const [view, setView] = createSignal<View>(props.open.thanks ? 'thanks' : 'ask')
    const [idx, setIdx] = createSignal(R.NOTCHES.indexOf(R.DEFAULT_NOTCH))
    const [said, setSaid] = createSignal('')
    // Set when the viewer answered for themselves (a decline button, a thank you): closing then adds nothing.
    let answered = false

    const notch = () => R.NOTCHES[idx()] ?? R.DEFAULT_NOTCH
    const rupees = (n: number) => t('support.slider_rupees', { amount: n })
    const valueText = (n: number) => (n === 0 ? t('support.slider_zero') : t(n === R.DEFAULT_NOTCH ? 'support.slider_value_suggested' : 'support.slider_value', { amount: n }))
    const state = sponsorState

    /** Moves to another step and puts the focus on its heading (the screen reader reads where it is). */
    const go = (next: View) => {
        if (next === 'ways' && note && asks) edit(R.markNoteSeen)
        setView(next)
        setSaid('')
        queueMicrotask(() => document.getElementById(`sponsor-${next}-h`)?.focus())
    }
    const close = () => dialog.close()
    // Escape, a press outside, Remind me and Close all arrive here once the dialog is closed.
    const finished = () => {
        if (note && asks) edit(R.markNoteSeen)
        if (asks && !answered && !state().supporter) announceDecline(remindMe(props.open.place))
        closeSponsor()
    }
    const supported = () => {
        answered = true
        edit((s) => R.markSupporter(s, Date.now()))
        setSaid('')
        setView('thanks')
        queueMicrotask(() => document.getElementById('sponsor-thanks-h')?.focus())
    }
    const payUpi = () => {
        setView('return')
        // Behind the UPI window the heading cannot take focus: it waits for the window to close.
        openUpi(R.upiLink(UPI_LINK, notch()), () => document.getElementById('sponsor-return-h')?.focus())
    }
    const toReturn = () => {
        // The coffee page opens in its own tab (the link's own work); the sheet turns to the question behind it.
        setTimeout(() => {
            setView('return')
            document.getElementById('sponsor-return-h')?.focus()
        }, 0)
    }
    const notYet = () => {
        setView('ask')
        setSaid(t('support.return_no_note'))
        queueMicrotask(() => askTitle?.focus())
    }

    onMount(() => {
        dialog.showModal()
        // The exit is as large as the pay button and holds the focus, so a stray Enter pays nothing.
        if (view() === 'ask') (exit ?? askTitle)?.focus()
        else document.getElementById('sponsor-thanks-h')?.focus()
    })

    return (
        <dialog
            class="confirm sponsor-sheet"
            ref={dialog}
            aria-labelledby={`sponsor-${view()}-h`}
            data-region={india ? 'in' : 'world'}
            data-view={view()}
            onClose={finished}
            onClick={(e) => {
                if (e.target === dialog) close()
            }}
        >
            <Show when={view() === 'ask'}>
                <div class="sponsor-state" data-state="ask">
                    <ClayArt name="sponsor" size={112} />
                    <h2 class="sponsor-title" id="sponsor-ask-h" tabindex="-1" ref={askTitle}>{note ? t('support.note_title') : t('support.sheet_title')}</h2>
                    <p class="sponsor-body">{note ? t('support.note_body') : t('support.sheet_body')}</p>
                    <Show when={note}>
                        <p class="sponsor-note muted small" data-sponsor-note>{t('support.note_small')}</p>
                    </Show>
                    <div class="sponsor-actions">
                        <button type="button" class="primary sponsor-pay" onClick={() => go('ways')}>
                            {t('support.sponsor_button')}
                        </button>
                        <button type="button" class="outline-button sponsor-exit" ref={exit} onClick={close}>
                            {asks ? (note ? t('support.note_not_now') : t('support.maybe_later')) : t('support.sheet_close')}
                        </button>
                    </div>
                </div>
            </Show>

            <Show when={view() === 'ways'}>
                <div class="sponsor-state" data-state="ways">
                    <h2 class="sponsor-title" id="sponsor-ways-h" tabindex="-1">{t('support.ways_title')}</h2>
                    <div class="sponsor-ways">
                        <Show when={india}>
                            <button type="button" class="sponsor-way" onClick={() => go('upi')}>
                                <span class="sponsor-way-title">{t('support.pay_upi')}</span>
                                <span class="sponsor-way-detail">{t('support.upi_detail')}</span>
                            </button>
                        </Show>
                        <a class="sponsor-way" href={BMC_URL} target="_blank" rel="noopener" onClick={toReturn}>
                            <span class="sponsor-way-title">{t('support.buy_coffee')}</span>
                            <span class="sponsor-way-detail">{t('support.coffee_detail')}</span>
                        </a>
                        <a class="sponsor-way" href={GITHUB_SPONSORS_URL} target="_blank" rel="noopener" onClick={toReturn}>
                            <span class="sponsor-way-title">{t('support.sponsor_github')}</span>
                            <span class="sponsor-way-detail">{t('support.github_detail')}</span>
                        </a>
                    </div>
                    <div class="sponsor-actions sponsor-actions-one">
                        <button type="button" class="outline-button sponsor-exit" onClick={() => go('ask')}>{t('common.back')}</button>
                    </div>
                </div>
            </Show>

            <Show when={view() === 'upi'}>
                <div class="sponsor-state" data-state="upi">
                    <h2 class="sponsor-title" id="sponsor-upi-h" tabindex="-1">{t('support.pay_upi')}</h2>
                    <div class="sponsor-amount">
                        <div class="sponsor-amount-head">
                            <label class="sponsor-amount-label" for="sponsor-range">{t('support.slider_label')}</label>
                            <output class="sponsor-value" for="sponsor-range">{notch() === 0 ? t('support.slider_zero') : rupees(notch())}</output>
                            <Show when={notch() === R.DEFAULT_NOTCH}>
                                <span class="sponsor-tag">{t('support.slider_suggested')}</span>
                            </Show>
                        </div>
                        <input
                            class="sponsor-range"
                            id="sponsor-range"
                            type="range"
                            min="0"
                            max={R.NOTCHES.length - 1}
                            step="1"
                            value={idx()}
                            aria-valuetext={valueText(notch())}
                            onInput={(e) => setIdx(Number(e.currentTarget.value))}
                        />
                        {/* The labels repeat the value for the eye: a pointer can pick one, the keyboard and a screen reader use the slider. */}
                        <div class="sponsor-notches" aria-hidden="true">
                            <For each={R.NOTCHES}>
                                {(n, i) => (
                                    <button type="button" tabindex="-1" style={{ '--at': i() / (R.NOTCHES.length - 1) }} classList={{ 'is-on': i() === idx(), 'is-default': n === R.DEFAULT_NOTCH }} onClick={() => setIdx(i())}>
                                        {rupees(n)}
                                    </button>
                                )}
                            </For>
                        </div>
                    </div>
                    <div class="sponsor-actions">
                        <Show
                            when={notch() > 0}
                            fallback={
                                <button type="button" class="primary sponsor-pay" onClick={close}>
                                    {t('support.sheet_continue')}
                                </button>
                            }
                        >
                            <button type="button" class="primary sponsor-pay" onClick={payUpi}>
                                {t('support.sponsor_amount', { amount: rupees(notch()) })}
                            </button>
                        </Show>
                        <button type="button" class="outline-button sponsor-exit" onClick={() => go('ways')}>{t('common.back')}</button>
                    </div>
                </div>
            </Show>

            <Show when={view() === 'return'}>
                <div class="sponsor-state" data-state="return">
                    <ClayArt name="scan" size={96} />
                    <h2 class="sponsor-title" id="sponsor-return-h" tabindex="-1">{t('support.return_title')}</h2>
                    <div class="sponsor-actions">
                        <button type="button" class="primary sponsor-pay" onClick={supported}>{t('support.return_yes')}</button>
                        <button type="button" class="outline-button sponsor-exit" onClick={notYet}>{t('support.return_no')}</button>
                    </div>
                </div>
            </Show>

            <Show when={view() === 'thanks'}>
                <div class="sponsor-state" data-state="thanks">
                    <ClayArt name="medal" size={112} />
                    <h2 class="sponsor-title" id="sponsor-thanks-h" tabindex="-1">{t('support.thanks_headline')}</h2>
                    <div class="sponsor-actions sponsor-actions-one">
                        <button type="button" class="primary sponsor-pay" onClick={close}>{t('support.thanks_done')}</button>
                    </div>
                </div>
            </Show>

            <p class="sponsor-said" role="status" aria-live="polite">{said()}</p>
        </dialog>
    )
}
