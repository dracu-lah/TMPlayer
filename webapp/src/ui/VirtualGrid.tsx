// A long list or grid that only draws the rows near the screen (@tanstack/solid-virtual over the
// window's own scroll), so a chat of thousands of videos or an account of thousands of chats
// scrolls as lightly as a short one. Columns follow the width the way the CSS grids did.
import { createEffect, createMemo, createSignal, For, onCleanup, onMount, type JSX } from 'solid-js'
import { createWindowVirtualizer } from '@tanstack/solid-virtual'
import { form } from '../form'
import { FIRST_CONTROL, gridOwns, gridTarget, isTextField, rowOf } from './shellKeys'
import { rowColumns } from './detailRow'
import { onGlobal } from './globalInput'

/** One of the TV app's dp at this window's size, as tv.css's --dp: 960 x 540 dp fill the screen. */
export const tvDp = () => Math.min(window.innerWidth / 960, window.innerHeight / 540)

export interface GridLayout {
    cols: number
    /** A row's height before it is measured, gap below included. */
    estimate: number
}

export function VirtualGrid<T>(props: {
    items: readonly T[]
    /** Columns and a row's likely height for the list's width. */
    layout: (width: number) => GridLayout
    /** The class of each row (a `ul`), which lays its cells out. */
    rowClass: string
    label?: string
    children: (item: T, index: number) => JSX.Element
    /** Called while the last rows are near the screen, to load more. */
    onEnd?: () => void
    /** Called while the last rows are near and the viewer scrolls or keys on toward them: their own ask for more. */
    onViewerEnd?: () => void
    /** An item that takes a row of its own across every column (a sponsored message). */
    wide?: (item: T) => boolean
    /** Told how many columns the list has, at the start and when its width changes it. */
    onColumns?: (cols: number) => void
}) {
    let el!: HTMLDivElement
    const [width, setWidth] = createSignal(0)
    const [top, setTop] = createSignal(0)
    const layout = () => props.layout(width() || el?.clientWidth || window.innerWidth)
    // Each row's first item and the one after its last: full rows of `cols`, a wide item alone.
    const ranges = createMemo(
        () => {
            const cols = layout().cols
            const out: [number, number][] = []
            let start = 0
            props.items.forEach((item, i) => {
                if (props.wide?.(item)) {
                    if (i > start) out.push([start, i])
                    out.push([i, i + 1])
                    start = i + 1
                } else if (i + 1 - start === cols) {
                    out.push([start, i + 1])
                    start = i + 1
                }
            })
            if (start < props.items.length) out.push([start, props.items.length])
            return out
        },
        [] as [number, number][],
        { equals: (a, b) => a.length === b.length && a.every((r, i) => r[0] === b[i][0] && r[1] === b[i][1]) },
    )
    const rows = () => ranges().length
    createEffect(() => props.onColumns?.(layout().cols))
    const measureTop = () => setTop(el.getBoundingClientRect().top + window.scrollY)
    onMount(() => {
        setWidth(el.clientWidth)
        measureTop()
        // What sits above the list (a notice, a search field) moves it down: its parent's size says so.
        const ro = new ResizeObserver(() => {
            setWidth(el.clientWidth)
            measureTop()
        })
        ro.observe(el)
        if (el.parentElement) ro.observe(el.parentElement)
        onCleanup(() => ro.disconnect())
    })
    const v = createWindowVirtualizer<HTMLUListElement>({
        get count() {
            return rows()
        },
        estimateSize: () => layout().estimate,
        overscan: 3,
        get scrollMargin() {
            return top()
        },
    })
    // A new width changes every row's height.
    createEffect(() => {
        layout()
        v.measure()
    })
    const nearEnd = () => {
        const items = v.getVirtualItems()
        const last = items[items.length - 1]
        return !!last && last.index >= rows() - 3
    }
    createEffect(() => {
        if (props.onEnd && nearEnd()) props.onEnd()
    })
    // A frame after the input, once the virtualizer has the place it led to.
    let asked = 0
    const viewerAsks = () => {
        if (asked || !props.onViewerEnd) return
        asked = requestAnimationFrame(() => {
            asked = 0
            if (nearEnd()) props.onViewerEnd?.()
        })
    }
    let lastY = window.scrollY
    onCleanup(onGlobal(window, 'scroll', () => {
        if (window.scrollY > lastY) viewerAsks()
        lastY = window.scrollY
    }, { passive: true }))
    onCleanup(onGlobal(window, 'wheel', (e) => (e as WheelEvent).deltaY > 0 && viewerAsks(), { passive: true }))
    onCleanup(onGlobal(window, 'touchmove', viewerAsks, { passive: true }))
    onCleanup(onGlobal(window, 'keydown', (e) => {
        const key = (e as KeyboardEvent).key
        if (['ArrowDown', 'PageDown', 'End', ' '].includes(key) && !isTextField(e.target as HTMLElement)) viewerAsks()
    }, true))
    onCleanup(() => cancelAnimationFrame(asked))
    // The numbers of the rows drawn now; the same numbers (so the same rows) while only their places move.
    const rowNumbers = createMemo(
        () => v.getVirtualItems().map((r) => r.index),
        [] as number[],
        { equals: (a, b) => a.length === b.length && a.every((n, i) => n === b[i]) },
    )
    // Space under the floating bar that a focused item must clear, and above the top edge.
    const CLEAR_BOTTOM = 96
    const CLEAR_TOP = 12
    const primary = (li: Element | null) => li?.querySelector<HTMLElement>(FIRST_CONTROL) ?? null
    const settle = (target: HTMLElement) => {
        const r = target.getBoundingClientRect()
        if (r.bottom > window.innerHeight - CLEAR_BOTTOM) window.scrollBy(0, r.bottom - (window.innerHeight - CLEAR_BOTTOM))
        else if (r.top < CLEAR_TOP) window.scrollBy(0, r.top - CLEAR_TOP)
    }
    let frame = 0
    onCleanup(() => cancelAnimationFrame(frame))
    // Takes the keyboard to item `to`: drawn already, or scrolled to first (only a few rows are in the page) and taken a frame later.
    const focusItem = (to: number) => {
        cancelAnimationFrame(frame)
        const take = () => {
            const target = primary(el.querySelector(`li[data-item="${to}"]`))
            if (!target) return false
            target.focus({ preventScroll: true })
            settle(target)
            return true
        }
        if (take()) return
        const row = rowOf(ranges(), to)
        if (row < 0) return
        v.scrollToIndex(row, { align: 'auto' })
        let tries = 0
        const wait = () => {
            if (!take() && ++tries < 120) frame = requestAnimationFrame(wait)
        }
        frame = requestAnimationFrame(wait)
    }
    // The arrows, Home, End, Page keys walk the items, not the page (HX17); the TV's remote has its own walk (tv/focus.ts).
    const onKeys = (e: KeyboardEvent) => {
        if (e.defaultPrevented || form() === 'tv') return
        const from = e.target instanceof Element ? e.target : null
        const li = from?.closest('li[data-item]') ?? null
        if (!li || !el.contains(li) || isTextField(from as HTMLElement) || from !== primary(li)) return
        const at = Number((li as HTMLElement).dataset.item)
        const mods = { ctrl: e.ctrlKey, alt: e.altKey, meta: e.metaKey, shift: e.shiftKey }
        const to = gridTarget(e.key, mods, at, ranges(), Math.floor(window.innerHeight / layout().estimate))
        // Home, End and the Page keys are spent even at an edge: the window's scroll would leave the keyboard on an off screen card.
        if (to === null && !gridOwns(e.key, mods)) return
        e.preventDefault()
        if (to !== null) focusItem(to)
    }
    return (
        <div ref={el} class="vgrid" role="list" aria-label={props.label} style={{ height: `${v.getTotalSize()}px` }} onKeyDown={onKeys}>
            {/* Keyed by the row's number: the virtualizer hands out new row objects at every scroll or
                measure, and a row kept by its object was built again (and every card in it drawn again). */}
            <For each={rowNumbers()}>
                {(index) => {
                    const row = () => v.getVirtualItems().find((r) => r.index === index)
                    const first = () => ranges()[index]?.[0] ?? 0
                    const cells = createMemo(
                        () => {
                            const [a, b] = ranges()[index] ?? [0, 0]
                            return props.items.slice(a, b)
                        },
                        [] as T[],
                        { equals: (a, b) => a.length === b.length && a.every((x, i) => x === b[i]) },
                    )
                    return (
                        <ul
                            class={`vrow ${props.rowClass}`}
                            role="presentation"
                            data-index={index}
                            ref={(r) => queueMicrotask(() => r.isConnected && v.measureElement(r))}
                            style={{ transform: `translateY(${(row()?.start ?? 0) - top()}px)`, '--cols': layout().cols }}
                        >
                            <For each={cells()}>{(item, i) => <li role="listitem" data-item={first() + i()} classList={{ wide: !!props.wide?.(item) }}>{props.children(item, first() + i())}</li>}</For>
                        </ul>
                    )
                }}
            </For>
        </div>
    )
}

