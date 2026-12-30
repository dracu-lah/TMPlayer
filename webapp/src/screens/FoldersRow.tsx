// Home's rows of square tiles (the apps' HomeTiles.kt): the viewer's Telegram folders, where a tap opens the folder's chats,
// and My channels, where it opens the channel.
import { createEffect, createMemo, createRoot, createSignal, For, on, onCleanup, onMount, Show, type JSX } from 'solid-js'
import { A } from '@solidjs/router'
import { api, call } from '../tg/rpc'
import { onBackOnline } from '../net'
import { t } from '../i18n'
import { me } from '../session'
import { addedShows, settings, starredIds } from '../store'
import { Icon } from '../ui/Icon'
import { splitName } from '../ui/folderMark'
import { FolderArt, marksOf } from '../ui/FolderArt'
import { chatKey, myChannels, orderedChannels, parseOrder, steadyChannels } from '../ui/homeOrder'
import { accountContent } from '../ui/sensitive'
import { showAll } from '../ui/sensitiveRules'
import { pruneHomeFolders } from './folderActions'
import { followFolders } from './followFolders'
import { holdMenu } from '../ui/CardMenu'
import type { ChatFolder } from '../tg/folders'
import type { ChatItem } from '../tg/types'
import { ChatPicture } from './ChatPicture'
import { useStripArrows } from './StripArrows'

/** The folders and the chat list as Home last read them, so coming back to it draws the rows at once. */
const [folders, setFolders] = createSignal<ChatFolder[]>([])
const [chats, setChats] = createSignal<ChatItem[]>([])
/** The order My channels was first drawn in: news must not move a tile under a finger or the remote. */
let firstDrawn: number[] = []
createRoot(() =>
    createEffect(() => {
        if (me() !== null) return
        setFolders([])
        setChats([])
        firstDrawn = []
    }),
)

/** The folders and a way to read them again. A read that fails keeps what was there: with none, there is no row. */
export function useFolders() {
    const load = () =>
        api.folders().then((list) => {
            setFolders(list)
            if (me() !== null) pruneHomeFolders(new Set(list.map((f) => f.id)))
            void followFolders()
        }, () => {})
    void load()
    onBackOnline(load)
    return { folders, load }
}

/**
 * The channels My channels can show (every one of them, the viewer's left out ones too), and a way to
 * read the list again. It is the Chats page's own list, so nothing is asked of Telegram twice.
 */
export function useChannels(newest: () => ReadonlyMap<number, number> = () => new Map()) {
    // Whether the list has answered (or failed): until then Home cannot say it has no channel.
    const [read, setRead] = createSignal(chats().length > 0)
    const load = () => call('chats', [false]).then(setChats, () => {}).finally(() => setRead(true))
    void load()
    onBackOnline(load)
    const channels = createMemo(() => {
        const listed = myChannels(chats(), addedShows, showAll(settings().showSensitive, accountContent()), newest(), (id) => starredIds().has(id))
        const steady = steadyChannels(listed, firstDrawn)
        firstDrawn = steady.map((c) => c.id)
        return steady
    })
    return { channels, load, read }
}

/** My channels as Home draws it: in the viewer's order, without the ones left out. */
export const shownChannels = (channels: ChatItem[]) => {
    const off = new Set(parseOrder(settings().homeChannelsOff))
    return orderedChannels(channels, parseOrder(settings().homeChannelOrder)).filter((c) => !off.has(chatKey(c.id)))
}

/** A row's heading and its tiles in one sideways strip; `menu` opens the row's own menu (a held heading, a right click). */
function TileRow(props: { id: string; title: string; count: number; menu: () => void; children: JSX.Element }) {
    const arrows = useStripArrows()
    let list: HTMLUListElement | undefined
    onMount(() => {
        arrows.edges()
        if (typeof ResizeObserver === 'undefined') return
        const sized = new ResizeObserver(arrows.edges)
        sized.observe(list!)
        onCleanup(() => sized.disconnect())
    })
    createEffect(on(() => props.count, () => queueMicrotask(arrows.edges)))
    return (
        <section class="home-row" aria-labelledby={props.id}>
            <div class="row-head" {...holdMenu(() => props.menu())}>
                <h2 class="row-title" id={props.id} dir="auto">{props.title}</h2>
                <arrows.Arrows when />
            </div>
            <ul class="strip folder-strip" data-strip={props.id} ref={(el) => arrows.ref((list = el))} onScroll={arrows.edges}>
                {props.children}
            </ul>
        </section>
    )
}

export function FoldersRow(props: { folders: ChatFolder[]; menu: (folder?: ChatFolder) => void }) {
    const marks = createMemo(() => marksOf(props.folders))
    return (
        <TileRow id="row-folders" title={t('home.row_folders')} count={props.folders.length} menu={() => props.menu()}>
            <For each={props.folders}>
                {(folder) => (
                    <li>
                        <A class="folder-tile" href={`/folder/${folder.id}`} {...holdMenu(() => props.menu(folder))}>
                            <Show when={marks().get(folder.id)}>{(mark) => <FolderArt mark={mark()} class="folder-art" size={40} />}</Show>
                            <span class="folder-name" dir="auto">{splitName(folder.title).name}</span>
                        </A>
                    </li>
                )}
            </For>
        </TileRow>
    )
}

export function ChannelsRow(props: { channels: ChatItem[]; title: string; menu: () => void }) {
    return (
        <TileRow id="row-my-channels" title={props.title} count={props.channels.length} menu={props.menu}>
            <For each={props.channels}>
                {(chat) => (
                    <li>
                        <A class="folder-tile channel-tile" href={`/chat/${chat.id}`} {...holdMenu(() => props.menu())}>
                            <ChatPicture photo={chat.photo} name={chat.title} class="folder-art channel-art" />
                            <span class="folder-name" dir="auto">{chat.title}</span>
                        </A>
                    </li>
                )}
            </For>
        </TileRow>
    )
}
