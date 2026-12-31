import { createEffect, createMemo, createResource, createRoot, createSignal, For, Index, lazy, Suspense, Match, on, onCleanup, onMount, Show, Switch } from 'solid-js'
import { A, useNavigate } from '@solidjs/router'
import { ArrowRight01Icon, UserAdd01Icon } from '@hugeicons/core-free-icons'
import { api, call, errorText, onWorkerRestart } from '../tg/rpc'
import { online, onBackOnline } from '../net'
import { t } from '../i18n'
import { laterIds, laterList } from '../store/later'
import { filterMin, addedIds, addedMode, addedView, follows, kvRead, kvWrite, namedLists, progress, rememberHomeChats, resumes, settings, starredIds, watchedTick, setSetting } from '../store'
import { me } from '../session'
import { FastCard } from './FastCard'
import { learnReleases, releaseDays } from './releases'
import { releasesOn } from '../ui/homeOrder'
import { heroOf, pageOf, SNAPSHOT_KEY, snapshotOf } from './homeSnapshot'
import { copiesTick } from '../copies'
import { lastHome, setLastHome } from '../store/homeSeen'
import { arrangeOrder, CAROUSEL, FOLDERS, FOLDERS_MIN, HINTS, MY_CHANNELS, parseOrder, WATCH_LATER } from '../ui/homeOrder'
import { channelsTitle, HomeRowMenu, isRowOn, openRowMenu } from './HomeEditing'
import { holdMenu } from '../ui/CardMenu'
import { forgetGone } from '../goneVideos'
import { Icon } from '../ui/Icon'
import { PullToRefresh, RefreshButton, useAskedRefresh } from '../ui/RefreshControls'
import { WorkStatusLine } from '../ui/WorkStatusLine'
import { keptFailure, rowsFailure } from '../ui/loadStates'
import { idle, mergeStatus, type WorkStatus } from '../ui/workStatus'
import { FolderArt, FolderIconDialog, marksOf } from '../ui/FolderArt'
import { ChannelsRow, FoldersRow, shownChannels, useChannels, useFolders } from './FoldersRow'
import { useStripArrows } from './StripArrows'
import type { ChatFolder } from '../tg/folders'
import { FolderMenu, openFolderMenu } from './FolderMenu'
import { folderRowTitle, folderView, homeFolderIds, onHome, shownFolders, setEmptyFolders } from './folderActions'
import { KeepPlaceCard } from './KeepPlaceCard'
import { SponsorHomeCard } from './SponsorCards'
import { SafariClearsCard } from './SafariClearsCard'
import { AskGate } from './cardAsk'
import { createDwell } from '../ui/dwell'
import { useObservedCovers } from './promo'
import { Card, ContinueCard, tileCard, useLeft, useProgress, useWarmDataCentres, videoCard, stableCards, type CardData } from './VideoList'
import { mergePendingRows, sameKeys } from './stableCards'
import { form } from '../form'
import type { HomePage, HomeRow, HomeView, Tile } from '../tg/types'
import { folderIsEmpty } from '../ui/finalWords'
import { chatsMode } from '../ui/chatsMode'

/** The TV layout's carousel, in the TV chunk (plan 8.5). */
const TvHero = lazy(() => import('../tv').then((m) => ({ default: m.TvHero })))
/** The phone's and the desktop's carousel (FeaturedCarousel), fetched with Home's first rows. */
const Hero = lazy(() => import('./Hero').then((m) => ({ default: m.Hero })))

/** Whether Home last drew a carousel: undefined until the kept Home is read, null when it does not say. */
const [heroSeen, setHeroSeen] = createSignal<boolean | null>()

/** Home as last drawn, so coming back to it paints at once while it is asked for again. */
// Shared with the player's end screen, which offers its Recently added row (HX107).
const last = lastHome
const setLast = setLastHome
// Signed out: the rows in memory are the account's, so none stays for the next one (the stored copy goes with clearAll).
createRoot(() =>
    createEffect(() => {
        if (me() === null) {
            setLast(null)
            setHeroSeen(undefined)
        }
    }),
)

/** The good load is written a moment after it lands, once, off the page's way (IndexedDB is async); a newer one replaces the wait. */
const SAVE_DELAY_MS = 1500
let saveTimer: ReturnType<typeof setTimeout> | undefined
function keepSnapshot(page: HomePage) {
    clearTimeout(saveTimer)
    saveTimer = setTimeout(() => {
        const text = snapshotOf(page, Date.now(), heroSeen() ?? null)
        if (text) kvWrite(SNAPSHOT_KEY, text)
    }, SAVE_DELAY_MS)
}