/** The portrait card grid's columns, as `.cards` laid them out: 3 on a phone, then 140 and 156 px wide. */
export function cardLayout(width: number): GridLayout {
    const vw = window.innerWidth
    // The TV layout: the app's 126 dp posters, 12 dp apart, 20 dp between rows (tv.css).
    const dp = form() === 'tv' ? tvDp() : 0
    const wide = document.documentElement.dataset.cards === 'landscape'
    let [min, gap, rowGap] = dp ? [126 * dp, 12 * dp, 20 * dp] : vw < 600 ? [0, 10, 16] : vw < 840 ? [140, 16, 20] : [156, 24, 24]
    // Landscape cards, as `.cards` lays them out: 2 on a phone, then 220 px (a TV's 208 dp).
    if (wide) min = dp ? 208 * dp : vw < 600 ? 0 : 220
    const cols = min ? Math.max(1, Math.floor((width + gap) / (min + gap))) : wide ? 2 : 3
    const card = (width - gap * (cols - 1)) / cols
    // The 2:3 art, the name under it (two lines) and the facts.
    return { cols, estimate: Math.round(card * (wide ? 9 / 16 : 1.5) + (dp ? 62 * dp : 6 + 36 + 4 + 16) + rowGap) }
}

/**
 * The Details layout's rows: one across on a phone, up to three on a wide screen, never narrower
 * than the apps' 340 dp (a TV's 520 dp), so a story line never stretches across a monitor.
 */
export function rowLayout(width: number): GridLayout {
    const dp = form() === 'tv' ? tvDp() : 0
    const [min, gap, rowGap, art] = dp ? [520 * dp, 12 * dp, 10 * dp, 96 * dp * 1.5 + 20 * dp] : window.innerWidth >= 840 ? [340, 12, 10, 96 * 1.5 + 20] : [340, 12, 10, 72 * 1.5 + 20]
    return { cols: rowColumns(width, min, gap), estimate: Math.round(art + rowGap) }
}
