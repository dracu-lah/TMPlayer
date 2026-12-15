// Where the sponsor state is kept: localStorage, one record (sponsorRules.RECORD_KEY), read and
// written inside try/catch (a private window, blocked site data or a full disk throw). When storage
// refuses, the session keeps the state in memory so the ladder still holds until the tab closes. A
// device's own state: the same on every profile, kept when signing out, never synced.
import { RECORD_KEY, stateOf, textOf, type SponsorState } from './sponsorRules.ts'

export interface Keeper {
    read(): SponsorState
    write(state: SponsorState): void
}

/** `open` hands the storage (or throws, or returns null where there is none). */
export function keeper(open: () => Pick<Storage, 'getItem' | 'setItem'> | null): Keeper {
    // What the session knows when storage will not say: the last state written.
    let memory: string | null = null
    return {
        read() {
            try {
                const store = open()
                if (store) return stateOf(store.getItem(RECORD_KEY))
            } catch {
                /* the session's copy stands in */
            }
            return stateOf(memory)
        },
        write(state) {
            const text = textOf(state)
            memory = text
            try {
                open()?.setItem(RECORD_KEY, text)
            } catch {
                /* kept for this session only */
            }
        },
    }
}
