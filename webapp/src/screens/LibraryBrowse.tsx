// "Your videos" on Search before anything is typed (discovery-2026-12-22): chips over the videos this
// session has listed across chats, and "Pick one for me". Year and Genre open a line of choices under
// the chips. The chips live in the address, so Back from
// a video returns to the same list, and Back from a narrowed list takes the chips off.
import { Cancel01Icon, DicesIcon, PlayIcon } from '@hugeicons/core-free-icons'
import { createEffect, createMemo, createResource, createSignal, For, onMount, Show } from 'solid-js'
import { useLocation, useNavigate, useSearchParams } from '@solidjs/router'
import { language, t } from '../i18n'
import { api, call } from '../tg/rpc'
import { addedIds, addedMode, addedView, progress, settings } from '../store'
import { chipParams, chipsOf, narrowed, NO_CHIPS, ofKind, pickPool, type ChipParams, type Chips } from '../ui/libraryBrowse'
import { languageName, LENGTH_WORDS } from '../ui/videoFilter'
import { tally } from '../ui/searchTally'
import { closeModal, openModal } from '../ui/confirmCore'
import { askOf } from './posters'
import { genreWord, learnGenres } from './genres'
import { chatGone, forgetGone } from '../goneVideos'
import { playRandomOf } from './randomPlay'
import { CardArt, detailPath, stableCards, tileCard, VideoList, type CardData } from './VideoList'
import type { GenreChoice, Tile, VideoItem } from '../tg/types'
import { Icon } from '../ui/Icon'

/** Cards drawn for one set of chips; the count above them says how many videos there are. */
const CARDS = 60

const idOf = (v: VideoItem) => `${v.chatId}:${v.messageId}`

/** What Pick one for me has shown since the page was loaded: nothing comes back until all have. */
const shown = new Set<string>()
let lastPick: string | null = null
/** Picks asked of their chats before the card says there is none. */
const PICK_TRIES = 5

