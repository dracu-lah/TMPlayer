// A start that fails before Telegram is asked for anything (the worker, its wasm, the storage) used to say "Telegram
// didn't answer", the words for any error nobody mapped: a photo of a TV then pointed at the network. It says what broke.

interface Fault {
    name?: string
    kind?: string
    text?: string
    message?: string
    code?: number
}

const MAX = 160

/** Whether the failure is this browser's and not an answer of Telegram's, whose errors carry a code of their own (rpc.ts gives -1 to a worker that died). */
export function ownFault(e: unknown): boolean {
    const err = e as Fault | null
    return !err?.text && !((err?.code ?? 0) > 0)
}

/** The error as one short line for the screen: its kind and words, with any long number (an account, a phone) taken out. */
export function faultLine(e: unknown): string {
    const err = e as Fault | null
    const words = err?.text ?? err?.message ?? String(e)
    const kind = err?.kind ?? err?.name
    const line = (kind && kind !== 'Error' ? `${kind}: ${words}` : words).replace(/\s+/g, ' ').replace(/\d{6,}/g, '#').trim()
    return line.length > MAX ? `${line.slice(0, MAX)}...` : line
}

/** `ask` once more when the Telegram worker died under it: rpc.ts has already started another. */
export async function onceMore<T>(ask: () => Promise<T>): Promise<T> {
    try {
        return await ask()
    } catch (e) {
        if ((e as Fault | null)?.code !== -1) throw e
        return ask()
    }
}
