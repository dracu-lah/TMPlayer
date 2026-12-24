/** `line` cut before its year, so a narrow screen shortens the name and keeps the year. */
export function yearParts(line: string): [name: string, year: string] {
    const m = /^(.*\S)(\s\(\d{4}\))$/s.exec(line)
    return m ? [m[1]!, m[2]!] : [line, '']
}
