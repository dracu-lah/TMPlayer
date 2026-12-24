// Carries what was chosen for an upgraded group to its supergroup (tg/upgrades.ts says which is which): the added
// chat, the star, the chat's filters, the left out mark of a followed folder, and Home's chat rows. The old entries
// stay. Each thing is marked done only once it was really carried, so an old entry that arrives later is still
// carried, and what the viewer takes off the new chat afterwards stays off. Pure, so it runs under `node --test`.

import { chatKey, encodeOrder, parseOrder } from './homeOrder.ts'

export interface UpgradeIo {
    /** What the database holds, not the session's copy, so a write that failed is seen as not made. */
    read(key: string): Promise<unknown>
    /** False when it was not saved. */
    write(key: string, value: unknown): Promise<boolean>
    /** Settings as the page has them now. */
    settings(): Readonly<Record<string, unknown>>
    saveSettings(patch: Record<string, string>): Promise<boolean>
    added(chatId: number): void
    starred(chatId: number): void
    leftOut(chatId: number, followed: string): void
}

const CHANNEL_ZERO = -1_000_000_000_000
const ROWS = ['homeOrder', 'homeOff', 'homeChannelOrder', 'homeChannelsOff'] as const

/** The worker's message, read as untrusted: pairs of a basic group's id and a supergroup's. */
export function cleanLinks(raw: unknown): [number, number][] {
    if (!Array.isArray(raw)) return []
    return raw.flatMap((pair): [number, number][] => {
        const [old, next] = Array.isArray(pair) ? pair : []
        return Number.isSafeInteger(old) && Number.isSafeInteger(next) && old < 0 && old > CHANNEL_ZERO && next < CHANNEL_ZERO ? [[old, next]] : []
    })
}

const marks = (raw: unknown) => new Set(Array.isArray(raw) ? raw.filter((m): m is string => typeof m === 'string') : [])
const object = (raw: unknown) => (raw && typeof raw === 'object' ? (raw as Record<string, unknown>) : null)

/**
 * `me` is the signed in Telegram user. The marks of the profile's own things are the profile's (`upg:`), those of
 * Home's rows are the browser's (`carried:`), as Settings is shared by every profile.
 */
export async function carryUpgrades(links: readonly (readonly [number, number])[], me: number, io: UpgradeIo): Promise<void> {
    for (const [old, next] of links) {
        try {
            await carryChat(old, next, me, io)
            await carryRows(old, next, io)
        } catch (e) {
            console.warn('[upgrades] not carried, tried again next time', e)
        }
    }
}

/**
 * A restore brought these stars back (none was here before): an upgraded group among them is carried again,
 * as the apps clear their marks on a restore. A removal of the new chat's star before now does not stop that.
 */
export async function unmarkRestored(favouritesIn: readonly number[], io: Pick<UpgradeIo, 'read' | 'write'>): Promise<void> {
    for (const id of favouritesIn) {
        const done = marks(await io.read(`upg:${id}`))
        if (done.delete('star')) await io.write(`upg:${id}`, [...done])
    }
}

async function carryChat(old: number, next: number, me: number, io: UpgradeIo) {
    const done = marks(await io.read(`upg:${old}`))
    const before = done.size

    const added = object(await io.read(`added:${old}`))
    if (added && !done.has('added')) {
        if ((await io.read(`added:${next}`)) !== undefined) done.add('added')
        else if (await io.write(`added:${next}`, { ...added, chatId: next })) {
            done.add('added')
            io.added(next)
        }
    }

    const star = object(await io.read(`star:${old}`))
    if (star && !done.has('star')) {
        // `xs:` is the viewer's own removal of a star (store/kv.ts): a later choice than the old chat's.
        const removed = await io.read(`xs:${next}`)
        const later = removed !== undefined && !(typeof removed === 'number' && typeof star.time === 'number' && removed < star.time)
        if ((await io.read(`star:${next}`)) !== undefined || later) done.add('star')
        else if (await io.write(`star:${next}`, { ...star, chatId: next })) {
            done.add('star')
            io.starred(next)
        }
    }

    const view = await io.read(`view:${old}`)
    if (view !== undefined && !done.has('view')) {
        if ((await io.read(`view:${next}`)) !== undefined || (await io.write(`view:${next}`, view))) done.add('view')
    }

    // AddedFolders' text: a line per folder of id, account, the chats left out and the name, by tabs.
    const followed = await io.read('added_folders')
    if (typeof followed === 'string') {
        const marked: string[] = []
        let changed = false
        const lines = followed.split('\n').map((line) => {
            const parts = line.split('\t')
            const out = parts.length < 4 || Number(parts[1]) !== me ? [] : parts[2].split(',')
            const mark = `out:${parts[0]}`
            if (!out.includes(String(old)) || done.has(mark)) return line
            marked.push(mark)
            if (out.includes(String(next))) return line
            changed = true
            return [parts[0], parts[1], [...out, next].join(','), ...parts.slice(3)].join('\t')
        })
        const text = lines.join('\n')
        if (!changed || (await io.write('added_folders', text))) {
            for (const mark of marked) done.add(mark)
            if (changed) io.leftOut(next, text)
        }
    }

    if (done.size > before) await io.write(`upg:${old}`, [...done])
}

async function carryRows(old: number, next: number, io: UpgradeIo) {
    const stored = object(await io.read('settings'))
    if (!stored) return
    const done = marks(await io.read(`carried:${old}`))
    const patch: Record<string, string> = {}
    const marked: string[] = []
    for (const key of ROWS) {
        const saved = parseOrder(stored[key])
        if (done.has(key) || !saved.includes(chatKey(old))) continue
        marked.push(key)
        if (saved.includes(chatKey(next))) continue
        const now = parseOrder(io.settings()[key])
        const at = now.indexOf(chatKey(old))
        if (at >= 0 && !now.includes(chatKey(next))) now.splice(at + 1, 0, chatKey(next))
        patch[key] = encodeOrder(now)
    }
    if (!marked.length || (Object.keys(patch).length && !(await io.saveSettings(patch)))) return
    await io.write(`carried:${old}`, [...done, ...marked])
}
