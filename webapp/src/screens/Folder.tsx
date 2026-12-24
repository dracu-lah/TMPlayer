// A Telegram folder's own page: its mark and name, Play newest, then its newest videos as one grid, read on as it nears
// its foot (tg/folderPage.ts). A failed or half answer leaves what is on screen.
import { createEffect, createMemo, createResource, createSignal, For, on, onCleanup, onMount, Show } from 'solid-js'
import { form } from '../form'
import { chatName } from './Chats'
import { A, useNavigate, useParams } from '@solidjs/router'
import { call, errorText } from '../tg/rpc'
import { onBackOnline } from '../net'
import { t } from '../i18n'
import { settings, watchedTick } from '../store'
import { PageBar } from '../ui/PageBar'
import { holdMenu } from '../ui/CardMenu'
import { FolderMenu, openFolderMenu } from './FolderMenu'
import { folderView, onHome, toggleHome } from './folderActions'
import { changeFolderIcon, FolderArt, FolderIconDialog, marksOf } from '../ui/FolderArt'
import { splitName } from '../ui/folderMark'
import { useFolders } from './FoldersRow'
import { Card, ContinueCard, stableCards, tileCard, useLeft, useProgress, videoCard, VideoList, watchPath, type CardData } from './VideoList'
import type { ChatItem, FolderPage, Tile } from '../tg/types'

type Mode = 'open' | 'more' | 'view'

export function Folder() {
    const params = useParams<{ id: string }>()
    const navigate = useNavigate()
    const id = () => Number(params.id) || 0
    const { folders } = useFolders()
    const [page, setPage] = createSignal<FolderPage | null>(null)
    const [error, setError] = createSignal<unknown>(null)
    const [busy, setBusy] = createSignal(false)
    const [unwatched, setUnwatched] = createSignal(false)
    const [byChat, setByChat] = createSignal(false)
    const leftOf = useLeft()

    // One ask at a time: a newer one stops the one before, and leaving stops both.
    let abort: AbortController | null = null
    onCleanup(() => abort?.abort())
    const run = async (mode: Mode) => {
        abort?.abort()
        const mine = (abort = new AbortController())
        setBusy(true)
        try {
            const view = await folderView()
            const next = await call('folderPage', [id(), view, mode, unwatched()], { signal: mine.signal })
            if (mine.signal.aborted) return
            // Telegram no longer has it.
            if (!next) return navigate('/chats', { replace: true })
            setPage(next)
            setError(null)
        } catch (e) {
            if (!mine.signal.aborted) setError(e)
        } finally {
            if (abort === mine) setBusy(false)
        }
    }
    createEffect(on(id, () => (setPage(null), void run('open'))))
    createEffect(on([unwatched, watchedTick, () => `${settings().sizeMin}:${settings().sizeMax}`], () => void (page() && run('view')), { defer: true }))
    onBackOnline(() => error() && !busy() && run(page() ? 'more' : 'open'))
    const atEnd = () => {
        const p = page()
        if (p && !byChat() && !p.done && !busy() && !error()) void run('more')
    }
    // Nothing to show yet leaves no foot to reach.
    createEffect(() => {
        const p = page()
        if (p && !p.tiles.length) atEnd()
    })

    const marks = createMemo(() => marksOf(folders()))
    const name = () => (page() ? splitName(page()!.folder.title).name : '')
    const toCards = stableCards<Tile, CardData>((tile) => tileCard(tile, true))
    const cards = createMemo(() => toCards(page()?.tiles ?? []))
    const empty = () => !!page()?.done && !page()!.tiles.length
    return (
        <>
            {/* The heading below names the page: the bar scrolls away with it, so its pill would only say the name twice. */}
            <PageBar title="" />
            <Show when={page()}>
                {(p) => (
                    <div class="folder-head">
                        <button type="button" class="folder-mark-button" {...holdMenu(() => openFolderMenu(p().folder, folders()))} aria-label={t('folders.change_icon')} title={t('folders.change_icon')} onClick={() => changeFolderIcon(p().folder, folders())}>
                            <Show when={marks().get(p().folder.id)}>{(mark) => <FolderArt mark={mark()} class="folder-head-art" size={28} />}</Show>
                        </button>
                        <div class="folder-head-words">
                            <h1 class="page-title" dir="auto">{name()}</h1>
                            <A class="link" href={`/chats?folder=${p().folder.id}`}>{t('browse.chats_count', { count: p().chats })}</A>
                        </div>
                    </div>
                )}
            </Show>
            <Show when={page() && page()!.chats === 0} fallback={
                <Show when={page()}>
                    <div class="folder-actions">
                        <Show when={page()!.play}>
                            {(item) => (
                                <button type="button" class="primary" data-tv-first onClick={() => navigate(watchPath(item()), { state: { video: item() } })}>{t('folders.play_newest')}</button>
                            )}
                        </Show>
                        <div class="picker-scopes" role="group" aria-label={t('search.filters')}>
                            <button type="button" class="history-tab" aria-pressed={!unwatched()} onClick={() => (unwatched() ? setUnwatched(false) : setByChat(!byChat()))}>{t(byChat() ? 'folders.by_chat' : 'grid.sort_newest')}</button>
                            <button type="button" class="history-tab" aria-pressed={unwatched()} onClick={() => setUnwatched(true)}>{t('grid.filter_unwatched')}</button>
                        </div>
                        <button type="button" class="outline-button" aria-pressed={onHome(page()!.folder.id)} onClick={() => toggleHome(page()!.folder)}>{t('folders.add_to_home')}</button>
                        <button type="button" class="outline-button" onClick={() => openFolderMenu(page()!.folder, folders())}>{t('common.more')}</button>
                    </div>
                </Show>
            }>
                <Show when={page()!.held} fallback={<p class="muted">{t('browse.no_chats')}</p>}>
                <div class="notice home-none-chosen">
                    <p>{t('browse.no_chats_added')}</p>
                    <A class="outline-button" href="/added-chats" data-tv-first>{t('picker.choose_chats')}</A>
                </div>
                </Show>
            </Show>
            <Show when={!page() && busy()}>
                <p class="muted" role="status">{t('browse.finding_videos')}</p>
            </Show>
            <Show when={error()}>
                <div class="notice error-notice">
                    <p class="error" role="alert">{errorText(error())}</p>
                    <button class="link" type="button" onClick={() => void run(page() ? 'more' : 'open')}>{t('common.try_again')}</button>
                </div>
            </Show>
            <Show when={empty() && page()!.chats > 0}>
                <p class="muted">{t('folders.no_videos')}</p>
            </Show>
            <Show when={page()?.continues.length}>
                <section class="home-row" aria-labelledby="folder-continue">
                    <h2 class="row-title" id="folder-continue">{t('home.row_continue')}</h2>
                    <ul class="strip" classList={{ continues: form() !== 'tv' }}>
                        <For each={page()!.continues}>
                            {(tile) => (
                                <li>
                                    <Show when={form() !== 'tv'} fallback={<Card card={videoCard(tile.item)} direct />}>
                                        <ContinueCard item={tile.item} left={leftOf(tile.item)} />
                                    </Show>
                                </li>
                            )}
                        </For>
                    </ul>
                </section>
            </Show>
            {/* Whole folder (FD-B) attaches here, between Continue watching and the videos: its switch belongs to the folder's chats. */}
            <Show when={byChat()} fallback={<VideoList cards={cards()} label={name()} onEnd={atEnd} />}>
                <For each={page()?.list ?? []}>{(chat) => <ChatVideos chat={chat} unwatched={unwatched()} />}</For>
            </Show>
            <Show when={page()?.older}>
                <p class="muted small">{t('folders.older_in_chats')}</p>
            </Show>
            <Show when={page()?.failed}>
                <p class="muted small" role="status">{t('search.slow_chats', { count: page()!.failed })}</p>
            </Show>
            <FolderIconDialog />
            <FolderMenu />
        </>
    )
}

