import { createEffect, createMemo, createResource, createSignal, For, on, onCleanup, onMount, Show } from 'solid-js'
import { A, useNavigate, useSearchParams } from '@solidjs/router'
import { onBackOnline } from '../net'
import { Cancel01Icon, Search01Icon, UserAdd01Icon } from '@hugeicons/core-free-icons'
import { t } from '../i18n'
import { clearSearches, forgetSearch, noteSearch, recentSearches } from '../store'
import { locked } from '../accounts'
import { showToast } from '../ui/Toast'
import { Icon } from '../ui/Icon'
import { EmptyState } from '../ui/EmptyState'
import { back, entryState } from '../session'
import { dropsAddressSearch, keepsSearch, loadType } from '../ui/searchLifetime'
import { SearchTopics } from './SearchTopics'
import { SearchPalette } from './SearchPalette'
import { useVideoSearch } from './videoSearch'
import { api } from '../tg/rpc'
import { mayBeLink } from '../ui/linkWords'
import { SearchNotice, useSearchNotice } from './SearchNotice'
import { createSettle, settleMs } from './searchPace'
import { detailPath, stableCards, tileCard, VideoList, watchPath, type CardData } from './VideoList'
import { SearchTopCard } from './SearchTopCard'
import { DEFAULT_FILTERS, filterTiles, KIND_FILTERS, topMatchTile, type KindFilter } from '../ui/searchPalette'
import { form } from '../form'
import { LibraryBrowse } from './LibraryBrowse'
import { chipParams, chipsOf, narrowed, NO_CHIPS, type ChipParams } from '../ui/libraryBrowse'
import type { Tile } from '../tg/types'

/** Whether this page load has already shown the search: a reload or a new tab starts with an empty box, though the address may still carry `?q=`. The app's own link to it ("Find in other chats") brings its words (dropsAddressSearch). */
let shownThisLoad = false

