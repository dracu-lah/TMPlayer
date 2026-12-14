// Search at the desktop layout, as the desktop app's search palette has it (desktop/.../SearchPalette.kt): a card
// with the field, the filter chips once there is an answer to filter, and one list the arrow keys walk, in sections
// (recent searches and recent chats on an empty box; chats, videos, ways on and Go to under words). The field keeps the
// keyboard: Up, Down, PageUp and PageDown move the highlight, Enter opens it, Ctrl or Cmd+Enter plays a video, Esc
// empties the box and leaves on an empty one. The data (the answer, its status, the topics) is Search.tsx's own and
// comes in as props; this file draws it. See ui/searchPalette.ts for the rows' rules.
import { createEffect, createMemo, createResource, createSignal, For, on, onMount, Show, type Accessor, type JSX } from 'solid-js'
import { useNavigate } from '@solidjs/router'
import { Cancel01Icon, Clock01Icon, Download04Icon, Home03Icon, Message01Icon, Search01Icon, Settings01Icon, StarIcon, ArrowDown01Icon } from '@hugeicons/core-free-icons'
import { api, call } from '../tg/rpc'
import { t } from '../i18n'
import { addedShows, settings, starredIds } from '../store'
import { Icon, type IconData } from '../ui/Icon'
import { isMac } from '../ui/shellKeys'
import { askOf } from './posters'
import { CardArt, detailPath, tileCard, watchPath } from './VideoList'
import { ChatPicture } from './ChatPicture'
import { chatName } from './Chats'
import { buildSections, DEFAULT_FILTERS, filterTiles, filtersAreDefault, flatten, keepKey, KIND_FILTERS, kindKey, moveKey, PAGE, PLACE_IDS, PLACE_PATH, placeMatches, readFilters, topMatchTile, VIDEOS_FIRST, type ActionId, type Filters, type KindFilter, type PlaceId, type Row, type SectionId } from '../ui/searchPalette'
import type { ChatItem, ChatsEvent, Tile } from '../tg/types'

const FILTERS_KEY = 'tmplayer-search-filters'
const [filters, setFiltersNow] = createSignal<Filters>(DEFAULT_FILTERS)
let filtersRead = false
/** This device's filters, put back the first time the palette opens and kept as they change (the desktop keeps them in its settings). */
function useFilters() {
    if (!filtersRead) {
        filtersRead = true
        try {
            setFiltersNow(readFilters(localStorage.getItem(FILTERS_KEY)))
        } catch {
            // Storage blocked: the defaults, kept for the page's life only.
        }
    }
    return [
        filters,
        (next: Filters) => {
            setFiltersNow(next)
            try {
                localStorage.setItem(FILTERS_KEY, JSON.stringify(next))
            } catch {
                // Not kept.
            }
        },
    ] as const
}

const PLACE_ICON: Record<PlaceId, IconData> = { home: Home03Icon, history: Clock01Icon, favourites: StarIcon, chats: Message01Icon, downloads: Download04Icon, settings: Settings01Icon }
const placeLabel = (p: PlaceId) =>
    p === 'home' ? t('browse.tab_home') : p === 'history' ? t('browse.tab_history') : p === 'favourites' ? t('browse.tab_favourites') : p === 'chats' ? t('nav.chats') : p === 'downloads' ? t('nav.downloads') : t('nav.settings')
const KIND_LABEL: Record<KindFilter, () => string> = {
    all: () => t('browse.filter_all'),
    shows: () => t('grid.filter_shows'),
    films: () => t('search.films_heading'),
    videos: () => t('search.videos_heading'),
    chats: () => t('search.chats_heading'),
}
const ACTION_LABEL: Record<ActionId, () => string> = { 'other-chats': () => t('search.other_chats'), 'add-chats': () => t('picker.add_more'), 'clear-filters': () => t('search.clear_filters') }

