import { createEffect, createResource, createSignal, on, onCleanup, Show } from 'solid-js'
import { A, useSearchParams } from '@solidjs/router'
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
import { ChatPicture } from './ChatPicture'
import { SponsorQuiet } from './SponsorCards'
import type { ChatItem, ChatsEvent } from '../tg/types'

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
 * as they arrive. The filter's words are in the address (`?q=`), and the app's fuzzy search ranks
 * the names. Each row has its star.
 */
export function Chats() {
    const [params, setParams] = useSearchParams<{ q?: string; folder?: string }>()
    const [partial, setPartial] = createSignal<ChatItem[]>([])
    const [chats, { refetch }] = createResource(() => call('chats', [false], { onEvent: (e) => void setPartial((e as ChatsEvent).chats) }))
    onBackOnline(() => chats.error && refetch())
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
        }, 200)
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
    // The first read of the list is a status line too (LS-27), merged with the asked refresh's: one region, Failed first.
    const loadingStatus = (): WorkStatus => ((folder() ? held.loading : chats.loading) && !list().length ? { kind: 'loading', what: t('browse.loading_chats') } : idle)
    return (
        <>
            <div class="list-head">
                <Show when={folder()}>
                    <A class="icon-button folder-back" href="/chats" aria-label={t('nav.chats')} title={t('nav.chats')}>
                        <Icon icon={ArrowLeft02Icon} size={24} />
                    </A>
                </Show>
                <h1 class="page-title" dir="auto">{folder() ? inFolder()?.folder.title : t('nav.chats')}</h1>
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
                <input ref={field} type="search" placeholder={t('chats.search')} aria-label={t('chats.search')} value={text()} onInput={(e) => onType(e.currentTarget.value)} />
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
            <Show when={folder() && !held.loading && !held.error && !list().length}>
                <p class="muted">{t('browse.no_chats')}</p>
            </Show>
            <Show when={!folder() && !chats.loading && !chats.error && !list().length}>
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
            <Show when={query() && ranked() && !shown().length}>
                <EmptyState icon={Search01Icon} title={t('chats.no_match', { query: query() })}>
                    <button class="primary" type="button" onClick={clearQuery}>{t('browse.clear_search')}</button>
                </EmptyState>
            </Show>
            <VirtualGrid items={shown()} layout={chatLayout} rowClass="chats" label={t('nav.chats')}>
                {(c) => <ChatRow chat={c} />}
            </VirtualGrid>
        </>
    )
}

export function ChatRow(props: { chat: ChatItem }) {
    return (
        <div class="chat-row">
            <A class="chat-link" href={`/chat/${props.chat.id}`}>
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
