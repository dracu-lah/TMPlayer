import { createEffect, createMemo, createResource, createSignal, For, on, onCleanup, onMount, Show } from 'solid-js'
import { A, useNavigate, useSearchParams } from '@solidjs/router'
import { call, errorText } from '../tg/rpc'
import { onBackOnline } from '../net'
import { Cancel01Icon, Search01Icon } from '@hugeicons/core-free-icons'
import { t } from '../i18n'
import { addedIds, addedMode, addedView, clearSearches, forgetSearch, noteSearch, progress, recentSearches, settings } from '../store'
import { locked } from '../accounts'
import { showToast } from '../ui/Toast'
import { Icon } from '../ui/Icon'
import { EmptyState } from '../ui/EmptyState'
import { back, entryState } from '../session'
import { dropsAddressSearch, keepsSearch, loadType } from '../ui/searchLifetime'
import { SearchTopics } from './SearchTopics'
import { SearchPalette } from './SearchPalette'
import { CardArt, detailPath, stableCards, tileCard, VideoList, watchPath, type CardData } from './VideoList'
import { askOf } from './posters'
import { DEFAULT_FILTERS, filterTiles, KIND_FILTERS, topMatchTile, type KindFilter } from '../ui/searchPalette'
import { form } from '../form'
import type { Tile } from '../tg/types'

/** Whether this page load has already shown the search: a reload or a new tab starts with an empty box, though the address may still carry `?q=`. The app's own link to it ("Find in other chats") brings its words (dropsAddressSearch). */
let shownThisLoad = false

