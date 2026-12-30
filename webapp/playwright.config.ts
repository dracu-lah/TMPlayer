// End to end tests: the real page and worker over a fake Telegram (e2e/vite.e2e.ts), in Chromium
// and WebKit. `pnpm e2e`; CHROMIUM_PATH runs a system Chromium in place of Playwright's own.
import { defineConfig, devices } from '@playwright/test'

// E2E_PORT runs a second checkout's tests beside another's (8097 by default).
const PORT = Number(process.env.E2E_PORT) || 8097

/** A Chromium run as a phone (a touch screen, which is what gives the phone layout) or a desktop (layout set to Desktop, as Settings would). */
function form(layout: 'phone' | 'desktop', width: number, height: number) {
    return {
        ...devices['Desktop Chrome'],
        viewport: { width, height },
        // The screen of a phone is a phone's: a tablet screen would offer Settings' Layout choice (WP-62).
        screen: layout === 'phone' ? { width, height } : undefined,
        hasTouch: layout === 'phone',
        isMobile: layout === 'phone',
        launchOptions: { executablePath: process.env.CHROMIUM_PATH || undefined },
        storageState: {
            cookies: [],
            origins: layout === 'phone' ? [] : [{ origin: `http://127.0.0.1:${PORT}`, localStorage: [{ name: 'tmplayer-layout', value: layout }] }],
        },
    }
}
// The flows that must hold in every form (session 22). Anchored on the folder separator: a bare `hero` also took tv-hero.spec.ts, a TV-only walk (a touch screen under 840 px is always the phone layout, so it never shows the TV there).
const FORM_SPECS = /[\\/](modal-history|floating-chrome-align|account-menu|about-version|library|profiles|extras|subpicks|service-badge|pages|detail|detail-rows|a11y|titlelogo|hero|choose-chats|sync|ux-audit|confirm|filter|feedback|search-topics|fix-video|language|links|settings-find|sponsor|leave-home|scroll-place|chats-tab)\.spec\.ts/
// What an iPhone in Safari runs: the player and its neighbours, plus every flow that must hold in every form. Not here: the specs that
// skip every test outside Chromium (a11y, extras, sync, titlelogo, ux-audit), which would list and run nothing.
const IPHONE_SPECS = /(modal-history|player|audio-switch|autoplay|posters|app|library|pages|detail|choose-chats|confirm|feedback|search-topics|fix-video|links)\.spec\.ts/

// What the desktop Safari project runs on a normal run: only the specs that test Safari's own behaviour (the decode path and formats, the
// clipboard, the window keys, Safari's backup and in-app browser cards, the iPad windows, the photo and canvas work, the bar's alignment).
// The rest is engine free (Chromium proves it, and the form projects run it again at a phone and a desktop width). E2E_NIGHTLY=1 runs the
// whole suite on WebKit: the nightly set (webapp.yml, docs/CI.md), so a Safari only break in any other spec still shows up within a day.
const NIGHTLY = !!process.env.E2E_NIGHTLY
const WEBKIT_SPECS = /(player|audio-switch|oldformats|zip|autoplay|modal-history|safari-backup|in-app-browser|ipad-layout|shell-keys|shortcuts-player|library|seek-keys|floating-chrome-align|links|feedback|fix-video|layout)\.spec\.ts/

export default defineConfig({
    testDir: 'e2e',
    // The two slowest files (scale.spec about 8 minutes, tv.spec about 6) run in the nightly set and on a full run, not on
    // a push or a pull request: E2E_NIGHTLY=1 or E2E_FULL=1 brings them back (webapp.yml, docs/CI.md).
    testIgnore: NIGHTLY || process.env.E2E_FULL ? undefined : /(scale|tv)\.spec\.ts/,
    timeout: 30_000,
    expect: { timeout: 10_000 },
    // Two at a time: each runs a Telegram worker and a player.
    workers: 2,
    retries: process.env.CI ? 1 : 0,
    reporter: process.env.CI ? 'github' : 'list',
    use: { baseURL: `http://127.0.0.1:${PORT}`, trace: 'retain-on-failure' },
    projects: [
        {
            name: 'chromium',
            use: { ...devices['Desktop Chrome'], launchOptions: { executablePath: process.env.CHROMIUM_PATH || undefined } },
        },
        // Safari on a Mac (a desktop), and an iPhone: WEBKIT_SPECS in the first (the whole suite in the nightly run), IPHONE_SPECS (the player specs and FORM_SPECS) in the second.
        // WebKit's page.route misses what the page's service worker answers, so a mocked TMDB would never be seen: the worker is blocked there.
        { name: 'webkit', testMatch: NIGHTLY ? undefined : WEBKIT_SPECS, use: { ...devices['Desktop Safari'], serviceWorkers: 'block' } },
        { name: 'webkit-iphone', testMatch: IPHONE_SPECS, use: { ...devices['iPhone 13'], serviceWorkers: 'block' } },
        { name: 'phone-390', testMatch: FORM_SPECS, use: form('phone', 390, 844) },
        { name: 'desktop-1280', testMatch: FORM_SPECS, use: form('desktop', 1280, 800) },
    ],
    // Tests tagged @slow count real time (rest timers, flings) and fail on a loaded machine, so
    // they are an opt-in run: E2E_FULL=1 pnpm e2e (or pnpm e2e:full). Tests tagged @nightly (the screen sweep, about 10 minutes)
    // run only in the nightly set: E2E_NIGHTLY=1 pnpm e2e:nightly (or pnpm e2e:full, which runs everything). See docs/CI.md.
    grepInvert: process.env.E2E_FULL ? undefined : process.env.E2E_NIGHTLY ? /@slow/ : /@slow|@nightly/,
    webServer: {
        // One Node process serves every test for half an hour: give it room, and a bounded start.
        command: 'NODE_OPTIONS=--max-old-space-size=4096 pnpm exec vite --config e2e/vite.e2e.ts',
        timeout: 120_000,
        url: `http://127.0.0.1:${PORT}/__e2e/sizes`,
        reuseExistingServer: !process.env.CI,
    },
})