/**
 * Home as the app fills it: Continue watching, Recently added across Home's chats, then a row
 * for each starred chat, built in the worker by the app's own rules. Rows still waiting for
 * Telegram hold their place; the first run, with nothing anywhere, points to Saved Messages.
 */
export function Home() {
    const [error, setError] = createSignal<unknown>(null)
    const [busy, setBusy] = createSignal(false)
    // When the rows on screen last came from Telegram, for "Showing what was here at ..." after a failed load.
    const [keptAt, setKeptAt] = createSignal<number | null>(null)
    // Before Telegram has answered, the last visit's rows (a Home visited this session is already in memory).
    onMount(() => {
        if (last() && heroSeen() !== undefined) return
        void kvRead<string>(SNAPSHOT_KEY)
            .then((raw) => {
                if (heroSeen() === undefined) setHeroSeen(heroOf(raw))
                if (last()) return
                const kept = pageOf(raw, { minBytes: settings().sizeMin, maxBytes: settings().sizeMax })
                if (!kept) return
                setLast(kept)
            })
            .catch(() => setHeroSeen((seen) => seen ?? null))
    })
    // Kept for the next load, once Home has settled; a "none" only with a connection.
    const [picked, setPicked] = createSignal<boolean>()
    createEffect(() => {
        const any = picked()
        const page = last()
        if (any === undefined || any === heroSeen() || !page?.settled || (!any && !online())) return
        setHeroSeen(any)
        keepSnapshot(page)
    })
    const apply = (page: HomePage) => {
        const merged = mergePendingRows(last(), page)
        if (merged.settled && merged.rows.length) keepSnapshot(merged)
        setLast(merged)
        setKeptAt(Date.now())
        setError(null)
        // Named in Settings > Home's order list, which does not ask Telegram for them.
        rememberHomeChats(merged.rows.flatMap((row) => (row.kind === 'chat' && row.chatId !== null && row.title ? [{ chatId: row.chatId, title: row.title }] : [])))
        // A video part way whose message is gone for good leaves the lists, and the page says so (HX21).
        if (merged.gone.length) void forgetGone(merged.gone)
    }

    let abort: AbortController | null = null
    onCleanup(() => abort?.abort())
    const load = async () => {
        abort?.abort()
        const mine = (abort = new AbortController())
        setBusy(true)
        try {
            const [left, seen] = await Promise.all([resumes(), progress()])
            setAnyWatched(seen.watched.length > 0)
            const view = { minBytes: filterMin(), maxBytes: settings().sizeMax, ...seen, resumes: left, starred: [...starredIds()], off: parseOrder(settings().homeOff), added: addedView(), layout: homeLayout(), days: releaseDays() }
            apply(await call('home', [view], { signal: mine.signal, onEvent: (p) => void apply(p as HomePage) }))
            // Read after the rows are up, for the next build: a Home being looked at never grows a row.
            if (!mine.signal.aborted) void learnReleases()
        } catch (e) {
            if (!mine.signal.aborted) setError(e)
        } finally {
            if (abort === mine) setBusy(false)
        }
    }
    // Refresh (WP-40): the button, a pull on a phone and coming back after 5 minutes hidden are one asked reload, quiet unless it
    // runs long or fails; the rows on screen stay (the page is not unmounted), so the scroll stays.
    const refresh = useAskedRefresh(async () => {
        await Promise.all([load(), folders.load(), mine.load()])
        if (error()) throw error()
    })
    // Asked again when the size limits, the stars, the added chats or Settings > Home change, as every list is.
    createEffect(on(() => [settings().sizeMin, settings().sizeMax, [...starredIds()].join(), watchedTick(), copiesTick(), addedMode(), [...(addedIds() ?? [])].join(), follows().through.join(), JSON.stringify(homeLayout()), settings().homeOff], load))
    // Lost on the way: asked again once the connection is back.
    onBackOnline(() => (error() || !last()?.settled) && load())
    // The Telegram worker was replaced: it knows no row is on screen and its Home call is gone. Rows on screen say so again, and Home is asked for again.
    onCleanup(
        onWorkerRestart(() => {
            rowDwell.reset()
            void load()
        }),
    )

    const folders = useFolders()
    // Each channel's newest video known from the rows on screen: what My channels is first ordered by.
    const newest = createMemo(() => {
        const out = new Map<number, number>()
        for (const row of last()?.rows ?? []) for (const { item } of row.tiles) out.set(item.chatId, Math.max(out.get(item.chatId) ?? 0, item.date))
        return out
    })
    const mine = useChannels(newest)
    const channels = createMemo(() => shownChannels(mine.channels()))
    const page = () => last()
    // One status line under the heading (WP-99): a load that failed with rows on screen keeps them and says since when (LS-25),
    // beside the asked refresh's own words, and the first read says what it is doing under the placeholders.
    const headStatus = createMemo<WorkStatus>(() => {
        const kept = keptFailure({ failed: !!error(), online: online(), rows: page()?.rows.length ?? 0, keptAt: keptAt() })
        const first: WorkStatus = !page() && busy() ? { kind: 'loading', what: t('browse.finding_videos') } : idle
        return mergeStatus(mergeStatus(kept, refresh.status()), first)
    })
    // Chats whose rows could not be read left the page: the foot says how many, with Try again (LS-26, as the apps' foot).
    const footStatus = () => {
        const p = page()
        if (!p?.settled) return idle
        return rowsFailure(p.failed ?? 0, p.rows.filter((r) => r.loaded).length, (count) => t('home.rows_failed', { count }))
    }
    // Hide watched left nothing: an account full of watched videos is no first run.
    const [anyWatched, setAnyWatched] = createSignal(false)
    const allWatched = () => settings().homeHideWatched && anyWatched()
    const [listRows, listsLoading] = useListRows()
    const laterRow = useLaterRow()
    const visible = createMemo(() => shownFolders(folders.folders()))
    const folderRows = useFolderRows(visible)
    // "Open TMPlayer here": once a start, pushed, so Back comes to Home.
    const navigate = useNavigate()
    createEffect(() => {
        if (openedOn || !visible().length) return
        openedOn = true
        // Saved as the start page while the tab is hidden or asks: Home, with no pad at launch.
        if (settings().openOn === -1) (chatsMode() === 'shown' && navigate('/chats'))
        else if (visible().some((f) => f.id === settings().openOn)) navigate(`/folder/${settings().openOn}`)
    })
    // Home's rows and the named lists' rows (HX43) in the viewer's order (Settings > Home): a list's row moves like any other.
    const rows = createMemo(() => {
        const all = [...(page()?.rows ?? []), ...listRows()]
        // The apps' places (HomeRows): My channels under Recently added, else under Continue watching, else first; Folders under it.
        const put = (row: HomeRow, ...above: HomeRow['kind'][]) => {
            const after = all.reduce((last, r, i) => (above.includes(r.kind) ? i : last), -1)
            all.splice(after + 1, 0, row)
        }
        if (page() && channels().length) put(CHANNELS_ROW, 'recent', 'continue')
        if (page() && visible().length >= FOLDERS_MIN) put(FOLDERS_ROW, 'channels', 'recent', 'continue')
        for (const row of folderRows()) put(row, 'folder', 'folders', 'channels', 'recent', 'continue')
        const later = laterRow()
        if (page() && later) put(later, 'unwatched', 'folder', 'folders', 'channels', 'recent', 'continue')
        all.unshift(CAROUSEL_ROW)
        const byKey = new Map(all.map((r) => [r.key, r]))
        // Continue watching and Recently added have switches the worker reads; a chat's row follows the starred rows' too.
        return arrangeOrder(all.map((r) => r.key), parseOrder(settings().homeOrder))
            .flatMap((k) => byKey.get(k) ?? [])
            .filter((r) => r.kind === 'recent' || r.kind === 'continue' || isRowOn(r.key))
    })
    // The carousel where it has always been is drawn above the first card; moved, it stands among the rows.
    const heroFirst = () => rows()[0]?.key === CAROUSEL
    const content = createMemo(() => rows().filter((r) => r.kind !== 'carousel'))
    // Every row off in Edit Home: Home says so and leads there, rather than standing blank. New releases alone
    // says it only once its videos are read, and Recently added kept undrawn for it is no row.
    const allOff = () => {
        const l = homeLayout()
        return !l.carousel && !l.continueWatching && !l.recentlyAdded && !l.starredRows && !l.added && (!l.releases || !!page()?.settled) && !content().some((r) => r.kind !== 'recent' || r.asRow) && (mine.read() || !isRowOn(MY_CHANNELS))
    }
    // Row keys and rows apart: the list of keys is the same while the rows' answers change under them.
    const rowKeys = createMemo(() => rows().map((r) => r.key), [] as string[], { equals: sameKeys })
    const rowByKey = createMemo(() => new Map(rows().map((r) => [r.key, r])))
    // A Home with a channel to show is no first run.
    const firstRun = () => !allOff() && page()?.settled && !page()!.rows.length && !listRows().length && !listsLoading() && !laterRow() && !content().some((r) => r.kind === 'channels')
    // The frame stands here while the carousel's code comes, so nothing under it moves when it does.
    const holdFrame = () => heroSeen() !== undefined && heroSeen() !== false
    const Carousel = () => (
        <Show
            when={form() === 'tv'}
            fallback={
                <Suspense
                    fallback={
                        <Show when={holdFrame()}>
                            <section class="hero" aria-hidden="true">
                                <div class="hero-wait" />
                            </section>
                        </Show>
                    }
                >
                    <Hero rows={page()?.rows} frame={holdFrame()} hold={heroSeen() === true && !page()?.settled && online()} onPicks={setPicked} />
                </Suspense>
            }
        >
            <TvHero rows={page()?.rows} />
        </Show>
    )
    return (
        <>
            {/* The app's Home opens on its mark and name, not on a heading (the page is still called Home). */}
            <div class="home-head">
                <h1 class="page-title home-title">
                    <img class="home-mark" src="/mark.svg" alt="" width="28" height="28" />
                    <span class="home-brand" aria-hidden="true">TMPlayer</span>
                    <span class="visually-hidden">{t('browse.tab_home')}</span>
                </h1>
                <RefreshButton busy={refresh.busy()} onRefresh={refresh.ask} />
            </div>
            <WorkStatusLine status={headStatus()} onRetry={refresh.ask} />
            <PullToRefresh onRefresh={refresh.ask} />
            <Show when={heroFirst()}>
                <Carousel />
            </Show>
            <Show when={isRowOn(HINTS)}>
                <FastCard />
            </Show>
            {/* Offline with nothing to show: the Reload card says so (R4), instead of a row of cards that cannot load. */}
            <Show when={!online() && !page()?.rows.length}>
                <div class="notice error-notice">
                    <p class="error" role="alert">{t('errors.offline')}</p>
                    <button class="link" type="button" onClick={load}>{t('common.reload')}</button>
                </div>
            </Show>
            <Show when={error() && online() && !page()?.rows.length}>
                <div class="notice error-notice">
                    <p class="error" role="alert">{errorText(error())}</p>
                    <button class="link" type="button" onClick={load}>{t('common.try_again')}</button>
                </div>
            </Show>
            {/* Not before the kept Home is read: the frame comes first, or nothing above the rows would have its room. */}
            <Show when={!page() && busy() && (form() === 'tv' || heroSeen() !== undefined)}>
                <Placeholder />
                <Placeholder />
            </Show>
            <Show when={firstRun() && allWatched()}>
                <div class="first-run">
                    <h2>{t('series.all_watched')}</h2>
                    <p>{t('settings.home_hide_watched_on')}</p>
                    <A class="primary-link" href="/settings/home">{t('home.open_settings')}</A>
                </div>
            </Show>
            <Show when={firstRun() && !allWatched()}>
                <div class="first-run">
                    <h2>{t('home.first_title')}</h2>
                    <p>{t('home.first_body')}</p>
                    <p class="muted">{t('home.first_more')}</p>
                    <Show when={page()!.selfId}>
                        <A class="primary-link" href={`/chat/${page()!.selfId}`}>{t('home.first_open_saved')}</A>
                    </Show>
                </div>
            </Show>
            <Show when={allOff()}>
                <div class="first-run">
                    <h2>{t('home.off_title')}</h2>
                    <p>{t('home.off_body')}</p>
                    <A class="primary-link" href="/settings/home">{t('home.open_settings')}</A>
                </div>
            </Show>
            {/* Keyed by the row's key: a page of answers makes new row objects, and a row drawn again would lose its cards, strip position and place in line. */}
            <For each={rowKeys()}>
                {(key) => {
                    let last: HomeRow
                    const row = () => (last = rowByKey().get(key) ?? last)
                    // Its place among the rows, the carousel not counted.
                    const index = () => content().findIndex((r) => r.key === key)
                    return (
                        <Switch>
                            <Match when={row().kind === 'carousel'}>
                                <Show when={!heroFirst()}>
                                    <Carousel />
                                </Show>
                            </Match>
                            <Match when={row().kind === 'channels'}>
                                <ChannelsRow channels={channels()} title={channelsTitle()} menu={() => openRowMenu(MY_CHANNELS, channelsTitle())} />
                            </Match>
                            <Match when={row().kind === 'folders'}>
                                <FoldersRow folders={visible()} menu={(folder) => (folder ? openFolderMenu(folder, folders.folders()) : openRowMenu(FOLDERS, t('home.row_folders')))} />
                            </Match>
                            {/* Recently added kept for the carousel alone: its row is off. */}
                            <Match when={row().kind === 'recent' && !row().asRow}>{null}</Match>
                            <Match when={row().kind === 'recent' && row().noneChosen}>
                                <section class="home-row" aria-labelledby={`row-${key}`}>
                                    <div class="row-head">
                                        <h2 class="row-title" id={`row-${key}`}>{t('home.row_recent_all')}</h2>
                                    </div>
                                    <div class="notice home-none-chosen">
                                        <p>{t('home.none_added')}</p>
                                        <A class="outline-button" href="/added-chats" data-tv-first>
                                            <Icon icon={UserAdd01Icon} size={18} />
                                            {t('picker.choose_chats')}
                                        </A>
                                    </div>
                                </section>
                            </Match>
                            <Match when={row().kind === 'folder'}>
                                <Row row={row()} index={index()} selfId={null} folders={folders.folders()} />
                            </Match>
                            <Match when={true}>
                                <Row row={row()} index={index()} selfId={page()?.selfId ?? null} />
                                {/* The one question about keeping the place on every device: right under Continue watching, only when that row is there. */}
                                <Show when={row().kind === 'continue' && isRowOn(HINTS)}>
                                    <KeepPlaceCard eligible={!!page()?.settled && !firstRun() && !allOff()} />
                                </Show>
                                {/* Sponsor card (2026-12-07): under the first row, once the page has settled; the shared clock decides. */}
                                <Show when={index() === 0}>
                                    <SponsorHomeCard eligible={!!page()?.settled && !firstRun() && !allOff()} />
                                </Show>
                            </Match>
                        </Switch>
                    )
                }}
            </For>
            {/* With no Continue watching row, the question comes only once another device is known to sync, at the foot so nothing above moves. */}
            <Show when={isRowOn(HINTS) && !content().some((r) => r.kind === 'continue')}>
                <KeepPlaceCard foot eligible={!!page()?.settled && !firstRun() && !allOff()} />
            </Show>
            {/* The way to Edit Home, at the foot as on the apps. */}
            <Show when={page()?.settled && content().length}>
                <A class="outline-button home-edit" href="/settings/home">{t('home.edit')}</A>
            </Show>
            <HomeRowMenu channels={mine.channels()} folders={folders.folders()} />
            <FolderIconDialog />
            <FolderMenu />
            <WorkStatusLine status={footStatus()} onRetry={refresh.ask} />
            {/* Safari clears a tab's storage after 7 days unused: said once to a signed in iPhone tab (WP-56). */}
            <SafariClearsCard />
        </>
    )
}

