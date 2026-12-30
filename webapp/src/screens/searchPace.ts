// When the search asks Telegram: after a rest in the typing, once per words, and once by itself when
// a short flood wait has ended. Kept apart from Solid so `node --test` runs it with fake timers.
import { MAX_FLOOD_WAIT_S } from '../retry.ts'
import { floodSeconds } from '../tg/flood.ts'

/** The rest after a letter before the words are searched; a remote's letters come further apart than a keyboard's. */
export const settleMs = (tv: boolean) => (tv ? 600 : 500)

/** Words handed on once the typing rests (`type`), or at once (`now`). */
export function createSettle(apply: (words: string) => void, ms: number) {
    let timer: ReturnType<typeof setTimeout> | undefined
    let waiting = false
    const cancel = () => {
        clearTimeout(timer)
        waiting = false
    }
    return {
        cancel,
        /** Whether a letter is still resting. */
        typing: () => waiting,
        type(words: string) {
            cancel()
            waiting = true
            timer = setTimeout(() => {
                waiting = false
                apply(words)
            }, ms)
        },
        now(words: string) {
            cancel()
            apply(words)
        },
    }
}

/**
 * What one search is, as a string, so that the same words and the same chats ask nothing again
 * (a space typed at the end, another of the address's values changing); false for no words.
 */
export function searchKey(words: string | undefined, ...rest: unknown[]): string | false {
    const trimmed = words?.trim()
    return trimmed ? JSON.stringify([trimmed, ...rest]) : false
}

/**
 * The one run of the latest search after a flood wait. `begin` at the start of every ask (it says
 * whether this is that run), `failed` when an ask fails, `cancel` when the words go or the page is
 * left. A wait over a minute, or the run being refused too, is left to Try again.
 */
export function createFloodRetry(retry: () => void) {
    let timer: ReturnType<typeof setTimeout> | undefined
    let firing = false
    const cancel = () => {
        clearTimeout(timer)
        firing = false
    }
    return {
        cancel,
        begin(): boolean {
            const auto = firing
            cancel()
            return auto
        },
        failed(e: unknown, auto: boolean) {
            cancel()
            const seconds = floodSeconds(e as { message?: string; text?: string; seconds?: number })
            if (auto || !seconds || seconds > MAX_FLOOD_WAIT_S) return
            // Half a second past it, so Telegram's clock has run out too.
            timer = setTimeout(() => {
                // Taken by the next `begin`, which the retry may reach only after it returns.
                firing = true
                retry()
            }, seconds * 1000 + 500)
        },
    }
}
