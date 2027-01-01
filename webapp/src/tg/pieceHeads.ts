// Whole videos named "Name.part001.mkv": one later file of each upload is read (its first bytes),
// and core's PieceHeads keeps the answer, so the grid draws two cards, not one joined video. The
// rule, the reads at once, the retries and the stored form are all core's; this hands it the bytes
// and keeps its answers. Pure, storage and reads handed in, so a Node test can run it.

import type { Rules, Video } from '../rules'

/** A container's marks are in the first bytes; this is what one read asks for. */
export const HEAD_BYTES = 4096
/** A read that has not answered by now frees its place, to be asked again later: mtcute's own timeout is Infinity. */
const READ_MS = 15_000

/** The stored answers, as text. Either call may fail (private browsing): then nothing is kept. */
export interface HeadStore {
    read(): Promise<unknown>
    write(text: string): Promise<unknown>
}

/** A store that does not answer holds the first list up this long at most. */
const STORE_MS = 2_000
/** Done once what was stored is in: no head is read before, or a reload would read them all again. */
let restore: () => Promise<unknown> = () => Promise.resolve()

/** Writes each new answer, and puts what was stored under this session's answers before the first read. */
export function keepHeads(r: Rules, store: HeadStore): void {
    r.onPieceHeads((text) => void store.write(text).catch(() => {}))
    let restored: Promise<unknown> | undefined
    // Not read before it is wanted: opening the database creates it, and the check page leaves none.
    restore = () =>
        (restored ??= Promise.race([
            store.read().then(
                (held) => typeof held === 'string' && r.restorePieceHeads(held),
                () => {},
            ),
            new Promise((resolve) => setTimeout(resolve, STORE_MS)),
        ]))
}

/** Reads the heads `videos` still want. Never fails: what is not read joins by its size. */
export async function readHeads(r: Rules, videos: readonly Video[], read: (video: Video) => Promise<Uint8Array | null>, limitMs = READ_MS): Promise<void> {
    const byId = new Map(videos.map((v) => [v.id, v]))
    const head = async (id: string): Promise<Int8Array | null> => {
        const video = byId.get(id)
        if (!video) return null
        let timer: ReturnType<typeof setTimeout> | undefined
        const late = new Promise<null>((resolve) => (timer = setTimeout(resolve, limitMs, null)))
        try {
            const bytes = await Promise.race([read(video), late])
            if (!bytes) return null
            const first = bytes.subarray(0, HEAD_BYTES)
            return new Int8Array(first.buffer, first.byteOffset, first.byteLength)
        } finally {
            clearTimeout(timer)
        }
    }
    try {
        await restore()
        await r.askPieceHeads([...videos], head)
    } catch (e) {
        console.warn('[rules] piece heads', e)
    }
}
