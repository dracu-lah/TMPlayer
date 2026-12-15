// The settings tiles' hues. Source: ui/src/shared/kotlin/com/tmplayer/ui/theme/TileHues.kt (SettingsHues.of);
// the fills are the `--hue-*` custom properties in styles.css (tileHues.test.ts keeps both in step).

export type TileHueName = 'blue' | 'sky' | 'cyan' | 'teal' | 'green' | 'amber' | 'orange' | 'red' | 'pink' | 'violet' | 'indigo' | 'slate'

/** The hue of each page the web has (the ids of ui/settingsMap PAGE_IDS), as SettingsHues.of gives it. */
export const PAGE_HUES: Record<string, TileHueName> = {
    account: 'blue',
    playback: 'pink',
    subtitles: 'violet',
    storage: 'green',
    appearance: 'amber',
    home: 'teal',
    privacy: 'indigo',
    notifications: 'orange',
    help: 'cyan',
    about: 'slate',
}

/** The hue of the page an address (`/settings/playback`) is on, or null on the list and on any other address. */
export function pageHueOf(pathname: string): TileHueName | null {
    const id = /^\/settings\/([^/?#]+)/.exec(pathname)?.[1]
    return id && Object.hasOwn(PAGE_HUES, id) ? PAGE_HUES[id]! : null
}
