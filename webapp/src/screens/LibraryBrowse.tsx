// "Your videos" on Search before anything is typed (discovery-2026-12-22): chips over the videos this
// session has listed across chats, and "Pick one for me". The chips live in the address, so Back from
// a video returns to the same list, and Back from a narrowed list takes the chips off.
import { createMemo, createResource, createSignal, For, onMount, Show } from 'solid-js'
import { useLocation, useNavigate, useSearchParams } from '@solidjs/router'
import { t } from '../i18n'
import { api, call } from '../tg/rpc'
import { addedIds, addedMode, addedView, progress } from '../store'
import { chipParams, chipsOf, LIBRARY_MIN_KNOWN, narrowed, NO_CHIPS, ofKind, type ChipParams, type Chips } from '../ui/libraryBrowse'
import { languageName, LENGTH_WORDS } from '../ui/videoFilter'
import { tally } from '../ui/searchTally'
import { closeModal, openModal } from '../ui/confirmCore'
import { askOf } from './posters'
import { playRandomOf } from './randomPlay'
import { CardArt, detailPath, stableCards, tileCard, VideoList, type CardData } from './VideoList'
import type { Tile, VideoItem } from '../tg/types'

/** Cards drawn for one set of chips; the count above them says how many videos there are. */
const CARDS = 60

const idOf = (v: VideoItem) => `${v.chatId}:${v.messageId}`

/** What Pick one for me has shown since the page was loaded: nothing comes back until all have. */
const shown = new Set<string>()
let lastPick: string | null = null

export function LibraryBrowse() {
    const [params, setParams] = useSearchParams<ChipParams & { q?: string }>()
    const location = useLocation<{ chips?: boolean } | null>()
    const navigate = useNavigate()
    const chips = createMemo(() => chipsOf(params))
    const on = () => narrowed(chips())
    const lineOf = async (c: Chips) => {
        const line = c.length === 'any' ? '' : await api.facetsWith('', 'length', c.length)
        return c.language ? api.facetsWith(line, 'language', c.language) : line
    }
    const ask = async (c: Chips, unwatched: boolean) => {
        const view = { minBytes: 0, maxBytes: Number.MAX_SAFE_INTEGER, added: addedView(), ...(await progress()) }
        const found = await call('browse', [view, unwatched, await lineOf(c)])
        return { ...found, tiles: ofKind(found.tiles, c.kind) }
    }
    const [found] = createResource(
        () => [JSON.stringify(chips()), addedMode(), [...(addedIds() ?? [])].join()] as const,
        () => ask(chips(), chips().unwatched),
    )
    const offered = () => !found.error && ((found.latest?.known ?? 0) >= LIBRARY_MIN_KNOWN || on())
    const toCards = stableCards<Tile, CardData>((tile) => tileCard(tile, true))
    const cards = createMemo(() => (on() ? toCards((found.latest?.tiles ?? []).slice(0, CARDS)) : []))

    // The first chip adds a history entry, the next ones change it: Back takes the chips off.
    const set = (next: Chips) => {
        const pushed = !!location.state?.chips
        if (!narrowed(next) && pushed) navigate(-1)
        else setParams(chipParams(next), { replace: on(), state: { chips: narrowed(next) && (pushed || !on()) }, scroll: false })
    }
    const toggle = <K extends keyof Chips>(key: K, value: Chips[K]) => set({ ...chips(), [key]: chips()[key] === value ? NO_CHIPS[key] : value })

    const [pick, setPick] = createSignal<{ tile: Tile | null } | null>(null)
    let watchedToo = false
    let picking = false
    const pickOne = async (includeWatched: boolean) => {
        if (picking) return
        picking = true
        watchedToo = includeWatched
        try {
            const c = chips()
            // 18+ is never picked. A show stands at its first unwatched episode.
            const pool = (await ask(c, !includeWatched || c.unwatched)).tiles.filter((tile) => !tile.item.sensitive)
            const ids = pool.map((tile) => idOf(tile.item))
            if (ids.every((id) => shown.has(id))) ids.forEach((id) => shown.delete(id))
            const id = ids.length ? await api.randomPick(ids, [...shown], lastPick) : null
            if (id) {
                shown.add(id)
                lastPick = id
            }
            setPick({ tile: pool.find((tile) => idOf(tile.item) === id) ?? null })
        } finally {
            picking = false
        }
    }
    const close = () => {
        setPick(null)
        watchedToo = false
    }

    const Chip = (props: { label: string; on: boolean; onPress: () => void }) => (
        <button class="history-tab" type="button" aria-pressed={props.on} onClick={props.onPress}>
            {props.label}
        </button>
    )
    return (
        <Show when={offered()}>
            <section class="library-browse" aria-labelledby="library-browse-title">
                <div class="search-recents-head">
                    <h2 id="library-browse-title">{t('library.heading')}</h2>
                    <button class="outline-button" type="button" onClick={() => void pickOne(false)}>{t('library.pick')}</button>
                </div>
                <div class="palette-chips search-kind-tabs" role="group" aria-label={t('search.filters')}>
                    <Chip label={t('library.everything')} on={!on()} onPress={() => set(NO_CHIPS)} />
                    <Chip label={t('grid.filter_shows')} on={chips().kind === 'shows'} onPress={() => toggle('kind', 'shows')} />
                    <Chip label={t('grid.filter_singles')} on={chips().kind === 'singles'} onPress={() => toggle('kind', 'singles')} />
                    <Chip label={t('grid.filter_unwatched')} on={chips().unwatched} onPress={() => toggle('unwatched', true)} />
                    <Chip label={t(LENGTH_WORDS.short)} on={chips().length === 'short'} onPress={() => toggle('length', 'short')} />
                    <Chip label={t(LENGTH_WORDS.long)} on={chips().length === 'long'} onPress={() => toggle('length', 'long')} />
                    <For each={[...new Set([...(found.latest?.languages ?? []), ...(chips().language ? [chips().language] : [])])]}>
                        {(code) => <Chip label={languageName(code) || code} on={chips().language === code} onPress={() => toggle('language', code)} />}
                    </For>
                </div>
                <p class="muted small">{t('library.session_note')}</p>
                <Show when={on() && found.latest}>
                    <p class="muted search-count" role="status">{t('library.count', { count: tally(found.latest!.tiles).videos })}</p>
                    <Show when={!found.latest!.tiles.length}>
                        <p class="muted">{t('library.none')}</p>
                        <button class="outline-button" type="button" onClick={() => set(NO_CHIPS)}>{t('grid.filter_clear')}</button>
                    </Show>
                </Show>
                <VideoList cards={cards()} label={t('library.heading')} />
                <Show when={pick()}>
                    {(p) => (
                        <PickCard
                            tile={p().tile}
                            onClose={close}
                            onAnother={() => void pickOne(watchedToo)}
                            onIncludeWatched={() => void pickOne(true)}
                            onPlay={(item) => {
                                close()
                                // The shared path: a video gone from its chat is said, never opened.
                                void playRandomOf({ scope: 'library', items: [item], watched: [], verify: true, open: (path) => navigate(path, { state: { video: item } }) })
                            }}
                            onOpen={(item) => {
                                close()
                                navigate(detailPath(item), { state: { video: item } })
                            }}
                        />
                    )}
                </Show>
            </section>
        </Show>
    )
}

