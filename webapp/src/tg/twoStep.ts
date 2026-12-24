// The account's two-step password, proven to Telegram for "Forgot the PIN?" (forgotten-pin.md). Both
// calls only read (account.getPassword, account.getPasswordSettings): nothing in Telegram changes.
// The password goes into the SRP answer and nowhere else: it is never logged, kept or put in an error.
//
// Telegram says yes to any text when the account has no two-step password, so `hasPassword` is read
// before the check and again after it, and both must be true. The account that answers must be the
// one the PIN belongs to. Every other doubt is thrown or answered as a no.

export interface TwoStepClient {
    getMe(): Promise<{ id: number }>
    call(query: { _: string; password?: unknown }): Promise<unknown>
}

export type Proof = 'right' | 'wrong' | 'notOn' | 'other'

const hasPassword = (answer: unknown) => (answer as { hasPassword?: unknown } | null)?.hasPassword === true
const textOf = (e: unknown) => String((e as { text?: unknown } | null)?.text ?? '')

/** Whether two-step verification is on, and for which account; null when the account changed meanwhile. */
export async function twoStepOn(tg: TwoStepClient): Promise<{ id: number; on: boolean } | null> {
    const id = (await tg.getMe()).id
    const on = hasPassword(await tg.call({ _: 'account.getPassword' }))
    return (await tg.getMe()).id === id ? { id, on } : null
}

export async function provePassword<P>(tg: TwoStepClient, srp: (request: P, password: string) => Promise<unknown>, password: string, expectedId: number): Promise<Proof> {
    if ((await tg.getMe()).id !== expectedId) return 'other'
    for (let again = false; ; again = true) {
        const request = await tg.call({ _: 'account.getPassword' })
        if (!hasPassword(request)) return 'notOn'
        const check = await srp(request as P, password)
        try {
            await tg.call({ _: 'account.getPasswordSettings', password: check })
            break
        } catch (e) {
            if (textOf(e) === 'PASSWORD_HASH_INVALID') return 'wrong'
            // Telegram's challenge ran out between the two calls: one new one.
            if (textOf(e) !== 'SRP_ID_INVALID' || again) throw e
        }
    }
    if (!hasPassword(await tg.call({ _: 'account.getPassword' }))) return 'notOn'
    return (await tg.getMe()).id === expectedId ? 'right' : 'other'
}
