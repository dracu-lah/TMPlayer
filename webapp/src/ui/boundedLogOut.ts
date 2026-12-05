// The logout with an end (GitHub #25): a worker that never answers, or a line that will not come up,
// must not leave Sign out waiting for good. Whatever happens the wait ends after `waitMs`, and the
// sign out goes on on this device only. Pure: the page passes the call.

/**
 * Runs `call` (Telegram's logout) for at most `waitMs`. True only when it answered and did not say
 * `false`; a timeout, a refusal and a call that throws (even synchronously) are all false. A late
 * answer lands nowhere. Never rejects.
 */
export async function boundedLogOut(call: () => Promise<unknown> | unknown, waitMs: number): Promise<boolean> {
    let timer: ReturnType<typeof setTimeout> | undefined
    const told = await Promise.race([
        Promise.resolve()
            .then(call)
            .then(
                (ok) => ok !== false,
                () => false,
            ),
        new Promise<boolean>((resolve) => {
            timer = setTimeout(() => resolve(false), Math.max(0, Number.isFinite(waitMs) ? waitMs : 0))
        }),
    ])
    clearTimeout(timer)
    return told
}
