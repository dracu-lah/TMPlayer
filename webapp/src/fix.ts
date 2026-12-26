// "Fix this video" on the web (the apps' VideoFix, 2026-12-05): one sheet for the name, the match
// (automatic, a TMDB title the viewer picks, or none) and an opt in report. Pure, so what Save does
// is tested once (fix.test.ts) and the sheet (ui/FixSheet.tsx) only draws it.
import { cleanTitle, saveOf } from './rename.ts'
import type { Pick } from './pick.ts'

/** Which title a video is: worked out from its name, the viewer's pick, or none at all. */
export type Match = { kind: 'auto' } | { kind: 'pick'; pick: Pick } | { kind: 'none' }

export const AUTO: Match = { kind: 'auto' }

/** What the stores hold, read as the apps read it: "No match" beats a pick, a pick beats automatic. */
export function matchOf(pick: Pick | undefined, none: boolean): Match {
    if (none) return { kind: 'none' }
    return pick ? { kind: 'pick', pick } : AUTO
}

export function sameMatch(a: Match, b: Match): boolean {
    if (a.kind !== b.kind) return false
    return a.kind !== 'pick' || (b.kind === 'pick' && a.pick.id === b.pick.id && a.pick.kind === b.pick.kind)
}

export interface Plan {
    /** `save` a new title, `reset` back to the file name, null to leave the name as it is. */
    rename: 'save' | 'reset' | null
    /** The match to write, or null to leave it as it was (a save never changes it by itself). */
    match: Match | null
}

/**
 * What Save writes. `field` is the name field, `shown` the title on show when the sheet opened,
 * `fileTitle` what the file name reads as, `renamed` the viewer's own title where there is one.
 * The field typed back to the file's own reading on a renamed video is "Use the file name".
 */
export function planOf(field: string, shown: string, fileTitle: string, renamed: string | undefined, start: Match, now: Match): Plan {
    const typed = cleanTitle(field)
    let rename = saveOf(field, shown, renamed)
    if (renamed && typed !== null && typed === cleanTitle(fileTitle)) rename = 'reset'
    // Not renamed, and the field reads as the file does: there is nothing to rename to.
    if (!renamed && typed !== null && typed === cleanTitle(fileTitle)) rename = null
    return { rename, match: sameMatch(start, now) ? null : now }
}

/** Whether Save has anything to write (a report alone is sent without a write). */
export const changes = (plan: Plan): boolean => plan.rename !== null || plan.match !== null

/**
 * The title "Use the caption" puts in the name field, or null when the choice is not offered: `caption`
 * is what the apps' rule reads in the post (VideoFix.captionTitle, "" for no caption), and a field that
 * already holds it has nothing to take.
 */
export function captionChoice(caption: string | null | undefined, field: string): string | null {
    const title = cleanTitle(caption ?? '')
    return title !== null && title !== cleanTitle(field) ? title : null
}

/**
 * Whether "Tell the developer the right title" can be ticked: the field holds a title of the viewer's
 * own, not the file's reading (the same words say nothing about a wrong reading).
 */
export function canReport(field: string, fileTitle: string): boolean {
    const typed = cleanTitle(field)
    const file = cleanTitle(fileTitle)
    return typed !== null && (file === null || typed.toLowerCase() !== file.toLowerCase())
}
