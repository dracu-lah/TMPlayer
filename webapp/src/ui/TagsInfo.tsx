// "What the labels mean" (the apps' CopyTagsInfo): an info button beside a versions list. A pointer
// or the keyboard on it shows the meanings in a tooltip; a press (a click, a tap, the remote's OK)
// opens them in a dialog of their own, so Escape, the browser's and the TV's Back and a press outside
// close only that, and the focus is back on the button (modalHistory.ts). With no labels, nothing.
import { createSignal, For, Show } from 'solid-js'
import { InformationCircleIcon } from '@hugeicons/core-free-icons'
import { t } from '../i18n'
import { closeModal, openModal } from './confirmCore'
import { Icon } from './Icon'
import { tagNotes, type TagNote } from './tagNotes'
import './confirm.css'
import './tagsInfo.css'

const line = (note: TagNote) => t(note.key as Parameters<typeof t>[0], { tag: note.tag })

export function TagsInfo(props: { facts: readonly (readonly string[])[] }) {
    let dialog!: HTMLDialogElement
    const notes = () => tagNotes(props.facts)
    const [hushed, setHushed] = createSignal(false)
    // Under the button, or over it where the window ends first and there is room above.
    const [up, setUp] = createSignal(false)
    // False where the browser has no modal dialog (iOS before 15.4): shown in place, as the other dialogs are.
    const [native, setNative] = createSignal(true)
    const place = (info: HTMLElement) => {
        const tip = info.querySelector<HTMLElement>('.tags-tip')!.offsetHeight + 4
        const button = info.getBoundingClientRect()
        setUp(button.bottom + tip > window.innerHeight && button.top >= tip)
    }
    const lines = () => (
        <ul class="tags-lines">
            <For each={notes()}>{(note) => <li>{line(note)}</li>}</For>
        </ul>
    )
    return (
        <Show when={notes().length}>
            <span class="tags-info" classList={{ 'tags-hushed': hushed(), 'tags-up': up() }} onPointerEnter={(e) => { setHushed(false); place(e.currentTarget) }} onFocusIn={(e) => place(e.currentTarget)} onFocusOut={() => setHushed(false)}>
                <button
                    type="button"
                    class="tags-button"
                    aria-label={t('detail.copy_tags_heading')}
                    aria-haspopup="dialog"
                    onClick={() => setNative(openModal(dialog))}
                    // Escape puts a tooltip away first, and nothing under it closes.
                    on:keydown={(e) => {
                        const tip = e.currentTarget.nextElementSibling
                        if (e.key !== 'Escape' || !tip || getComputedStyle(tip).visibility !== 'visible') return
                        e.preventDefault()
                        e.stopPropagation()
                        setHushed(true)
                    }}
                >
                    <Icon icon={InformationCircleIcon} size={24} />
                </button>
                <span class="tags-tip" aria-hidden="true">{lines()}</span>
                <dialog
                    classList={{ 'tags-dialog confirm': true, 'confirm-fallback': !native() }}
                    ref={dialog}
                    aria-label={t('detail.copy_tags_heading')}
                    onClick={(e) => e.target === dialog && closeModal(dialog)}
                >
                    <div class="tags-body">
                        <h2>{t('detail.copy_tags_heading')}</h2>
                        {lines()}
                        <div class="confirm-buttons">
                            <button type="button" class="link" autofocus onClick={() => closeModal(dialog)}>
                                {t('common.close')}
                            </button>
                        </div>
                    </div>
                </dialog>
            </span>
        </Show>
    )
}
