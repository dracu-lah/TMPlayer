/** A folder path as a module specifier prefix: forward slashes (Windows gives `D:\a\b\`) and one trailing slash. */
export function importDir(path: string): string {
    const slashed = path.replaceAll('\\', '/')
    return slashed.endsWith('/') ? slashed : `${slashed}/`
}
