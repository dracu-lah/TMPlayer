import { createEffect, createSignal, onCleanup, Show } from 'solid-js'
import { CloudSyncIcon } from '@hugeicons/core-free-icons'
import { t } from '../i18n'
import { Icon } from '../ui/Icon'
import { showToast } from '../ui/Toast'
import { keepPlaceFound, keepPlaceNotNow, keepPlacePending, keepPlaceShown, keepPlaceYes, lookForSync } from '../sync'

/** The question is on screen now: the sponsor card (SponsorCards.tsx) leaves this visit to it. */
const [keep, setKeep] = createSignal(false)
export const keepCardOpen = keep

/**
 * Home's one question about resume across devices (the apps' KeepPlaceCard): "Keep my place on
 * all my devices?", under Continue watching, never over a first run or an empty page. A visit counts
 * once the card has been on screen for a second; after three, or either answer, it is left to Settings.
 * "Yes" turns the sync on (the viewer's own act: until then nothing is read from or written to
 * Saved Messages) and syncs at once; "Not now" only closes the card. A sync that is already on
 * (turned on in Settings, or by an earlier visit) never shows it.
 *
 * `eligible` is false until Home has something to show. The card stays for as long as this Home is
 * on screen after it was counted as shown, as the apps' does.
 */
export function KeepPlaceCard(props: { eligible: boolean }) {
    createEffect(() => {
        if (keepPlacePending() && props.eligible) setKeep(true)
    })
    // Seen: half of it on screen for a second.
    const watch = (card: HTMLElement) => {
        let timer = 0
        const observer = new IntersectionObserver(
            ([entry]) => {
                clearTimeout(timer)
                if (entry?.isIntersecting) timer = window.setTimeout(keepPlaceShown, 1000)
            },
            { threshold: 0.5 },
        )
        observer.observe(card)
        onCleanup(() => {
            clearTimeout(timer)
            observer.disconnect()
        })
    }
    createEffect(() => {
        if (!keep()) return
        const timer = window.setTimeout(() => void lookForSync(), 30_000)
        onCleanup(() => clearTimeout(timer))
    })
    /** The card's buttons are gone: the keyboard goes to the first video of Home, else the heading, never to the top of the page. */
    const settle = () => {
        const next = document.querySelector<HTMLElement>('.home-row a.card') ?? document.querySelector<HTMLElement>('.home-title')
        if (next) {
            if (!next.matches('a, button')) next.tabIndex = -1
            next.focus({ preventScroll: true })
        }
    }
    const yes = () => {
        setKeep(false)
        settle()
        void keepPlaceYes()
        showToast({ kind: 'success', text: t('syncplace.started') })
    }
    const notNow = () => {
        setKeep(false)
        settle()
        keepPlaceNotNow()
    }
    return (
        <Show when={keep()}>
            <section class="keep-place" aria-labelledby="keep-place-title" ref={watch}>
                <Icon icon={CloudSyncIcon} size={28} class="keep-place-icon" />
                <div class="keep-place-text">
                    <h2 id="keep-place-title">{t(keepPlaceFound() ? 'syncplace.card_found_title' : 'syncplace.card_title')}</h2>
                    <p>{t('syncplace.card_body')}</p>
                    <p class="muted small">{t('syncplace.card_hint')}</p>
                </div>
                <div class="keep-place-buttons">
                    <button type="button" class="link" onClick={notNow}>{t('syncplace.card_no')}</button>
                    <button type="button" class="primary" onClick={yes}>{t('syncplace.card_yes')}</button>
                </div>
            </section>
        </Show>
    )
}