/** The places of the rows the page fills itself: the carousel, My channels and Folders. */
const pageRow = (key: string, kind: HomeRow['kind']): HomeRow => ({ key, kind, chatId: null, title: null, loaded: true, starredOnly: false, tiles: [], hasMore: false, asRow: true, noneChosen: false })
const CAROUSEL_ROW = pageRow(CAROUSEL, 'carousel')
const CHANNELS_ROW = pageRow(MY_CHANNELS, 'channels')
const FOLDERS_ROW = pageRow(FOLDERS, 'folders')

/** Settings > Home as the worker reads it (HomeView.layout). */
function homeLayout(): HomeView['layout'] {
    const s = settings()
    return { carousel: s.carousel, continueWatching: s.homeContinue, recentlyAdded: s.homeRecent, starredRows: s.homeStarred, hideWatched: s.homeHideWatched, order: s.homeOrder, added: s.homeAdded, releases: releasesOn(s.homeReleases, s.homeOrder, s.homeRecent) }
}

let openedOn = false

/** A row for each folder added to Home, its first cards as its own page reads them; a folder with none has no row. */
function useFolderRows(folders: () => ChatFolder[]) {
    const wanted = () => homeFolderIds().filter(onHome).flatMap((id) => folders().find((f) => f.id === id) ?? [])
    const [rows] = createResource(
        () => ({ list: wanted(), sizes: `${settings().sizeMin}:${settings().sizeMax}`, seen: watchedTick() }),
        async ({ list }) => {
            const view = list.length ? await folderView() : null
            // Folders whose page was read whole and holds nothing: only these are said to have no videos (Home's editor).
            const empty = new Set<number>()
            const read = await Promise.all(
                list.map(async (f): Promise<HomeRow> => {
                    const page = await call('folderPage', [f.id, view!, 'open', false]).catch(() => null)
                    if (folderIsEmpty(page)) empty.add(f.id)
                    return { ...pageRow(`folder-${f.id}`, 'folder'), folderId: f.id, title: folderRowTitle(f), tiles: page?.tiles.slice(0, ROW_CARDS) ?? [], hasMore: true }
                }),
            )
            setEmptyFolders(empty)
            return read
        },
    )
    // Heading and grey tiles keep the place until the first answer.
    return createMemo(() => wanted().flatMap((f) => {
        const row = rows.latest?.find((r) => r.folderId === f.id)
        if (!row) return [{ ...pageRow(`folder-${f.id}`, 'folder'), folderId: f.id, title: folderRowTitle(f), loaded: false }]
        return row.tiles.length ? [{ ...row, title: folderRowTitle(f) }] : []
    }))
}

