// Folders added whole: the shape kept in the browser and the rules the page applies itself, without a
// Telegram read. What a folder lets through is core's answer (WebRules followFolders).

/** A folder's members as last read. */
export interface BookFolder {
    id: number
    title: string
    members?: number[]
}

export interface Follows {
    stored: string
    /** The Telegram user id the members were read on; 0 while never read. */
    account: number
    folders: BookFolder[]
    /** The folders followed now, and the chats they show. */
    on: number[]
    through: number[]
}

export const NO_FOLLOWS: Follows = { stored: '', account: 0, folders: [], on: [], through: [] }

/** What the browser kept, or nothing: a value that does not hold up follows no folder. */
export function readFollows(stored: unknown, book: unknown): Follows {
    if (typeof stored !== 'string' || !stored) return NO_FOLLOWS
    const o = (book && typeof book === 'object' ? book : {}) as Record<string, unknown>
    const nums = (v: unknown) => (Array.isArray(v) ? v.filter((n): n is number => Number.isSafeInteger(n)) : [])
    const folders = (Array.isArray(o.folders) ? o.folders : []).flatMap((f): BookFolder[] => {
        const e = (f && typeof f === 'object' ? f : {}) as Record<string, unknown>
        if (!Number.isSafeInteger(e.id) || typeof e.title !== 'string') return []
        return [{ id: e.id as number, title: e.title, ...(Array.isArray(e.members) ? { members: nums(e.members) } : {}) }]
    })
    return { stored, account: Number.isSafeInteger(o.account) ? (o.account as number) : 0, folders, on: nums(o.on), through: nums(o.through) }
}

/**
 * `stored` with another device's folders added as follows of the signed in `me`: only a folder `now`
 * lists under the same number and the same name, so a number gone or used again follows no stranger
 * folder. What either side left out stays left out.
 */
export function withOffered(stored: string, me: number, offered: readonly { id: number; name: string; out: number[] }[], now: readonly BookFolder[]): string {
    const plain = (name: string) => name.replace(/[\t\r\n]+/g, ' ').trim()
    const lines = new Map(stored.split('\n').filter(Boolean).map((line) => [parseInt(line, 10), line]))
    for (const f of offered) {
        const here = now.find((n) => n.id === f.id)
        if (!here || plain(here.title) !== plain(f.name)) continue
        const kept = (lines.get(f.id)?.split('\t')[2] ?? '').split(',').filter(Boolean).map(Number)
        lines.set(f.id, [f.id, me, [...new Set([...f.out, ...kept])].join(','), plain(f.name)].join('\t'))
    }
    return [...lines.values()].join('\n')
}

/**
 * What reading the browser's copy again gives, or null to keep the session's: a change made while
 * reading stands, and storage that refused a write (a full disk) holds values older than the session's.
 */
export async function freshFollows(now: () => Follows, read: () => Promise<[unknown, unknown]>, works: () => boolean): Promise<Follows | null> {
    const was = now()
    if (!works()) return null
    const [stored, book] = await read()
    if (!works() || now() !== was) return null
    const next = readFollows(stored, book)
    return JSON.stringify(next) === JSON.stringify(was) ? null : next
}

/**
 * The picker's Done as the follows can take it at once (core's leavingOut and takingBack): an unticked
 * chat is left out of each followed folder that holds it and leaves the gate, a ticked one is left out
 * no longer. `stored` is AddedFolders' text: id, account, the chats left out and the name, by tabs.
 */
export function applyPicks(now: Follows, ticked: ReadonlySet<number>, unticked: ReadonlySet<number>): Follows {
    const stored = now.stored
        .split('\n')
        .map((line) => {
            const parts = line.split('\t')
            if (parts.length < 4) return line
            const out = new Set(parts[2].split(',').filter(Boolean).map(Number))
            for (const id of now.folders.find((f) => f.id === Number(parts[0]))?.members ?? []) if (unticked.has(id)) out.add(id)
            for (const id of ticked) out.delete(id)
            return [parts[0], parts[1], [...out].join(','), ...parts.slice(3)].join('\t')
        })
        .join('\n')
    const through = now.through.filter((id) => !unticked.has(id))
    return stored === now.stored && through.length === now.through.length ? now : { ...now, stored, through }
}

/**
 * Asks over what is stored and gives the answer only if that stayed the same meanwhile: a switch or
 * an untick made during the ask (here, or in a tab that had the session before) wins, and the ask is
 * made again over it.
 */
export async function overStored<T>(read: () => Promise<Follows>, ask: (now: Follows) => Promise<T>): Promise<T> {
    for (let tries = 1; ; tries++) {
        const now = await read()
        const got = await ask(now)
        if ((await read()).stored === now.stored) return got
        if (tries === 5) throw new Error('the follows keep changing')
    }
}