/** One chat's newest videos, read when its row comes on screen or has the focus. */
function ChatVideos(props: { chat: ChatItem; unwatched: boolean }) {
    let section!: HTMLElement
    const [seen, setSeen] = createSignal(typeof IntersectionObserver === 'undefined')
    onMount(() => {
        if (seen()) return
        const io = new IntersectionObserver((hits) => hits.some((h) => h.isIntersecting) && (setSeen(true), io.disconnect()))
        io.observe(section)
        onCleanup(() => io.disconnect())
    })
    const [tiles] = createResource(
        () => (seen() ? { unwatched: props.unwatched } : false),
        async (ask) => call('folderChatRow', [props.chat.id, await folderView(), ask.unwatched]),
    )
    const progress = useProgress()
    return (
        <section class="home-row" aria-labelledby={`folder-chat-${props.chat.id}`} ref={section} onFocusIn={() => setSeen(true)}>
            <h2 class="row-title">
                <A class="row-link" id={`folder-chat-${props.chat.id}`} href={`/chat/${props.chat.id}`}>{chatName(props.chat)}</A>
            </h2>
            <Show when={!tiles.loading && !tiles.error && seen() && !tiles()?.length}>
                <p class="muted">{t('folders.no_videos')}</p>
            </Show>
            <ul class="strip">
                <For each={tiles.error ? [] : tiles()}>
                    {(tile) => (
                        <li>
                            <Card card={tileCard(tile, false)} progress={progress(tile.item)} />
                        </li>
                    )}
                </For>
            </ul>
        </section>
    )
}
