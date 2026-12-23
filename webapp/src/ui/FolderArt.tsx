// A folder's mark drawn (dimmed in its own colour, the plain colour under the pointer, a finger or the remote's focus),
// and the Change icon dialog. The rules are folderMark.ts.
import { createEffect, createSignal, For, Show } from 'solid-js'
import { t } from '../i18n'
import { setSetting, settings } from '../store'
import type { ChatFolder } from '../tg/folders'
import { Icon } from './Icon'
import { linger } from './linger'
import { encodeChoices, folderMarks, GLYPH_ICONS, GLYPHS, HUES, parseChoices, PICKABLE, type FolderChoice, type FolderMark } from './folderMark'

/** Every folder's mark with the viewer's choices laid on. Give it the whole folder list, so every place agrees. */
export const marksOf = (folders: readonly ChatFolder[]) => folderMarks(folders, parseChoices(settings().folderMarks))

export function FolderArt(props: { mark: FolderMark; class?: string; size: number }) {
    return (
        <span class={`folder-mark ${props.class ?? ''}`} data-hue={props.mark.hue} aria-hidden="true">
            <Show when={props.mark.emoji} fallback={<Icon icon={GLYPH_ICONS[props.mark.glyph]} size={props.size} />}>
                <span class="folder-emoji">{props.mark.emoji}</span>
            </Show>
            <Show when={props.mark.letter && props.size >= 40}>
                <span class="folder-letter">{props.mark.letter}</span>
            </Show>
        </span>
    )
}

const [editing, setEditing] = createSignal<ChatFolder | null>(null)
/** Every folder, for the marks the dialog shows: the automatic ones depend on the whole list. */
let all: readonly ChatFolder[] = []

export function changeFolderIcon(folder: ChatFolder, folders: readonly ChatFolder[]) {
    all = folders
    setEditing(folder)
}

export function FolderIconDialog() {
    let dialog!: HTMLDialogElement
    createEffect(() => {
        if (editing() && !dialog.open) dialog.showModal()
        else if (!editing() && dialog.open) dialog.close()
    })
    const view = linger(editing)
    const choice = (id: number): FolderChoice => parseChoices(settings().folderMarks).get(id) ?? { glyph: null, hue: null }
    const put = (id: number, next: FolderChoice) => setSetting('folderMarks', encodeChoices(parseChoices(settings().folderMarks).set(id, next)))
    return (
        <dialog class="confirm folder-icons" ref={dialog} aria-label={t('folders.change_icon')} onClose={() => setEditing(null)} onClick={(e) => e.target === dialog && setEditing(null)}>
            <Show when={view()}>
                {(folder) => {
                    const mark = () => marksOf(all).get(folder().id) ?? folderMarks([folder()]).get(folder().id)!
                    return (
                        <>
                            <h2>{t('folders.change_icon')}</h2>
                            <FolderArt mark={mark()} class="folder-preview" size={48} />
                            <p class="folder-preview-name" dir="auto">{folder().title}</p>
                            <div class="folder-glyphs" role="group">
                                <For each={GLYPHS.slice(0, PICKABLE)}>
                                    {(glyph) => (
                                        <button type="button" class="folder-cell" aria-label={t(`folders.icon_${glyph}` as 'folders.icon_art')} aria-pressed={mark().glyph === glyph && !mark().emoji} onClick={() => put(folder().id, { ...choice(folder().id), glyph })}>
                                            <Icon icon={GLYPH_ICONS[glyph]} size={24} />
                                        </button>
                                    )}
                                </For>
                            </div>
                            <div class="folder-hues" role="group">
                                <For each={HUES}>
                                    {(hue) => (
                                        <button type="button" class="folder-cell" aria-label={t(hue === 'red' || hue === 'orange' || hue === 'violet' || hue === 'pink' ? `accent.${hue}` : `folders.color_${hue}`)} aria-pressed={mark().hue === hue} onClick={() => put(folder().id, { ...choice(folder().id), hue })}>
                                            <span class="folder-dot" data-hue={hue} />
                                        </button>
                                    )}
                                </For>
                            </div>
                            <div class="confirm-buttons">
                                <button type="button" class="outline-button" onClick={() => put(folder().id, { glyph: null, hue: null })}>{t('folders.icon_automatic')}</button>
                                <button type="button" class="primary" onClick={() => setEditing(null)}>{t('common.done')}</button>
                            </div>
                        </>
                    )
                }}
            </Show>
        </dialog>
    )
}
