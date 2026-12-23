// What the viewer does with a folder here: its Home video row, hiding it and opening TMPlayer on it. All kept in this browser.
import { t } from '../i18n'
import { addedView, progress, resumes, setSetting, settings } from '../store'
import { showToast } from '../ui/Toast'
import { encodeOrder, parseOrder } from '../ui/homeOrder'
import { splitName } from '../ui/folderMark'
import type { ChatFolder } from '../tg/folders'

const ids = (stored: string) => parseOrder(stored).map(Number).filter(Boolean)
const put = (key: 'homeFolders' | 'hiddenFolders', list: number[]) => setSetting(key, encodeOrder(list.map(String)))

/** The folders with a video row on Home, in the order added. */
export const homeFolderIds = () => ids(settings().homeFolders)
export const onHome = (id: number) => homeFolderIds().includes(id)
export const shownFolders = (folders: readonly ChatFolder[]) => folders.filter((f) => !ids(settings().hiddenFolders).includes(f.id))

export function toggleHome(folder: ChatFolder) {
    const before = homeFolderIds()
    if (!before.includes(folder.id)) return put('homeFolders', [...before, folder.id])
    put('homeFolders', before.filter((id) => id !== folder.id))
    showToast({ text: t('home.remove_row'), action: { label: t('browse.undo'), run: () => put('homeFolders', before) } })
}

/** Out of Home and Chats here only; Telegram is not told. */
export function hideFolder(folder: ChatFolder) {
    const before = ids(settings().hiddenFolders)
    put('hiddenFolders', [...before, folder.id])
    showToast({ text: t('folders.hidden', { name: splitName(folder.title).name }), action: { label: t('browse.undo'), run: () => put('hiddenFolders', before) } })
}

/** What a folder's page is asked with. */
export async function folderView() {
    const [seen, left] = await Promise.all([progress(), resumes()])
    return { minBytes: settings().sizeMin, maxBytes: settings().sizeMax, watched: seen.watched, started: seen.started, added: addedView(), resumes: left }
}
