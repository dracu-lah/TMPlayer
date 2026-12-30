// What stands between an address and the Chats page or Choose chats: while the PIN is asked for, the
// page is not mounted at all, so nothing of it is read or drawn.
import { createEffect, createMemo, onCleanup, Show, untrack, type Component } from 'solid-js'
import { Dynamic } from 'solid-js/web'
import { useNavigate } from '@solidjs/router'
import { locked, picker } from '../accounts'
import { addedMode, chatsGated } from '../store'
import { chatsHidden, chatsWay, passChatsPin } from './chatsMode'
import { holdPlace } from './scrollPlace'

export function ChatsGate(props: { page: Component; choosing?: boolean }) {
    const navigate = useNavigate()
    // Choose chats before the account ever answered is its setup: no PIN for as long as this page is up.
    const setup = !!props.choosing && untrack(addedMode) === 'unanswered'
    // Hidden takes the Chats page away. Choose chats stays, from Settings and Home's empty card.
    const away = () => !props.choosing && chatsHidden()
    const open = () => setup || chatsWay() === 'open' || (!!props.choosing && chatsHidden())
    createEffect(() => {
        if (away()) navigate('/', { replace: true })
    })
    // Never over the profile picker, nor before the first setup has sent the page on.
    const ask = createMemo(() => !open() && !away() && !locked() && !picker() && !chatsGated())
    createEffect(() => {
        if (!ask()) return
        const abort = new AbortController()
        // A Back to here keeps the page's place until the PIN is in.
        holdPlace(true)
        onCleanup(() => (holdPlace(false), abort.abort()))
        const leave = () => !abort.signal.aborted && !untrack(locked) && navigate('/', { replace: true })
        passChatsPin(abort.signal).then((ok) => ok || leave(), leave)
    })
    return (
        <Show when={open()}>
            <Dynamic component={props.page} />
        </Show>
    )
}