/** Videos across every chat, grouped into shows, copies and pieces as a chat's are. The words are in the address (`?q=`), so Back returns to the same results. */
export function Search() {
    const [params, setParams] = useSearchParams<{ q?: string }>()
    const navigate = useNavigate()
    // A fresh page load (reload, a pasted address, a restored tab) never brings an old search back; a link from inside the app does bring its words.
    const stale = dropsAddressSearch({ shownThisLoad, words: !!params.q, entry: !!entryState(), loadType: loadType() })
    shownThisLoad = true
    const [text, setText] = createSignal(stale ? '' : (params.q ?? ''))
    let input: HTMLInputElement | undefined
    // "Search my other chats" (HX62): the same words over every chat, once. The next words go back to the added chats.
    const [everyChatFor, setEveryChatFor] = createSignal('')
    const everyChat = () => !!params.q && everyChatFor() === params.q.trim()
    // The added chats are read one by one (2026-12-06): how far the read has got, told to the
    // status line at most once a second (it is a polite live region), and the read of the words
    // before is stopped the moment other words are asked.
    const [reading, setReading] = createSignal<{ read: number; total: number } | null>(null)
    let asking: AbortController | null = null
    let toldAt = 0
    const [results, { refetch, mutate }] = createResource(
        () => {
            const q = params.q?.trim()
            // The added chats travel with every ask, even one the gate itself did not change (a watched tick): `addedView()` is cheap.
            return q ? ([q, addedMode(), [...(addedIds() ?? [])].join(), everyChat()] as const) : false
        },
        // A search names the video the viewer is after, so the size floor stands aside for it (as the apps' chat search).
        async ([q, , , wide]) => {
            asking?.abort()
            const ask = new AbortController()
            asking = ask
            setReading(null)
            toldAt = 0
            const view = { minBytes: 0, maxBytes: Number.MAX_SAFE_INTEGER, added: addedView(), ...(await progress()) }
            const first = await call('search', [q, view, wide], {
                signal: ask.signal,
                onEvent: (e) => {
                    const ev = e as { kind?: string; read?: unknown; total?: unknown }
                    if (ev?.kind !== 'searchProgress' || asking !== ask) return
                    const read = Number(ev.read)
                    const total = Number(ev.total)
                    if (!Number.isFinite(read) || !Number.isFinite(total) || total <= 0) return
                    const now = Date.now()
                    if (now - toldAt < 1_000 && read < total) return
                    toldAt = now
                    setReading({ read: Math.min(read, total), total })
                },
            })
            // The release spellings (HX98) once this answer is on screen: the large release-named files join it, and a failure leaves it as it is.
            if (first.spellingsPending) {
                // Only while this ask is the newest, so an older ask's answer never lands over a newer one.
                call('search', [q, view, wide, true], { signal: ask.signal }).then(
                    (more) => asking === ask && mutate(more),
                    () => undefined,
                )
            }
            return first
        },
    )
    onCleanup(() => asking?.abort())
    onBackOnline(() => results.error && refetch())
    let debounce = 0
    let typing = false
    onCleanup(() => clearTimeout(debounce))
    // A phone's or a computer's keyboard rests a shorter while than a remote, whose letters come further apart (as the apps' SearchSettle).
    const settleMs = form() === 'tv' ? 350 : 250
    // Clearing empties the box, the address's words and so the results, the note under them and the other-chats ask at once, and puts the cursor back in the box.
    const clear = () => {
        clearTimeout(debounce)
        typing = false
        setText('')
        setEveryChatFor('')
        setParams({ q: undefined }, { replace: true })
        input?.focus()
    }
    onMount(() => {
        if (stale) setParams({ q: undefined }, { replace: true })
        // Back in front after more than two minutes: a fresh box. A tab that was only glanced away from keeps it.
        let hiddenAt: number | null = null
        const onVisible = () => {
            if (document.visibilityState === 'hidden') {
                hiddenAt = Date.now()
                return
            }
            const was = hiddenAt
            hiddenAt = null
            if (!keepsSearch(was, Date.now())) clear()
        }
        document.addEventListener('visibilitychange', onVisible)
        onCleanup(() => document.removeEventListener('visibilitychange', onVisible))
    })
    // Escape empties the box first and leaves the page on an empty one (there is no close button: the browser's Back leaves too).
    const onKey = (e: KeyboardEvent) => {
        if (e.key !== 'Escape') return
        e.preventDefault()
        if (text()) clear()
        else back(navigate)
    }
    const onType = (v: string) => {
        setText(v)
        typing = true
        clearTimeout(debounce)
        // Typing replaces the entry instead of adding one per word.
        debounce = window.setTimeout(() => {
            typing = false
            setParams({ q: v || undefined }, { replace: true })
            // A search that has settled is remembered (when remembering is on), newest first.
            if (v.trim()) noteSearch(v)
        }, settleMs)
    }
    // A recent search run again: its words in the box and in the address, and to the front of the list.
    const rerun = (q: string) => {
        clearTimeout(debounce)
        typing = false
        setText(q)
        setParams({ q }, { replace: true })
        noteSearch(q)
        input?.focus()
    }
    const clearRecents = () => {
        clearSearches()
        showToast({ kind: 'success', text: t('search.recent_cleared') })
        input?.focus()
    }
    const recents = () => (!locked() && !text().trim() ? recentSearches() : [])
    // Back or Forward to other words puts them in the box, unless the box is being typed in.
    createEffect(on(() => params.q, (q) => !typing && setText(q ?? ''), { defer: true }))
    const found = () => (params.q?.trim() && !results.error ? results.latest : undefined)
    const [kind, setKind] = createSignal<KindFilter>('all')
    const kindLabel = (k: KindFilter) =>
        k === 'all' ? t('browse.filter_all') : k === 'shows' ? t('grid.filter_shows') : k === 'films' ? t('search.films_heading') : k === 'videos' ? t('search.videos_heading') : t('search.chats_heading')
    const filteredTiles = createMemo(() => filterTiles(found()?.tiles ?? [], { ...DEFAULT_FILTERS, kind: kind() }))
    const topTile = createMemo(() => (kind() === 'chats' ? null : topMatchTile(filteredTiles(), params.q?.trim() ?? '')))
    const otherKinds = createMemo(() => kind() !== 'all' && filteredTiles().length === 0 && (found()?.tiles.length ?? 0) > 0)
    const toCards = stableCards<Tile, CardData>((tile) => tileCard(tile, true))
    const searchCards = createMemo(() => toCards(filteredTiles()))
    /** The answer has come, nothing matched and every chat answered: the empty state, not Try again (that is for chats that did not answer in time). */
    const noMatch = () => !!found() && !results.loading && !found()!.tiles.length && !found()!.slowChats
    /** Searching only the added chats, and the viewer has not yet asked for the other chats this once. */
    const offerOthers = () => !!found() && !results.loading && !!found()!.addedOnly && !everyChat()
    // The parts both layouts draw (the phone's page and the desktop's palette): the error, the progress bar and the live status.
    const ErrorNotice = () => (
            <Show when={results.error}>
                <div class="notice error-notice">
                    <p class="error" role="alert">{errorText(results.error)}</p>
                    <button class="link" type="button" onClick={refetch}>{t('common.try_again')}</button>
                </div>
            </Show>
    )
    const Progress = () => (
        <>
            {/* How far the read of the added chats has got: a thin bar the screen reader skips (the line below says it). */}
            <Show when={results.loading && reading()}>
                <progress class="search-progress" max={reading()!.total} value={reading()!.read} aria-hidden="true" />
            </Show>
        </>
    )
    const Status = () => (
            <div class="search-status" role="status">
                <Show when={results.loading && params.q?.trim()}>
                    <p class="muted">{reading() ? t('search.progress', { read: reading()!.read, total: reading()!.total }) : t('browse.finding_videos')}</p>
                </Show>
                <Show when={found() && !results.loading && found()!.tiles.length}>
                    <p class="muted search-count">{t('search.count', { videos: found()!.videos, chats: found()!.chats })}</p>
                </Show>
                {/* Chats that did not answer in time: said with Try again, and never "Nothing found" beside it. */}
                <Show when={found() && !results.loading && (found()!.slowChats ?? 0) > 0}>
                    <p class="muted">{t('search.slow_chats', { count: found()!.slowChats ?? 0 })}</p>
                    <button class="link" type="button" onClick={refetch}>{t('common.try_again')}</button>
                </Show>
                <Show when={noMatch()}>
                    <EmptyState icon={Search01Icon} title={t('search.none', { query: params.q!.trim() })} detail={offerOthers() ? [t('search.none_detail'), t('search.none_added')] : t('search.none_detail')}>
                        <button class="primary" type="button" onClick={clear}>{t('browse.clear_search')}</button>
                        <A class="outline-button" href="/added-chats">{t('picker.add_more')}</A>
                        {/* "or search your other chats this once" only while that is still on offer, never after it ran. */}
                        <Show when={offerOthers()}>
                            <button class="outline-button" type="button" onClick={() => setEveryChatFor(params.q!.trim())}>{t('search.other_chats')}</button>
                        </Show>
                    </EmptyState>
                </Show>
            </div>
    )

    const palette = () => (
        <SearchPalette
            text={text}
            words={() => params.q}
            onType={onType}
            onSubmit={() => text().trim() && rerun(text())}
            onClear={clear}
            onLeave={() => back(navigate)}
            field={(el) => (input = el)}
            recents={recents}
            rerun={rerun}
            forget={forgetSearch}
            remember={(q) => q && noteSearch(q)}
            tiles={() => found()?.tiles ?? []}
            loading={() => results.loading}
            offerOthers={offerOthers}
            allChatsSearched={() => !!found() && !found()!.addedOnly}
            searchOthers={() => setEveryChatFor(params.q!.trim())}
            error={<ErrorNotice />}
            progress={<Progress />}
            status={<Status />}
            topics={<SearchTopics words={params.q} everyChat={everyChat()} />}
        />
    )
    return (
        <Show when={form() === 'desktop'} fallback={phone()}>
            {palette()}
        </Show>
    )

    function phone() {
        return (
        <>
            <h1 class="page-title">{t('common.search')}</h1>
            <label class="search-field">
                <Icon icon={Search01Icon} size={20} />
                <input ref={input} type="search" placeholder={t('search.field_hint')} aria-label={t('search.field_hint')} value={text()} onInput={(e) => onType(e.currentTarget.value)} onKeyDown={onKey} autofocus />
                <Show when={text()}>
                    <button class="search-clear" type="button" aria-label={t('browse.clear_search')} title={t('browse.clear_search')} onClick={clear}>
                        <span class="search-clear-disc"><Icon icon={Cancel01Icon} size={14} /></span>
                    </button>
                </Show>
            </label>
            {/* Recent searches (WP-59): under an empty box, one tap runs one again; Clear and a remove button on each. */}
            <Show when={recents().length}>
                <section class="search-recents" aria-labelledby="search-recents-title">
                    <div class="search-recents-head">
                        <h2 id="search-recents-title">{t('browse.recent_searches')}</h2>
                        <button class="link" type="button" onClick={clearRecents}>{t('grid.clear_recent_searches')}</button>
                    </div>
                    <ul class="search-recents-list">
                        <For each={recents()}>
                            {(q) => (
                                <li class="recent-chip">
                                    <button class="recent-run" type="button" onClick={() => rerun(q)}>{q}</button>
                                    <button class="recent-remove" type="button" aria-label={t('search.remove_recent', { query: q })} title={t('search.remove_recent', { query: q })} onClick={() => forgetSearch(q)}>
                                        <Icon icon={Cancel01Icon} size={14} />
                                    </button>
                                </li>
                            )}
                        </For>
                    </ul>
                </section>
            </Show>
            <ErrorNotice />
            <Progress />
            <Show when={params.q?.trim() && ((found()?.tiles.length ?? 0) > 0 || kind() !== 'all')}>
                <div class="palette-chips search-kind-tabs" role="group" aria-label={t('search.filters')}>
                    <For each={KIND_FILTERS}>
                        {(k) => (
                            <button class="history-tab" type="button" aria-pressed={kind() === k} onClick={() => setKind(k)}>
                                {kindLabel(k)}
                            </button>
                        )}
                    </For>
                </div>
            </Show>
            <Show when={topTile()}>
                {(top) => {
                    const card = () => tileCard(top(), true)
                    return (
                        <section class="search-top-card" aria-label={t('search.sort_best')}>
                            <button type="button" class="search-top-main" onClick={() => navigate(detailPath(top().item), { state: { video: top().item } })}>
                                <span class="search-top-art">
                                    <CardArt own={top().item} storyboard={top().item.storyboard} thumb={top().item.thumb} cover={top().item.cover} title={top().title} poster={askOf(top().item)} badge={null} bare />
                                </span>
                                <span class="search-top-meta">
                                    <span class="search-top-kind">{top().kind === 'show' ? t('grid.filter_shows') : t('search.videos_heading')}</span>
                                    <span class="search-top-title">{card().title}</span>
                                    <Show when={card().facts}><span class="search-top-facts">{card().facts}</span></Show>
                                </span>
                            </button>
                            <button type="button" class="primary search-top-play" onClick={() => navigate(watchPath(top().item), { state: { video: top().item } })}>
                                {t('common.play')}
                            </button>
                        </section>
                    )
                }}
            </Show>
            <Show when={otherKinds()}>
                <div class="search-other-kinds">
                    <span class="muted">{t('search.other_kinds')}</span>
                    <button type="button" class="outline-button" onClick={() => setKind('all')}>{t('search.show_all_kinds')}</button>
                </div>
            </Show>
            {/* One live region that stays, so a screen reader hears the count, the wait or the empty answer as it changes. */}
            <Status />
            <SearchTopics words={params.q} everyChat={everyChat()} />
            {/* The first answer on its way: rows shaped like the results, still under Reduce motion, rather than an empty page. */}
            <Show when={results.loading && !found()}>
                <div class="search-skeleton" aria-hidden="true">
                    <For each={[0, 1, 2]}>{() => <div class="search-skeleton-row"><i /><span><i /><i /></span></div>}</For>
                </div>
            </Show>
            <VideoList cards={searchCards()} label={t('common.search')} />
            {/* The ways to search further come after the results, so Down from the field reaches the first video on a
                remote and nothing that can take the focus stands between them (tv.spec, Search). */}
            <Show when={offerOthers() && !noMatch()}>
                <button class="link" type="button" onClick={() => setEveryChatFor(params.q!.trim())}>{t('search.other_chats')}</button>
            </Show>
            <Show when={found() && !results.loading && !found()!.addedOnly && found()!.tiles.length}>
                <p class="muted">{t('search.every_chat_note')}</p>
                <A class="link" href="/added-chats">{t('picker.add_more')}</A>
            </Show>
        </>
        )
    }
}
