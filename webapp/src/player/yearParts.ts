/** `line` cut before its year, so a narrow screen shortens the name and keeps the year. */
export function yearParts(line: string): [name: string, year: string] {
    const m = /^(.*\S)(\s\(\d{4}\))$/s.exec(line)
    return m ? [m[1]!, m[2]!] : [line, '']
}

/** Whether the poster lookup has anything to add: a renamed video shows its own name unless a title was picked for it. */
export function asksMatch(posters: boolean, show: string | null, renamed: string | null, picked: boolean): boolean {
    return posters && show === null && (renamed === null || picked)
}
