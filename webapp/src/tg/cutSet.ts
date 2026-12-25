// The RAR set of one cut name (core's SplitPieces.lookUpCut): its files are numbered by their own
// headers, never by their place in the chat. Pure, the chat handed in, so a Node test can run it.

import { rarVolumeNumber } from '../stream/rar.ts'

/** Pages of the chat read further to meet every file of the name. */
const CUT_PAGES = 8
/** The whole lookup gives up, joining nothing, after this long. */
const CUT_MS = 30_000

export interface CutChat<F extends { id: string; size: number }> {
    /** The files of the cut name among those read so far. */
    files(): F[]
    /** Whether the chat has no more pages. */
    done(): boolean
    more(): Promise<unknown>
    /** A file's first bytes. */
    head(file: F): Promise<Uint8Array | null>
}

/**
 * The files by their part number. The chat is read to its end (or CUT_PAGES further) before a set
 * is accepted: two sizes claiming one number are two sets. Null then, where `lead` or a second
 * file proves no number, where the chat cannot be read and when CUT_MS runs out.
 */
export async function cutSet<F extends { id: string; size: number }>(lead: F, chat: CutChat<F>, limitMs = CUT_MS): Promise<Map<number, F> | null> {
    let over = false
    const read = async (): Promise<Map<number, F> | null> => {
        const first = await chat.head(lead)
        const own = first && rarVolumeNumber(first)
        if (!own) return null
        for (let round = 0; !over && !chat.done() && round < CUT_PAGES; round++) await chat.more()
        const byNumber = new Map<number, F>()
        for (const file of chat.files()) {
            if (over) return null
            const head = file.id === lead.id ? first : await chat.head(file).catch(() => null)
            const number = head && rarVolumeNumber(head)
            if (!number) continue
            const held = byNumber.get(number)
            if (!held) byNumber.set(number, file)
            else if (held.size !== file.size) return null
        }
        return byNumber.size >= 2 && [...byNumber.values()].some((f) => f.id === lead.id) ? byNumber : null
    }
    let timer: ReturnType<typeof setTimeout> | undefined
    const late = new Promise<null>((resolve) => {
        timer = setTimeout(() => {
            over = true
            resolve(null)
        }, limitMs)
    })
    try {
        return await Promise.race([read(), late])
    } catch {
        return null
    } finally {
        clearTimeout(timer)
    }
}
