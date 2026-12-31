import { createEffect, For, onCleanup, onMount, Show, type JSX } from 'solid-js'
import { useLocation } from '@solidjs/router'
import { ArrowRight01Icon } from '@hugeicons/core-free-icons'
import { t } from '../i18n'
import { rowDomId } from '../screens/SettingsFind'
import { Icon, type IconData } from './Icon'
import { TmdbMark } from './TmdbMark'
import { BADGE_SIZE, ServiceBadge, ServiceBadgeRow } from './ServiceBadge'
import type { ServiceId } from './services'
import { PAGE_HUES, pageHueOf, type TileHueName } from './tileHues'

// The parts Settings is built from: its rows, the switch, the choices and the TV's panels.
// `row` is a row's id in ui/settingsMap, which the search over Settings jumps to (rowDomId).

/** The arrow at the end of a row that opens something. */
export function Chevron() {
    return <Icon icon={ArrowRight01Icon} size={20} class="set-chevron" />
}

/** The page the row is on (its tile's hue), or null outside the pages. */
function currentPageHue(): TileHueName | null {
    try {
        return pageHueOf(useLocation().pathname)
    } catch {
        return null
    }
}

/**
 * A row's tile: `cat` is a page of the list (that page's hue), `tile` is a row inside a page: 'page'
 * for one that opens something (the page's hue), 'red' for one that removes. No tile value, no hue:
 * the quiet accent chip. `bare`: no chip at all (switch rows, D16; a service badge stays).
 */
export function RowBody(props: { icon: IconData; service?: ServiceId; cat?: string; tile?: 'page' | 'red'; bare?: boolean; title: string; subtitle?: string; note?: string }) {
    const pageHue = props.tile === 'page' ? currentPageHue() : null
    const hue = () => (props.service ? undefined : props.tile === 'red' ? 'red' : props.cat ? PAGE_HUES[props.cat] : pageHue ?? undefined)
    return (
        <>
            <Show when={!props.bare || props.service}>
                <span class="set-icon" data-hue={hue()}>
                    <Show when={props.service} fallback={<Icon icon={props.icon} size={22} />}>
                        <ServiceBadge service={props.service!} size={BADGE_SIZE.row} />
                    </Show>
                </span>
            </Show>
            <span class="set-text">
                <span class="set-title">{props.title}</span>
                <Show when={props.subtitle}>
                    <span class="set-sub">{props.subtitle}</span>
                </Show>
                <Show when={props.note}>
                    <span class="set-sub">{props.note}</span>
                </Show>
            </span>
        </>
    )
}

/** A row that does something when pressed, with the arrow at its end when it opens something. */
export function ActionRow(props: {
    row?: string
    icon: IconData
    title: string
    subtitle?: string
    note?: string
    busy?: boolean
    chevron?: boolean
    /** A row that removes something: a Red tile. */
    destructive?: boolean
    /** A plain action with no chip (a reset next to switches). */
    bare?: boolean
    onClick: (button: HTMLButtonElement) => void
}) {
    return (
        <button type="button" class="set-row" id={props.row && rowDomId(props.row)} aria-busy={props.busy} data-destructive={props.destructive || undefined} onClick={(e) => props.onClick(e.currentTarget)}>
            <RowBody icon={props.icon} tile={props.destructive ? 'red' : props.chevron ? 'page' : undefined} bare={props.bare} title={props.title} subtitle={props.subtitle} note={props.note} />
            <Show when={props.chevron}>
                <Chevron />
            </Show>
        </button>
    )
}

/** A row that is a link, with the arrow at its end; by default it opens in a new tab. */
export function LinkRow(props: { row?: string; href: string; icon: IconData; title: string; subtitle?: string; sameTab?: boolean }) {
    return (
        <a class="set-row" id={props.row && rowDomId(props.row)} href={props.href} target={props.sameTab ? undefined : '_blank'} rel={props.sameTab ? undefined : 'noopener'}>
            <RowBody icon={props.icon} tile="page" title={props.title} subtitle={props.subtitle} />
            <Chevron />
        </a>
    )
}

/** An on or off row: the title, what it does, and the app's switch at the end. */
export function ToggleRow(props: { id?: string; icon: IconData; service?: ServiceId; title: string; subtitle: string; on: boolean; onChange: (on: boolean) => void }) {
    return (
        <button type="button" role="switch" class="set-row" id={props.id && rowDomId(props.id)} aria-checked={props.on} onClick={() => props.onChange(!props.on)}>
            <RowBody icon={props.icon} service={props.service} bare title={props.title} subtitle={props.subtitle} />
            <span class="switch" aria-hidden="true" />
        </button>
    )
}

/**
 * Lays a row of choices out by what its words need: one row while every answer fits in two lines
 * without breaking a word, then two rows (four answers or more), then one answer a line. Measured
 * with the tick counted in every cell, so picking another never changes the layout.
 */
