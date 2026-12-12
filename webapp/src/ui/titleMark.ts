// The text mark a title is set as where it has no logo: the rules of ui/.../components/TitleMark.kt (TitleMarkRules),
// mirrored. Change both together.

/** Longest weighted length of each of the first three steps; anything longer is step 3. */
const LIMITS = [14, 28, 48]

const wide = (c: number) =>
    (c >= 0x2e80 && c <= 0x9fff) || (c >= 0x3040 && c <= 0x30ff) || (c >= 0xac00 && c <= 0xd7af) || (c >= 0x1100 && c <= 0x11ff) || (c >= 0xff00 && c <= 0xffef)

/** The name tidied, with a bracketed year at the end left off (a year is not part of the mark). */
export function markText(raw: string): string {
    return raw.trim().replace(/\s+/g, ' ').replace(/\s*[(\[]\s*(?:19|20)\d{2}\s*[)\]]\s*$/, '').trim()
}

/** 0 (short) to 3 (long); a wide character (CJK, Hangul, kana) counts twice. */
export function markStep(text: string): number {
    let weight = 0
    for (const ch of text) weight += wide(ch.codePointAt(0) ?? 0) ? 2 : 1
    const i = LIMITS.findIndex((limit) => weight <= limit)
    return i < 0 ? LIMITS.length : i
}

/** True for scripts that take no negative tracking: joined (Arabic and kin), Indic and Southeast Asian, CJK. */
export function markPlain(text: string): boolean {
    return /[\u0590-\u08FF\u0900-\u0FFF\u1100-\u11FF\u2E80-\u9FFF\u3040-\u30FF\uAC00-\uD7AF\uFB1D-\uFDFF\uFE70-\uFEFF\uFF00-\uFFEF]/.test(text)
}

/** True when there is a letter or digit to set; emoji alone is left to the designed cover. */
export const markable = (text: string) => /[\p{L}\p{N}]/u.test(markText(text))
