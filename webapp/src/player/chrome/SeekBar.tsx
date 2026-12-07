// The seek bar and the preview card over it (the apps' SeekBar and StoryboardPreview's SeekPreview).
import { SEEK_SHORT } from '../playerKeys'
import { createEffect, createMemo, createSignal, For, on, onCleanup, Show } from 'solid-js'
import { t } from '../../i18n'
import type { Frames } from '../storyboard'
import { cardLeft, cardSize, GIVE_UP_MS } from '../seekpreview'
import { faceOf, nearHint, pickFrame, type FrameRing } from '../previewFrames'
import { fineRate } from '../extras'
import { clock } from './parts'

/**
 * The seek bar: the played run in the accent over the buffered run, a thumb that grows while
 * held, and over it the preview card for the time under the pointer or the finger, or the TV's
 * place after an arrow press ([PreviewCard], StoryboardPreview's SeekPreview). The seek lands on
 * release.
 */
export function SeekBar(props: {
    time: () => number
    duration: () => number
    buffered: () => number
    frames: () => Frames | null
    /** The player's own frames of what it showed (ownframes.ts); null on the TV layout or with the switch off. */
    ring: () => FrameRing | null
    /** Telegram's storyboard is on its way: the card shimmers a moment before it shows the time alone. */
    framesComing: () => boolean
    /** Preview pictures (Settings); off, the card is the time alone. */
    pictures: () => boolean
    /** The TV's place after an arrow press, for the card; null otherwise. */
    peek: () => number | null
    tv: boolean
    dragTime: () => number | null
    setDragTime: (s: number | null) => void
    onSeek: (s: number) => void
    /** A key on the bar: the one stepper (seekStepper.ts) answers, so a held arrow neither storms nor skips the video's pace. */
    onStep?: (forward: boolean, repeat: boolean) => void
    phone: boolean
    /** The chapter starts, drawn as gaps in the bar. */
    marks: () => number[]
    /** The chapter's name for a time, for the preview card. */
    chapterAt: (s: number) => string | null
}) {
    let bar!: HTMLDivElement
    const [hoverX, setHoverX] = createSignal<number | null>(null)
    const [barWidth, setBarWidth] = createSignal(0)
    const fraction = (s: number) => (props.duration() ? Math.max(0, Math.min(1, s / props.duration())) : 0)
    const timeAt = (clientX: number) => {
        const r = bar.getBoundingClientRect()
        setBarWidth(r.width)
        return Math.max(0, Math.min(1, (clientX - r.left) / r.width)) * props.duration()
    }
    const xOf = (clientX: number) => clientX - bar.getBoundingClientRect().left
    let dragging = false
    // A finger moving off the bar slows the drag to a half and a quarter (FineScrub): the bar's position is its own, not the finger's.
    let fine = { x: 0, last: 0, y: 0 }
    const [slow, setSlow] = createSignal(1)
    const down = (e: PointerEvent) => {
        if (!props.duration() || e.button > 0) return
        dragging = true
        bar.setPointerCapture(e.pointerId)
        const r = bar.getBoundingClientRect()
        fine = { x: e.clientX, last: e.clientX, y: r.top + r.height / 2 }
        setSlow(1)
        props.setDragTime(timeAt(e.clientX))
        if (e.pointerType === 'mouse') setHoverX(xOf(e.clientX))
        e.stopPropagation()
    }
    const move = (e: PointerEvent) => {
        if (dragging) {
            if (e.pointerType === 'mouse') props.setDragTime(timeAt(e.clientX))
            else {
                const rate = fineRate(e.clientY - fine.y)
                const r = bar.getBoundingClientRect()
                fine.x = Math.max(r.left, Math.min(r.right, fine.x + (e.clientX - fine.last) * rate))
                fine.last = e.clientX
                setSlow(rate)
                props.setDragTime(timeAt(fine.x))
            }
        }
        if (e.pointerType === 'mouse') {
            setBarWidth(bar.getBoundingClientRect().width)
            setHoverX(xOf(e.clientX))
        }
    }
    const up = () => {
        if (!dragging) return
        dragging = false
        const s = props.dragTime()
        if (s !== null) props.onSeek(s)
        props.setDragTime(null)
        setSlow(1)
    }
    const played = () => fraction(props.dragTime() ?? props.time())
    const ahead = () => fraction(props.buffered())
    // Where the card points: the finger while dragging, else the pointer.
    const at = createMemo(() => {
        const d = props.dragTime()
        if (d !== null) return { time: d, x: fraction(d) * (barWidth() || bar?.clientWidth || 0) }
        const x = hoverX()
        if (x === null || !props.duration()) return null
        const w = barWidth() || bar.clientWidth
        return { time: (Math.max(0, Math.min(w, x)) / w) * props.duration(), x }
    })
    // The TV's arrows: the card over the new place for a moment.
    const card = createMemo(() => {
        const a = at()
        if (a) return a
        const p = props.peek()
        if (p === null || !props.duration()) return null
        return { time: p, x: fraction(p) * (barWidth() || bar?.clientWidth || 0) }
    })
    return (
        <div
            ref={bar}
            class="pc-bar"
            classList={{ thick: hoverX() !== null || props.dragTime() !== null }}
            role="slider"
            tabIndex={0}
            aria-label={t('web.seek_bar')}
            aria-valuemin={0}
            aria-valuemax={Math.round(props.duration())}
            aria-valuenow={Math.round(props.time())}
            aria-valuetext={`${clock(props.time())} / ${clock(props.duration())}`}
            onPointerDown={down}
            onPointerMove={move}
            onPointerUp={up}
            onPointerCancel={up}
            onPointerLeave={(e) => e.pointerType === 'mouse' && !dragging && setHoverX(null)}
            onKeyDown={(e) => {
                if (e.key !== 'ArrowLeft' && e.key !== 'ArrowRight') return
                e.preventDefault()
                e.stopPropagation()
                if (props.onStep) props.onStep(e.key === 'ArrowRight', e.repeat)
                else props.onSeek(props.time() + (e.key === 'ArrowRight' ? SEEK_SHORT : -SEEK_SHORT))
            }}
        >
            <div class="pc-track">
                <Show when={ahead() > played()}>
                    <div class="pc-buffered" style={{ width: `${ahead() * 100}%` }} />
                </Show>
                <div class="pc-played" style={{ width: `${played() * 100}%` }} />
                <For each={props.marks()}>{(m) => <span class="pc-mark" style={{ left: `${fraction(m) * 100}%` }} />}</For>
            </div>
            <div class="pc-thumb" style={{ left: `${played() * 100}%` }} />
            <Show when={card()}>
                {(k) => (
                    <PreviewCard
                        time={() => k().time}
                        x={() => k().x}
                        barWidth={() => barWidth() || bar.clientWidth}
                        duration={props.duration}
                        frames={props.frames}
                        ring={props.ring}
                        framesComing={props.framesComing}
                        pictures={props.pictures}
                        phone={props.phone}
                        tv={props.tv}
                        chapter={() => props.chapterAt(k().time)}
                        slow={slow}
                    />
                )}
            </Show>
        </div>
    )
}

