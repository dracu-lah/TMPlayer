// The labels a versions list wears, in the order their meanings are read: the source first, then the
// format, then the colour range, each once, in the order a copy first shows it. Mirrors the apps'
// `copyTagNotes` (ui Copies.kt), over the facts `copyFacts` reads off each copy (WebRules).
const SOURCES: Record<string, string> = {
    'WEB-DL': 'web_dl', WEBRip: 'webrip', 'Blu-ray': 'bluray', HDTV: 'hdtv', HDRip: 'hdrip', DVD: 'dvd',
}
const CODECS: Record<string, string> = { HEVC: 'hevc', 'H.264': 'h264', AV1: 'av1', VP9: 'vp9', XviD: 'old_codec', DivX: 'old_codec' }
const RANGES: Record<string, string> = { 'Dolby Vision': 'dolby_vision', 'HDR10+': 'hdr', HDR10: 'hdr', HDR: 'hdr' }

/** One meaning to show: the catalog key, and the label itself where the line names it. */
export interface TagNote {
    key: `detail.copy_tag_${string}`
    tag: string
}

const own = (table: Record<string, string>, word: string) => (Object.prototype.hasOwnProperty.call(table, word) ? table[word] : null)

export function tagNotes(facts: readonly (readonly string[])[]): TagNote[] {
    const out: TagNote[] = []
    const seen = new Set<string>()
    for (const table of [SOURCES, CODECS, RANGES]) {
        for (const copy of facts) {
            for (const word of copy) {
                const name = own(table, word)
                if (!name) continue
                // The two lines that name their label say one each; every other line once.
                const id = name === 'hdr' || name === 'old_codec' ? `${name} ${word}` : name
                if (seen.has(id)) continue
                seen.add(id)
                out.push({ key: `detail.copy_tag_${name}`, tag: word })
            }
        }
    }
    return out
}
