// Designed cover v2 (T0.14): tone-on-tone gradient from NameColour (ui/colour.ts PAIRS and
// pairIndexOf), one large initial in Manrope ExtraBold anchored to the end edge at low contrast
// (or null -> play glyph fallback when the name has no letters), and the cleaned title set as a
// TitleMark at the foot across 16:9, 2:3 and hero sizes.
import { PAIRS, pairIndexOf } from '../ui/colour.ts'
import { markPlain, markStep, markText } from '../ui/titleMark.ts'

const FIRST_LETTER = /\p{L}\p{M}*/u

export interface CoverSpec {
    pair: readonly [string, string]
    background: string
    /** First letter + combining marks upper-cased, or null when the name has only digits, emoji or symbols. */
    initial: string | null
    title: string
    step: number
    plain: boolean
}

/** CoverArt.pairIndex: which NameColour pair `title` wears, shared with the native apps. */
export function pairIndex(title: string): number {
    return pairIndexOf(markText(title ?? ''))
}

/** The tone-on-tone NameColour pair `[lightStop, deepStop]` for `title`. */
export function coverPair(title: string): readonly [string, string] {
    return PAIRS[pairIndex(title)]!
}

/**
 * The single large initial for `title`: first Unicode letter (with its combining marks), upper
 * case, or null when `title` has no letters (digits or emoji alone), in which case the cover draws
 * a play glyph fallback.
 */
export function coverInitial(title: string | null | undefined): string | null {
    const cleaned = markText(title ?? '')
    const m = FIRST_LETTER.exec(cleaned)
    return m ? m[0].toUpperCase() : null
}

/** The cover as a CSS background: tone-on-tone diagonal gradient with a soft top-start light. */
export function coverBackground(title: string): string {
    const [start, end] = coverPair(title)
    return `radial-gradient(circle at 15% 12%, rgba(255, 255, 255, .10), transparent 85%), linear-gradient(135deg, ${start}, ${end})`
}

/** Complete v2 designed cover description for 16:9 cards, 2:3 posters and hero backdrops. */
export function coverSpec(title: string): CoverSpec {
    const cleaned = markText(title ?? '')
    return {
        pair: coverPair(title),
        background: coverBackground(title),
        initial: coverInitial(title),
        title: cleaned,
        step: markStep(cleaned),
        plain: markPlain(cleaned),
    }
}
