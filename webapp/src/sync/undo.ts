/**
 * The dates an Undo puts entries back with (core's HistoryEdits.undo). One whose removal a sync has
 * written is dated now, or the file's removal takes it again; the dates keep the old order. One whose
 * removal has not gone out keeps its date, so it never beats another device's newer one. `syncedAt`
 * is when the last sync that wrote the file began, 0 with sync off.
 */
export function undoTimes(entries: readonly { time: number; removedAt?: number }[], syncedAt: number, now: number): number[] {
    const sent = entries.map((e, i) => i).filter((i) => (entries[i].removedAt ?? Number.MAX_SAFE_INTEGER) <= syncedAt)
    sent.sort((a, b) => entries[a].time - entries[b].time)
    const times = entries.map((e) => e.time)
    const from = Math.max(now - sent.length, syncedAt) + 1
    sent.forEach((i, n) => (times[i] = from + n))
    return times
}
