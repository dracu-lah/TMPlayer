import { onGlobal } from '../ui/globalInput'
import { createEffect, createSignal, For, onCleanup, Show } from 'solid-js'
import { PlayIcon, ShuffleIcon, Sorting01Icon, Tick02Icon } from '@hugeicons/core-free-icons'
import { language, t } from '../i18n'
import { settings, setSetting } from '../store'
import { form } from '../form'
import { arrowKeys } from '../ui/arrows'
import { Icon } from '../ui/Icon'
import { ADDED_WORDS, FILTERS, FILTER_WORDS, languageName, LENGTH_WORDS, PICTURE_WORDS, type ChatFilter, type Facets } from '../ui/videoFilter'
import type { GenreChoice, Sort } from '../tg/types'
import { genreWord } from './genres'
import { presence } from '../ui/linger'
import { roleMs } from '../ui/motion'
import './sortMenu.css'

const SORTS: { value: Sort; key: Parameters<typeof t>[0] }[] = [
    { value: 'Newest', key: 'grid.sort_newest' },
    { value: 'Oldest', key: 'grid.sort_oldest' },
    { value: 'Name', key: 'grid.sort_name' },
    { value: 'Year', key: 'grid.sort_year' },
    { value: 'Size', key: 'grid.sort_size' },
    { value: 'Longest', key: 'grid.sort_longest' },
    { value: 'LastPlayed', key: 'grid.sort_last_played' },
    { value: 'Unwatched', key: 'grid.sort_unwatched' },
]

/** One chip: a pill that is one of a group's choices (a radio) or an on and off switch (a checkbox). */
function Chip(props: { label: string; on: boolean; onPress: () => void; check?: boolean }) {
    return (
        <button type="button" class="sort-chip" classList={{ on: props.on }} role={props.check ? 'menuitemcheckbox' : 'menuitemradio'} aria-checked={props.on} onClick={props.onPress}>
            {props.label}
        </button>
    )
}

/**
 * Sort videos by, and the chat's filters (U6): the app's eight orders in one list, the chosen one
 * ticked, then the Show group, Length, Picture, With, Language and Added as chips that combine, and
 * "Hide small clips". Each pick applies at once and the menu stays open so the grid is seen to
 * change behind it. The order is kept for every chat, the filters for each chat.
 */
