// The sponsor flow's one host, in the page's shell: notes the first launch, tells the rules whether a
// video plays, draws the sheet when something opens it (as a chunk of its own, fetched on the first
// open) and, after a video was watched to the end and the player is closed, asks once through the
// shared clock (the apps' "finished video, back on the list"). Never over a playing video, never
// while another window is up, never twice in a run, never in a PIN profile or on the TV skin.
import { createEffect, lazy, onCleanup, onMount, Show } from 'solid-js'
import { useLocation } from '@solidjs/router'
import { claim, finishedWatch, noteLaunch, openSponsor, setPlaying, sponsorOpen } from './sponsor'

const SponsorSheet = lazy(() => import('./SponsorSheet'))

/** A moment after the player closes, so the sheet never arrives with the page still moving. */
const AFTER_PLAYER_MS = 900

export function SponsorLayer() {
    const location = useLocation()
    const playing = () => location.pathname.startsWith('/watch/')
    onMount(noteLaunch)
    createEffect(() => setPlaying(playing()))

    // A watch finished: ask once the player is closed, if the rule and the screen allow it.
    let handled = 0
    let timer = 0
    createEffect(() => {
        const finished = finishedWatch()
        const isPlaying = playing()
        clearTimeout(timer)
        if (finished === handled || isPlaying) return
        timer = window.setTimeout(() => {
            // Another window is up (a question, the profiles, the UPI code): try again at the next watch.
            if (document.querySelector('dialog[open]')) return
            handled = finished
            if (claim('FinishedVideo')) openSponsor('FinishedVideo', false)
        }, AFTER_PLAYER_MS)
    })

    onCleanup(() => clearTimeout(timer))

    return (
        <Show when={sponsorOpen()}>
            {(open) => <SponsorSheet open={open()} />}
        </Show>
    )
}
