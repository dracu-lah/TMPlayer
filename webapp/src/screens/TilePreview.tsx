// A card's preview (TP3, owner 2026-12-08): where Telegram made a storyboard for the video, a card the
// mouse rests on (HOVER_DWELL_MS) or the focus stays on (FOCUS_DWELL_MS; on the TV any focus, else a
// keyboard's) steps through a few of its frames, cut to the card's shape. Reduce motion shows one still
// frame. Not on a phone (a touch opens the card; the seek bar has the pictures), not with Preview
// pictures off, and never anything but the storyboard's two small files: one card at a time, one read
// at a time, nothing read for a card passed over.
import { createSignal, onCleanup, onMount, Show } from 'solid-js'
import { settings } from '../store'
import { form } from '../form'
import { reducedMotion } from '../ui/motion'
import { storyboardFrames, type Frames } from '../player/storyboard'
import { coverTile, cycleTiles, FOCUS_DWELL_MS, HOVER_DWELL_MS, Shelf, stillTile, TILE_STEP_MS, type Tile } from '../player/previewFrames'
import type { Storyboard } from '../tg/types'

const shelf = new Shelf<Storyboard, Frames>(storyboardFrames, (f) => URL.revokeObjectURL(f.url))

/** Rounds of the frames before the preview rests on the one it is at, so a card left focused on a TV stops by itself. */
const ROUNDS = 3

/** The card showing its preview now: a new one stops it. */
let active: (() => void) | null = null

const hoverable = () => typeof matchMedia === 'function' && matchMedia('(hover: hover)').matches

/** Lays the preview over `art` (a card's picture) while its card is pointed at or focused. */
export function TilePreview(props: { storyboard: Storyboard | null | undefined; art: () => HTMLElement | undefined }) {
    const [shown, setShown] = createSignal<{ frames: Frames; tiles: Tile[]; box: [number, number] } | null>(null)
    const [index, setIndex] = createSignal(0)
    let dwell = 0
    let cycle = 0
    let cancel = () => {}

    const stop = () => {
        clearTimeout(dwell)
        clearInterval(cycle)
        cancel()
        cancel = () => {}
        setShown(null)
        if (active === stop) active = null
    }

    const show = (frames: Frames, art: HTMLElement) => {
        if (active !== stop) return
        const still = reducedMotion()
        const one = still ? stillTile(frames.frames) : null
        const tiles = still ? (one ? [one] : []) : cycleTiles(frames.frames)
        if (!tiles.length || !art.clientWidth || !art.clientHeight) return
        setIndex(0)
        setShown({ frames, tiles, box: [art.clientWidth, art.clientHeight] })
        if (tiles.length < 2) return
        let steps = 0
        cycle = window.setInterval(() => {
            if (document.hidden) return
            if (++steps >= tiles.length * ROUNDS) clearInterval(cycle)
            setIndex((i) => (i + 1) % tiles.length)
        }, TILE_STEP_MS)
    }

    const begin = (art: HTMLElement) => {
        const sb = props.storyboard
        if (!sb || !settings().previewPictures) return
        if (active && active !== stop) active()
        active = stop
        cancel = shelf.want(sb.sprite.key, sb, (frames) => show(frames, art))
    }

    const wait = (art: HTMLElement, ms: number) => {
        if (!props.storyboard || !settings().previewPictures || form() === 'phone') return
        stop()
        dwell = window.setTimeout(() => begin(art), ms)
    }

    onMount(() => {
        const art = props.art()
        const card = (art?.closest('.card') as HTMLElement | null) ?? art
        if (!art || !card) return
        const enter = (e: PointerEvent) => e.pointerType === 'mouse' && hoverable() && wait(art, HOVER_DWELL_MS)
        const focus = () => (form() === 'tv' || card.matches(':focus-visible')) && wait(art, FOCUS_DWELL_MS)
        card.addEventListener('pointerenter', enter)
        card.addEventListener('pointerleave', stop)
        card.addEventListener('focusin', focus)
        card.addEventListener('focusout', stop)
        onCleanup(() => {
            card.removeEventListener('pointerenter', enter)
            card.removeEventListener('pointerleave', stop)
            card.removeEventListener('focusin', focus)
            card.removeEventListener('focusout', stop)
        })
    })
    onCleanup(stop)

    const style = () => {
        const s = shown()
        if (!s) return null
        const tile = s.tiles[index() % s.tiles.length]
        const f = s.frames
        const placed = tile && coverTile(tile, f.width, f.height, f.spriteWidth, f.spriteHeight, s.box[0], s.box[1])
        if (!placed) return null
        return {
            'background-image': `url("${f.url}")`,
            'background-size': `${placed.size[0]}px ${placed.size[1]}px`,
            'background-position': `${placed.at[0]}px ${placed.at[1]}px`,
        }
    }
    return <Show when={style()}>{(s) => <div class="card-preview" aria-hidden="true" style={s()} />}</Show>
}
