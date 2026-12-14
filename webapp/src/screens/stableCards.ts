// Keeps a list's card objects the same between updates (see stableCards). Plain TypeScript, so it is testable.

/** What stableCards compares of a card: what the card draws. */
export interface StableCard {
    key: string
    title: string
    facts: string
    item: {
        key: string
        thumb: string | null
        cover?: string | null
        size: number
        duration: number
        name: string
        chat: string
        poster: unknown
    }
}

/** Shallow equality for primitive key lists, so a SolidJS memo keeps the same array when only card data changed. */
export function sameKeys(a: readonly string[], b: readonly string[]): boolean {
    return a.length === b.length && a.every((k, i) => k === b[i])
}

/** Row shape needed to preserve stale-while-revalidate rows across progressive Home updates. */
export interface PendingHomeRow {
    key: string
    loaded: boolean
    tiles: readonly unknown[]
    hasMore: boolean
}

/**
 * Keeps already-drawn rows from `prev` (e.g. from the disk snapshot or an earlier load) while a
 * progressive worker update still reports them as unfinished (`loaded: false` and no tiles), so
 * `<Show when={row.loaded}>` does not tear down painted cards to skeletons while other rows load.
 */
export function mergePendingRows<R extends PendingHomeRow, P extends { settled: boolean; rows: R[] }>(prev: P | null, next: P): P {
    if (!prev || next.settled) return next
    const prevByKey = new Map(prev.rows.map((r) => [r.key, r]))
    let changed = false
    const rows = next.rows.map((row) => {
        if (row.loaded || row.tiles.length > 0) return row
        const kept = prevByKey.get(row.key)
        if (!kept || !kept.loaded || !kept.tiles.length) return row
        changed = true
        return { ...row, loaded: true, tiles: kept.tiles, hasMore: kept.hasMore }
    })
    return changed ? { ...next, rows } : next
}

/**
 * Maps tiles to cards, handing back the SAME card object for a tile whose card did not change since
 * the last call. The worker answers with new objects on every page and every re-arrangement, and the
 * grid keeps a card's DOM by the object it was drawn from: rebuilt each time, every card on the page
 * was drawn again at each new page (the flicker on Recently added's See all and in a chat).
 */
export function stableCards<T, C extends StableCard>(make: (tile: T) => C): (tiles: readonly T[]) => C[] {
    let kept = new Map<string, C>()
    const same = (a: C, b: C) =>
        a.title === b.title &&
        a.facts === b.facts &&
        a.item.key === b.item.key &&
        a.item.thumb === b.item.thumb &&
        a.item.cover === b.item.cover &&
        a.item.size === b.item.size &&
        a.item.duration === b.item.duration &&
        a.item.name === b.item.name &&
        a.item.chat === b.item.chat &&
        JSON.stringify(a.item.poster) === JSON.stringify(b.item.poster)
    return (tiles) => {
        const next = new Map<string, C>()
        const out = tiles.map((tile) => {
            const card = make(tile)
            const before = kept.get(card.key)
            const use = before && same(before, card) ? before : card
            next.set(card.key, use)
            return use
        })
        kept = next
        return out
    }
}

