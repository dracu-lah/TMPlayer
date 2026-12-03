// Which lists to keep, when this browser and the sync file disagree on the main things (HX96, the
// apps' SyncConflictDialog): Merge, newest wins (recommended, and where focus starts, so a stray
// Enter or a TV remote's OK loses nothing), Use this device, Use the other device, each with what it
// keeps. Escape, the TV's Back, a press on the backdrop and "Ask me next time" all put it off: this
// browser's lists stay as they are and it is asked again when the app opens next.
import { createSignal, onMount, Show } from 'solid-js'
import { t, language } from '../i18n'
import { locked } from '../accounts'
import { answerConflict, deferConflict, syncConflict } from '../sync'
import type { Choice, Conflict, Side } from '../sync/conflict'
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
    let chosen: Choice | null = null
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
            <div class="sync-conflict-choices">
                <button type="button" class="outline-button" ref={merge} data-choice="merge" onClick={() => choose('merge')}>
                    <strong>{t('syncplace.conflict_merge')}</strong>
                    <span class="muted">{t('syncplace.conflict_merge_detail')}</span>
                </button>
                <button type="button" class="outline-button" data-choice="here" onClick={() => choose('here')}>
                    <strong>{t('syncplace.conflict_here')}</strong>
                    <span class="muted">{t('syncplace.conflict_here_detail', { counts: counts(c.here) })}</span>
                </button>
                <button type="button" class="outline-button" data-choice="there" onClick={() => choose('there')}>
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
