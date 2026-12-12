// A Continue watching card's words (HX109), the web twin of the apps' continueLines: an episode is a card for
// its show, the show's name as the title and "S2 E4" as the line; a film, a lesson or anything else keeps its name.
import { dot } from '../ui/dot.ts'

export interface ContinueWords {
    title: string
    /** The episode's code ("S2 E4"), or null where the card is not an episode of a show. */
    line: string | null
}

const escape = (text: string) => text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

/**
 * [name] is what the rules wrote for the card: "S2 E4  ·  Harbour Notes" for an episode ([sample] is the
 * catalog's "S{season} E{episode}" with zeros in it, so the label reads as it does in the viewer's
 * language, a split episode's half letter after it; [rangeSample] is the "S{season} E{first} to E{last}" form of a file holding several). Any other name is returned as it is.
 */
export function continueWords(name: string, sample: string, rangeSample = sample): ContinueWords {
    const pattern = (text: string) => text.split('0').map(escape).join('\\d+')
    const label = `(?:${pattern(sample)}[a-z]?|${pattern(rangeSample)})`
    const at = name.indexOf(dot)
    if (at > 0 && new RegExp(`^${label}$`, 'i').test(name.slice(0, at))) {
        const title = name.slice(at + dot.length).trim()
        if (title) return { title, line: name.slice(0, at) }
    }
    return { title: name, line: null }
}