export interface PaletteProps {
    /** What is in the box, and the words the answer is for (settled, in the address). */
    text: Accessor<string>
    words: Accessor<string | undefined>
    onType: (v: string) => void
    /** Enter with the words typed: settle them at once. */
    onSubmit: () => void
    onClear: () => void
    onLeave: () => void
    field: (el: HTMLInputElement) => void
    recents: Accessor<string[]>
    rerun: (q: string) => void
    forget: (q: string) => void
    /** A search worth keeping was opened from: remember its words. */
    remember: (q: string) => void
    /** The answer's cards and what the page can still offer. */
    tiles: Accessor<Tile[]>
    loading: Accessor<boolean>
    offerOthers: Accessor<boolean>
    allChatsSearched: Accessor<boolean>
    searchOthers: () => void
    /** The parts Search.tsx draws itself: the error, the progress bar, the live status (count, wait, empty answer) and the topics. */
    error: JSX.Element
    progress: JSX.Element
    status: JSX.Element
    topics: JSX.Element
}

export function SearchPalette(props: PaletteProps) {
    const navigate = useNavigate()
    const [filter, setFilters] = useFilters()

    // The viewer's chats, by their own names: the list the Chats page reads, and the worker's ranking of it for the words.
    const [partial, setPartial] = createSignal<ChatItem[]>([])
    const [chats] = createResource(() => call('chats', [false], { onEvent: (e) => void setPartial((e as ChatsEvent).chats) }))
    const list = () => (chats.error ? partial() : (chats() ?? partial())).filter((c) => addedShows(c.id))
    const [ranked] = createResource(
        () => (props.words()?.trim() && chats() ? props.words()!.trim() : false),
        (q) => api.rankChats(q),
    )
    const matchingChats = createMemo(() => {
        const words = props.words()?.trim()
        const ids = ranked.latest
        if (!words || !ids) return []
        const byId = new Map(list().map((c) => [c.id, c]))
        return ids.map((id) => byId.get(id)).filter((c): c is ChatItem => !!c)
    })
    const recentChats = createMemo(() => {
        const star = starredIds()
        const all = list().filter((c) => !c.archived)
        return [...all.filter((c) => star.has(c.id)), ...all.filter((c) => !star.has(c.id))]
    })

    const [showAllChats, setShowAllChats] = createSignal(false)
    const [videosShown, setVideosShown] = createSignal(VIDEOS_FIRST)
    createEffect(on(() => props.words(), () => (setShowAllChats(false), setVideosShown(VIDEOS_FIRST)), { defer: true }))

    const typed = () => props.text().trim()
    const tiles = createMemo(() => filterTiles(props.tiles(), filter()))
    const topTile = createMemo(() => (filter().kind === 'chats' ? null : topMatchTile(tiles(), typed())))
    const otherKindsHaveResults = createMemo(() => filter().kind !== 'all' && tiles().length === 0 && (props.tiles().length > 0 || (filter().kind !== 'chats' && matchingChats().length > 0)))
    const actions = createMemo<ActionId[]>(() => {
        if (!typed()) return []
        const out: ActionId[] = []
        if (!filtersAreDefault(filter()) && props.tiles().length && !tiles().length) out.push('clear-filters')
        if (props.offerOthers() && tiles().length) out.push('other-chats')
        if (!props.allChatsSearched() && tiles().length && !props.loading()) out.push('add-chats')
        return out
    })
    const places = createMemo<PlaceId[]>(() => (typed() ? PLACE_IDS.filter((p) => placeMatches(placeLabel(p), typed())) : [...PLACE_IDS]))
    const sections = createMemo(() =>
        buildSections({
            text: props.text(),
            recents: settings().rememberSearches ? props.recents() : [],
            recentChats: recentChats(),
            matchingChats: matchingChats(),
            showAllChats: showAllChats(),
            tiles: tiles(),
            videosShown: videosShown(),
            actions: actions(),
            places: places(),
        }),
    )
    const rows = createMemo(() => flatten(sections()))
    const keys = createMemo(() => rows().map((r) => r.key))

    // The highlighted line, by its key: it stays on its line as the list changes and goes to the first once its line has gone.
    // Until the viewer moves it (an arrow key, the pointer) the highlight follows the first line, which is what the late chat list or the answer's first card would otherwise pass over.
    const [selected, setSelected] = createSignal<string | null>(null)
    let moved = false
    const select = (key: string | null) => {
        moved = true
        setSelected(key)
    }
    createEffect(() => setSelected((prev) => (moved ? keepKey(keys(), prev) : (keys()[0] ?? null))))
    createEffect(on(props.text, () => (moved = false), { defer: true }))
    const rowById = (key: string | null) => rows().find((r) => r.key === key)
    createEffect(
        on(selected, (key) => {
            if (!key) return
            document.getElementById(rowId(key))?.scrollIntoView({ block: 'nearest' })
            // The end of the drawn videos is near: draw more.
            const at = keys().indexOf(key)
            if (at >= keys().length - 3 && videosShown() < tiles().length) setVideosShown(videosShown() + VIDEOS_FIRST)
        }),
    )

    const pick = (row: Row, play = false) => {
        switch (row.kind) {
            case 'recent':
                props.rerun(row.query)
                return
            case 'chat':
                props.remember(typed())
                navigate(`/chat/${row.chat.id}`)
                return
            case 'more-chats':
                setShowAllChats(true)
                return
            case 'video':
                props.remember(typed())
                navigate(play ? watchPath(row.tile.item) : detailPath(row.tile.item), { state: { video: row.tile.item } })
                return
            case 'action':
                if (row.action === 'clear-filters') setFilters(DEFAULT_FILTERS)
                else if (row.action === 'other-chats') props.searchOthers()
                else navigate('/added-chats')
                return
            case 'goto':
                navigate(PLACE_PATH[row.place])
        }
    }

    const onKey = (e: KeyboardEvent) => {
        if (e.isComposing) return
        const command = isMac() ? e.metaKey : e.ctrlKey
        const move = (by: number) => {
            e.preventDefault()
            select(moveKey(keys(), selected(), by))
        }
        switch (e.key) {
            case 'ArrowDown':
                return move(1)
            case 'ArrowUp':
                return move(-1)
            case 'PageDown':
                return move(PAGE)
            case 'PageUp':
                return move(-PAGE)
            case 'Escape':
                e.preventDefault()
                if (props.text()) props.onClear()
                else props.onLeave()
                return
            case 'Enter': {
                e.preventDefault()
                const row = rowById(selected())
                if (row) pick(row, command)
                else props.onSubmit()
                return
            }
            case 'Delete': {
                // A recent search's remove button is a mouse thing on the desktop; here Delete takes the highlighted one off, from the keyboard.
                const row = rowById(selected())
                if (props.text() || row?.kind !== 'recent') return
                e.preventDefault()
                const at = keys().indexOf(row.key)
                props.forget(row.query)
                select(keys()[at + 1] ?? keys()[at - 1] ?? null)
            }
        }
    }

    let fieldEl: HTMLInputElement | undefined
    /** A chip pressed with the pointer hands the keyboard back to the field (the arrows keep walking the list); pressed with Space or Enter it stays, so the next chip is one Tab away. */
    const chip = (change: () => void) => (e: MouseEvent) => {
        change()
        if (e.detail > 0) fieldEl?.focus()
    }
    // The keyboard is in the field as the card opens (a client side navigation does not honour autofocus), the last words selected so typing replaces them.
    onMount(() => {
        fieldEl?.focus()
        fieldEl?.select()
    })
    const chipsShown = () => !!typed() && (props.tiles().length > 0 || !filtersAreDefault(filter()))
    const heading = (id: SectionId) =>
        id === 'recents' ? t('browse.recent_searches') : id === 'chats' ? t('search.chats_heading') : id === 'videos' ? (tiles().length ? t('search.group_videos', { count: tiles().length }) : t('search.videos_heading')) : id === 'goto' ? t('search.go_to') : ''
    const spoken = (row: Row | undefined) => {
        if (!row) return ''
        switch (row.kind) {
            case 'recent':
                return row.query
            case 'chat':
                return `${chatName(row.chat)}, ${t(kindKey(row.chat.kind))}`
            case 'more-chats':
                return t('search.show_all_chats', { count: row.count })
            case 'video':
                return `${row.tile.title}, ${tileCard(row.tile, true).facts}`
            case 'action':
                return ACTION_LABEL[row.action]()
            case 'goto':
                return placeLabel(row.place)
        }
    }
    const [bodyEl, setBodyEl] = createSignal<HTMLDivElement>()
    const onScroll = () => {
        const el = bodyEl()
        if (el && videosShown() < tiles().length && el.scrollTop + el.clientHeight >= el.scrollHeight - 240) setVideosShown(videosShown() + VIDEOS_FIRST)
    }

    return (
        <>
            <h1 class="visually-hidden">{t('common.search')}</h1>
            <div class="palette">
                <label class="search-field">
                    <Icon icon={Search01Icon} size={22} />
                    <input
                        ref={(el) => ((fieldEl = el), props.field(el))}
                        type="search"
                        aria-controls="palette-body"
                        placeholder={t('search.field_hint')}
                        aria-label={t('search.field_hint')}
                        value={props.text()}
                        onInput={(e) => props.onType(e.currentTarget.value)}
                        onKeyDown={onKey}
                        autofocus
                    />
                    <Show when={props.text()}>
                        <button class="search-clear" type="button" aria-label={t('browse.clear_search')} title={t('browse.clear_search')} onClick={props.onClear}>
                            <span class="search-clear-disc"><Icon icon={Cancel01Icon} size={14} /></span>
                        </button>
                    </Show>
                </label>
                <Show when={chipsShown()}>
                    <div class="palette-chips" role="group" aria-label={t('search.filters')}>
                        <Show when={!filtersAreDefault(filter())}>
                            <button class="history-tab" type="button" onClick={chip(() => setFilters(DEFAULT_FILTERS))}>
                                <Icon icon={Cancel01Icon} size={14} />
                                {t('search.clear_filters')}
                            </button>
                        </Show>
                        <For each={KIND_FILTERS}>
                            {(k) => (
                                <button class="history-tab" type="button" aria-pressed={filter().kind === k} onClick={chip(() => setFilters({ ...filter(), kind: k }))}>
                                    {KIND_LABEL[k]()}
                                </button>
                            )}
                        </For>
                        <button class="history-tab" type="button" aria-pressed={filter().hideSmall} onClick={chip(() => setFilters({ ...filter(), hideSmall: !filter().hideSmall }))}>
                            {t('search.filter_hide_small')}
                        </button>
                    </div>
                </Show>
                <div class="palette-body" id="palette-body" ref={setBodyEl} onScroll={onScroll}>
                    {props.error}
                    {props.progress}
                    {props.status}
                    <Show when={topTile()}>
                        {(top) => {
                            const card = () => tileCard(top(), true)
                            return (
                                <section class="search-top-card" aria-label={t('search.sort_best')}>
                                    <button type="button" class="search-top-main" onClick={() => { props.remember(typed()); navigate(detailPath(top().item), { state: { video: top().item } }) }}>
                                        <span class="search-top-art">
                                            <CardArt own={top().item} storyboard={top().item.storyboard} thumb={top().item.thumb} cover={top().item.cover} title={top().title} poster={askOf(top().item)} badge={null} bare />
                                        </span>
                                        <span class="search-top-meta">
                                            <span class="search-top-kind">{top().kind === 'show' ? t('grid.filter_shows') : t('search.videos_heading')}</span>
                                            <span class="search-top-title">{card().title}</span>
                                            <Show when={card().facts}><span class="search-top-facts">{card().facts}</span></Show>
                                        </span>
                                    </button>
                                    <button type="button" class="primary search-top-play" onClick={() => { props.remember(typed()); navigate(watchPath(top().item), { state: { video: top().item } }) }}>
                                        {t('common.play')}
                                    </button>
                                </section>
                            )
                        }}
                    </Show>
                    <Show when={otherKindsHaveResults()}>
                        <div class="search-other-kinds">
                            <span class="muted">{t('search.other_kinds')}</span>
                            <button type="button" class="outline-button" onClick={chip(() => setFilters({ ...filter(), kind: 'all' }))}>{t('search.show_all_kinds')}</button>
                        </div>
                    </Show>
                    {props.topics}
                    <For each={sections()}>
                        {(section) => (
                            <section class="palette-section" aria-labelledby={heading(section.id) ? `palette-h-${section.id}` : undefined}>
                                <Show when={heading(section.id)}>
                                    <h2 class="palette-head" id={`palette-h-${section.id}`}>{heading(section.id)}</h2>
                                </Show>
                                <ul class="palette-rows">
                                    <For each={section.rows}>{(row) => <PaletteLine row={row} on={selected() === row.key} onHover={() => selected() !== row.key && select(row.key)} onPick={() => pick(row)} onForget={props.forget} />}</For>
                                </ul>
                            </section>
                        )}
                    </For>
                </div>
                <p class="visually-hidden" role="status" aria-live="polite">{spoken(rowById(selected()))}</p>
                <p class="palette-hint">{t('search.palette_hint', { mod: t(isMac() ? 'keys.cmd' : 'keys.ctrl') })}</p>
            </div>
        </>
    )
}

