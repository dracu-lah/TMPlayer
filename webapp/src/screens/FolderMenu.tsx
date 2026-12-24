// The menu a folder has wherever it stands: held, right clicked, or "More" on its page.
import { createEffect, createSignal, Show } from 'solid-js'
import { useNavigate } from '@solidjs/router'
import { call } from '../tg/rpc'
import { t } from '../i18n'
import { setSetting } from '../store'
import { changeFolderIcon } from '../ui/FolderArt'
import { splitName } from '../ui/folderMark'
import { linger } from '../ui/linger'
import type { ChatFolder } from '../tg/folders'
import { watchPath } from './VideoList'
import { folderView, hideFolder, onHome, toggleHome } from './folderActions'

const [open, setOpen] = createSignal<{ folder: ChatFolder; all: readonly ChatFolder[] } | null>(null)
export const openFolderMenu = (folder: ChatFolder, all: readonly ChatFolder[]) => setOpen({ folder, all })

export function FolderMenu() {
    const navigate = useNavigate()
    let dialog!: HTMLDialogElement
    const view = linger(open)
    const close = () => setOpen(null)
    createEffect(() => {
        if (open() && !dialog.open) dialog.showModal()
        else if (!open() && dialog.open) dialog.close()
    })
    const then = (act: (folder: ChatFolder, all: readonly ChatFolder[]) => void) => () => {
        const now = open()
        close()
        if (now) act(now.folder, now.all)
    }
    const play = then(async (folder) => {
        const page = await call('folderPage', [folder.id, await folderView(), 'open', false]).catch(() => null)
        if (page?.play) navigate(watchPath(page.play), { state: { video: page.play } })
        else navigate(`/folder/${folder.id}`)
    })
    return (
        <dialog class="confirm card-menu folder-menu" ref={dialog} onClose={close} onClick={(e) => e.target === dialog && close()}>
            <Show when={view()}>
                {(now) => (
                    <>
                        <h2 dir="auto">{splitName(now().folder.title).name}</h2>
                        <button type="button" class="outline-button" onClick={play}>{t('folders.play_newest')}</button>
                        <button type="button" class="outline-button" onClick={then(toggleHome)}>{t(onHome(now().folder.id) ? 'home.remove_row' : 'folders.add_to_home')}</button>
                        <button type="button" class="outline-button" onClick={then(() => navigate('/added-chats'))}>{t('picker.choose_chats')}</button>
                        <button type="button" class="outline-button" onClick={then((f) => setSetting('openOn', f.id))}>{t('folders.open_here')}</button>
                        <button type="button" class="outline-button" onClick={then(hideFolder)}>{t('folders.hide')}</button>
                        <button type="button" class="outline-button" onClick={then(changeFolderIcon)}>{t('folders.change_icon')}</button>
                        <button type="button" class="primary" onClick={close}>{t('common.done')}</button>
                    </>
                )}
            </Show>
        </dialog>
    )
}