export function LibraryBrowse() {
    const [params, setParams] = useSearchParams<ChipParams & { q?: string }>()
    const location = useLocation<{ chips?: boolean } | null>()
    const navigate = useNavigate()
    const chips = createMemo(() => chipsOf(params))
    const on = () => narrowed(chips())
    const lineOf = async (c: Chips) => {
        const line = c.length === 'any' ? '' : await api.facetsWith('', 'length', c.length)
        const spoken = c.language ? await api.facetsWith(line, 'language', c.language) : line
        const dated = c.year ? await api.facetsWith(spoken, 'year', String(c.year)) : spoken
        return c.genre < 0 ? dated : api.facetsWith(dated, 'genre', String(c.genre))
    }
    const ask = async (c: Chips, unwatched: boolean) => {
        const view = { minBytes: 0, maxBytes: Number.MAX_SAFE_INTEGER, added: addedView(), ...(await progress()) }
        const found = await call('browse', [view, unwatched, await lineOf(c)])
        return { ...found, tiles: ofKind(found.tiles, c.kind) }
    }
    // Bumped when a genre was read that the list did not have yet.
    const [genresRead, setGenresRead] = createSignal(0)
    const [found] = createResource(
        () => [JSON.stringify(chips()), addedMode(), [...(addedIds() ?? [])].join(), genresRead(), settings().posters] as const,
        () => ask(chips(), chips().unwatched),
    )
    // The genres come from the answers the cards already asked for, so they are read once the list is in.
    createEffect(() => {
        if (found.state !== 'ready') return
        void learnGenres(null)
            .then((changed) => changed && setGenresRead((n) => n + 1))
            .catch(() => {})
    })
    const [choosing, setChoosing] = createSignal<'year' | 'genre' | null>(null)
    const years = () => [...new Set([...(found.latest?.years ?? []), ...(chips().year ? [chips().year] : [])])]
    const genres = (): GenreChoice[] => found.latest?.genres ?? []
    const chosenGenre = () => genres().find((g) => g.bit === chips().genre)
    const offered = () => !found.error && ((found.latest?.known ?? 0) >= (found.latest?.min ?? Infinity) || on())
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
            // A show stands at its first unwatched episode.
            const pool = pickPool((await ask(c, !includeWatched || c.unwatched)).tiles)
            let left = pool
            let found: Tile | null = null
            for (let tries = 0; tries < PICK_TRIES && !found && left.length; tries++) {
                const ids = left.map((tile) => idOf(tile.item))
                if (ids.every((id) => shown.has(id))) ids.forEach((id) => shown.delete(id))
                const id = await api.randomPick(ids, [...shown], lastPick)
                const tile = left.find((x) => idOf(x.item) === id)
                if (!tile) break
                // As the apps: asked of its chat first. Deleted or 18+ by now, another is rolled; a failed lookup is no reason to skip.
                const now = await api.video(tile.item.chatId, tile.item.messageId).catch((e) => (chatGone(e) ? null : tile.item))
                if (now && !now.sensitive) {
                    found = tile
                    shown.add(id!)
                    lastPick = id!
                } else {
                    left = left.filter((x) => x !== tile)
                    if (!now) void forgetGone([tile.item])
                }
            }
            setPick({ tile: found })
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
    /** A chip that opens its line of choices under the chips. */
    const Disclose = (props: { of: 'year' | 'genre'; label: string; on: boolean }) => (
        <button class="history-tab" classList={{ chosen: props.on }} type="button" aria-expanded={choosing() === props.of} onClick={() => setChoosing(choosing() === props.of ? null : props.of)}>
            {props.label}
        </button>
    )
    const choose = (next: Chips) => {
        setChoosing(null)
        set(next)
    }
    return (
        <Show when={offered()}>
            <section class="library-browse" aria-labelledby="library-browse-title">
                <div class="search-recents-head">
                    <h2 id="library-browse-title">{t('library.heading')}</h2>
                    <button class="outline-button" type="button" onClick={() => void pickOne(false)}><Icon icon={DicesIcon} size={18} />{t('library.pick')}</button>
                </div>
                <div class="palette-chips search-kind-tabs" role="group" aria-label={t('search.filters')}>
                    <Chip label={t('library.everything')} on={!on()} onPress={() => set(NO_CHIPS)} />
                    <Chip label={t('grid.filter_shows')} on={chips().kind === 'shows'} onPress={() => toggle('kind', 'shows')} />
                    <Chip label={t('grid.filter_singles')} on={chips().kind === 'singles'} onPress={() => toggle('kind', 'singles')} />
                    <Chip label={t('grid.filter_unwatched')} on={chips().unwatched} onPress={() => toggle('unwatched', true)} />
                    <Chip label={t(LENGTH_WORDS.short)} on={chips().length === 'short'} onPress={() => toggle('length', 'short')} />
                    <Chip label={t(LENGTH_WORDS.long)} on={chips().length === 'long'} onPress={() => toggle('length', 'long')} />
                    <For each={[...new Set([...(found.latest?.languages ?? []), ...(chips().language ? [chips().language] : [])])]}>
                        {(code) => <Chip label={languageName(code, language()) || code} on={chips().language === code} onPress={() => toggle('language', code)} />}
                    </For>
                    <Show when={years().length}>
                        <Disclose of="year" label={chips().year ? String(chips().year) : t('grid.sort_year')} on={!!chips().year} />
                    </Show>
                    <Show when={genres().length}>
                        <Disclose of="genre" label={chosenGenre() ? genreWord(chosenGenre()!.key) : t('library.genre')} on={!!chosenGenre()} />
                    </Show>
                </div>
                <Show when={choosing() === 'year' && years().length}>
                    <div class="palette-chips search-kind-tabs" role="group" aria-label={t('grid.sort_year')}>
                        <Chip label={t('grid.filter_any')} on={!chips().year} onPress={() => choose({ ...chips(), year: 0 })} />
                        <For each={years()}>{(year) => <Chip label={String(year)} on={chips().year === year} onPress={() => choose({ ...chips(), year })} />}</For>
                    </div>
                </Show>
                <Show when={choosing() === 'genre' && genres().length}>
                    <div class="palette-chips search-kind-tabs" role="group" aria-label={t('library.genre')}>
                        <Chip label={t('grid.filter_any')} on={!chosenGenre()} onPress={() => choose({ ...chips(), genre: -1 })} />
                        <For each={genres()}>{(g) => <Chip label={genreWord(g.key)} on={chips().genre === g.bit} onPress={() => choose({ ...chips(), genre: g.bit })} />}</For>
                    </div>
                </Show>
                <p class="muted small">{t('library.session_note')}</p>
                <Show when={!settings().posters}>
                    <p class="muted small">{t('library.genre_off')}</p>
                </Show>
                <Show when={genres().length && found.latest!.withGenre < found.latest!.known}>
                    <p class="muted small">{t('library.genre_note', { known: found.latest!.withGenre, total: found.latest!.known })}</p>
                </Show>
                <Show when={on() && found.latest}>
                    <p class="muted search-count" role="status">{t('library.count', { count: tally(found.latest!.tiles).videos })}</p>
                    <Show when={!found.loading && !found.latest!.tiles.length}>
                        <p class="muted">{t('library.none')}</p>
                        <button class="outline-button" type="button" onClick={() => set(NO_CHIPS)}><Icon icon={Cancel01Icon} size={18} />{t('grid.filter_clear')}</button>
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
                            <button ref={first} class="primary" type="button" onClick={() => props.onPlay(tile().item)}><Icon icon={PlayIcon} size={18} />{t('common.play')}</button>
                            <button class="outline-button" type="button" onClick={props.onAnother}><Icon icon={DicesIcon} size={18} />{t('library.pick_another')}</button>
                        </>
                    )}
                </Show>
                <button class="outline-button" type="button" onClick={() => closeModal(dialog)}>{t('common.close')}</button>
            </div>
        </dialog>
    )
}
