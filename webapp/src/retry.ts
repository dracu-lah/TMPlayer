// Quiet retries for the lists (core `TransientRetry`): a failure that passes by itself ("Request
// aborted", a timeout, a 5xx, a lost connection, no answer) is tried again after 1, 2, 4, 8 and 16
// seconds (capped at 30, with jitter), at most five times, a short flood wait honoured. The error
// the page shows is the last one, and only after the tries run out.

export const MAX_TRIES = 5
export const CAP_MS = 30_000
export const MAX_FLOOD_WAIT_S = 60

/** The wait before retry number `attempt` (1 is the first): 1, 2, 4, 8, 16 s, held to the cap; `random` in 0..1 takes off up to a quarter. */
export function retryDelay(attempt: number, random = Math.random()): number {
    if (!Number.isFinite(attempt) || attempt <= 0) return 0
    const base = Math.min(1000 * 2 ** Math.min(attempt - 1, 20), CAP_MS)
    const r = Number.isFinite(random) ? Math.min(1, Math.max(0, random)) : 0
    return Math.max(1, Math.round(base - base * 0.25 * (1 - r)))
}

/** Whether a failure's text passes by itself. Anything else (a verdict) is shown at once. */
export function isTransient(raw: string | null | undefined): boolean {
    const text = (raw ?? '').trim()
    if (!text) return true
    if (/FLOOD_WAIT_\d+/.test(text)) return true
    if (/Request aborted/i.test(text)) return true
    if (/\b(?:TDLib|code|error)\D{0,4}5\d\d\b/i.test(text)) return true
    if (/timeout|timed out|connection|network|websocket|fetch|offline/i.test(text)) return true
    // Telegram's names for a definite answer.
    if (/^[A-Z][A-Z0-9_]{3,}$/.test(text) || /[A-Z]{4,}_[A-Z_]+/.test(text)) return false
    if (/\b4\d\d\b/.test(text)) return false
    return true
}

function rawOf(e: unknown): string {
    const err = e as { name?: string; text?: string; message?: string }
    return err?.text ?? err?.message ?? String(e)
}

export interface RetryOptions {
    /** Told each time a wait starts, for the status line ("Connecting…"). */
    onWait?: (ms: number) => void
    sleep?: (ms: number) => Promise<void>
    random?: () => number
    signal?: AbortSignal
}

/** `fn` again after each transient failure, until it answers or the tries run out; then its last error. */
export async function retrying<T>(fn: () => Promise<T>, opts: RetryOptions = {}): Promise<T> {
    const sleep = opts.sleep ?? ((ms: number) => new Promise<void>((done) => setTimeout(done, ms)))
    const random = opts.random ?? Math.random
    for (let failures = 0; ; ) {
        try {
            return await fn()
        } catch (e) {
            if ((e as { name?: string })?.name === 'AbortError' || opts.signal?.aborted) throw e
            const raw = rawOf(e)
            if (!isTransient(raw) || failures >= MAX_TRIES) throw e
            const flood = Number(/FLOOD_WAIT_(\d+)/.exec(raw)?.[1] ?? NaN)
            if (flood > MAX_FLOOD_WAIT_S) throw e
            failures += 1
            const backoff = retryDelay(failures, random())
            const wait = flood > 0 ? Math.max(backoff, flood * 1000 + 1000) : backoff
            opts.onWait?.(wait)
            await sleep(wait)
        }
    }
}