/** Lines read for a list's row: its first cards are among them however its shows fold. */
const LIST_ROW_LINES = 200
/** How long a list row waits for its cards before Home goes on without it. */
const LIST_TILES_TIMEOUT_MS = 8000
const ROW_CARDS = 10

/** A row for each named list put on Home, its first cards grouped by the app's rules in the worker. */
function useListRows() {
    const wanted = () => namedLists().filter((l) => l.info.home && l.lines.length)
    const [rows] = createResource(
        () => wanted().map((l) => ({ id: l.info.id, name: l.info.name, count: l.lines.length, lines: l.lines.slice(0, LIST_ROW_LINES) })),
        (lists) =>
            Promise.all(
                lists.map(async (l): Promise<HomeRow> => {
                    // A call that never answers must not hold the first run's card back: after the timeout the row is simply empty.
                    const tiles = await Promise.race([
                        call('listTiles', [l.lines.map((x) => ({ item: x.item, show: x.show }))]).catch(() => []),
                        new Promise<never[]>((done) => setTimeout(() => done([]), LIST_TILES_TIMEOUT_MS)),
                    ])
                    return { key: `list-${l.id}`, kind: 'list', listId: l.id, chatId: null, title: l.name, loaded: true, starredOnly: false, tiles: tiles.slice(0, ROW_CARDS), hasMore: true, asRow: true, noneChosen: false }
                }),
            ),
    )
    // Still loading: a Home whose only rows are lists is not empty yet (HX113), so the first run's card waits,
    // but only for the first answer: a refetch (a list edited) keeps the rows it has, and the card never blinks.
    const rowsOf = () => (rows.latest ?? []).filter((r) => r.tiles.length)
    return [rowsOf, () => rows.latest === undefined && !rows.error] as const
}

