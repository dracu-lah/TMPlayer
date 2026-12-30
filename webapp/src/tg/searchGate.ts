// What stands between a search across chats and Telegram: nothing is sent for a search that has been
// given up, nothing while Telegram's flood wait runs, and a request already answered for these words
// is not sent again (the release spellings, and the run after a wait, ask only what is still missing).
// Kept apart from mtcute so `node --test` runs it.
import { createFloodClock, floodSeconds } from './flood.ts'

/** The requests of one run of one search. */
export interface SearchRun {
    /** `ask`'s answer, from `answered` when this request was answered before. */
    send<T>(key: string, ask: () => Promise<T>): Promise<T>
    /** The flood wait that refused or held back a request of this run, null when none did. */
    flooded(): unknown
}

export function createSearchGate(clock = createFloodClock()) {
    return {
        /** Whole seconds of flood wait left, 0 when none. */
        left: clock.left,
        run(answered: Map<string, unknown>, signal?: AbortSignal): SearchRun {
            let flooded: unknown = null
            return {
                flooded: () => flooded,
                async send<T>(key: string, ask: () => Promise<T>): Promise<T> {
                    if (answered.has(key)) return answered.get(key) as T
                    signal?.throwIfAborted()
                    const left = clock.left()
                    if (left > 0) {
                        const text = `FLOOD_WAIT_${left}`
                        flooded = Object.assign(new Error(text), { text, seconds: left, code: 420 })
                        throw flooded
                    }
                    try {
                        const value = await ask()
                        answered.set(key, value)
                        return value
                    } catch (e) {
                        const seconds = floodSeconds(e as { message?: string; text?: string; seconds?: number })
                        if (seconds) {
                            clock.note(seconds)
                            flooded = e
                        }
                        throw e
                    }
                },
            }
        },
    }
}
