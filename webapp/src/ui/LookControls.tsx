// The subtitle look's free controls (T15), the same on the Subtitles page and in the player's sheet:
// a sample frame with a line on it that can be dragged up and down, and sliders for the size, the
// height, the box's opacity and the edge's opacity. The look's arithmetic is player/look.ts.
import { t } from '../i18n'
import {
    boxColour, boxOpacity, COLOUR_HEX, edgeOpacity, edgeShadow, bottomFraction, positionNow, POSITION_MAX, SIZE_MAX, SIZE_MIN, sizeFraction, sizeNow,
    withEdge, withPosition, withSize, type SubtitleLook,
} from '../player/look'

/** The sample line is drawn this much larger than the player's own fraction, so a small frame still reads. */
const LEGIBLE = 1.5

/** The line the picture will get, as a frame the width of its column: its height is the whole figure of the look. */
export function LookPreview(props: { look: SubtitleLook; onLook?: (l: SubtitleLook) => void }) {
    let frame!: HTMLDivElement
    const place = (e: PointerEvent) => {
        if (!props.onLook) return
        const box = frame.getBoundingClientRect()
        if (box.height <= 0) return
        props.onLook(withPosition(props.look, ((box.bottom - e.clientY) / box.height) * 100))
    }
    return (
        <div
            ref={frame}
            class="look-frame"
            classList={{ drag: !!props.onLook }}
            role={props.onLook ? 'img' : undefined}
            aria-label={props.onLook ? t('subtitles.preview_drag') : undefined}
            aria-hidden={props.onLook ? undefined : 'true'}
            onPointerDown={(e) => {
                if (!props.onLook) return
                frame.setPointerCapture?.(e.pointerId)
                place(e)
            }}
            onPointerMove={(e) => {
                if (e.buttons & 1 && frame.hasPointerCapture?.(e.pointerId)) place(e)
            }}
        >
            <div class="look-frame-band" />
            <span
                class="look-frame-line"
                style={{
                    bottom: `${bottomFraction(props.look) * 100}%`,
                    'font-size': `${sizeFraction(props.look) * 100 * LEGIBLE}cqh`,
                    color: COLOUR_HEX[props.look.colour],
                    background: boxColour(props.look),
                    'text-shadow': edgeShadow(props.look),
                }}
            >
                {t('subtitles.preview')}
            </span>
        </div>
    )
}

function Slider(props: { id: string; title: string; value: number; min: number; max: number; step: number; figure: string; hint?: string; disabled?: boolean; onInput: (v: number) => void }) {
    return (
        <div class="look-slider">
            <label for={props.id}>{props.title}</label>
            <output for={props.id}>{props.figure}</output>
            <input
                id={props.id}
                type="range"
                min={props.min}
                max={props.max}
                step={props.step}
                value={props.value}
                disabled={props.disabled}
                aria-valuetext={props.figure}
                onInput={(e) => props.onInput(Number(e.currentTarget.value))}
            />
            {props.hint ? <p class="look-hint">{props.hint}</p> : null}
        </div>
    )
}

const pct = (v: number) => t('subtitles.box_percent', { percent: v })

/** The four sliders and the note on the video's own black bars. */
export function LookSliders(props: { look: SubtitleLook; onLook: (l: SubtitleLook) => void; idPrefix?: string }) {
    const id = (name: string) => `${props.idPrefix ?? 'look'}-${name}`
    return (
        <div class="look-sliders">
            <Slider id={id('size')} title={t('subtitles.size')} value={sizeNow(props.look)} min={SIZE_MIN} max={SIZE_MAX} step={5} figure={pct(sizeNow(props.look))} onInput={(v) => props.onLook(withSize(props.look, v))} />
            <Slider
                id={id('height')}
                title={t('subtitles.position')}
                value={positionNow(props.look)}
                min={0}
                max={POSITION_MAX}
                step={1}
                figure={pct(positionNow(props.look))}
                hint={t('subtitles.position_hint')}
                onInput={(v) => props.onLook(withPosition(props.look, v))}
            />
            <Slider id={id('box')} title={t('subtitles.box_darkness')} value={boxOpacity(props.look)} min={0} max={100} step={5} figure={pct(boxOpacity(props.look))} onInput={(v) => props.onLook({ ...props.look, box: v })} />
            <Slider
                id={id('edge')}
                title={t('subtitles.edge_opacity')}
                value={edgeOpacity(props.look)}
                min={0}
                max={100}
                step={5}
                figure={pct(edgeOpacity(props.look))}
                hint={t('subtitles.edge_opacity_hint')}
                disabled={props.look.edge === 'none'}
                onInput={(v) => props.onLook(withEdge(props.look, v))}
            />
            <p class="look-hint">{t('subtitles.bars_note')}</p>
        </div>
    )
}