/** The Watch later row, built from what this browser keeps, newest saved first; read only while it is on. */
function useLaterRow() {
    const [row] = createResource(
        () => isRowOn(WATCH_LATER) && [...laterIds()].join(),
        async (): Promise<HomeRow | null> => {
            const lines = (await laterList()).slice(0, LIST_ROW_LINES)
            const tiles = await call('listTiles', [lines.map((l) => ({ item: l.item, show: l.show }))]).catch(() => [])
            return tiles.length
                ? { key: WATCH_LATER, kind: 'later', chatId: null, title: null, loaded: true, starredOnly: false, tiles: tiles.slice(0, ROW_CARDS), hasMore: true, asRow: true, noneChosen: false }
                : null
        },
    )
    // Switched off, the row read before is not drawn: a row is drawn only while it is on (Home's own filter).
    return () => row.latest || null
}

function rowTitle(row: HomeRow, selfId: number | null): string {
    if (row.kind === 'continue') return t('home.row_continue')
    if (row.kind === 'unwatched') return t('home.row_unwatched')
    if (row.kind === 'releases') return t('home.row_new_releases')
    if (row.kind === 'later') return t('home.row_watch_later')
    if (row.kind === 'list' || row.kind === 'folder') return row.title ?? ''
    if (row.kind === 'recent') return row.starredOnly ? t('home.row_recent') : t('home.row_recent_all')
    return row.chatId === selfId ? t('chats.saved_messages') : (row.title ?? '')
}