/**
 * The seek bar's card (StoryboardPreview's SeekPreview, TP2): 16:9 at a standard size with the time
 * in a chip at its foot, showing only a real frame of the video ([pickFrame]): Telegram's storyboard
 * tile, or a frame the player drew of what it showed ([FrameRing]). A frame of another moment, the
 * nearest one, is dimmed with its own time in a hint ("≈ 0:41"); with no frame at all the chip shows
 * the time alone, never the video's thumbnail standing in for the moment. While the storyboard is on
 * its way the card shimmers, for [GIVE_UP_MS] at most.
 */
function PreviewCard(props: {
    time: () => number
    x: () => number
    barWidth: () => number
    duration: () => number
    frames: () => Frames | null
    ring: () => FrameRing | null
    framesComing: () => boolean
    pictures: () => boolean
    phone: boolean
    tv: boolean
    chapter: () => string | null
    slow: () => number
}) {
    const size = createMemo(() => {
        const w = props.barWidth()
        if (props.tv) {
            const width = Math.round(Math.max(240, Math.min(400, w * 0.22)))
            return { width, height: Math.round((width * 9) / 16) }
        }
        return cardSize(props.phone, w)
    })
    const left = () => cardLeft(props.x(), size().width, props.barWidth(), props.phone ? 16 : 0)
    const pick = createMemo(() => {
        if (!props.pictures()) return null
        const f = props.frames()
        return pickFrame(props.time() * 1000, props.duration() * 1000, f ? f.frames : null, props.ring())
    })
    const face = () => faceOf(pick())
    const tile = createMemo(() => {
        const p = pick()
        const f = props.frames()
        if (!p || p.source !== 'tile' || !f) return null
        const { width, height } = size()
        // Letterboxed: the tile's own shape inside the 16:9 card.
        const scale = Math.min(width / f.width, height / f.height)
        return {
            width: `${Math.round(f.width * scale)}px`,
            height: `${Math.round(f.height * scale)}px`,
            'background-image': `url(${f.url})`,
            'background-size': `${f.spriteWidth * scale}px ${f.spriteHeight * scale}px`,
            'background-position': `${-p.x * scale}px ${-p.y * scale}px`,
        }
    })
    const own = () => {
        const p = pick()
        return p && p.source === 'own' ? p.url : null
    }
    // The storyboard still coming: a shimmer for a moment, then the time alone.
    const [late, setLate] = createSignal(false)
    createEffect(
        on(props.framesComing, (coming) => {
            setLate(false)
            if (!coming) return
            const id = window.setTimeout(() => setLate(true), GIVE_UP_MS)
            onCleanup(() => clearTimeout(id))
        }),
    )
    const waiting = () => props.pictures() && face() === 'time' && props.framesComing() && !late()
    return (
        <div class="pc-preview" style={{ left: `${left()}px`, width: `${size().width}px` }} aria-hidden="true" data-face={waiting() ? 'wait' : face()}>
            <Show when={face() !== 'time' || waiting()} fallback={<span class="pc-chip">{clock(props.time())}</span>}>
                <div class="pc-card" classList={{ near: face() === 'nearest' }} style={{ width: `${size().width}px`, height: `${size().height}px` }}>
                    <Show when={tile()} fallback={<Show when={own()} fallback={<div class="pc-card-wait" />}>{(u) => <img class="pc-card-pic" src={u()} alt="" />}</Show>}>
                        {(style) => <div class="pc-card-tile" style={style()} />}
                    </Show>
                    <Show when={face() === 'nearest' && pick()}>{(p) => <span class="pc-near">{nearHint(p(), clock)}</span>}</Show>
                    <span class="pc-chip">{clock(props.time())}</span>
                </div>
            </Show>
            <Show when={props.chapter()}>{(name) => <span class="pc-chapter">{name()}</span>}</Show>
            <Show when={props.slow() < 1}>
                <span class="pc-slow">{t(props.slow() <= 0.25 ? 'player.scrub_quarter' : 'player.scrub_half')}</span>
            </Show>
        </div>
    )
}
