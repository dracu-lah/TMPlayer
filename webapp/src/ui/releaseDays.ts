// The release days New releases reads (screens/releases.ts), as they are kept in localStorage: one
// list per profile, capped, and outside data when read back. Pure, so it runs under node --test.
import * as z from 'zod/mini'
import type { ReleaseDays } from '../tg/types'
import { scopedKey } from './accountBook.ts'

export const KEPT_MAX = 2_000
/** A stored text longer than this is not ours. */
const TEXT_MAX = 2_000_000

export const daysKey = (prefix: string) => scopedKey(prefix, 'tmplayer-release-days')

const text = z.nullable(z.string().check(z.maxLength(10)))
const DAY = z.object({ id: z.string().check(z.maxLength(40)), show: z.boolean(), released: text, seasons: z.array(z.object({ number: z.number(), airDate: text })) })

/** A row that does not hold up is dropped; garbage is no days at all. */
export function parseDays(stored: string | null): ReleaseDays[] {
    if (!stored || stored.length > TEXT_MAX) return []
    try {
        const raw: unknown = JSON.parse(stored)
        return Array.isArray(raw) ? raw.slice(-KEPT_MAX).flatMap((r) => z.safeParse(DAY, r).data ?? []) : []
    } catch {
        return []
    }
}

/** The newest KEPT_MAX, as stored. */
export const encodeDays = (days: readonly ReleaseDays[]) => JSON.stringify(days.slice(-KEPT_MAX))

/** A sign out: the profile's days go. */
export function forgetDays(storage: Pick<Storage, 'removeItem'>, prefix: string) {
    storage.removeItem(daysKey(prefix))
}
