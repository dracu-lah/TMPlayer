import { createEffect, createMemo, createResource, createSignal, For, on, onCleanup, Show } from 'solid-js'
import { A, useLocation, useSearchParams } from '@solidjs/router'
import { ArrowLeft02Icon, PinIcon, Search01Icon, StarIcon, UserAdd01Icon } from '@hugeicons/core-free-icons'
import { api, call, errorText } from '../tg/rpc'
import { onBackOnline } from '../net'
import { t } from '../i18n'
import { addedGate, addedShows, setStarred, starredIds } from '../store'
import { Icon } from '../ui/Icon'
import { EmptyState } from '../ui/EmptyState'
import { PullToRefresh, RefreshButton, useAskedRefresh } from '../ui/RefreshControls'
import { WorkStatusLine } from '../ui/WorkStatusLine'
import { idle, mergeStatus, type WorkStatus } from '../ui/workStatus'
import { ChooseChatsButton } from '../ui/ChooseChatsButton'
import { tvDp, VirtualGrid, type GridLayout } from '../ui/VirtualGrid'
import { form } from '../form'
import { expiries, staleEntry } from '../ui/chatsVisit'
import { ChatPicture } from './ChatPicture'
import { SponsorQuiet } from './SponsorCards'
import { stableCards, tileCard, VideoList, type CardData } from './VideoList'
import { useVideoSearch } from './videoSearch'
import { SearchNotice, useSearchNotice } from './SearchNotice'
import { createSettle } from './searchPace'
import { useFolders } from './FoldersRow'
import { FolderPicker } from './FolderPicker'
import { FolderMenu } from './FolderMenu'
import { shownFolders } from './folderActions'
import { FolderIconDialog } from '../ui/FolderArt'
import { splitName } from '../ui/folderMark'
import { DEFAULT_FILTERS, filterTiles, KIND_FILTERS, type KindFilter } from '../ui/searchPalette'
import type { ChatItem, ChatsEvent, Tile } from '../tg/types'
import { chatListAnswered } from '../ui/finalWords'

/** The app's list rows: one column on a phone, as many 320 px columns as fit from 840. */
function chatLayout(width: number): GridLayout {
    // The TV layout: 280 dp columns 12 dp apart, rows of a 44 dp picture (tv.css).
    if (form() === 'tv') {
        const dp = tvDp()
        return { cols: Math.max(1, Math.floor((width + 12 * dp) / (292 * dp))), estimate: Math.round(56 * dp) }
    }
    const cols = window.innerWidth < 840 ? 1 : Math.max(1, Math.floor((width + 24) / (320 + 24)))
    return { cols, estimate: 72 }
}

export const chatName = (c: { title: string; self: boolean }) => (c.self ? t('chats.saved_messages') : c.title)

/**
 * Every chat outside the archive, pinned first, as Telegram orders them; pages of a hundred show
 * as they arrive. The search's words are in the address (`?q=`), and the app's fuzzy search ranks
 * the names; the videos that match them follow, from the Search page's own engine. Each row has its star.
 */
