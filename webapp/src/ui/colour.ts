// The colour a name wears where there is no picture: a chat with no photo, an account with none,
// and T0.15's subtle page tint from a 16 px CORS-safe canvas average of the shown artwork.
// The same eight pairs and the same hash as the apps' core/NameColour.kt; keep the two alike, or
// a chat is one colour here and another in the apps, which reads as a bug.

/**
 * Eight hand-tuned dark pairs, the lighter stop first. White on either stop is 6.9:1 or better.
 * The dark stop sits 65% of the way back toward the light one rather than near black (2026-10-31:
 * a fallback gradient read as plain black on an OLED screen); keep this list and the Kotlin one
 * in `core/src/pureMain/kotlin/com/tmplayer/data/NameColour.kt` alike.
 */
export const PAIRS: readonly (readonly [string, string])[] = [
    ['#34397A', '#292D64'],
    ['#145A5A', '#10494A'],
    ['#6A2A5E', '#54214B'],
    ['#7A3524', '#60291C'],
    ['#245C34', '#1C492A'],
    ['#1F4A7E', '#183A66'],
    ['#4A3680', '#3A2A67'],
    ['#6B5719', '#554514'],
]

/**
 * The name as the hash reads it: the ends trimmed, runs of blanks as one space, lower case. A
 * blank is one of the four characters spelt out here and not `\s`, which would take in a no-break
 * space that Kotlin's own rule leaves alone.
 */
function key(name: string | null | undefined): string {
    const text = name ?? ''
    let out = ''
    let blank = false
    // By code unit, as Kotlin reads a String: a surrogate pair's two halves are copied in turn,
    // which comes to the same string.
    for (let i = 0; i < text.length; i++) {
        const c = text[i]
        if (c === ' ' || c === '\t' || c === '\n' || c === '\r') {
            blank = true
            continue
        }
        if (blank && out.length > 0) out += ' '
        blank = false
        out += c
    }
    return out.toLowerCase()
}

/** Which of the [PAIRS] a name wears: 0 until PAIRS.length, never negative. */
export function pairIndexOf(name: string | null | undefined): number {
    const text = key(name)
    // FNV-1a over the UTF-16 code units, low byte then high, in 32 bit arithmetic (Math.imul).
    let h = 0x811c9dc5 | 0
    for (let i = 0; i < text.length; i++) {
        const code = text.charCodeAt(i)
        h = Math.imul(h ^ (code & 0xff), 0x01000193)
        h = Math.imul(h ^ (code >>> 8), 0x01000193)
    }
    h = h ^ (h >>> 16)
    const size = PAIRS.length
    return ((h % size) + size) % size
}

/** The pair a name wears, the lighter stop first. */
export function pairOf(name: string | null | undefined): readonly [string, string] {
    return PAIRS[pairIndexOf(name)]
}

/**
 * The CSS background the name's stand-in wears: its gradient with the same soft light in the top
 * start corner the apps draw, so a chat without a photo looks the same in the browser.
 */
export function nameArt(name: string | null | undefined): string {
    const [light, deep] = pairOf(name)
    return (
        `radial-gradient(circle at 15% 10%, rgba(255, 255, 255, .10), rgba(255, 255, 255, 0) 85%),` +
        ` linear-gradient(135deg, ${light}, ${deep})`
    )
}

// ---- T0.15: ArtTint (16 px CORS-safe canvas average + clamped 8 % page tint) ----

export const ART_TINT_SAMPLE = 16
export const ART_TINT_BLEND = 0.08
export const ART_TINT_MIN_CHROMA = 0.06
export const ART_TINT_MAX_CHROMA = 0.55
export const ART_TINT_DARK_L_MIN = 0.25
export const ART_TINT_DARK_L_MAX = 0.45
export const ART_TINT_LIGHT_L_MIN = 0.60
export const ART_TINT_LIGHT_L_MAX = 0.80

const TINT_CACHE_MAX = 128
const sampledImages = new Map<string, [number, number, number] | null>()

