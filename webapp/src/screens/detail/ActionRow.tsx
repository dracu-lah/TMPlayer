// The one row of a title page (DR-1): Play, Download, Trailer, Watch later, Watched, More, in that order
// on every screen, as the apps draw it. Where it does not fit, the words under the buttons go, then the
// gaps close, then Play says less; only then do Watched and Watch later leave for More (Download and
// Trailer never do). What does not belong in the row is a line of More.
import { createEffect, createSignal, For, on, onCleanup, onMount, Show, type JSX } from 'solid-js'
import { MoreVerticalIcon, PlayIcon } from '@hugeicons/core-free-icons'
import { t } from '../../i18n'
import { Icon, type IconData } from '../../ui/Icon'
import { Round } from './Round'

export interface RowAction {
    icon: IconData
    label: string
    on?: boolean
    onClick?: (e: MouseEvent & { currentTarget: HTMLButtonElement }) => void
    href?: string
    popup?: boolean
    /** Why it cannot be done: the button is greyed out, never runs `onClick`, and a press says these words. */
    why?: string
}

// The steps a row takes until it fits; each keeps the ones before it.
const ICONS = 1
const TIGHT = 2
const SHORT = 3
const NO_WATCHED = 4
const NO_LATER = 5
const BARE = 6

export function ActionRow(props: {
    title: string
    play: string
    playShort: string
    onPlay: () => void
    download?: RowAction
    trailer?: RowAction
    /** The trailer is still being asked about: its place is held. */
    trailerComing?: boolean
    watchLater: RowAction
    watched: RowAction
    /** More's own lines. */
    more: RowAction[]
}): JSX.Element {
    let row!: HTMLDivElement
    let menu!: HTMLDialogElement
    let whyNot!: HTMLDialogElement
    const [step, setStep] = createSignal(0)
    // An upright phone or tablet starts without words, as the apps' row does there.
    const first = () => {
        const form = document.documentElement.dataset.form
        return form !== 'desktop' && form !== 'tv' && matchMedia('(orientation: portrait)').matches ? ICONS : 0
    }
    const fit = () => {
        let s = first()
        setStep(s)
        while (s < BARE && row.scrollWidth > row.clientWidth + 1) setStep(++s)
    }
    // Measured a frame later, outside Solid's batch: inside an effect a step does not reach the page before
    // the next measure, and a resize observer may not change the row's own size inside its call.
    let frame = 0
    const soon = () => {
        cancelAnimationFrame(frame)
        frame = requestAnimationFrame(fit)
    }
    onMount(() => {
        let measured = ''
        const watch = new ResizeObserver(() => {
            const room = `${row.clientWidth} ${getComputedStyle(row).fontSize}`
            if (room === measured) return
            measured = room
            soon()
        })
        watch.observe(row)
        onCleanup(() => (cancelAnimationFrame(frame), watch.disconnect()))
        void document.fonts?.ready.then(soon)
    })
    createEffect(on(() => [props.play, !!props.download, !!props.trailer, !!props.trailerComing], soon, { defer: true }))
    const dropped = () => [...(step() >= NO_LATER ? [props.watchLater] : []), ...(step() >= NO_WATCHED ? [props.watched] : [])]
    const lines = () => [...dropped(), ...props.more]
    const round = (a: RowAction) => <Round icon={a.icon} label={a.label} on={a.on} onClick={a.why ? () => !whyNot.open && whyNot.showModal() : a.onClick} href={a.href} popup={a.popup} why={a.why} />
    const pick = (a: RowAction, e: MouseEvent & { currentTarget: HTMLButtonElement }) => {
        menu.close()
        a.onClick?.(e)
    }
    return (
        <>
            <div class="detail-row" ref={row} classList={{ 'no-words': step() >= ICONS, tight: step() >= TIGHT, bare: step() >= BARE }}>
                <button type="button" class="detail-play" data-tv-first aria-label={step() >= BARE ? props.play : undefined} onClick={props.onPlay}>
                    <Icon icon={PlayIcon} size={22} />
                    <Show when={step() < BARE}>
                        <span class="detail-play-text">{step() >= SHORT ? props.playShort : props.play}</span>
                    </Show>
                </button>
                <Show when={props.download}>{(a) => round(a())}</Show>
                <Show when={props.trailer} fallback={<Show when={props.trailerComing}><span class="detail-round detail-round-coming" aria-hidden="true"><span class="detail-round-disc" /></span></Show>}>
                    {(a) => round(a())}
                </Show>
                <Show when={step() < NO_LATER}>{round(props.watchLater)}</Show>
                <Show when={step() < NO_WATCHED}>{round(props.watched)}</Show>
                <Show when={lines().length}>
                    <Round icon={MoreVerticalIcon} label={t('common.more')} popup onClick={() => menu.showModal()} />
                </Show>
            </div>
            <dialog class="confirm card-menu detail-more-menu" ref={menu} aria-labelledby="detail-more-title" onClick={(e) => e.target === menu && menu.close()}>
                <h2 id="detail-more-title">{props.title}</h2>
                <For each={lines()}>
                    {(a) => (
                        <button class="menu-row" type="button" aria-pressed={a.on === undefined ? undefined : a.on} aria-haspopup={a.popup ? 'dialog' : undefined} onClick={(e) => pick(a, e)}>
                            <Icon icon={a.icon} size={22} />
                            <span>{a.label}</span>
                        </button>
                    )}
                </For>
                <div class="confirm-buttons">
                    <button class="link" type="button" onClick={() => menu.close()}>{t('common.cancel')}</button>
                </div>
            </dialog>
            <dialog class="confirm" ref={whyNot} aria-labelledby="detail-why-title" aria-describedby="detail-why-text" onClick={(e) => e.target === whyNot && whyNot.close()}>
                <h2 id="detail-why-title">{props.download?.label}</h2>
                <p id="detail-why-text">{props.download?.why}</p>
                <div class="confirm-buttons">
                    <button class="link" type="button" onClick={() => whyNot.close()}>{t('common.close')}</button>
                </div>
            </dialog>
        </>
    )
}
