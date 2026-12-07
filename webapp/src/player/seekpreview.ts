// The seek bar's preview card (StoryboardPreview.kt's SeekPreview): where it sits and how a
// storyboard's map is read. Which frame it shows is previewFrames.ts. Pure, for the node tests.

/** The card's standard size in CSS pixels: 16:9, 240 by 135 on the desktop layout, 160 by 90 on a phone. */
export function cardSize(phone: boolean, barWidth: number): { width: number; height: number } {
    const wanted = phone ? 160 : 240
    const width = Math.max(96, Math.min(wanted, barWidth > 0 ? barWidth : wanted))
    return { width, height: Math.round((width * 9) / 16) }
}

/**
 * The card's left edge in the bar: centred on `x`, kept whole inside the bar (and on a phone up to
 * `overhang` past each end, into the screen's side gutter).
 */
export function cardLeft(x: number, cardWidth: number, barWidth: number, overhang = 0): number {
    const min = overhang > 0 ? -overhang : 0
    const max = barWidth - cardWidth + overhang
    if (max < min) return (barWidth - cardWidth) / 2
    return Math.max(min, Math.min(max, x - cardWidth / 2))
}

export interface MapFrame {
    t: number
    x: number
    y: number
}

/**
 * A storyboard's map. Telegram writes `frame_width=`, `frame_height=` and then one `seconds,x,y`
 * line per frame; a WebVTT map (a cue a tile, `sprite.jpg#xywh=x,y,w,h`) is read too. Lines that
 * do not parse are skipped. Null where nothing usable is in it.
 */
export function parseStoryboardMap(text: string): { width: number; height: number; frames: MapFrame[] } | null {
    let width = 0
    let height = 0
    const frames: MapFrame[] = []
    const lines = text.split(/\r?\n/)
    let cueStart: number | null = null
    for (const raw of lines) {
        const line = raw.trim()
        if (!line) continue
        if (line.startsWith('frame_width=')) width = Number(line.slice(12)) || 0
        else if (line.startsWith('frame_height=')) height = Number(line.slice(13)) || 0
        else if (line.includes('-->')) cueStart = vttClock(line.split('-->')[0].trim())
        else if (line.includes('#xywh=')) {
            const [x, y, w, h] = line.slice(line.indexOf('#xywh=') + 6).split(',').map(Number)
            if (cueStart !== null && [x, y, w, h].every(Number.isFinite) && w > 0 && h > 0) {
                frames.push({ t: cueStart, x, y })
                if (!width) width = w
                if (!height) height = h
            }
            cueStart = null
        } else if (line.includes(',')) {
            const [t, x, y] = line.split(',').map(Number)
            if ([t, x, y].every(Number.isFinite) && t >= 0 && x >= 0 && y >= 0) frames.push({ t, x, y })
        }
    }
    if (!(width > 0) || !(height > 0) || width > 4096 || height > 4096 || !frames.length) return null
    frames.sort((a, b) => a.t - b.t)
    return { width, height, frames }
}

function vttClock(value: string): number | null {
    const parts = value.split(':').map(Number)
    if (!parts.length || parts.length > 3 || !parts.every(Number.isFinite)) return null
    return parts.reduce((total, p) => total * 60 + p, 0)
}

/** The storyboard still on its way this long after the card came up: the card shows the time alone instead of shimmering. */
export const GIVE_UP_MS = 1500