export function Chats() {
    const [params, setParams] = useSearchParams<{ q?: string; folder?: string }>()
    const [partial, setPartial] = createSignal<ChatItem[]>([])
    const [chats, { refetch }] = createResource(() => call('chats', [false], { onEvent: (e) => void setPartial((e as ChatsEvent).chats) }))
    onBackOnline(() => chats.error && refetch())
    // Back to a folder left before a long absence shows All chats (ui/chatsVisit).
    const toAllChats = () => setParams({ folder: undefined }, { replace: true })
    if (params.folder && staleEntry((history.state as { chatsVisit?: unknown } | null)?.chatsVisit)) toAllChats()
    const location = useLocation()
    // Only a folder's entry is stamped, and only when the stamp is new: nothing else reads it, and a rewrite counts as a navigation.
    createEffect(
        on(
            () => [location.search, expiries()],
            () =>
                queueMicrotask(() => {
                    const state = history.state as { chatsVisit?: unknown } | null
                    if (new URLSearchParams(window.location.search).has('folder') && state?.chatsVisit !== expiries()) history.replaceState({ ...state, chatsVisit: expiries() }, '')
                }),
        ),
    )
    // Home's Folders row narrows the list to one folder (`?folder=`); one Telegram no longer has leaves the whole list.
    const folder = () => Number(params.folder) || 0
    const [held, { refetch: refetchHeld }] = createResource(
        () => folder() || false,
        async (id) => {
            const found = await call('folderChats', [id])
            if (!found) setParams({ folder: undefined }, { replace: true })
            return found
        },
    )
    onBackOnline(() => held.error && refetchHeld())
    const all = useFolders()
    const choices = () => shownFolders(all.folders())
    const inFolder = () => (folder() && !held.error ? held.latest : undefined)
    // Refresh (WP-40): the button, a pull on a phone and coming back after 5 minutes hidden are one asked reload; the list on
    // screen stays while it runs (a resource keeps its last value), so the scroll stays.
    const refresh = useAskedRefresh(async () => {
        await Promise.all([refetch(), folder() ? refetchHeld() : undefined])
        if (chats.error) throw chats.error
    })
    // Chats browses the viewer's own choice (HX27): a chat left out of it never shows here, though
    // it still answers a link, a notification or an address typed by hand.
    const main = () => (chats.error ? partial() : (chats() ?? partial())).filter((c) => addedShows(c.id))
    // An archived chat the viewer added is browsed too (HX32): the archive is read only once the
    // list is whole and some added chat is not in it, so nobody else pays for it.
    const archiveWanted = () => {
        const gate = addedGate()
        if (!gate?.size || chats.error || !chats()) return false
        const here = new Set(chats()!.map((c) => c.id))
        return [...gate].some((id) => !here.has(id))
    }
    const [archived] = createResource(archiveWanted, () => call('archivedChats', []) as Promise<ChatItem[]>)
    const allCount = () => (chats.loading && !chats() ? undefined : main().length + (archived.error ? 0 : (archived() ?? []).filter((c) => addedShows(c.id)).length))
    const list = () => {
        if (folder()) return (inFolder()?.chats ?? []).filter((c) => addedShows(c.id))
        const extra = archived.error ? [] : (archived() ?? []).filter((c) => addedShows(c.id))
        return extra.length ? [...main(), ...extra] : main()
    }
    const [text, setText] = createSignal(params.q ?? '')
    const query = () => params.q?.trim() ?? ''
    // The ranking reads the whole list, so it waits for it.
    const [ranked] = createResource(
        () => (query() && chats() ? query() : false),
        (q) => api.rankChats(q),
    )
    const shown = () => {
        if (!query()) return list()
        const ids = ranked.latest
        if (!ids) return []
        const byId = new Map(list().map((c) => [c.id, c]))
        return ids.map((id) => byId.get(id)).filter((c): c is ChatItem => !!c)
    }
    let debounce = 0
    let typing = false
    onCleanup(() => clearTimeout(debounce))
    // Typing replaces the entry instead of adding one per word.
    const onType = (v: string) => {
        setText(v)
        typing = true
        clearTimeout(debounce)
        debounce = window.setTimeout(() => {
            typing = false
            setParams({ q: v || undefined }, { replace: true })
        }, form() === 'tv' ? 350 : 250)
    }
    createEffect(on(() => params.q, (q) => !typing && setText(q ?? ''), { defer: true }))
    // Clear search (the empty state's): the box and the address's words at once, the cursor back in the box.
    let field: HTMLInputElement | undefined
    const clearQuery = () => {
        clearTimeout(debounce)
        typing = false
        setText('')
        setParams({ q: undefined }, { replace: true })
        field?.focus()
    }
    // The videos that match, under the chats: from two letters and a pause (the words reach the address after it). A folder
    // searches its own chats' names only, as Telegram cannot search a folder.
    // The chats are ranked as soon as the words reach the address; Telegram is asked after the longer rest.
    const wanted = () => (!folder() && query().length >= 2 ? query() : undefined)
    const [videoWords, setVideoWords] = createSignal(wanted())
    const videoSettle = createSettle((q) => setVideoWords(q || undefined), 250)
    createEffect(on(wanted, (q) => (q ? videoSettle.type(q) : videoSettle.now('')), { defer: true }))
    onCleanup(videoSettle.cancel)
    // "Search my other chats", once for these words.
    const [everyChatFor, setEveryChatFor] = createSignal('')
    const videos = useVideoSearch(videoWords, () => everyChatFor() === videoWords())
    const found = () => (videoWords() && !videos.results.error ? videos.results.latest : undefined)
    const said = useSearchNotice(videos.results, videoWords, found)
    const [kind, setKind] = createSignal<KindFilter>('all')
    createEffect(on(videoWords, () => setKind('all'), { defer: true }))
    // Away for more than two minutes with the page up: All chats and All again.
    createEffect(on(expiries, () => {
        setKind('all')
        if (params.folder) toAllChats()
    }, { defer: true }))
    const tiles = createMemo(() => filterTiles(found()?.tiles ?? [], { ...DEFAULT_FILTERS, kind: kind() }))
    const toCards = stableCards<Tile, CardData>((tile) => tileCard(tile, true))
    const cards = createMemo(() => toCards(tiles()))
    const searching = () => !!videoWords() && videos.results.loading
    // Nothing of either kind: the chats ranked, and the videos (where they are asked for) answered with none.
    const nothing = () => !!query() && !ranked.loading && !!ranked() && !shown().length && (!videoWords() || (!searching() && !videos.results.error && !!found() && !found()!.tiles.length && !found()!.slowChats))
    const offerOthers = () => !!found() && !searching() && !!found()!.addedOnly && everyChatFor() !== videoWords()
    const fieldHint = () => (folder() ? t('chats.search') : t('search.field_hint'))
    // The first read of the list is a status line too (LS-27), merged with the asked refresh's: one region, Failed first.
    const loadingStatus = (): WorkStatus => ((folder() ? held.loading : chats.loading) && !list().length ? { kind: 'loading', what: t('browse.loading_chats') } : idle)
    return (
        <div classList={{ 'folder-layout': choices().length > 0 }}>
            <Show when={choices().length}>
                <FolderPicker folders={choices()} chosen={folder()} all={allCount()} />
            </Show>
            <div class="folder-layout-page">
            <div class="list-head">
                <Show when={folder()}>
                    <A class="icon-button folder-back" href="/chats" aria-label={t('nav.chats')} title={t('nav.chats')}>
                        <Icon icon={ArrowLeft02Icon} size={24} />
                    </A>
                </Show>
                <h1 class="page-title" dir="auto">{folder() ? inFolder() && splitName(inFolder()!.folder.title).name : t('nav.chats')}</h1>
                {/* The TV's bar holds its own (tv/index.tsx). */}
                <div class="list-head-actions">
                    <RefreshButton busy={refresh.busy()} onRefresh={refresh.ask} />
                    <Show when={form() !== 'tv'}>
                        <ChooseChatsButton />
                    </Show>
                </div>
            </div>
            <WorkStatusLine status={mergeStatus(refresh.status(), loadingStatus())} onRetry={refresh.ask} />
            <SponsorQuiet />
            <PullToRefresh onRefresh={refresh.ask} />
            <label class="search-field">
                <Icon icon={Search01Icon} size={20} />
                <input ref={field} type="search" placeholder={fieldHint()} aria-label={fieldHint()} value={text()} onInput={(e) => onType(e.currentTarget.value)} />
            </label>
            <Show when={chats.error}>
                <div class="notice error-notice">
                    {/* Part of the list came before the failure: it stays, and the line says the rest is missing (HX32). */}
                    <p class="error" role="alert">{partial().length ? t('chats.some_not_loaded') : errorText(chats.error)}</p>
                    {/* One read at a time: Try again waits while the list is being read (LS-27). */}
                    <button class="link" type="button" disabled={chats.loading} onClick={() => !chats.loading && void refetch()}>{t('common.try_again')}</button>
                </div>
            </Show>
            {/* Every chat removed from the picked set: a choice to make, not Telegram still sending the list. */}
            <Show when={held.error}>
                <div class="notice error-notice">
                    <p class="error" role="alert">{errorText(held.error)}</p>
                    <button class="link" type="button" disabled={held.loading} onClick={() => !held.loading && void refetchHeld()}>{t('common.try_again')}</button>
                </div>
            </Show>
            <Show when={folder() && inFolder()}>
                <A class="folder-videos link" href={`/folder/${folder()}`}>{t('folders.videos_in', { name: splitName(inFolder()!.folder.title).name })}</A>
            </Show>
            <Show when={folder() && !held.loading && !held.error && !list().length}>
                <p class="muted">{t('browse.no_chats')}</p>
            </Show>
            <Show when={!folder() && chatListAnswered({ loading: chats.loading, failed: !!chats.error, archiveLoading: archived.loading }) && !list().length}>
                <Show when={addedGate()?.size === 0 && chats()?.length} fallback={<p class="muted">{t('browse.no_chats')}</p>}>
                    <div class="notice home-none-chosen">
                        <p>{t('browse.no_chats_added')}</p>
                        <A class="outline-button" href="/added-chats" data-tv-first>
                            <Icon icon={UserAdd01Icon} size={18} />
                            {t('picker.choose_chats')}
                        </A>
                    </div>
                </Show>
            </Show>
            <Show when={nothing()}>
                <EmptyState icon={Search01Icon} title={t(videoWords() ? (offerOthers() ? 'search.none_in_added' : 'search.none_in_chats') : 'chats.no_match', { query: query() })}>
                    <button class="primary" type="button" onClick={clearQuery}>{t('browse.clear_search')}</button>
                    <Show when={offerOthers()}>
                        <button class="outline-button" type="button" onClick={() => setEveryChatFor(query())}>{t('search.other_chats')}</button>
                    </Show>
                </EmptyState>
            </Show>
            <VirtualGrid items={shown()} layout={chatLayout} rowClass="chats" label={t('nav.chats')}>
                {(c) => <ChatRow chat={c} />}
            </VirtualGrid>
            <Show when={videoWords()}>
                <section class="chats-videos" aria-labelledby="chats-videos-title">
                    <Show when={found()?.tiles.length}>
                        <h2 class="row-title" id="chats-videos-title">{t('search.videos_heading')}</h2>
                        <div class="palette-chips search-kind-tabs" role="group" aria-label={t('search.filters')}>
                            <For each={KIND_FILTERS.filter((k) => k !== 'chats')}>
                                {(k) => (
                                    <button class="history-tab" type="button" aria-pressed={kind() === k} onClick={() => setKind(k)}>
                                        {k === 'all' ? t('browse.filter_all') : k === 'shows' ? t('grid.filter_shows') : k === 'films' ? t('search.films_heading') : t('search.videos_heading')}
                                    </button>
                                )}
                            </For>
                        </div>
                    </Show>
                    <div class="search-status" role="status">
                        <Show when={searching()}>
                            <p class="muted">{videos.reading() ? t('search.progress', { read: videos.reading()!.read, total: videos.reading()!.total }) : t('browse.finding_videos')}</p>
                        </Show>
                        <Show when={!searching() && (found()?.slowChats ?? 0) > 0}>
                            <p class="muted">{t('search.slow_chats', { count: found()!.slowChats ?? 0 })}</p>
                            <button class="link" type="button" onClick={videos.refetch}>{t('common.try_again')}</button>
                        </Show>
                    </div>
                    <Show when={!found()?.floodWait}>
                        <SearchNotice error={said()} onRetry={videos.refetch} field={() => field} />
                    </Show>
                    <Show when={found()?.tiles.length && !tiles().length}>
                        <div class="search-other-kinds">
                            <span class="muted">{t('search.other_kinds')}</span>
                            <button type="button" class="outline-button" onClick={() => setKind('all')}>{t('search.show_all_kinds')}</button>
                        </div>
                    </Show>
                    <VideoList cards={cards()} label={t('search.videos_heading')} />
                    <Show when={found()?.floodWait}>
                        <SearchNotice error={said()} onRetry={videos.refetch} field={() => field} />
                    </Show>
                    <Show when={offerOthers() && !nothing()}>
                        <button class="link" type="button" onClick={() => setEveryChatFor(query())}>{t('search.other_chats')}</button>
                    </Show>
                </section>
            </Show>
            </div>
            <FolderMenu />
            <FolderIconDialog />
        </div>
    )
}