export function SortMenu(props: {
    cell?: boolean
    /** The button says its words beside the glyph (See all on a tablet or a desktop). */
    words?: boolean
    /** Orders of the page's own instead of the chat's eight, and what picking one does. */
    orders?: { list: readonly { value: string; label: string }[]; value: string; onPick: (value: string) => void }
    /** Chip groups of the page's own, listed under the order. */
    groups?: { label: string; list: readonly { value: string; label: string }[]; value: string; onPick: (value: string) => void }[]
    /** The "Hide small clips" switch: on or off now, its words, and what turning it does; undefined until the limits are known. */
    hideSmall: boolean
    clipLabel?: string
    onHideSmall?: (on: boolean) => void
    /** A floor chosen before the switch, as a sentence, with a Reset. */
    customRange?: string
    onReset: () => void
    /** The chat's Show filter, the others as the rules read them, and the languages the loaded names state. */
    filter?: ChatFilter
    facets: Facets
    languages: readonly string[]
    /** The years the loaded names state, and the genres with enough videos; none, no group. */
    years: readonly number[]
    genres: readonly GenreChoice[]
    /** The menu was opened: the genres are read now. */
    onOpen?: () => void
    /** Filters in force: the button says so. */
    filtersOn: number
    /** Left out where the page has no Show group. */
    onFilter?: (f: ChatFilter) => void
    onFacet: (field: 'length' | 'picture' | 'added' | 'hdr' | 'subtitles' | 'language' | 'year' | 'genre', value: string | null) => void
    onClear: () => void
    /** Play all (WP-32): the first listed video, then the chat's order; left out where there is nothing to play. */
    onPlayAll?: () => void
    /** Play random over what is loaded; left out where there is nothing to play. */
    onRandom?: () => void
    /** Read all videos in this chat (DSC-G); left out once the chat is read to its start. */
    onReadAll?: () => void
}) {
    const [open, setOpen] = createSignal(false)
    const menu = presence(open, () => roleMs('small-out'))
    let box!: HTMLDivElement
    let trigger!: HTMLButtonElement
    // Escape or a pick that leaves puts the keyboard back on the button that opened the menu, not on a line that is gone.
    const shut = () => (setOpen(false), trigger.focus({ preventScroll: true }))
    const close = (e: Event) => {
        if (e instanceof KeyboardEvent) {
            if (e.key === 'Escape') shut()
        } else if (!box.contains(e.target as Node)) setOpen(false)
    }
    createEffect(() => {
        if (!open()) return
        // The keyboard starts on the first line (a ring shows only where it came by keys).
        queueMicrotask(() => box.querySelector<HTMLElement>('[role^=menuitem]')?.focus({ preventScroll: true }))
        onCleanup(onGlobal(document, 'pointerdown', close))
        onCleanup(onGlobal(document, 'keydown', close))
    })
    const label = () => (props.filtersOn ? t('grid.filter_on') : t('grid.sort_label'))
    const glyph = () => (
        <>
            <Icon icon={Sorting01Icon} size={22} />
            <Show when={props.filtersOn}>
                <span class="sort-dot" aria-hidden="true" />
            </Show>
        </>
    )
    return (
        <div class="menu-box" ref={box}>
            <button
                ref={trigger}
                class={props.cell ? 'nav-cell' : props.words ? 'outline-button sort-words' : 'round-button'}
                classList={{ 'sort-on': props.filtersOn > 0 }}
                type="button"
                aria-haspopup="menu"
                aria-expanded={open()}
                aria-label={label()}
                title={label()}
                onClick={() => {
                    if (!open()) props.onOpen?.()
                    setOpen(!open())
                }}
            >
                <Show when={props.cell} fallback={<>{glyph()}<Show when={props.words}><span>{t('grid.sort_label')}</span></Show></>}>
                    <span class="nav-glyph">{glyph()}</span>
                    <span class="nav-label">{t('grid.sort')}</span>
                </Show>
            </button>
            <Show when={menu.mounted()}>
                <div
                    class="pop-menu sort-menu"
                    classList={{ leaving: menu.leaving() }}
                    inert={menu.leaving()}
                    role="menu"
                    aria-label={t('grid.sort_label')}
                    // The menu scrolls on its own; whatever takes the focus (the remote's walk too) is brought into view inside it.
                    onFocusIn={(e) => (e.target as HTMLElement).scrollIntoView?.({ block: 'nearest', inline: 'nearest' })}
                    onKeyDown={(e) => {
                        if (e.key === 'Tab') shut()
                        else if (form() !== 'tv') {
                            // Up and Down walk every line; Left and Right walk the chips along their row (the same list, one step).
                            arrowKeys(e, e.currentTarget, '[role^=menuitem]', { vertical: true })
                            if (e.key === 'ArrowLeft' || e.key === 'ArrowRight') arrowKeys(e, e.currentTarget, '[role^=menuitem]')
                        }
                    }}
                >
                    <Show when={props.onPlayAll}>
                        <button
                            type="button"
                            role="menuitem"
                            onClick={() => {
                                props.onPlayAll!()
                                shut()
                            }}
                        >
                            <span>{t('browse.play_all')}</span>
                            <Icon icon={PlayIcon} size={20} />
                        </button>
                    </Show>
                    <Show when={props.onRandom}>
                        <button
                            type="button"
                            role="menuitem"
                            onClick={() => {
                                props.onRandom!()
                                shut()
                            }}
                        >
                            <span>{t('grid.play_random')}</span>
                            <Icon icon={ShuffleIcon} size={20} />
                        </button>
                    </Show>
                    <Show when={props.onReadAll}>
                        <button
                            type="button"
                            role="menuitem"
                            onClick={() => {
                                props.onReadAll!()
                                shut()
                            }}
                        >
                            <span>{t('library.read_all')}</span>
                        </button>
                    </Show>
                    <p class="pop-title">{t('grid.sort_label')}</p>
                    <For each={props.orders?.list ?? SORTS.map((s) => ({ value: s.value as string, label: t(s.key) }))}>
                        {(s) => {
                            const chosen = () => (props.orders?.value ?? settings().sort) === s.value
                            return (
                                <button
                                    type="button"
                                    role="menuitemradio"
                                    aria-checked={chosen()}
                                    classList={{ on: chosen() }}
                                    onClick={() => {
                                        if (props.orders) props.orders.onPick(s.value)
                                        else setSetting('sort', s.value as Sort)
                                        shut()
                                    }}
                                >
                                    <span>{s.label}</span>
                                    <Show when={chosen()}>
                                        <Icon icon={Tick02Icon} size={20} />
                                    </Show>
                                </button>
                            )
                        }}
                    </For>
                    <For each={props.groups ?? []}>
                        {(g) => (
                            <>
                                <p class="pop-title">{g.label}</p>
                                <div class="sort-chips" role="group" aria-label={g.label}>
                                    <For each={g.list}>{(o) => <Chip label={o.label} on={g.value === o.value} onPress={() => g.onPick(o.value)} />}</For>
                                </div>
                            </>
                        )}
                    </For>
                    {/* Posters or a row per video with its facts and story; kept for this device, and the menu stays open so the list is seen to change. */}
                    <p class="pop-title">{t('grid.layout_label')}</p>
                    <div class="sort-chips" role="group" aria-label={t('grid.layout_label')}>
                        <Chip label={t('grid.layout_posters')} on={settings().videoLayout === 'posters'} onPress={() => setSetting('videoLayout', 'posters')} />
                        <Chip label={t('grid.layout_details')} on={settings().videoLayout === 'details'} onPress={() => setSetting('videoLayout', 'details')} />
                    </div>
                    <Show when={props.onFilter}>
                        <p class="pop-title">{t('grid.filter_label')}</p>
                        <div class="sort-chips" role="group" aria-label={t('grid.filter_label')}>
                            <For each={FILTERS}>{(f) => <Chip label={t(FILTER_WORDS[f])} on={props.filter === f} onPress={() => props.onFilter!(f)} />}</For>
                        </div>
                    </Show>
                    <p class="pop-title">{t('grid.filter_length_label')}</p>
                    <div class="sort-chips" role="group" aria-label={t('grid.filter_length_label')}>
                        <For each={Object.entries(LENGTH_WORDS)}>
                            {([code, key]) => <Chip label={t(key)} on={props.facets.length === code} onPress={() => props.onFacet('length', code)} />}
                        </For>
                    </div>
                    <p class="pop-title">{t('grid.filter_picture_label')}</p>
                    <div class="sort-chips" role="group" aria-label={t('grid.filter_picture_label')}>
                        <For each={Object.entries(PICTURE_WORDS)}>
                            {([code, key]) => <Chip label={t(key)} on={props.facets.picture === code} onPress={() => props.onFacet('picture', code)} />}
                        </For>
                    </div>
                    <p class="pop-title">{t('grid.filter_with_label')}</p>
                    <div class="sort-chips" role="group" aria-label={t('grid.filter_with_label')}>
                        <Chip check label={t('grid.filter_hdr')} on={props.facets.hdr} onPress={() => props.onFacet('hdr', props.facets.hdr ? null : '1')} />
                        <Chip check label={t('grid.filter_subtitles')} on={props.facets.subtitles} onPress={() => props.onFacet('subtitles', props.facets.subtitles ? null : '1')} />
                    </div>
                    {/* Only the languages the loaded names state; the picked one stays in the list however the pages move. */}
                    <Show when={props.languages.length}>
                        <p class="pop-title">{t('grid.filter_language_label')}</p>
                        <div class="sort-chips" role="group" aria-label={t('grid.filter_language_label')}>
                            <Chip label={t('grid.filter_any')} on={props.facets.language === null} onPress={() => props.onFacet('language', null)} />
                            <For each={props.languages}>
                                {(code) => <Chip label={languageName(code, language()) || code} on={props.facets.language === code} onPress={() => props.onFacet('language', code)} />}
                            </For>
                        </div>
                    </Show>
                    <Show when={props.years.length}>
                        <p class="pop-title">{t('grid.sort_year')}</p>
                        <div class="sort-chips" role="group" aria-label={t('grid.sort_year')}>
                            <Chip label={t('grid.filter_any')} on={props.facets.year === null} onPress={() => props.onFacet('year', null)} />
                            <For each={props.years}>{(year) => <Chip label={String(year)} on={props.facets.year === year} onPress={() => props.onFacet('year', String(year))} />}</For>
                        </div>
                    </Show>
                    <Show when={props.genres.length}>
                        <p class="pop-title">{t('library.genre')}</p>
                        <div class="sort-chips" role="group" aria-label={t('library.genre')}>
                            <Chip label={t('grid.filter_any')} on={!props.genres.some((g) => g.bit === props.facets.genre)} onPress={() => props.onFacet('genre', null)} />
                            <For each={props.genres}>{(g) => <Chip label={genreWord(g.key)} on={props.facets.genre === g.bit} onPress={() => props.onFacet('genre', String(g.bit))} />}</For>
                        </div>
                    </Show>
                    <p class="pop-title">{t('grid.filter_added_label')}</p>
                    <div class="sort-chips" role="group" aria-label={t('grid.filter_added_label')}>
                        <For each={Object.entries(ADDED_WORDS)}>
                            {([code, key]) => <Chip label={t(key)} on={props.facets.added === code} onPress={() => props.onFacet('added', code)} />}
                        </For>
                    </div>
                    <Show when={props.filtersOn > 0}>
                        <button type="button" role="menuitem" class="sort-clear" onClick={() => (props.onClear(), shut())}>
                            <span>{t('grid.filter_clear')}</span>
                        </button>
                    </Show>
                    <Show when={props.onHideSmall}>
                        <p class="pop-title">{t('grid.filter_size_label')}</p>
                        {/* Stays open when pressed, so the grid is seen to change behind it. */}
                        <button
                            type="button"
                            role="menuitemcheckbox"
                            aria-checked={props.hideSmall}
                            classList={{ on: props.hideSmall }}
                            onClick={() => props.onHideSmall!(!props.hideSmall)}
                        >
                            <span>{t('grid.hide_small_clips', { size: props.clipLabel ?? '' })}</span>
                            <Show when={props.hideSmall}>
                                <Icon icon={Tick02Icon} size={20} />
                            </Show>
                        </button>
                        <Show when={props.customRange}>
                            <button type="button" role="menuitem" class="on" onClick={() => { props.onReset(); shut() }}>
                                <span>{t('grid.size_limit_on', { range: props.customRange! })}</span>
                            </button>
                        </Show>
                    </Show>
                </div>
            </Show>
        </div>
    )
}