/** Videos across every chat, grouped into shows, copies and pieces as a chat's are. The words are in the address (`?q=`), so Back returns to the same results. */
export function Search() {
    const [params, setParams] = useSearchParams<{ q?: string } & ChipParams>()
    const navigate = useNavigate()
    // A fresh page load (reload, a pasted address, a restored tab) never brings an old search back; a link from inside the app does bring its words.
    const stale = dropsAddressSearch({ shownThisLoad, words: !!params.q, entry: !!entryState(), loadType: loadType() })
    shownThisLoad = true
    const [text, setText] = createSignal(stale ? '' : (params.q ?? ''))
    let input: HTMLInputElement | undefined
    // "Search my other chats" (HX62): the same words over every chat, once. The next words go back to the added chats.
    const [everyChatFor, setEveryChatFor] = createSignal('')
    const everyChat = () => !!params.q && everyChatFor() === params.q.trim()
    const { results, reading, refetch } = useVideoSearch(() => params.q, everyChat)
    // The words reach the address, and so Telegram, once the typing rests.
    const settle = createSettle((v) => {
        // Typing replaces the entry instead of adding one per word.
        setParams({ q: v || undefined }, { replace: true })
        // A search that has settled is remembered (when remembering is on), newest first.
        if (v.trim()) noteSearch(v)
    }, settleMs(form() === 'tv'))
    onCleanup(settle.cancel)
    // Clearing empties the box, the address's words and so the results, the note under them and the other-chats ask at once, and puts the cursor back in the box.
    const clear = () => {
        settle.cancel()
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
    // A pasted Telegram link is offered to be opened (the apps' LinkOffer), read by core's parser in the worker.
    const [linkRead] = createResource(
        () => (!locked() && mayBeLink(text().trim()) ? text().trim() : null),
        async (words) => ({ words, kind: await api.linkKind(words).catch(() => null) }),
    )
    const link = () => {
        const read = linkRead.latest
        return read?.kind && read.words === text().trim() ? read : null
    }
    const openLink = () => {
        const found = link()
        if (found) navigate(`/open?text=${encodeURIComponent(found.words)}`)
        return !!found
    }
    // Escape empties the box first and leaves the page on an empty one (there is no close button: the browser's Back leaves too).
    const onKey = (e: KeyboardEvent) => {
        // Enter does not wait for the rest.
        if (e.key === 'Enter' && !e.isComposing && text().trim()) return openLink() ? undefined : rerun(text())
        if (e.key !== 'Escape') return
        e.preventDefault()
        if (text()) clear()
        else leave()
    }
    // Leaving an empty box takes the library's chips off first.
    const leave = () => (narrowed(chipsOf(params)) ? setParams(chipParams(NO_CHIPS), { replace: true }) : back(navigate))
    const onType = (v: string) => {
        setText(v)
        settle.type(v)
    }
    // A recent search run again: its words in the box and in the address, and to the front of the list.
    const rerun = (q: string) => {
        settle.cancel()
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
    createEffect(on(() => params.q, (q) => !settle.typing() && setText(q ?? ''), { defer: true }))
    const found = () => (params.q?.trim() && !results.error ? results.latest : undefined)
    const [kind, setKind] = createSignal<KindFilter>('all')
    // New words start on All: a kind chosen for the last ones could hide everything these find.
    createEffect(on(() => params.q?.trim(), () => setKind('all'), { defer: true }))
    const kindLabel = (k: KindFilter) =>
        k === 'all' ? t('browse.filter_all') : k === 'shows' ? t('grid.filter_shows') : k === 'films' ? t('search.films_heading') : k === 'videos' ? t('search.videos_heading') : t('search.chats_heading')
    const filteredTiles = createMemo(() => filterTiles(found()?.tiles ?? [], { ...DEFAULT_FILTERS, kind: kind() }))
    const topTile = createMemo(() => (kind() === 'chats' ? null : topMatchTile(filteredTiles(), params.q?.trim() ?? '')))
    const otherKinds = createMemo(() => kind() !== 'all' && filteredTiles().length === 0 && (found()?.tiles.length ?? 0) > 0)
    const toCards = stableCards<Tile, CardData>((tile) => tileCard(tile, true))
    // The top match is the card over the list, not its first card again.
    const searchCards = createMemo(() => {
        const top = topTile()
        return toCards(top ? filteredTiles().filter((tile) => tile.key !== top.key) : filteredTiles())
    })
    /** The answer has come, nothing matched and every chat answered: the empty state, not Try again (that is for chats that did not answer in time). */
    const noMatch = () => !!found() && !results.loading && !found()!.tiles.length && !found()!.slowChats
    /** Searching only the added chats, and the viewer has not yet asked for the other chats this once. */
    const offerOthers = () => !!found() && !results.loading && !!found()!.addedOnly && !everyChat()
    const said = useSearchNotice(results, () => params.q?.trim(), found)
    // Some results are listed and a flood wait left out the rest: the notice goes below them, not in their place.
    const short = () => !!found()?.floodWait
    // The parts both layouts draw (the phone's page and the desktop's palette): the error, the progress bar and the live status.
    const ErrorNotice = () => <SearchNotice error={said()} onRetry={refetch} field={() => input} />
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
                    <EmptyState icon={Search01Icon} title={t(offerOthers() ? 'search.none_in_added' : 'search.none_in_chats', { query: params.q!.trim() })} detail={offerOthers() ? [t('search.none_detail'), t('search.none_added')] : t('search.none_detail')}>
                        <button class="primary" type="button" onClick={clear}>{t('browse.clear_search')}</button>
                        <A class="outline-button" href="/added-chats"><Icon icon={UserAdd01Icon} size={18} />{t('picker.add_more')}</A>
                        {/* "or search your other chats this once" only while that is still on offer, never after it ran. */}
                        <Show when={offerOthers()}>
                            <button class="outline-button" type="button" onClick={() => setEveryChatFor(params.q!.trim())}>{t('search.other_chats')}</button>
                        </Show>
                    </EmptyState>
                </Show>
            </div>
    )

    const LinkOffer = () => (
        <Show when={link()}>
            {(found) => (
                <div class="search-status">
                    <button class="primary" type="button" onClick={openLink}>{t(found().kind === 'invite' ? 'link.open_in_telegram' : 'link.open_post')}</button>
                    <p class="muted">{t(found().kind === 'invite' ? 'link.open_in_telegram_detail' : 'link.open_post_detail')}</p>
                </div>
            )}
        </Show>
    )

    const palette = () => (
        <SearchPalette
            text={text}
            words={() => params.q}
            onType={onType}
            onSubmit={() => text().trim() && rerun(text())}
            onClear={clear}
            onLeave={leave}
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
            openLink={openLink}
            status={
                <>
                    <LinkOffer />
                    <Status />
                </>
            }
            topics={
                <>
                    <Show when={!text().trim() && !locked()}>
                        <LibraryBrowse />
                    </Show>
                    <SearchTopics words={params.q} everyChat={everyChat()} />
                </>
            }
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
            <Show when={!text().trim() && !locked()}>
                <LibraryBrowse />
            </Show>
            <LinkOffer />
            <Show when={!short()}>
                <ErrorNotice />
            </Show>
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
                {(top) => (
                    <SearchTopCard
                        tile={top()}
                        onOpen={() => navigate(detailPath(top().item), { state: { video: top().item } })}
                        onPlay={() => navigate(watchPath(top().item), { state: { video: top().item } })}
                    />
                )}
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
            <Show when={short()}>
                <ErrorNotice />
            </Show>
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
