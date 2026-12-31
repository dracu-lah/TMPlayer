// Which lists to keep, when this browser and the sync file disagree on the main things (HX96, the
// apps' SyncConflictDialog): Merge (recommended, and where focus starts, so a stray
// Enter or a TV remote's OK loses nothing), Use this device, Use the other device, each with what it
// keeps. Escape, the TV's Back, a press on the backdrop and "Ask me next time" all put it off: this
// browser's lists stay as they are and it is asked again when the app opens next.
import { createSignal, onMount, Show } from 'solid-js'
import { ArrowLeft01Icon, ArrowRight01Icon, Delete02Icon, RefreshIcon, SmartPhone01Icon, Tv01Icon } from '@hugeicons/core-free-icons'
import { t, language } from '../i18n'
import { locked } from '../accounts'
import { answerConflict, deferConflict, syncConflict } from '../sync'
import { confirms, removes, type Choice, type Conflict, type Side } from '../sync/conflict'
import { closeModal, isOpen, openModal } from './confirmCore'
import { Icon, type IconData } from './Icon'
import './confirm.css'

const counts = (s: Side) => t('syncplace.conflict_counts', { resume: s.resume, later: s.later, favourites: s.favourites })
const short = (s: Side) => t('syncplace.conflict_short_counts', { resume: s.resume, later: s.later, favourites: s.favourites })

// One answer as a button: its icon, its words, and a chevron, so it reads as pressable.
function Option(props: { choice: string; icon: IconData; title: string; detail?: string; primary?: boolean; ref?: (el: HTMLButtonElement) => void; onPick: (e: MouseEvent) => void }) {
    return (
        <button type="button" classList={{ 'sync-option': true, primary: props.primary, 'outline-button': !props.primary }} ref={props.ref} data-choice={props.choice} onClick={(e) => props.onPick(e)}>
            <Icon icon={props.icon} size={22} />
            <span class="sync-option-text">
                <strong>{props.title}</strong>
                <Show when={props.detail}>
                    <span>{props.detail}</span>
                </Show>
            </span>
            <Show when={props.detail}>
                <span class="sync-option-chevron">
                    <Icon icon={ArrowRight01Icon} size={20} />
                </span>
            </Show>
        </button>
    )
}

export function SyncConflictAsk() {
    return <Show when={!locked() && syncConflict()} keyed>{(c) => <Question c={c} />}</Show>
}

function Question(props: { c: Conflict }) {
    const c = props.c
    let dialog!: HTMLDialogElement
    let merge!: HTMLButtonElement
    let back: HTMLButtonElement | undefined
    let chosen: Choice | null = null
    // "Use this device" and "Use <device>" take entries from every device: a second press, with the
    // counts, before either is done; Back (where focus goes) returns to the three answers (HX96 review).
    const [pending, setPending] = createSignal<Choice | null>(null)
    let returnTo: HTMLElement | null = null
    const [native, setNative] = createSignal(true)
    onMount(() => {
        setNative(openModal(dialog))
        try {
            merge.focus()
        } catch {}
        if (!isOpen(dialog)) finish()
    })
    let done = false
    const finish = () => {
        if (done) return
        done = true
        if (chosen) void answerConflict(chosen)
        else deferConflict()
    }
    const choose = (choice: Choice) => {
        chosen = choice
        if (isOpen(dialog)) closeModal(dialog)
        else finish()
    }
    const ask = (choice: Choice, e: MouseEvent) => {
        if (!confirms(c, choice)) return choose(choice)
        returnTo = e.currentTarget as HTMLElement
        setPending(choice)
        queueMicrotask(() => back?.focus())
    }
    const goBack = () => {
        setPending(null)
        queueMicrotask(() => (returnTo ?? merge)?.focus())
    }
    const other = c.device.trim() || t('syncplace.conflict_other_device')
    const when = c.at > 0 ? new Intl.DateTimeFormat(language(), { dateStyle: 'medium', timeStyle: 'short' }).format(c.at) : ''
    return (
        <dialog
            classList={{ 'confirm confirm-ask sync-conflict': true, 'confirm-fallback': !native() }}
            ref={dialog}
            aria-labelledby="sync-conflict-title"
            aria-describedby="sync-conflict-message"
            onClose={finish}
            onClick={(e) => e.target === dialog && dialog.close()}
            onKeyDown={(e) => {
                if (native()) return
                if (e.key === 'Escape') return void dialog.close()
            }}
        >
            <h2 id="sync-conflict-title">{t('syncplace.conflict_title')}</h2>
            <p id="sync-conflict-message">{t('syncplace.conflict_message')}</p>
            <Show when={pending()}>
                {(p) => (
                    <div class="sync-conflict-choices" role="group" aria-labelledby="sync-conflict-confirm">
                        <strong id="sync-conflict-confirm">{t('syncplace.conflict_confirm_title')}</strong>
                        <p>{t(p() === 'here' ? 'syncplace.conflict_confirm_here' : 'syncplace.conflict_confirm_there', { counts: counts(removes(c, p())) })}</p>
                        <Option choice="back" icon={ArrowLeft01Icon} title={t('common.back')} primary ref={(el) => (back = el)} onPick={goBack} />
                        {/* The second click of a double click on an answer must not land here and remove. */}
                        <Option choice="confirm" icon={Delete02Icon} title={t('syncplace.conflict_confirm_yes')} onPick={(e) => e.detail > 1 || choose(p())} />
                    </div>
                )}
            </Show>
            <div class="sync-conflict-choices" hidden={pending() !== null}>
                <Option choice="merge" icon={RefreshIcon} title={t('syncplace.conflict_merge')} detail={t('syncplace.conflict_merge_detail')} primary ref={(el) => (merge = el)} onPick={() => choose('merge')} />
                <Option choice="here" icon={SmartPhone01Icon} title={t('syncplace.conflict_here')} detail={t('syncplace.conflict_here_detail', { counts: short(c.here) })} onPick={(e) => ask('here', e)} />
                <Option choice="there" icon={Tv01Icon} title={t('syncplace.conflict_there', { device: other })} detail={when ? t('syncplace.conflict_there_detail', { time: when, counts: short(c.there) }) : t('syncplace.conflict_here_detail', { counts: short(c.there) })} onPick={(e) => ask('there', e)} />
            </div>
            <div class="confirm-buttons">
                <button class="link" type="button" data-choice="later" onClick={() => dialog.close()}>
                    {t('syncplace.conflict_later')}
                </button>
            </div>
        </dialog>
    )
}
