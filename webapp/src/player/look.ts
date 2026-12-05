// How subtitles look, and the arithmetic that turns the look into sizes and colours (the app's
// SubtitleStyle, T15). Pure, with no storage and no page, so node --test reaches it; keep.ts stores
// it and re-exports what the screens already import from there.

/** How subtitles look (the app's SubtitleSize, SubtitleColour, SubtitleEdge, SubtitleBox, SubtitlePosition). */
export interface SubtitleLook {
    size: 'small' | 'medium' | 'large' | 'extra_large'
    colour: 'white' | 'yellow' | 'cyan' | 'green' | 'pink'
    edge: 'outline' | 'shadow' | 'none'
    /** The box behind the text, as an opacity in percent, 0 to 100 (the slider; the steps are 0, 35, 60, 80, 100). */
    box: number
    position: 'bottom' | 'raised' | 'high'
    /** The size as a free figure, 50 to 300 per cent of Medium; absent for the preset `size`. */
    sizePercent?: number
    /** How far up the bottom line sits, 0 to 50 per cent of the picture's height; absent for the preset `position`. */
    positionPercent?: number
    /** The outline's or shadow's opacity, 0 to 100 per cent; absent for full. */
    edgePercent?: number
}

export const DEFAULT_LOOK: SubtitleLook = { size: 'medium', colour: 'white', edge: 'outline', box: 0, position: 'bottom' }
export const SIZE_FRACTION = { small: 0.052, medium: 0.065, large: 0.08, extra_large: 0.095 }
export const COLOUR_HEX = { white: '#FFFFFF', yellow: '#FFE14D', cyan: '#5CE6FF', green: '#7CF08A', pink: '#FF9AE0' }
export const BOTTOM_FRACTION = { bottom: 0.08, raised: 0.16, high: 0.26 }

export const SIZE_MIN = 50
export const SIZE_MAX = 300
export const POSITION_MAX = 50
/** The box steps the quick buttons stand for. */
export const BOX_STEPS = [0, 35, 60, 80, 100]

const SIZES = Object.keys(SIZE_FRACTION)
const COLOURS = Object.keys(COLOUR_HEX)
const EDGES = ['outline', 'shadow', 'none']
const POSITIONS = Object.keys(BOTTOM_FRACTION)

const whole = (v: unknown, lo: number, hi: number): number | undefined =>
    typeof v === 'number' && Number.isFinite(v) && v >= lo && v <= hi ? Math.round(v) : undefined

/**
 * A stored look read back: whatever is missing, of the wrong type or out of range falls back to the
 * default (a look from before the sliders has only the steps, which stay as they were), and anything
 * that is not an object is the default look.
 */
export function sanitiseLook(saved: unknown): SubtitleLook {
    if (!saved || typeof saved !== 'object' || Array.isArray(saved)) return { ...DEFAULT_LOOK }
    const s = saved as Record<string, unknown>
    const pick = <T extends string>(v: unknown, all: string[], fallback: T): T => (typeof v === 'string' && all.includes(v) ? (v as T) : fallback)
    const look: SubtitleLook = {
        size: pick(s.size, SIZES, DEFAULT_LOOK.size),
        colour: pick(s.colour, COLOURS, DEFAULT_LOOK.colour),
        edge: pick(s.edge, EDGES, DEFAULT_LOOK.edge),
        box: whole(s.box, 0, 100) ?? DEFAULT_LOOK.box,
        position: pick(s.position, POSITIONS, DEFAULT_LOOK.position),
    }
    const size = whole(s.sizePercent, SIZE_MIN, SIZE_MAX)
    const position = whole(s.positionPercent, 0, POSITION_MAX)
    const edge = whole(s.edgePercent, 0, 100)
    if (size !== undefined) look.sizePercent = size
    if (position !== undefined) look.positionPercent = position
    if (edge !== undefined && edge !== 100) look.edgePercent = edge
    return look
}

/** The size against Medium: 1 at Medium. */
export const sizeScale = (l: SubtitleLook) => (l.sizePercent ? l.sizePercent / 100 : SIZE_FRACTION[l.size] / SIZE_FRACTION.medium)

/** The share of the picture's height a line is given. */
export const sizeFraction = (l: SubtitleLook) => SIZE_FRACTION.medium * sizeScale(l)

/** The size now as a whole per cent, for the slider: the preset's own figure when there is no free one. */
export const sizeNow = (l: SubtitleLook) => Math.min(SIZE_MAX, Math.max(SIZE_MIN, Math.round(sizeScale(l) * 100)))

/** How far up the bottom line sits, as a share of the picture's height. */
export const bottomFraction = (l: SubtitleLook) => (l.positionPercent !== undefined ? l.positionPercent / 100 : BOTTOM_FRACTION[l.position])

/** The height now as a whole per cent from the bottom, for the slider. */
export const positionNow = (l: SubtitleLook) => Math.round(bottomFraction(l) * 100)

/** The box's opacity, 0 to 100. */
export const boxOpacity = (l: SubtitleLook) => Math.min(100, Math.max(0, Number.isFinite(l.box) ? l.box : 0))

/** The edge's opacity, 0 to 100. */
export const edgeOpacity = (l: SubtitleLook) => (l.edgePercent === undefined ? 100 : Math.min(100, Math.max(0, l.edgePercent)))

/** The size as a free figure; 100 is Medium and goes back to the preset, so one look has one form. */
export function withSize(l: SubtitleLook, percent: number): SubtitleLook {
    const p = Math.min(SIZE_MAX, Math.max(SIZE_MIN, Math.round(percent)))
    const { sizePercent: _, ...rest } = l
    return p === 100 ? { ...rest, size: 'medium' } : { ...rest, sizePercent: p }
}

/** The height as a free figure, 0 (the very bottom) to 50 (the middle); a preset's own figure goes back to the preset. */
export function withPosition(l: SubtitleLook, percent: number): SubtitleLook {
    const p = Math.min(POSITION_MAX, Math.max(0, Math.round(percent)))
    const { positionPercent: _, ...rest } = l
    const preset = (Object.keys(BOTTOM_FRACTION) as SubtitleLook['position'][]).find((k) => Math.round(BOTTOM_FRACTION[k] * 100) === p)
    return preset ? { ...rest, position: preset } : { ...rest, positionPercent: p }
}

/** The edge's opacity; full goes back to nothing stored. */
export function withEdge(l: SubtitleLook, percent: number): SubtitleLook {
    const p = Math.min(100, Math.max(0, Math.round(percent)))
    const { edgePercent: _, ...rest } = l
    return p === 100 ? rest : { ...rest, edgePercent: p }
}

/** The text-shadow that draws the edge at its opacity: an outline, a drop shadow, or nothing (also at 0 per cent). */
export function edgeShadow(l: SubtitleLook): string {
    const a = edgeOpacity(l) / 100
    if (l.edge === 'none' || a <= 0) return 'none'
    const k = (alpha: number) => `rgba(0,0,0,${Math.round(alpha * a * 100) / 100})`
    return l.edge === 'outline'
        ? `0 0 3px ${k(1)}, 0 0 3px ${k(1)}, 1px 1px 2px ${k(1)}, -1px -1px 2px ${k(1)}`
        : `2px 2px 4px ${k(0.9)}`
}

/** The box as a CSS colour. */
export const boxColour = (l: SubtitleLook) => `rgba(0,0,0,${boxOpacity(l) / 100})`
