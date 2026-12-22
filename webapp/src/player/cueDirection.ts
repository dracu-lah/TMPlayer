// Right to left subtitle lines that would be laid out left to right: core's CueDirection.kt, for the
// page, which does not load the Kotlin rules (the worker does). cueDirection.test.ts holds the two
// to the same answers, so change both together.

const MARK = '\u200F'
const RIGHT_TO_LEFT = /[\u0590-\u08FF\uFB1D-\uFDFF\uFE70-\uFEFC]/
const LETTER = /^\p{L}$/u
const WORD = /^[\p{L}\p{Nd}]$/u
const SPACE = /^\s$/u
const DIRECTION_MARK = /[\u200E\u200F\u061C\u202A-\u202E\u2066-\u2069]/
const SURROGATE = /[\uD800-\uDFFF]/

/** What is drawn of WebVTT text: not the `<i>` and `<v Name>` tags. */
const visible = (text: string) => text.replace(/<[^>]*(>|$)/g, '')

function mostlyRightToLeft(cue: string): boolean {
    if (!RIGHT_TO_LEFT.test(cue)) return false
    let right = 0
    let left = 0
    for (const ch of visible(cue).split('')) {
        if (!LETTER.test(ch)) continue
        if (RIGHT_TO_LEFT.test(ch)) right++
        else left++
    }
    return right > left
}

function markLine(line: string): string {
    if (line.includes('&rlm;') || line.includes('&lrm;')) return line
    const chars = visible(line).split('')
    if (chars.some((ch) => DIRECTION_MARK.test(ch))) return line
    const first = chars.find((ch) => LETTER.test(ch))
    let last = ' '
    // The last character before the closing punctuation.
    let word = ' '
    for (const ch of chars) {
        if (SPACE.test(ch)) continue
        last = ch
        if (WORD.test(ch)) word = ch
        else if (SURROGATE.test(ch)) word = ' '
    }
    const front = first !== undefined && !RIGHT_TO_LEFT.test(first) ? MARK : ''
    const punctuation = !WORD.test(last) && !SPACE.test(last) && !SURROGATE.test(last)
    const latin = /[0-9]/.test(word) || (LETTER.test(word) && !RIGHT_TO_LEFT.test(word))
    return front + line + (punctuation && latin ? MARK : '')
}

/** `cue` (WebVTT text) with its marks put in; the same string when it needs none. */
export function markCue(cue: string): string {
    return mostlyRightToLeft(cue) ? cue.split('\n').map(markLine).join('\n') : cue
}
