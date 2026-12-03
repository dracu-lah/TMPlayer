// Which lists to keep, when this browser and the sync file disagree on the main things (HX96, the
// apps' SyncConflictDialog): Merge, newest wins (recommended, and where focus starts, so a stray
// Enter or a TV remote's OK loses nothing), Use this device, Use the other device, each with what it
// keeps. Escape, the TV's Back, a press on the backdrop and "Ask me next time" all put it off: this
// browser's lists stay as they are and it is asked again when the app opens next.
import { createSignal, onMount, Show } from 'solid-js'
import { t, language } from '../i18n'
import { locked } from '../accounts'
import { answerConflict, deferConflict, syncConflict } from '../sync'
import { confirms, removes, type Choice, type Conflict, type Side } from '../sync/conflict'
import { closeModal, isOpen, openModal } from './confirmCore'
import './confirm.css'

const counts = (s: Side) => t('syncplace.conflict_counts', { resume: s.resume, later: s.later, favourites: s.favourites })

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
            <p id="sync-conflict-message">{c.firstSync ? t('syncplace.conflict_message_first') : t('syncplace.conflict_message')}</p>
            <Show when={pending()}>
                {(p) => (
                    <div class="sync-conflict-choices" role="group" aria-labelledby="sync-conflict-confirm">
                        <strong id="sync-conflict-confirm">{t('syncplace.conflict_confirm_title')}</strong>
                        <p>{t(p() === 'here' ? 'syncplace.conflict_confirm_here' : 'syncplace.conflict_confirm_there', { counts: counts(removes(c, p())) })}</p>
                        <button type="button" class="outline-button" ref={back} data-choice="back" onClick={goBack}>
                            <strong>{t('common.back')}</strong>
                        </button>
                        <button type="button" class="outline-button" data-choice="confirm" onClick={() => choose(p())}>
                            <strong>{t('syncplace.conflict_confirm_yes')}</strong>
                        </button>
                    </div>
                )}
            </Show>
            <div class="sync-conflict-choices" hidden={pending() !== null}>
                <button type="button" class="outline-button" ref={merge} data-choice="merge" onClick={() => choose('merge')}>
                    <strong>{t('syncplace.conflict_merge')}</strong>
                    <span class="muted">{t('syncplace.conflict_merge_detail')}</span>
                </button>
                <button type="button" class="outline-button" data-choice="here" onClick={(e) => ask('here', e)}>
                    <strong>{t('syncplace.conflict_here')}</strong>
                    <span class="muted">{t('syncplace.conflict_here_detail', { counts: counts(c.here) })}</span>
                </button>
                <button type="button" class="outline-button" data-choice="there" onClick={(e) => ask('there', e)}>
                    <strong>{t('syncplace.conflict_there', { device: other })}</strong>
                    <span class="muted">{when ? t('syncplace.conflict_there_detail', { time: when, counts: counts(c.there) }) : `${counts(c.there)}.`}</span>
                </button>
            </div>
            <div class="confirm-buttons">
                <button class="link" type="button" data-choice="later" onClick={() => dialog.close()}>
                    {t('syncplace.conflict_later')}
                </button>
            </div>
        </dialog>
    )
}
