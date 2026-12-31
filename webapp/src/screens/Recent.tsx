import { createEffect, createMemo, createResource, createSignal, For, on, onCleanup, Show } from 'solid-js'
import { form } from '../form'
import { useLocation, useSearchParams } from '@solidjs/router'
import { api, call, errorText } from '../tg/rpc'
import { onBackOnline } from '../net'
import { t } from '../i18n'
import { filterMin, addedView, progress as readProgress, setSetting, settings, watchedTick } from '../store'
import { language } from '../i18n'
import { NO_PICKS, paramsOf, picksOf, type SeeAllParams, type SeeAllPicks } from '../ui/seeAll'
import { ADDED_WORDS, languageName, LENGTH_WORDS, NO_FACETS, PICTURE_WORDS, type Facets } from '../ui/videoFilter'
import { onPageBack } from '../tv/pageBack'
import { learnReleases, releaseDays } from './releases'
import { SortMenu } from './SortMenu'
import { PageBar } from '../ui/PageBar'
import { stableCards, tileCard, VideoList, type CardData } from './VideoList'
import type { ListView, RecentPage, Tile } from '../tg/types'

/** Asks for more in a row that brought no new card before the page stops by itself and offers a button. */
const IDLE_PAGES = 3

type Mode = 'open' | 'more' | 'view'

/** Pages read by themselves when Release date is chosen: it sorts what has been read, so nothing moves under a finger later. */
const RELEASED_PAGES = 6

/**
 * Recently added's See all: the newest videos across Home's chats as a grid, grouped as a chat's
 * are, read on a page at a time as it nears its foot. The worker keeps at most a couple of
 * thousand (library.ts RECENT_MAX), so a huge account never holds every video at once.
 */