/** Where a row's See all goes: a starred chat's own page, or Recently added's; null for a row without one. */
function seeAllOf(row: HomeRow): string | null {
    // Always for a list: its page is where it is renamed, taken off Home or deleted.
    if (row.kind === 'list' && row.listId) return `/lists/${row.listId}`
    if (!row.hasMore) return null
    if (row.kind === 'folder') return `/folder/${row.folderId}`
    if (row.kind === 'chat' && row.chatId != null) return `/chat/${row.chatId}`
    if (row.kind === 'recent') return '/recent'
    if (row.kind === 'releases') return '/recent?new=1'
    if (row.kind === 'later') return '/history/later'
    return null
}

/** A row's cards, the same objects for a tile that did not change, so a page of answers does not draw every card again. */
function useRowCards(row: () => HomeRow): () => CardData[] {
    const make = stableCards((tile: Tile) => (row().kind === 'continue' ? videoCard(tile.item) : tileCard(tile, row().kind !== 'chat')))
    return createMemo(() => make(row().tiles))
}

/** A row has to stay on screen this long before it asks for anything (the apps' ROW_DWELL_MS, HX54). */
const ROW_DWELL_MS = 250
/** Rows from the top that ask at once, as the worker reads its first rows without waiting (HomeViewModel.EAGER_CHATS). */
const EAGER_ROWS = 8

