/**
 * The Christmas hat on the logo (design/logo-hat-2026-12-21, locked V2a): December 1 to January 6,
 * by the viewer's own calendar. The site, the apps and this player apply the same window.
 */
export const hatOn = (now: Date = new Date()): boolean => {
    const month = now.getMonth() + 1
    return month === 12 || (month === 1 && now.getDate() <= 6)
}

/** The app's mark picture: the plain icon, or the one with the hat in season. `base` is the page's base path. */
export const markSrc = (base = '/', now: Date = new Date()): string => `${base}${hatOn(now) ? 'icon-xmas.svg' : 'icon.svg'}`

/** Points the tab's icon at the hat variant in season. Called once at start. */
export function applySeasonalFavicon(doc: Document = document, now: Date = new Date()): void {
    if (!hatOn(now)) return
    doc.querySelector('link[rel="icon"][href="/icon.svg"]')?.setAttribute('href', '/icon-xmas.svg')
}
