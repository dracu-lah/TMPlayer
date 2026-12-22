import { createEffect, createSignal, on, onCleanup, Show } from 'solid-js'
import { Dynamic } from 'solid-js/web'
import { loadLogo, type Extras } from '../screens/posters'
import { createLogoSlot, type LogoSlotView } from './titleLogoSlot'
import { markable, markPlain, markStep, markText } from './titleMark'

/** The ink's contrast against the page a logo needs to keep its own colours (ui LogoScan.reads). */
export const MIN_CONTRAST = 2.7
export const LIGHT_PAGE = 0.9
export const DARK_PAGE = 0.007
/** The share of the ink that has to stand out. */
const READING_SHARE = 0.4

/** [light] is the luminance 40 % of the ink is above, [shade] the one 40 % is below. */
export interface LogoTone {
    light: number
    shade: number
}

export function reads(tone: LogoTone, ground: number): boolean {
    return (tone.light + 0.05) / (ground + 0.05) >= MIN_CONTRAST || (ground + 0.05) / (tone.shade + 0.05) >= MIN_CONTRAST
}

/** Alpha values at or below this threshold (out of 255) are transparent export margin dust (LOGO_TRIM_ALPHA). */
export const TRIM_ALPHA = 8

const SCAN_CACHE_MAX = 256

export interface LogoCrop {
    x: number
    y: number
    w: number
    h: number
}

export interface LogoPixelScan {
    tone: LogoTone | null
    crop: LogoCrop | null
}

/**
 * Single-pass alpha and luminance scan over RGBA pixels: counts solid pixels (`alpha > 127`) by their
 * relative luminance and finds the tight bounding box of non-transparent pixels (`alpha > TRIM_ALPHA`)
 * so padded PNG margins are trimmed without a second pass.
 */
export function scanLogoPixels(px: ArrayLike<number>, width: number, height: number): LogoPixelScan {
    if (width <= 0 || height <= 0 || px.length < width * height * 4) return { tone: null, crop: null }
    const linear = Array.from({ length: 256 }, (_, i) => (i / 255 <= 0.04045 ? i / 255 / 12.92 : ((i / 255 + 0.055) / 1.055) ** 2.4))
    const counts = new Array<number>(1024).fill(0)
    let solid = 0
    let minX = width
    let minY = height
    let maxX = -1
    let maxY = -1
    let idx = 0
    for (let y = 0; y < height; y++) {
        for (let x = 0; x < width; x++) {
            const alpha = px[idx + 3]
            if (alpha > TRIM_ALPHA) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                if (alpha > 127) {
                    const luminance = 0.2126 * linear[px[idx]] + 0.7152 * linear[px[idx + 1]] + 0.0722 * linear[px[idx + 2]]
                    counts[Math.min(1023, Math.floor(luminance * 1023))]++
                    solid++
                }
            }
            idx += 4
        }
    }
    // The luminance with [share] of the solid ink below it.
    const below = (share: number) => {
        let seen = 0
        for (let step = 0; step < counts.length; step++) {
            seen += counts[step]
            if (seen > solid * share) return step / 1023
        }
        return 1
    }
    const tone = solid > 0 ? { light: below(1 - READING_SHARE), shade: below(READING_SHARE) } : null
    const hasInk = maxX >= minX && maxY >= minY
    const w = hasInk ? maxX - minX + 1 : width
    const h = hasInk ? maxY - minY + 1 : height
    const crop = hasInk && (w < width - 2 || h < height - 2) ? { x: minX, y: minY, w, h } : null
    return { tone, crop }
}

interface CachedScan {
    tone: LogoTone | null
    cropped: string | null
}

const scanned = new Map<string, CachedScan>()

/**
 * A film's or show's name as its title logo from TMDB where it has one, the apps' TitleArt: a
 * logo shaped placeholder while the answer or the picture is on its way, the logo once it has
 * loaded, and the name in type once it is clear there is none (no match, TMDB has none, it would
 * not load) or after CEILING_MS (keeping `.title-logo-slot` reserved while a late logo may still
 * arrive). With `pending` false and no logo known (lookups off, no match) the name is there at
 * once and no placeholder is ever drawn. Reused across slides, a new `name` starts its own wait.
 * A logo that would not read on the page is set in the page's ink, as the apps do, and transparent PNG margins are trimmed on decode. The heading always
 * reads out as the name.
 */