function fitChoices(box: HTMLElement) {
    const cells = [...box.children] as HTMLElement[]
    if (!cells.length || !box.clientWidth) return
    const last = cells[cells.length - 1]!
    const lay = (columns: number) => {
        box.style.gridTemplateColumns = `repeat(${columns}, minmax(0, 1fr))`
        last.style.gridColumn = columns > 1 && cells.length % columns ? `span ${1 + columns - (cells.length % columns)}` : ''
    }
    const fits = () =>
        cells.every((cell) => {
            const words = cell.querySelector('span')!
            const style = getComputedStyle(cell)
            const around = cell.getBoundingClientRect()
            const at = words.getBoundingClientRect()
            // The words stay inside the cell's padding (a centred overflow does not show in scrollWidth); 1 px for rounding,
            // and 2.5 lines, so two fit whatever the line height rounds to.
            return (
                at.left >= around.left + parseFloat(style.paddingLeft) - 1 &&
                at.right <= around.right - parseFloat(style.paddingRight) + 1 &&
                words.scrollWidth <= words.clientWidth + 1 &&
                words.offsetHeight < 2.5 * (parseFloat(getComputedStyle(words).lineHeight) || 24)
            )
        })
    box.classList.remove('stacked')
    box.classList.add('measure')
    lay(cells.length)
    if (!fits() && cells.length >= 4) lay(Math.ceil(cells.length / 2))
    if (!fits()) {
        lay(1)
        box.classList.add('stacked')
    }
    box.classList.remove('measure')
}

export function Choices<T extends string | number>(props: { label: string; name: string; options: { value: T; label: string; icon?: IconData }[]; value: T; onPick: (v: T) => void; columns?: number }) {
    let box!: HTMLDivElement
    onMount(() => {
        if (props.columns) return
        let width = 0
        // Only a new width: the fit itself changes the height. Without ResizeObserver (old engines) one fit is made.
        const watch = typeof ResizeObserver === 'function' ? new ResizeObserver(() => box.clientWidth !== width && ((width = box.clientWidth), fitChoices(box))) : null
        watch?.observe(box)
        onCleanup(() => watch?.disconnect())
        // Again when the words change (another language), after they are drawn.
        createEffect(() => {
            props.options.forEach((o) => o.label)
            queueMicrotask(() => fitChoices(box))
        })
    })
    return (
        <div ref={box} class="segmented" role="radiogroup" aria-labelledby={props.label} style={{ 'grid-template-columns': `repeat(${props.columns ?? props.options.length}, minmax(0, 1fr))` }}>
            <For each={props.options}>
                {(o) => (
                    <label classList={{ on: props.value === o.value, iconed: !!o.icon }}>
                        <input type="radio" name={props.name} aria-label={o.label} checked={props.value === o.value} onChange={() => props.onPick(o.value)} />
                        <Show when={o.icon}>{(icon) => <Icon icon={icon()} size={18} />}</Show>
                        <span>{o.label}</span>
                    </label>
                )}
            </For>
        </div>
    )
}

/** On and Off as choices, labelled by the heading `${id}-label`. */
export function OnOffChoices(props: { id: string; on: boolean; onPick: (on: boolean) => void }) {
    return (
        <Choices
            label={`${props.id}-label`}
            name={props.id}
            options={[
                { value: 'on', label: t('common.on') },
                { value: 'off', label: t('common.off') },
            ]}
            value={props.on ? 'on' : 'off'}
            onPick={(v) => props.onPick(v === 'on')}
        />
    )
}

/** The TV's block of Settings: a heading (when it has one) and its content; `anchor` is the DOM id the search jumps to. */
export function TvPanel(props: { title: string; id: string; anchor?: string; children: JSX.Element }) {
    return (
        <div class="panel" id={props.anchor}>
            <Show when={props.title}>
                <h2 class="panel-title" id={props.id}>{props.title}</h2>
            </Show>
            {props.children}
        </div>
    )
}

/** One of Settings' switches on a TV: its words and an On or Off choice made with OK, and what else belongs under it. */
export function TvSwitch(props: { id: string; row: string; title: string; on: boolean; onText: string; offText: string; onPick: (on: boolean) => void; children?: JSX.Element }) {
    return (
        <TvPanel title={props.title} id={`${props.id}-label`} anchor={rowDomId(props.row)}>
            <p class="muted small">{props.on ? props.onText : props.offText}</p>
            <OnOffChoices id={props.id} on={props.on} onPick={props.onPick} />
            {props.children}
        </TvPanel>
    )
}

/** The TMDB mark and the notice that goes with it. */
export function TmdbCredit() {
    return (
        <>
            <ServiceBadgeRow services={['tmdb', 'tvmaze', 'anilist']} />
            <a class="tmdb-credit" href="https://www.themoviedb.org/" target="_blank" rel="noopener" aria-label="TMDB">
                <TmdbMark height={14} />
            </a>
            <p class="muted small">{t('metadata.about_notice')}</p>
        </>
    )
}