/** What the worker is told about a chat row: stayed on screen, or gone for good (a read not begun is then dropped). */
function tellWorker(key: string, on: boolean) {
    if (!key.startsWith('chat:')) return
    const id = Number(key.slice(5))
    if (Number.isSafeInteger(id)) api.homeRow(id, on).catch(() => {})
}

/**
 * Keyed by row, not by the component: Home draws its rows again as each page of answers lands, and a
 * row drawn anew a moment after it was drawn is the same row (ui/dwell.ts).
 */
const rowDwell = createDwell({ ms: ROW_DWELL_MS, grace: 600, confirm: (k) => tellWorker(k, true), release: (k) => tellWorker(k, false) })

/** One row: its heading (a starred chat's opens the chat), and its cards in a strip that scrolls sideways. */
function Row(props: { row: HomeRow; index: number; selfId: number | null; folders?: ChatFolder[] }) {
    const folder = () => props.folders?.find((f) => f.id === props.row.folderId)
    const mark = () => folder() && marksOf(props.folders!).get(folder()!.id)
    let section!: HTMLElement
    // A row asks for its content only after it has stayed on screen (HX54). Its cards ask for their
    // pictures once it has; the first rows, and the rows that are not a chat's, need no such wait.
    const dwellKey = props.row.kind === 'chat' && props.row.chatId != null ? `chat:${props.row.chatId}` : props.row.key
    const [stayed, setStayed] = createSignal(rowDwell.confirmed(dwellKey))
    const asks = () => stayed() || props.row.kind !== 'chat' || props.index < EAGER_ROWS
    const enter = () => rowDwell.enter(dwellKey, () => setStayed(true))
    const leave = () => {
        rowDwell.leave(dwellKey)
        setStayed(false)
    }
    const noObserver = typeof IntersectionObserver === 'undefined'
    /** What the observer said last: on screen or not. */
    let seen = false
    // Focus passing on before a frame was drawn (a remote held down on a slow TV stick: several rows a frame) leaves a row the
    // observer never saw on screen, so it never says it left: the row is left here, else it was read 250 ms later all the same.
    const focusLeft = (e: FocusEvent) => {
        if (noObserver || seen || section.contains(e.relatedTarget as Node | null)) return
        leave()
    }
    onMount(() => {
        if (noObserver) {
            // An old engine without an observer: the row asks when it is focused or pointed at (the TV's remote, a mouse), the first ones at once.
            if (props.index < 2) enter()
            return
        }
        const io = new IntersectionObserver((entries) => {
            const last = entries[entries.length - 1]
            if (!last) return
            seen = last.isIntersecting
            seen ? enter() : leave()
        })
        io.observe(section)
        onCleanup(() => io.disconnect())
    })
    onCleanup(() => rowDwell.leave(dwellKey))
    const arrows = useStripArrows()
    const progressOf = useProgress()
    const leftOf = useLeft()
    const cards = useRowCards(() => props.row)
    const cardKeys = createMemo(() => cards().map((c) => c.key), [] as string[], { equals: sameKeys })
    const cardByKey = createMemo(() => new Map(cards().map((c) => [c.key, c])))
    useWarmDataCentres(() => cards().map((c) => c.item))
    useObservedCovers(() => cards().map((c) => c.item))
    createEffect(on(cards, () => queueMicrotask(arrows.edges)))
    const id = `row-${props.row.key}`
    const seeAll = () => seeAllOf(props.row)
    // Said once, to a viewer who got the row without asking: what it is, and the way to put Home back.
    const note = props.row.kind === 'releases' && !settings().homeReleases && !settings().homeOrder && !settings().releasesNoted
    if (note) setSetting('releasesNoted', true)
    // Recently added's page says "in starred chats" as the row does, from its first frame.
    const seeAllState = () => (props.row.kind === 'recent' ? { starredOnly: props.row.starredOnly } : undefined)
    return (
        // Focus counts as on screen: the TV's remote moves it row to row, and a browser without an observer asks on it.
        <section class="home-row" aria-labelledby={id} data-row={props.row.key} data-row-title={rowTitle(props.row, props.selfId)} ref={section} onFocusIn={enter} onFocusOut={focusLeft} onPointerEnter={() => noObserver && enter()}>
            <div class="row-head" {...holdMenu((head) => openRowMenu(props.row.key, rowTitle(props.row, props.selfId), head))}>
                <Show when={mark()}>{(m) => <FolderArt mark={m()} class="folder-chip-mark" size={16} />}</Show>
                <h2 class="row-title" id={id}>
                    <Show when={props.row.kind === 'chat' && props.row.chatId != null} fallback={rowTitle(props.row, props.selfId)}>
                        <A class="row-link" href={`/chat/${props.row.chatId}`} state={{ chat: { title: rowTitle(props.row, props.selfId), photo: null, self: props.row.chatId === props.selfId } }}>{rowTitle(props.row, props.selfId)}</A>
                    </Show>
                </h2>
                <arrows.Arrows when={props.row.loaded} />
                {/* On a TV See all is the strip's last card instead (SeeAllCard), where Right past the last video lands. */}
                <Show when={form() !== 'tv' && seeAll()}>
                    <A class="link see-all" href={seeAll()!} state={seeAllState()}>{t('home.see_all')}</A>
                </Show>
            </div>
            <Show when={note && !settings().homeReleases}>
                <p class="row-note muted small">
                    {t('home.row_new_releases_note')}
                    <button class="link" type="button" onClick={() => setSetting('homeReleases', 'off')}>{t('common.hide')}</button>
                </p>
            </Show>
            <AskGate.Provider value={asks}>
                <Show when={props.row.loaded} fallback={<Strip continues={props.row.kind === 'continue' && form() !== 'tv'} />}>
                    <ul class="strip" data-strip={props.row.key} classList={{ continues: props.row.kind === 'continue' && form() !== 'tv' }} ref={arrows.ref} onScroll={arrows.edges}>
                        <For each={cardKeys()}>
                            {(key) => {
                                let kept: CardData
                                const card = () => (kept = cardByKey().get(key) ?? kept)
                                return (
                                    <li>
                                        {/* Continue watching: a landscape card with how long is left, which plays at once. */}
                                        <Show when={props.row.kind === 'continue' && form() !== 'tv'} fallback={<Card card={card()} progress={progressOf(card().item)} direct={props.row.kind === 'continue'} />}>
                                            <ContinueCard item={card().item} left={leftOf(card().item)} />
                                        </Show>
                                    </li>
                                )
                            }}
                        </For>
                        <Show when={form() === 'tv' && seeAll()}>
                            <li>
                                <SeeAllCard href={seeAll()!} state={seeAllState()} />
                            </li>
                        </Show>
                    </ul>
                </Show>
            </AskGate.Provider>
        </section>
    )
}