/** The picked video, waiting: it never starts by itself. */
function PickCard(props: {
    tile: Tile | null
    onPlay: (item: VideoItem) => void
    onOpen: (item: VideoItem) => void
    onAnother: () => void
    onIncludeWatched: () => void
    onClose: () => void
}) {
    let dialog!: HTMLDialogElement
    let first: HTMLButtonElement | undefined
    onMount(() => {
        openModal(dialog)
        first?.focus()
    })
    const card = () => (props.tile ? tileCard(props.tile, true) : null)
    return (
        <dialog
            ref={dialog}
            class="confirm library-pick"
            aria-label={t('library.pick')}
            onClose={() => props.onClose()}
            onClick={(e) => e.target === dialog && closeModal(dialog)}
        >
            <Show when={props.tile} fallback={<p>{t('library.watched_all')}</p>}>
                {(tile) => (
                    <>
                        <button type="button" class="library-pick-art" aria-label={card()!.title} onClick={() => props.onOpen(tile().item)}>
                            <CardArt own={tile().item} storyboard={tile().item.storyboard} thumb={tile().item.thumb} cover={tile().item.cover} title={tile().title} poster={askOf(tile().item)} badge={null} bare />
                        </button>
                        <h2>{card()!.title}</h2>
                        <p class="muted">{card()!.facts}</p>
                        <Show when={tile().kind === 'show' && tile().item.chat}>
                            <p class="muted">{tile().item.chat}</p>
                        </Show>
                    </>
                )}
            </Show>
            <div class="confirm-buttons">
                <Show
                    when={props.tile}
                    fallback={<button ref={first} class="primary" type="button" onClick={props.onIncludeWatched}>{t('library.include_watched')}</button>}
                >
                    {(tile) => (
                        <>
                            <button ref={first} class="primary" type="button" onClick={() => props.onPlay(tile().item)}>{t('common.play')}</button>
                            <button class="outline-button" type="button" onClick={props.onAnother}>{t('library.pick_another')}</button>
                        </>
                    )}
                </Show>
                <button class="outline-button" type="button" onClick={() => closeModal(dialog)}>{t('common.close')}</button>
            </div>
        </dialog>
    )
}
