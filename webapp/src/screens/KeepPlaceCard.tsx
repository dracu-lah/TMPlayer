import { createEffect, createSignal, onCleanup, Show } from 'solid-js'
import { CloudSyncIcon } from '@hugeicons/core-free-icons'
import { t } from '../i18n'
import { Icon } from '../ui/Icon'
import { showToast } from '../ui/Toast'
import { delayMs } from '../sync/retry'
import type { SyncChats } from '../sync/format'
import { foldersTaken, offeredPick } from '../sync/offer'
import { addedChats, addedMode, follows, setAddedChats, setFollows } from '../store'
import { me } from '../session'
import { call } from '../tg/rpc'
import type { Followed } from '../tg/follow'
import { chatName } from './Chats'
import { keepPlaceFound, keepPlaceNotNow, keepPlaceOffer, keepPlacePending, keepPlaceShown, keepPlaceYes, lookForSync } from '../sync'
import { chatsMode } from '../ui/chatsMode'

/**
 * The other device's chats taken (the apps' ResumeSync.takeChats): "All chats" as it is there, else
 * its chats and folders beside what was picked here. Never a part in silence: when a chat or a
 * folder cannot be read, the present choice stays. The toast's key says which happened.
 */
async function takeOffer(offer: SyncChats): Promise<'syncplace.offer_done' | 'chats.some_not_loaded' | 'syncplace.started'> {
    try {
        const chosen = await addedChats()
        if (offer.all) {
            setAddedChats(chosen, true)
            return 'syncplace.offer_done'
        }
        const [main, archive] = await Promise.all([call('chats', [false]), call('archivedChats', [])])
        const next = offeredPick(offer, [...main, ...archive].map((c) => ({ id: c.id, title: chatName(c) })), chosen, addedMode() === 'picked')
        if (!next) return 'chats.some_not_loaded'
        let followed: Followed | null = null
        if (offer.folders.length) {
            if (me()) followed = (await call('followFolders', [{ ...follows(), me: me()!.id, edit: { offer: offer.folders } }])) as Followed | null
            if (!followed || !foldersTaken(offer, followed.on)) return 'chats.some_not_loaded'
        }
        if (!offer.ids.length && !offer.folders.length) return 'syncplace.started'
        setAddedChats(next)
        if (followed) {
            const { stopped: _, ...kept } = followed
            setFollows(kept)
        }
        return 'syncplace.offer_done'
    } catch {
        return 'chats.some_not_loaded'
    }
}

/** The question is on screen now: the sponsor card (SponsorCards.tsx) leaves this visit to it. */
const [keep, setKeep] = createSignal(false)
/** Home has no Continue watching row, so the card waits at the foot and shows only for another device's sync. */
const [foot, setFoot] = createSignal(false)
export const keepCardOpen = () => keep() && (!foot() || keepPlaceFound())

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
export function KeepPlaceCard(props: { eligible: boolean; foot?: boolean }) {
    createEffect(() => setFoot(!!props.foot))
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
        // No answer is looked for again, with the sync's own back off.
        let failures = 0
        let gone = false
        const look = async () => {
            if (!(await lookForSync()) && !gone) timer = window.setTimeout(look, delayMs(++failures, 0, Math.random()))
        }
        let timer = window.setTimeout(look, 30_000)
        onCleanup(() => {
            gone = true
            clearTimeout(timer)
        })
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
    /** The other device's chats, and the sync on with the same press. */
    const useOffer = async (offer: SyncChats) => {
        // It changes the chats shown: asked for while the Chats tab asks.
        if (chatsMode() === 'pin' && !(await (await import('../ui/Profiles')).askChatsPin())) return
        setKeep(false)
        settle()
        const said = await takeOffer(offer)
        await keepPlaceYes()
        showToast({ kind: said === 'chats.some_not_loaded' ? undefined : 'success', text: t(said) })
    }
    const offerText = (o: SyncChats) => {
        const device = o.device || t('syncplace.conflict_other_device')
        if (o.all) return t('syncplace.offer_all', { device })
        return o.ids.length ? t('syncplace.offer_chats', { count: o.ids.length, device }) : t('syncplace.offer_folders', { device })
    }
    return (
        <Show when={keep() && (!props.foot || keepPlaceFound())}>
            <section class="keep-place" aria-labelledby="keep-place-title" ref={watch}>
                <Icon icon={CloudSyncIcon} size={28} class="keep-place-icon" />
                <div class="keep-place-text">
                    <h2 id="keep-place-title">{t(keepPlaceFound() ? 'syncplace.card_found_title' : 'syncplace.card_title')}</h2>
                    <p>{t('syncplace.card_body')}</p>
                    <p class="muted small">{t('syncplace.card_hint')}</p>
                </div>
                <Show when={keepPlaceOffer()}>
                    {(offer) => (
                        <button type="button" class="picker-all keep-place-offer" onClick={() => void useOffer(offer())}>
                            <span class="picker-all-text">
                                <span class="picker-all-title">{offerText(offer())}</span>
                                <span class="muted small">{t('syncplace.offer_detail')}</span>
                            </span>
                        </button>
                    )}
                </Show>
                <div class="keep-place-buttons">
                    <button type="button" class="link" onClick={notNow}>{t('syncplace.card_no')}</button>
                    <button type="button" class="primary" onClick={yes}>{t('syncplace.card_yes')}</button>
                </div>
            </section>
        </Show>
    )
}
