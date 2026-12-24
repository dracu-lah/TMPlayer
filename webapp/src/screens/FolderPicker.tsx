// Chats' way from folder to folder: chips on a narrow page, a side list from 900 px and on a TV (styles.css). From nine
// folders a list button stands first and opens them all with a search.
import { createResource, createSignal, For, onCleanup, Show } from 'solid-js'
import { A } from '@solidjs/router'
import { ListViewIcon } from '@hugeicons/core-free-icons'
import { t } from '../i18n'
import { call } from '../tg/rpc'
import { form } from '../form'
import { addedShows } from '../store'
import { Icon } from '../ui/Icon'
import { FolderArt, marksOf } from '../ui/FolderArt'
import { splitName } from '../ui/folderMark'
import { holdMenu } from '../ui/CardMenu'
import type { ChatFolder } from '../tg/folders'
import { openFolderMenu } from './FolderMenu'

const LIST_FROM = 9

/** Whether the folders stand as a side list (a TV, or 900 px and up: styles.css), which alone says how many chats each holds. */
function useSideList() {
    const wide = typeof matchMedia === 'function' ? matchMedia('(min-width: 900px)') : null
    const [matches, setMatches] = createSignal(!!wide?.matches)
    const change = () => setMatches(!!wide?.matches)
    wide?.addEventListener?.('change', change)
    onCleanup(() => wide?.removeEventListener?.('change', change))
    return () => form() === 'tv' || matches()
}

export function FolderPicker(props: { folders: ChatFolder[]; chosen: number; all?: number }) {
    const side = useSideList()
    // Each folder's chats from the list already read; one that cannot be read has no count.
    const [held] = createResource(
        () => side() && props.folders.map((f) => f.id).join(),
        async () => new Map(await Promise.all(props.folders.map(async (f): Promise<[number, number[]]> => [f.id, (await call('folderChats', [f.id]).catch(() => null))?.chats.map((c) => c.id) ?? []]))),
    )
    const count = (folder?: ChatFolder) => (folder ? held.latest?.get(folder.id)?.filter(addedShows).length || undefined : props.all || undefined)
    let sheet!: HTMLDialogElement
    const [words, setWords] = createSignal('')
    const marks = () => marksOf(props.folders)
    const Choice = (p: { folder?: ChatFolder }) => (
        <A
            class="history-tab"
            href={p.folder ? `/chats?folder=${p.folder.id}` : '/chats'}
            replace
            end
            aria-current={props.chosen === (p.folder?.id ?? 0) ? 'page' : undefined}
            onClick={() => sheet.close?.()}
            {...(p.folder ? holdMenu(() => openFolderMenu(p.folder!, props.folders)) : {})}
        >
            <Show when={p.folder && marks().get(p.folder.id)}>{(mark) => <FolderArt mark={mark()} class="folder-chip-mark" size={14} />}</Show>
            <span class="folder-chip-name" dir="auto">{p.folder ? splitName(p.folder.title).name : t('browse.filter_all_chats')}</span>
            <Show when={side() && count(p.folder)}>{(n) => <span class="folder-count">{n()}</span>}</Show>
        </A>
    )
    return (
        <>
            <nav class="picker-scopes folder-picker" aria-label={t('home.row_folders')}>
                <Show when={props.folders.length >= LIST_FROM}>
                    <button type="button" class="history-tab folder-list-button" aria-label={t('home.row_folders')} title={t('home.row_folders')} onClick={() => sheet.showModal()}>
                        <Icon icon={ListViewIcon} size={18} />
                    </button>
                </Show>
                <Choice />
                <For each={props.folders}>{(folder) => <Choice folder={folder} />}</For>
            </nav>
            <dialog class="confirm folder-sheet" ref={sheet} aria-label={t('home.row_folders')} onClick={(e) => e.target === sheet && sheet.close()}>
                <input type="search" aria-label={t('common.search')} placeholder={t('common.search')} value={words()} onInput={(e) => setWords(e.currentTarget.value)} />
                <For each={props.folders.filter((f) => f.title.toLocaleLowerCase().includes(words().trim().toLocaleLowerCase()))}>{(folder) => <Choice folder={folder} />}</For>
            </dialog>
        </>
    )
}
