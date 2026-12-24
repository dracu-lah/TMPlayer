// Videos across every chat for some words: the one engine of the Search page, which the Chats page's search uses too.
import { createResource, createSignal, onCleanup } from 'solid-js'
import { call } from '../tg/rpc'
import { onBackOnline } from '../net'
import { addedIds, addedMode, addedView, follows, progress } from '../store'

/**
 * `words` are what is searched (blank asks nothing); `everyChat` widens one ask to every chat.
 * `reading` says how far the read of the added chats has got.
 */
export function useVideoSearch(words: () => string | undefined, everyChat: () => boolean = () => false) {
    // The added chats are read one by one (2026-12-06): how far the read has got, told to the
    // status line at most once a second (it is a polite live region), and the read of the words
    // before is stopped the moment other words are asked.
    const [reading, setReading] = createSignal<{ read: number; total: number } | null>(null)
    let asking: AbortController | null = null
    let toldAt = 0
    const [results, { refetch, mutate }] = createResource(
        () => {
            const q = words()?.trim()
            // The added chats travel with every ask, even one the gate itself did not change (a watched tick): `addedView()` is cheap.
            return q ? ([q, addedMode(), [...(addedIds() ?? [])].join(), follows().through.join(), everyChat()] as const) : false
        },
        // A search names the video the viewer is after, so the size floor stands aside for it (as the apps' chat search).
        async ([q, , , , wide]) => {
            asking?.abort()
            const ask = new AbortController()
            asking = ask
            setReading(null)
            toldAt = 0
            const view = { minBytes: 0, maxBytes: Number.MAX_SAFE_INTEGER, added: addedView(), ...(await progress()) }
            const first = await call('search', [q, view, wide], {
                signal: ask.signal,
                onEvent: (e) => {
                    const ev = e as { kind?: string; read?: unknown; total?: unknown }
                    if (ev?.kind !== 'searchProgress' || asking !== ask) return
                    const read = Number(ev.read)
                    const total = Number(ev.total)
                    if (!Number.isFinite(read) || !Number.isFinite(total) || total <= 0) return
                    const now = Date.now()
                    if (now - toldAt < 1_000 && read < total) return
                    toldAt = now
                    setReading({ read: Math.min(read, total), total })
                },
            })
            // The release spellings (HX98) once this answer is on screen: the large release-named files join it, and a failure leaves it as it is.
            if (first.spellingsPending) {
                // Only while this ask is the newest, so an older ask's answer never lands over a newer one.
                call('search', [q, view, wide, true], { signal: ask.signal }).then(
                    (more) => asking === ask && mutate(more),
                    () => undefined,
                )
            }
            return first
        },
    )
    onCleanup(() => asking?.abort())
    onBackOnline(() => results.error && refetch())
    return { results, reading, refetch }
}
