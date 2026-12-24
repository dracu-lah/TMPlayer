import { dot } from './dot.ts'

/**
 * What a line of facts says where it does not fit (the apps' shorterFacts): `line` with the facts in
 * `leastFirst` dropped whole, one more each time, so no number is ever cut. At least one fact stays.
 */
export function shorterFacts(line: string, leastFirst: readonly string[]): string[] {
    let facts = line.split('·').map((f) => f.trim()).filter(Boolean)
    return leastFirst.flatMap((drop) => {
        if (facts.length < 2 || !facts.includes(drop)) return []
        facts = facts.filter((f) => f !== drop)
        return [facts.join(dot)]
    })
}