export function Recent() {
    const location = useLocation<{ starredOnly?: boolean }>()
    const [page, setPage] = createSignal<RecentPage | null>(null)
    const [error, setError] = createSignal<unknown>(null)
    const [busy, setBusy] = createSignal<Mode | null>(null)
    const [moreFailed, setMoreFailed] = createSignal(false)
    const [idlePages, setIdlePages] = createSignal(0)
    const [progress, { refetch: rereadProgress }] = createResource(readProgress)
    // The smallest video shown, in words, for the note under the title.
    const [smallest] = createResource(() => settings().sizeMin, (bytes) => api.sizeLabel(bytes))
    // The filters live in the address, so Back from a video returns to them; leaving the page drops them.
    const [params, setParams] = useSearchParams<SeeAllParams>()
    const picks = createMemo(() => picksOf(params))
    const pick = (patch: Partial<SeeAllPicks>) => setParams(paramsOf({ ...picks(), ...patch }), { replace: true, scroll: false })
    const order = () => settings().recentSort
    const released = () => order() === 'Released'
    // The facets line is core's own (VideoFacets): read and rewritten by its rules in the worker.
    const [facets] = createResource(() => picks().facets, (line) => (line ? api.facets(line) : Promise.resolve(NO_FACETS)))
    const facetsNow = (): Facets => (picks().facets ? (facets.latest ?? NO_FACETS) : NO_FACETS)
    const pickFacet = async (field: Parameters<typeof api.facetsWith>[1], value: string | null) => pick({ facets: await api.facetsWith(picks().facets, field, value) })
    const [days, setDays] = createSignal(releaseDays())
    const asked = () => ({ order: order(), ...picks(), days: days() })
    const narrowed = () => JSON.stringify(picks()) !== JSON.stringify(NO_PICKS)
    const view = (): ListView => ({
        minBytes: filterMin(),
        maxBytes: settings().sizeMax,
        watched: progress()?.watched ?? [],
        started: progress()?.started ?? [],
        added: addedView(),
    })

    // One ask at a time: a newer one (another view) stops the one before, and leaving stops both.
    let abort: AbortController | null = null
    onCleanup(() => abort?.abort())
    const run = async (mode: Mode) => {
        abort?.abort()
        const mine = (abort = new AbortController())
        const before = page()?.tiles.length ?? 0
        setBusy(mode)
        if (mode === 'more') setMoreFailed(false)
        try {
            const next = await call('recent', [view(), mode, asked()], { signal: mine.signal })
            if (mine.signal.aborted) return
            setPage(next)
            setError(null)
            if (mode === 'more') setIdlePages(next.tiles.length > before ? 0 : idlePages() + 1)
            else if (mode === 'open') setIdlePages(0)
            void learnReleases().then((changed) => changed && !mine.signal.aborted && setDays(releaseDays()))
        } catch (e) {
            if (mine.signal.aborted) return
            if (mode === 'more' && page()) setMoreFailed(true)
            else setError(e)
        } finally {
            if (abort === mine) setBusy(null)
        }
    }

    run('open')
    // A page lost with the connection loads once it is back.
    onBackOnline(() => {
        if (busy()) return
        if (error()) run(page() ? 'view' : 'open')
        else if (moreFailed()) run('more')
    })
    // Other size limits, or a video watched: the same videos arranged again, in the worker.
    createEffect(on(() => JSON.stringify([view(), asked()]), () => (setIdlePages(0), page() && run('view')), { defer: true }))
    createEffect(on(watchedTick, () => void rereadProgress(), { defer: true }))

    // Near the foot: the next page, unless one is on its way or the last failed. Scrolling to the foot
    // always asks (infinite scroll, no More button); only an ask the page makes by itself stops after
    // several pages that brought nothing.
    const atEnd = (auto = false) => {
        const p = page()
        if (!p || p.done || busy() || moreFailed() || error() || (auto && idlePages() >= IDLE_PAGES)) return
        // Filtered, it reads on a few pages and stops; by release date it stops after its six.
        if (stopped() || (auto === false && released())) return
        run('more')
    }
    const [releasedPages, setReleasedPages] = createSignal(0)
    createEffect(on(order, () => setReleasedPages(0)))
    createEffect(() => {
        const p = page()
        if (!released() || !p || p.done || busy() || moreFailed() || error() || releasedPages() >= RELEASED_PAGES) return
        setReleasedPages(releasedPages() + 1)
        run('more')
    })
    const stopped = () => released() ? releasedPages() >= RELEASED_PAGES : narrowed() && idlePages() >= IDLE_PAGES
    const keepLooking = () => {
        setIdlePages(0)
        setReleasedPages(RELEASED_PAGES)
        run('more')
    }
    // A first answer with no cards yet (all held back for the other feed) leaves no foot to reach.
    createEffect(() => {
        const p = page()
        if (p && !p.tiles.length) atEnd(true)
    })

    const title = () => ((page()?.starredOnly ?? location.state?.starredOnly) ? t('home.row_recent') : t('home.row_recent_all'))
    const toCards = stableCards<Tile, CardData>((tile) => tileCard(tile, true))
    const cards = createMemo(() => toCards(page()?.tiles ?? []))
    const empty = () => {
        const p = page()
        if (!p || p.tiles.length || !p.done) return null
        return t(narrowed() ? 'home.see_all_none' : 'browse.no_playable_videos')
    }

    const typeWords = () => [
        { value: '', label: t('grid.filter_any') },
        { value: 'Shows', label: t('grid.filter_shows') },
        { value: 'Singles', label: t('grid.filter_singles') },
    ]
    const chatTitle = (id: number) => page()?.chats.find((c) => c.id === id)?.title ?? ''
    const chatGroup = () => {
        const chats = page()?.chats ?? []
        if (chats.length < 2) return []
        return [{ label: t('home.see_all_chat'), value: String(picks().chat), list: [{ value: '0', label: t('grid.filter_any') }, ...chats.map((c) => ({ value: String(c.id), label: c.title }))], onPick: (v: string) => pick({ chat: Number(v) }) }]
    }
    // What was picked behind the button, a chip each, so every filter can be taken off by itself.
    const behind = (): { label: string; off: () => void }[] => {
        const f = facetsNow()
        const chips: { label: string; off: () => void }[] = []
        if (picks().chat) chips.push({ label: chatTitle(picks().chat), off: () => pick({ chat: 0 }) })
        const word = (words: Record<string, Parameters<typeof t>[0]>, code: string, field: 'added' | 'picture' | 'length') => {
            if (code !== 'any' && Object.hasOwn(words, code)) chips.push({ label: t(words[code]), off: () => pickFacet(field, null) })
        }
        word(ADDED_WORDS, f.added, 'added')
        word(PICTURE_WORDS, f.picture, 'picture')
        word(LENGTH_WORDS, f.length, 'length')
        if (f.language) chips.push({ label: languageName(f.language, language()) || f.language, off: () => pickFacet('language', null) })
        if (f.hdr) chips.push({ label: t('grid.filter_hdr'), off: () => pickFacet('hdr', null) })
        if (f.subtitles) chips.push({ label: t('grid.filter_subtitles'), off: () => pickFacet('subtitles', null) })
        if (f.year) chips.push({ label: String(f.year), off: () => pickFacet('year', null) })
        return chips
    }
    // The order, the filters in words and the count: the apps' SeeAllFilters.line.
    const line = () => {
        const count = page()?.tiles.length ?? 0
        const done = page()?.done ?? false
        const words = [
            ...(picks().fresh ? [t('home.new_releases')] : []),
            ...(picks().unwatched ? [t('grid.filter_unwatched')] : []),
            ...(picks().type ? [t(picks().type === 'Shows' ? 'grid.filter_shows' : 'grid.filter_singles')] : []),
            ...behind().map((c) => c.label),
        ].join(', ')
        if (!narrowed()) {
            if (!released()) return t('home.see_all_order')
            return done ? t('home.see_all_released_order') : `${t('home.see_all_released_order')}. ${t('grid.sort_loaded_note', { count })}`
        }
        if (released()) return t(done ? 'home.see_all_released_filtered' : 'home.see_all_released_filtered_so_far', { filters: words, count })
        return t(done ? 'home.see_all_filtered' : 'home.see_all_filtered_so_far', { filters: words, count })
    }
    const clear = () => pick(NO_PICKS)
    // The remote's Back takes the filters off first, and stands on New releases; the order stays.
    onCleanup(
        onPageBack(() => {
            if (!narrowed()) return false
            clear()
            queueMicrotask(() => document.querySelector<HTMLElement>('.see-all-chips [data-fresh]')?.focus())
            return true
        }),
    )
    // A failed first page opens again; a failed arranging (the only other failure shown here) arranges again.
    const retry = () => run(page() ? 'view' : 'open')

    return (
        <>
            <PageBar
                title={title()}
                actions={<SortMenu
                    words={form() === 'desktop'}
                    orders={{ list: [{ value: 'Newest', label: t('home.see_all_newest_added') }, { value: 'Released', label: t('grid.sort_released') }], value: order(), onPick: (v) => setSetting('recentSort', v as 'Newest' | 'Released') }}
                    groups={[{ label: t('home.see_all_type'), list: typeWords(), value: picks().type, onPick: (v) => pick({ type: v as SeeAllPicks['type'] }) }, ...chatGroup()]}
                    hideSmall={false}
                    onReset={() => {}}
                    facets={facetsNow()}
                    languages={page()?.languages ?? []}
                    years={page()?.years ?? []}
                    genres={[]}
                    filtersOn={(picks().fresh ? 1 : 0) + (picks().unwatched ? 1 : 0) + (picks().type ? 1 : 0) + behind().length}
                    onFacet={(field, value) => void pickFacet(field, value)}
                    onClear={clear}
                />}
            />
            <h1 class="visually-hidden">{title()}</h1>
            <div class="sort-chips see-all-chips" role="group" aria-label={t('grid.filter_label')}>
                <Show when={narrowed() && form() === 'tv'}>
                    <button type="button" class="sort-chip" onClick={clear}>{t('search.clear_filters')}</button>
                </Show>
                <button type="button" class="sort-chip" classList={{ on: picks().fresh }} aria-pressed={picks().fresh} data-fresh onClick={() => pick({ fresh: !picks().fresh })}>{t('home.new_releases')}</button>
                <button type="button" class="sort-chip" classList={{ on: picks().unwatched }} aria-pressed={picks().unwatched} onClick={() => pick({ unwatched: !picks().unwatched })}>{t('grid.filter_unwatched')}</button>
                {/* Any, Shows, Single videos in turn. */}
                <button type="button" class="sort-chip" classList={{ on: !!picks().type }} onClick={() => pick({ type: picks().type === '' ? 'Shows' : picks().type === 'Shows' ? 'Singles' : '' })}>
                    {picks().type ? t(picks().type === 'Shows' ? 'grid.filter_shows' : 'grid.filter_singles') : t('home.see_all_type')}
                </button>
                <For each={behind()}>{(c) => <button type="button" class="sort-chip on" onClick={c.off}>{c.label} <span aria-hidden="true">×</span></button>}</For>
            </div>
            <p class="see-all-line muted small" role="status">
                {line()}
                <Show when={narrowed() && form() !== 'tv'}>
                    <button type="button" class="link" onClick={clear}>{t('search.clear_filters')}</button>
                </Show>
            </p>
            <Show when={busy() === 'open' && !page()}>
                <p class="muted">{t('browse.finding_videos')}</p>
            </Show>
            <Show when={error()}>
                <div class="notice error-notice">
                    <p class="error" role="alert">{errorText(error())}</p>
                    <button class="link" type="button" onClick={retry}>{t('common.try_again')}</button>
                </div>
            </Show>
            {/* Home follows the smallest video shown (50 MB by default): said here, with where to change it. */}
            <Show when={settings().sizeMin > 0 && smallest()}>
                <p class="notice muted small">{t('home.small_left_out', { size: smallest()! })}</p>
            </Show>
            <Show when={empty()}>
                <p class="muted">{empty()}</p>
            </Show>
            <VideoList cards={cards()} label={title()} onEnd={atEnd} />
            <div class="list-foot">
                <Show when={busy() === 'more'}>
                    <p class="muted">{t('grid.loading_more')}</p>
                </Show>
                <Show when={moreFailed()}>
                    <p class="error" role="alert">{t('grid.more_failed')}</p>
                    <button class="link" type="button" onClick={() => run('more')}>{t('common.try_again')}</button>
                </Show>
                <Show when={(narrowed() || released()) && stopped() && !busy() && page() && !page()!.done}>
                    <p class="muted">{t('grid.filter_budget', { count: page()!.tiles.length })}</p>
                    <button class="link" type="button" onClick={keepLooking}>{t('common.keep_looking')}</button>
                </Show>
                <Show when={page()?.capped}>
                    <p class="muted small">{t('home.recent_capped')}</p>
                </Show>
            </div>
        </>
    )
}
