// The release days New releases reads on the web: taken from the poster answers this browser already
// keeps (the cards ask them), never looked up for this, and kept here so the row stands on the next
// visit. Posters and details off drops them all.
import * as z from 'zod/mini'
import { api } from '../tg/rpc'
import { settings } from '../store'
import type { ReleaseDays, VideoItem } from '../tg/types'
import { askOf, keptAnswer, keptExtras } from './posters'

const KEY = 'tmplayer-release-days'
const KEPT_MAX = 2_000
/** Kept answers read at once. */
const AT_ONCE = 32

const text = z.nullable(z.string().check(z.maxLength(10)))
const DAY = z.object({ id: z.string().check(z.maxLength(40)), show: z.boolean(), released: text, seasons: z.array(z.object({ number: z.number(), airDate: text })) })

/** What was stored is outside data: a row that does not hold up is dropped. */
function stored(): ReleaseDays[] {
    try {
        const raw: unknown = JSON.parse(localStorage.getItem(KEY) ?? '[]')
        return Array.isArray(raw) ? raw.slice(0, KEPT_MAX).flatMap((r) => z.safeParse(DAY, r).data ?? []) : []
    } catch {
        return []
    }
}

export const releaseDays = (): ReleaseDays[] => (settings().posters ? stored() : [])

async function rowOf(item: VideoItem): Promise<ReleaseDays | null> {
    const ask = askOf(item)
    const found = ask && (await keptAnswer(ask))
    if (!found?.match) return null
    const extras = found.kind === 'show' ? await keptExtras(found, null) : null
    return {
        id: `${item.chatId}:${item.messageId}`,
        show: found.kind === 'show',
        released: typeof found.released === 'string' ? found.released.slice(0, 10) : null,
        seasons: (extras?.seasonList ?? []).slice(0, 100).map((s) => ({ number: s.number, airDate: s.airDate?.slice(0, 10) ?? null })),
    }
}

/** Reads the days of the videos listed so far. True when any changed. */
export async function learnReleases(): Promise<boolean> {
    try {
        if (!settings().posters) {
            localStorage.removeItem(KEY)
            return false
        }
        const before = stored()
        const next = new Map(before.map((r) => [r.id, r]))
        const items = await api.releaseAsks()
        for (let i = 0; i < items.length; i += AT_ONCE) {
            const rows = await Promise.all(items.slice(i, i + AT_ONCE).map(async (item) => ({ item, row: await rowOf(item).catch(() => null) })))
            for (const { item, row } of rows) {
                // "Wrong match" with nothing picked: the day it had goes too.
                if (row) next.set(row.id, row)
                else if (!askOf(item)) next.delete(`${item.chatId}:${item.messageId}`)
            }
        }
        const now = JSON.stringify([...next.values()].slice(-KEPT_MAX))
        if (now === JSON.stringify(before)) return false
        localStorage.setItem(KEY, now)
        return true
    } catch {
        return false
    }
}