/** Averages an RGBA byte buffer into 0..255 `[r, g, b]`, or null when empty or transparent. */
export function averagePixels(data: ArrayLike<number> | null | undefined): [number, number, number] | null {
    if (!data || data.length < 4) return null
    let rSum = 0
    let gSum = 0
    let bSum = 0
    let wSum = 0
    let anyRgb = false
    for (let i = 0; i + 3 < data.length; i += 4) {
        const r = data[i]!
        const g = data[i + 1]!
        const b = data[i + 2]!
        const a = data[i + 3]!
        if (!Number.isFinite(r) || !Number.isFinite(g) || !Number.isFinite(b) || !Number.isFinite(a)) continue
        if ((r | g | b) !== 0) anyRgb = true
        if (a > 16) {
            const w = a / 255
            rSum += r * w
            gSum += g * w
            bSum += b * w
            wSum += w
        }
    }
    if (wSum <= 0) {
        if (!anyRgb) return null
        let count = 0
        for (let i = 0; i + 3 < data.length; i += 4) {
            const r = data[i]!
            const g = data[i + 1]!
            const b = data[i + 2]!
            if (!Number.isFinite(r) || !Number.isFinite(g) || !Number.isFinite(b)) continue
            rSum += r
            gSum += g
            bSum += b
            count++
        }
        if (count <= 0) return null
        wSum = count
    }
    return [
        Math.min(255, Math.max(0, Math.round(rSum / wSum))),
        Math.min(255, Math.max(0, Math.round(gSum / wSum))),
        Math.min(255, Math.max(0, Math.round(bSum / wSum))),
    ]
}