const rowId = (key: string) => `palette-row-${key.replace(/[^a-zA-Z0-9_-]/g, '_')}`

function PaletteLine(props: { row: Row; on: boolean; onHover: () => void; onPick: () => void; onForget: (q: string) => void }) {
    const row = () => props.row
    const body = (): JSX.Element => {
        const r = row()
        switch (r.kind) {
            case 'recent':
                return (
                    <>
                        <Icon icon={Clock01Icon} size={20} />
                        <span class="palette-label">{r.query}</span>
                    </>
                )
            case 'chat':
                return (
                    <>
                        <ChatPicture photo={r.chat.photo} name={chatName(r.chat)} self={r.chat.self} class="palette-avatar" />
                        <span class="palette-text">
                            <span class="palette-label">{chatName(r.chat)}</span>
                            <span class="palette-sub">{t(kindKey(r.chat.kind))}</span>
                        </span>
                    </>
                )
            case 'more-chats':
                return (
                    <>
                        <Icon icon={ArrowDown01Icon} size={20} />
                        <span class="palette-label">{t('search.show_all_chats', { count: r.count })}</span>
                    </>
                )
            case 'video': {
                const card = tileCard(r.tile, true)
                return (
                    <>
                        <span class="palette-art">
                            <CardArt own={r.tile.item} storyboard={r.tile.item.storyboard} thumb={r.tile.item.thumb} cover={r.tile.item.cover} title={r.tile.title} poster={askOf(r.tile.item)} badge={null} bare />
                        </span>
                        <span class="palette-text">
                            <span class="palette-label palette-title">{card.title}</span>
                            <span class="palette-sub">{card.facts}</span>
                        </span>
                    </>
                )
            }
            case 'action':
                return (
                    <>
                        <Icon icon={Search01Icon} size={20} />
                        <span class="palette-label">{ACTION_LABEL[r.action]()}</span>
                    </>
                )
            case 'goto':
                return (
                    <>
                        <Icon icon={PLACE_ICON[r.place]} size={20} />
                        <span class="palette-label">{placeLabel(r.place)}</span>
                    </>
                )
        }
    }
    return (
        <li class="palette-item" classList={{ on: props.on }} id={rowId(row().key)} onMouseMove={props.onHover}>
            {/* The field keeps the keyboard (arrows pick, Enter opens): a line is no Tab stop. */}
            <button type="button" class="palette-row" tabindex="-1" aria-current={props.on ? 'true' : undefined} onClick={props.onPick}>
                {body()}
            </button>
            <Show when={row().kind === 'recent'}>
                {(() => {
                    const q = (row() as Extract<Row, { kind: 'recent' }>).query
                    return (
                        <button type="button" class="palette-remove" aria-label={t('search.remove_recent', { query: q })} title={t('search.remove_recent', { query: q })} onClick={() => props.onForget(q)}>
                            <Icon icon={Cancel01Icon} size={14} />
                        </button>
                    )
                })()}
            </Show>
        </li>
    )
}
