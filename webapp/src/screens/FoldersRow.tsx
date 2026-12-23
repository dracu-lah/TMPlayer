// Home's Folders row (the apps' HomeTiles.kt): the viewer's Telegram folders as square tiles; a tap opens the folder's chats.
import { createEffect, createRoot, createSignal, For, onCleanup, onMount, Show } from 'solid-js'
import { A } from '@solidjs/router'
import { api } from '../tg/rpc'
import { onBackOnline } from '../net'
import { t } from '../i18n'
import { me } from '../session'
import { Icon } from '../ui/Icon'
import { folderMark } from '../ui/folderMark'
import type { ChatFolder } from '../tg/folders'
import { useStripArrows } from './StripArrows'

/** The folders as Home last read them, so coming back to it draws the row at once. */
const [folders, setFolders] = createSignal<ChatFolder[]>([])
createRoot(() => createEffect(() => me() === null && setFolders([])))

/** The folders and a way to read them again. A read that fails keeps what was there: with none, there is no row. */
export function useFolders() {
    const load = () => api.folders().then(setFolders, () => {})
    void load()
    onBackOnline(load)
    return { folders, load }
}

export function FoldersRow(props: { folders: ChatFolder[] }) {
    const arrows = useStripArrows()
    let list: HTMLUListElement | undefined
    onMount(() => {
        arrows.edges()
        if (typeof ResizeObserver === 'undefined') return
        const sized = new ResizeObserver(arrows.edges)
        sized.observe(list!)
        onCleanup(() => sized.disconnect())
    })
    createEffect(() => props.folders.length && queueMicrotask(arrows.edges))
    return (
        <section class="home-row" aria-labelledby="row-folders">
            <div class="row-head">
                <h2 class="row-title" id="row-folders">{t('home.row_folders')}</h2>
                <arrows.Arrows when />
            </div>
            <ul class="strip folder-strip" ref={(el) => arrows.ref((list = el))} onScroll={arrows.edges}>
                <For each={props.folders}>
                    {(folder) => {
                        const mark = folderMark(folder)
                        return (
                            <li>
                                <A class="folder-tile" href={`/chats?folder=${folder.id}`}>
                                    <span class="folder-art" style={{ background: mark.ground }} aria-hidden="true">
                                        <Show when={mark.emoji} fallback={<Icon icon={mark.icon} size={40} />}>
                                            {mark.emoji}
                                        </Show>
                                    </span>
                                    <span class="folder-name" dir="auto">{mark.name}</span>
                                </A>
                            </li>
                        )
                    }}
                </For>
            </ul>
        </section>
    )
}