function parseHexRgb(hex: string): [number, number, number] | null {
    const clean = hex.trim().replace(/^#/, '')
    const full = clean.length === 3 ? [...clean].map((c) => c + c).join('') : clean
    if (!/^[0-9a-fA-F]{6}$/.test(full)) return null
    return [parseInt(full.slice(0, 2), 16), parseInt(full.slice(2, 4), 16), parseInt(full.slice(4, 6), 16)]
}

function rgbToHsl(r255: number, g255: number, b255: number): [number, number, number] {
    const r = r255 / 255
    const g = g255 / 255
    const b = b255 / 255
    const max = Math.max(r, g, b)
    const min = Math.min(r, g, b)
    const l = (max + min) / 2
    if (max === min) return [0, 0, l]
    const d = max - min
    const s = l > 0.5 ? d / (2 - max - min) : d / (max + min)
    let h = 0
    if (max === r) h = (g - b) / d + (g < b ? 6 : 0)
    else if (max === g) h = (b - r) / d + 2
    else h = (r - g) / d + 4
    return [h * 60, s, l]
}

function hslToRgb(hDeg: number, s: number, l: number): [number, number, number] {
    const h = (((hDeg % 360) + 360) % 360) / 360
    if (s <= 0) {
        const v = Math.round(l * 255)
        return [v, v, v]
    }
    const q = l < 0.5 ? l * (1 + s) : l + s - l * s
    const p = 2 * l - q
    const hue2rgb = (t: number) => {
        let tt = t
        if (tt < 0) tt += 1
        if (tt > 1) tt -= 1
        if (tt < 1 / 6) return p + (q - p) * 6 * tt
        if (tt < 1 / 2) return q
        if (tt < 2 / 3) return p + (q - p) * (2 / 3 - tt) * 6
        return p
    }
    return [
        Math.round(hue2rgb(h + 1 / 3) * 255),
        Math.round(hue2rgb(h) * 255),
        Math.round(hue2rgb(h - 1 / 3) * 255),
    ]
}

function toHex([r, g, b]: readonly [number, number, number]): string {
    return (
        '#' +
        [r, g, b]
            .map((v) => Math.min(255, Math.max(0, Math.round(v))).toString(16).padStart(2, '0'))
            .join('')
    )
}

/**
 * Clamps `rgb`'s chroma and lightness and blends 8 % over `backgroundHex` (`ui/components/ArtTint.kt`).
 * Returns `backgroundHex` unchanged in pure black (`'black'`), for grey/low-chroma art, or on bad input.
 */
export function artTint(
    rgb: readonly [number, number, number] | null | undefined,
    backgroundHex: string,
    mode: 'dark' | 'light' | 'black' = 'dark',
): string {
    const bg = parseHexRgb(backgroundHex)
    if (!bg) return backgroundHex
    const normalizedBg = toHex(bg)
    if (mode === 'black' || !rgb || rgb.length < 3) return normalizedBg
    const [r, g, b] = rgb
    if (!Number.isFinite(r) || !Number.isFinite(g) || !Number.isFinite(b)) return normalizedBg
    const [h, s, l] = rgbToHsl(
        Math.min(255, Math.max(0, r)),
        Math.min(255, Math.max(0, g)),
        Math.min(255, Math.max(0, b)),
    )
    if (!Number.isFinite(h) || !Number.isFinite(s) || !Number.isFinite(l) || s < ART_TINT_MIN_CHROMA) {
        return normalizedBg
    }
    const clampedS = Math.min(ART_TINT_MAX_CHROMA, Math.max(0, s))
    const clampedL =
        mode === 'light'
            ? Math.min(ART_TINT_LIGHT_L_MAX, Math.max(ART_TINT_LIGHT_L_MIN, l))
            : Math.min(ART_TINT_DARK_L_MAX, Math.max(ART_TINT_DARK_L_MIN, l))
    const [tr, tg, tb] = hslToRgb(h, clampedS, clampedL)
    return toHex([
        bg[0] + (tr - bg[0]) * ART_TINT_BLEND,
        bg[1] + (tg - bg[1]) * ART_TINT_BLEND,
        bg[2] + (tb - bg[2]) * ART_TINT_BLEND,
    ])
}

export interface SampleCanvasContext {
    drawImage(image: unknown, dx: number, dy: number, dw: number, dh: number): void
    getImageData(sx: number, sy: number, sw: number, sh: number): { data: ArrayLike<number> }
}

/**
 * Averages a 16x16 canvas draw of `img` when CORS-readable, or returns null (no tint) when the
 * image is unloaded, broken or cross-origin tainted (`SecurityError` on `getImageData`).
 */
export function sampleImageAverage(
    img: { complete?: boolean; naturalWidth?: number; naturalHeight?: number; currentSrc?: string; src?: string } | null | undefined,
    makeContext?: (size: number) => SampleCanvasContext | null,
): [number, number, number] | null {
    if (!img || !img.complete || (img.naturalWidth ?? 0) <= 0 || (img.naturalHeight ?? 0) <= 0) return null
    const cacheKey = img.currentSrc || img.src || ''
    if (cacheKey && sampledImages.has(cacheKey)) return sampledImages.get(cacheKey) ?? null
    try {
        const ctx: SampleCanvasContext | null =
            makeContext?.(ART_TINT_SAMPLE) ??
            (typeof document !== 'undefined'
                ? (() => {
                      const canvas = document.createElement('canvas')
                      canvas.width = ART_TINT_SAMPLE
                      canvas.height = ART_TINT_SAMPLE
                      return canvas.getContext('2d', { willReadFrequently: true }) as SampleCanvasContext | null
                  })()
                : null)
        if (!ctx) return null
        ctx.drawImage(img, 0, 0, ART_TINT_SAMPLE, ART_TINT_SAMPLE)
        const avg = averagePixels(ctx.getImageData(0, 0, ART_TINT_SAMPLE, ART_TINT_SAMPLE).data)
        if (cacheKey) {
            if (sampledImages.size >= TINT_CACHE_MAX) {
                const first = sampledImages.keys().next().value
                if (first !== undefined) sampledImages.delete(first)
            }
            sampledImages.set(cacheKey, avg)
        }
        return avg
    } catch {
        // Cross-origin tainted canvas throws SecurityError on getImageData: fall back to no tint.
        if (cacheKey) sampledImages.set(cacheKey, null)
        return null
    }
}