export function ChatRow(props: { chat: ChatItem }) {
    return (
        <div class="chat-row">
            <A class="chat-link" href={`/chat/${props.chat.id}`} state={{ chat: { title: chatName(props.chat), photo: props.chat.photo, self: props.chat.self } }}>
                <ChatPicture photo={props.chat.photo} name={chatName(props.chat)} self={props.chat.self} />
                <span class="chat-name">{chatName(props.chat)}</span>
                <Show when={props.chat.pinned}>
                    <span class="chat-pin" title={t('chats.pinned_label')}>
                        <Icon icon={PinIcon} size={16} />
                    </span>
                </Show>
            </A>
            <StarButton chatId={props.chat.id} />
        </div>
    )
}

/** A chat's star, filled when on, as the app's favourites. */
// The name says what a press does (Add to favourites, Remove from favourites), so the button carries no pressed state beside it: a screen reader would say both.
export function StarButton(props: { chatId: number; round?: boolean }) {
    const on = () => starredIds().has(props.chatId)
    const label = () => (on() ? t('chats.unfavourite') : t('chats.favourite'))
    return (
        <button
            class={props.round ? 'round-button star' : 'icon-button star'}
            classList={{ on: on() }}
            type="button"
            aria-label={label()}
            title={label()}
            onClick={() => setStarred(props.chatId, !on())}
        >
            <Icon icon={StarIcon} size={22} selected={on()} />
        </button>
    )
}