export function TitleLogo(props: { name: string; pending: boolean; extras: Extras | null | undefined; class: string; level: 1 | 2 }) {
    const [tone, setTone] = createSignal<LogoTone | null>(null)
    const [cropped, setCropped] = createSignal<string | null>(null)
    const [state, setState] = createSignal<LogoSlotView>({ src: null, waiting: false, slot: false })
    const controller = createLogoSlot<Extras>(setState, loadLogo)
    onCleanup(() => controller.dispose())
    createEffect(() => {
        controller.update({ name: props.name, pending: props.pending, extras: props.extras })
    })
    createEffect(
        on(
            () => state().src,
            (src) => {
                const key = props.extras?.logo ?? src
                const hit = key ? scanned.get(key) : undefined
                setTone(hit?.tone ?? null)
                setCropped(hit?.cropped ?? null)
            },
        ),
    )
    const inked = (ground: number) => {
        const found = tone()
        return !!found && !reads(found, ground)
    }
    return (
        <Dynamic component={props.level === 1 ? 'h1' : 'h2'} class={props.class} classList={{ 'title-logo-slot': state().slot }} aria-label={props.name}>
            <Show
                when={state().src}
                fallback={
                    <Show when={state().waiting} fallback={<NameMark name={props.name} />}>
                        <span class="title-logo-skeleton" aria-hidden="true" />
                    </Show>
                }
            >
                <img
                    class="title-logo"
                    classList={{ bright: inked(LIGHT_PAGE), dark: inked(DARK_PAGE) }}
                    src={cropped() ?? state().src!}
                    alt=""
                    decoding="async"
                    onLoad={(e) => {
                        if (cropped()) return
                        const key = props.extras?.logo ?? state().src
                        const res = inspectLogo(e.currentTarget, key)
                        setTone(res.tone)
                        if (res.cropped) setCropped(res.cropped)
                    }}
                    onError={() => controller.fail()}
                />
            </Show>
        </Dynamic>
    )
}

/**
 * The name where there is no logo, set as the apps' TitleMark: Manrope ExtraBold as written, stepped by
 * length, two lines at most, balanced. A name with nothing to set (emoji alone) stays plain text.
 */
function NameMark(props: { name: string }) {
    return (
        <Show when={markable(props.name)} fallback={props.name}>
            <span class="title-mark" dir="auto" data-step={markStep(markText(props.name))} classList={{ plain: markPlain(props.name) }}>
                {markText(props.name)}
            </span>
        </Show>
    )
}

/** Measures a loaded logo's luminance and trims transparent PNG margins in one canvas pass. */
function inspectLogo(img: HTMLImageElement, cacheKey: string | null): CachedScan {
    if (cacheKey) {
        const hit = scanned.get(cacheKey)
        if (hit) return hit
    }
    try {
        const natW = img.naturalWidth
        const natH = img.naturalHeight
        if (natW <= 0 || natH <= 0) return { tone: null, cropped: null }
        const w = Math.min(500, natW)
        const h = Math.max(1, Math.round((w * natH) / natW))
        const canvas = document.createElement('canvas')
        canvas.width = w
        canvas.height = h
        const g = canvas.getContext('2d', { willReadFrequently: true })
        if (!g) return { tone: null, cropped: null }
        g.drawImage(img, 0, 0, w, h)
        const { tone, crop } = scanLogoPixels(g.getImageData(0, 0, w, h).data, w, h)
        let cropped: string | null = null
        if (crop) {
            const sx = Math.max(0, Math.floor((crop.x * natW) / w))
            const sy = Math.max(0, Math.floor((crop.y * natH) / h))
            const sw = Math.min(natW - sx, Math.max(1, Math.ceil((crop.w * natW) / w)))
            const sh = Math.min(natH - sy, Math.max(1, Math.ceil((crop.h * natH) / h)))
            const out = document.createElement('canvas')
            out.width = sw
            out.height = sh
            const og = out.getContext('2d')
            if (og) {
                og.drawImage(img, sx, sy, sw, sh, 0, 0, sw, sh)
                cropped = out.toDataURL('image/png')
            }
        }
        const entry: CachedScan = { tone, cropped }
        if (cacheKey) {
            if (scanned.size >= SCAN_CACHE_MAX) {
                const oldest = scanned.keys().next().value
                if (oldest !== undefined) scanned.delete(oldest)
            }
            scanned.set(cacheKey, entry)
        }
        return entry
    } catch {
        return { tone: null, cropped: null }
    }
}
