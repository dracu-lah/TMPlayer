// What the viewer does with a folder here: its Home video row, hiding it and opening TMPlayer on it. All kept in this browser.
import { createSignal } from 'solid-js'
import { t } from '../i18n'
import { filterMin, addedView, progress, resumes, setSetting, settings } from '../store'
import { showToast } from '../ui/Toast'
import { encodeOrder, encodeRowNames, folderKey, folderOf, parseOrder, parseRowNames, rowName } from '../ui/homeOrder'
import { splitName } from '../ui/folderMark'
import type { ChatFolder } from '../tg/folders'

const ids = (stored: string) => parseOrder(stored).map(Number).filter(Boolean)
const put = (key: 'homeFolders' | 'hiddenFolders', list: number[]) => setSetting(key, encodeOrder(list.map(String)))

/** The folders added to Home, in the order added; one of them may be switched off in Edit Home. */
export const homeFolderIds = () => ids(settings().homeFolders)
export const onHome = (id: number) => homeFolderIds().includes(id) && !parseOrder(settings().homeOff).includes(folderKey(id))
export const shownFolders = (folders: readonly ChatFolder[]) => folders.filter((f) => !ids(settings().hiddenFolders).includes(f.id))
export const hiddenFolders = (folders: readonly ChatFolder[]) => folders.filter((f) => ids(settings().hiddenFolders).includes(f.id))

/** Adds or takes away a folder's row; either way it is no longer switched off (SettingsStore.setHomeFolder). */
export function setHomeFolder(id: number, added: boolean) {
    const now = homeFolderIds()
    put('homeFolders', added ? [...now.filter((other) => other !== id), id] : now.filter((other) => other !== id))
    setSetting('homeOff', encodeOrder(parseOrder(settings().homeOff).filter((key) => key !== folderKey(id))))
}

/** The added folders Home has read and found no video in, for Edit Home, which reads none itself. */
export const [emptyFolders, setEmptyFolders] = createSignal<ReadonlySet<number>>(new Set())

export function toggleHome(folder: ChatFolder) {
    if (!onHome(folder.id)) return setHomeFolder(folder.id, true)
    const before = homeFolderIds()
    setHomeFolder(folder.id, false)
    showToast({ text: t('home.remove_row'), action: { label: t('browse.undo'), run: () => put('homeFolders', before) } })
}

/** A folder row's own name on Home; an empty one gives Telegram's back. Nothing changes in Telegram. */
export function setRowName(key: string, typed: string) {
    const names = parseRowNames(settings().homeRowNames)
    const kept = rowName(typed)
    if (kept) names.set(key, kept)
    else names.delete(key)
    setSetting('homeRowNames', encodeRowNames(names))
}

/** What a folder's row is called: the viewer's name, else the folder's without its emoji. */
export const folderRowTitle = (folder: ChatFolder) => parseRowNames(settings().homeRowNames).get(folderKey(folder.id)) ?? splitName(folder.title).name

export function unhideFolder(id: number) {
    put('hiddenFolders', ids(settings().hiddenFolders).filter((other) => other !== id))
}

/** Forgets the added folders Telegram no longer lists, with their names, so an id it hands to a new folder starts clean. Only with a list Telegram sent. */
export function pruneHomeFolders(present: ReadonlySet<number>) {
    const now = homeFolderIds()
    const kept = now.filter((id) => present.has(id))
    if (kept.length !== now.length) put('homeFolders', kept)
    const names = parseRowNames(settings().homeRowNames)
    const named = new Map([...names].filter(([key]) => present.has(folderOf(key)!)))
    if (named.size !== names.size) setSetting('homeRowNames', encodeRowNames(named))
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
    return { minBytes: filterMin(), maxBytes: settings().sizeMax, watched: seen.watched, started: seen.started, added: addedView(), resumes: left }
}
