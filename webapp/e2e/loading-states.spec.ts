// WP-102: what the web says while a chat's first page comes late (fake/mtcute.ts `slow`: a chat's pages
// answer after 3 s) and once the lists are in. A chat says "Finding videos…" in the one status line
// (ui/WorkStatusLine.tsx: a polite role=status region), words and a spinner, no button, never focusable; the
// line ends with the answer and leaves no spinner behind, and the region takes no height while Idle (the
// grid under it does not shift when the line comes and goes). On the TV skin the remote's arrows never
// land in the line, its text is at least 14 dp and it stays inside the screen. The words are the apps'
// own strings (browse.finding_videos). Chats' first read is too quick on the fake (the chat list is not
// slowed by `slow`), so its words are covered by the node tests of ui/loadStates and the Kotlin suites.
import { readFileSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

test.skip(({ browserName }) => browserName !== 'chromium', 'the live cases run in Chromium')

const PICTURE = readFileSync(new URL('./media/thumb.jpg', import.meta.url))

const region = (page: Page) => page.locator('.work-status:not(.pill)').first()
const line = (page: Page) => page.locator('.work-status:not(.pill) .work-status-line')

/** The layout written where the app keeps it before it starts (the phone has none: its touch screen decides). */
async function layout(page: Page, name: string | null) {
    if (!name) return
    await page.addInitScript((value) => {
        try {
            localStorage.setItem('tmplayer-layout', value)
        } catch {}
    }, name)
}

const FORMS = [
    { name: 'phone', layout: null, width: 390, height: 844 },
    { name: 'desktop', layout: 'desktop', width: 1280, height: 800 },
    { name: 'tv', layout: 'tv', width: 1920, height: 1080 },
] as const

for (const form of FORMS) {
    test.describe(`${form.name}`, () => {
        test.use({ viewport: { width: form.width, height: form.height }, hasTouch: form.name === 'phone', isMobile: form.name === 'phone' })

        test('a chat says it is finding videos, with no button, and the line and its spinner end with the first page', async ({ page, context }) => {
            await fakeCase(context, 'slow')
            await layout(page, form.layout)
            await noSizeFloor(page)
            await page.goto('/chat/-1001')
            await expect(line(page)).toContainText('Finding videos…', { timeout: 2_500 })
            await expect(region(page)).toHaveAttribute('role', 'status')
            await expect(region(page)).toHaveAttribute('aria-live', 'polite')
            // Nothing in the line takes a press or the remote: it says words and shows a spinner.
            expect(await line(page).evaluate((el) => el.querySelectorAll('button, a, input, [tabindex]').length)).toBe(0)
            await expect(page.locator('.card').first()).toBeVisible({ timeout: 15_000 })
            await expect(line(page)).toHaveCount(0)
            await expect(page.locator('.work-spinner')).toHaveCount(0)
            await expect(page.locator('.work-status button')).toHaveCount(0)
            // Idle: the region stays for a reader that has met it and takes no height, so nothing under it moved.
            const idle = await region(page).boundingBox()
            expect(idle === null || idle.height === 0).toBe(true)
        })

        // The same on every form: the desktop runs it.
        if (form.name === 'desktop')
            test('Chats, once its list is in, has no loading line, no spinner and no status button', async ({ page, context }) => {
                await fakeCase(context)
                await layout(page, form.layout)
                await noSizeFloor(page)
                await page.goto('/chats')
                await expect(page.getByRole('link', { name: /Test Clips/ }).first()).toBeVisible()
                await expect(line(page)).toHaveCount(0)
                await expect(page.locator('.work-spinner')).toHaveCount(0)
                await expect(page.locator('.work-status button')).toHaveCount(0)
            })
    })
}

test('on the TV skin the arrows never land in the loading line, and its text is at least 14 dp inside the screen', async ({ page, context }) => {
    await page.setViewportSize({ width: 1920, height: 1080 })
    await fakeCase(context, 'slow')
    await layout(page, 'tv')
    await noSizeFloor(page)
    await page.goto('/chat/-1001')
    await expect(line(page)).toContainText('Finding videos…', { timeout: 2_500 })
    for (const key of ['ArrowDown', 'ArrowRight', 'ArrowUp', 'ArrowLeft', 'Tab']) {
        await page.keyboard.press(key)
        await page.waitForTimeout(80)
        expect(await page.evaluate(() => !!document.activeElement?.closest('.work-status')), `${key} did not enter the line`).toBe(false)
    }
    // 1920 x 1080 is 2 px a dp: 14 dp is 28 px.
    expect(await line(page).evaluate((el) => parseFloat(getComputedStyle(el).fontSize))).toBeGreaterThanOrEqual(28)
    const box = (await line(page).boundingBox())!
    expect(box.x).toBeGreaterThanOrEqual(0)
    expect(box.x + box.width).toBeLessThanOrEqual(1920)
    expect(box.y + box.height).toBeLessThanOrEqual(1080)
})

// UX T2: Home holds still while it loads. The layout shift of the whole load stays under 0.1 (web.dev's "good").
const FOUND = { match: true, id: '77', kind: 'show', title: 'Harbour Notes', year: 2019, poster: '/harbournotes0.jpg', backdrop: '/harbourwide00.jpg', overview: 'A harbour town keeps its notes.' }

/** The kept Home, as text. */
const snapshot = (page: Page) =>
    page.evaluate(
        () =>
            new Promise<string>((done) => {
                const open = indexedDB.open('tmplayer-app')
                open.onsuccess = () => {
                    const get = open.result.transaction('kv').objectStore('kv').get('home-snapshot')
                    get.onsuccess = () => (open.result.close(), done(String(get.result)))
                }
            }),
    )

for (const form of FORMS.filter((f) => f.name !== 'tv'))
    test.describe(`${form.name} Home holds still`, () => {
        test.use({ viewport: { width: form.width, height: form.height }, hasTouch: form.name === 'phone', isMobile: form.name === 'phone' })

        for (const matched of [true, false])
            test(`with ${matched ? '' : 'no '}matched videos, first and second load`, async ({ page, context }) => {
                test.setTimeout(90_000)
                await fakeCase(context, 'big', 'slow')
                await layout(page, form.layout)
                await page.route('**/tmdb/**', (route) => {
                    const path = new URL(route.request().url()).pathname
                    if (path === '/tmdb/poster') return route.fulfill({ json: matched ? FOUND : { match: false } })
                    if (path === '/tmdb/extras') return route.fulfill({ json: { found: false } })
                    return route.fulfill({ contentType: 'image/jpeg', body: PICTURE })
                })
                await page.addInitScript(() => {
                    const seen = window as unknown as { shift: number }
                    seen.shift = 0
                    new PerformanceObserver((list) => {
                        for (const e of list.getEntries() as unknown as { value: number; hadRecentInput: boolean }[]) if (!e.hadRecentInput) seen.shift += e.value
                    }).observe({ type: 'layout-shift', buffered: true })
                })
                await noSizeFloor(page)
                for (const load of ['first', 'second']) {
                    if (load === 'first') await page.goto('/')
                    else await page.reload()
                    await expect(page.locator('.home-row .card, .home-row .continue-art').first()).toBeVisible({ timeout: 20_000 })
                    // The rows settle, the carousel fills or folds, and the snapshot is written.
                    await page.waitForTimeout(6000)
                    // Home says whether it had a carousel once it has settled: the next load must find that.
                    await expect.poll(() => snapshot(page), { timeout: 30_000 }).toContain(`"hero":${matched}`)
                    const shift = await page.evaluate(() => (window as unknown as { shift: number }).shift)
                    console.log(`${form.name} matched=${matched} ${load} load: layout shift ${shift.toFixed(3)}`)
                    // An account without wide pictures folds the frame once, on the load that learns it.
                    if (matched || load === 'second') expect(shift).toBeLessThan(0.1)
                }
            })
    })