/**
 * A TV row's last card (the app's SeeAllTile): art the size of the row's posters, focused as they
 * are, a chevron over "See all" in the accent on the surface tinted with it. No line under it.
 */
function SeeAllCard(props: { href: string; state?: { starredOnly: boolean } }) {
    return (
        <A class="card see-all-card" href={props.href} state={props.state}>
            <div class="card-art see-all-art">
                <Icon icon={ArrowRight01Icon} size={32} />
                <span class="see-all-label">{t('home.see_all')}</span>
            </div>
        </A>
    )
}

/** A row still waiting for Telegram, the height of a filled one, so nothing below moves when it fills. */
function Strip(props: { continues?: boolean }) {
    return (
        <ul class="strip waiting" classList={{ continues: props.continues }} aria-hidden="true">
            <Index each={Array(8)}>
                {() => (
                    <li>
                        <div class={props.continues ? 'continue-art' : 'card-art'} />
                        <Show
                            when={props.continues}
                            fallback={
                                <div class="card-words">
                                    <div class="card-name">&nbsp;</div>
                                    <div class="card-facts">&nbsp;</div>
                                </div>
                            }
                        >
                            <div class="continue-name">&nbsp;</div>
                            <div class="card-facts">&nbsp;</div>
                        </Show>
                    </li>
                )}
            </Index>
        </ul>
    )
}

function Placeholder() {
    return (
        <section class="home-row" aria-hidden="true">
            <div class="row-head">
                <h2 class="row-title">&nbsp;</h2>
            </div>
            <Strip />
        </section>
    )
}
