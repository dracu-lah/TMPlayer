// DR-1: the title page's one row, Play, Download, Trailer, Watch later, Watched, More, in that order. It
// never wraps and never runs off the side, on a narrow phone, a phone on its side, a desktop and the TV,
// with long words and large text; what leaves it leads More. A screenshot of each for design/.
import { expect, test, type Page } from '@playwright/test'
import { noSizeFloor } from './helpers'
import { shotsDir } from './shots'

const SHOTS = shotsDir('detail-row-2026-12-24') + '/'
const FOUND = { match: true, id: '77', kind: 'film', title: 'Harbour Notes', year: 2019, poster: null, backdrop: null, overview: 'The storm reaches the harbour.' }
const EXTRAS = { found: true, genres: ['Adventure'], runtime: 24, seasons: null, rating: null, certification: null, directors: [], creators: [], cast: [], trailer: 'dQw4w9WgXcQ', ended: false, seasonList: [], next: null, imdb: null, logo: null }

test.beforeEach(async ({ page }, info) => {
    test.skip(info.project.name !== 'chromium', 'the sizes are set here: run once')
    test.setTimeout(120_000)
    await noSizeFloor(page)
    await page.route('**/tmdb/**', (route) => route.fulfill({ json: new URL(route.request().url()).pathname === '/tmdb/poster' ? FOUND : EXTRAS }))
})

/** Each button of the row, in the order they are read, with its box. */
const boxes = (page: Page) =>
    page.locator('.detail-row').evaluate((row) => ({
        room: { left: row.getBoundingClientRect().left, right: row.getBoundingClientRect().right, over: row.scrollWidth - row.clientWidth },
        items: [...row.children].map((el) => {
            const b = (el.querySelector('.detail-round-disc') ?? el).getBoundingClientRect()
            return { word: el.querySelector('.detail-round-label')?.textContent ?? 'play', left: b.left, right: b.right, top: b.top, height: b.height }
        }),
    }))

async function check(page: Page, rtl = false) {
    await expect(page.locator('.detail-row .detail-round-label', { hasText: /.+/ }).first()).toBeAttached()
    await expect(page.locator('.detail-row > .detail-round-coming')).toHaveCount(0)
    // The row takes its steps a frame after what it holds changes.
    await expect.poll(async () => (await boxes(page)).room.over).toBeLessThanOrEqual(1)
    const { room, items } = await boxes(page)
    expect(room.over).toBeLessThanOrEqual(1)
    const read = [...items].sort((a, b) => (rtl ? b.left - a.left : a.left - b.left))
    expect(read.map((i) => i.word)).toEqual(items.map((i) => i.word))
    expect(items[0]!.word).toBe('play')
    for (const i of items) {
        expect(i.left).toBeGreaterThanOrEqual(room.left - 1)
        expect(i.right).toBeLessThanOrEqual(room.right + 1)
        expect(Math.abs(i.top - items[0]!.top)).toBeLessThanOrEqual(1)
        expect(i.right - i.left).toBeGreaterThanOrEqual(47)
        expect(i.height).toBeGreaterThanOrEqual(47)
    }
    return items.map((i) => i.word)
}

const SIZES = [
    { name: 'phone-393', form: 'phone', width: 393, height: 852, lang: 'en', text: 100 },
    { name: 'phone-360-de-1.3', form: 'phone', width: 360, height: 800, lang: 'de', text: 130 },
    { name: 'phone-320', form: 'phone', width: 320, height: 640, lang: 'en', text: 100 },
    { name: 'phone-320-ml-2.0', form: 'phone', width: 320, height: 640, lang: 'ml', text: 200 },
    { name: 'phone-393-ar', form: 'phone', width: 393, height: 852, lang: 'ar', text: 100 },
    { name: 'phone-sideways', form: 'phone', width: 852, height: 393, lang: 'en', text: 100 },
    { name: 'desktop-window-360', form: 'desktop', width: 360, height: 700, lang: 'de', text: 100 },
    { name: 'desktop-1280', form: 'desktop', width: 1280, height: 800, lang: 'en', text: 100 },
    { name: 'desktop-1280-ru', form: 'desktop', width: 1280, height: 800, lang: 'ru', text: 100 },
    { name: 'tv-1080', form: 'tv', width: 1920, height: 1080, lang: 'en', text: 100 },
]

for (const size of SIZES) {
    test.describe(size.name, () => {
        const viewport = { width: size.width, height: size.height }
        // A phone's layout comes from its touch screen, not from a stored choice.
        test.use(size.form === 'phone' ? { viewport, screen: viewport, hasTouch: true, isMobile: true } : { viewport })

        test(`one row: ${size.name}`, async ({ page }) => {
            await page.addInitScript(([form, lang]) => {
                localStorage.setItem('tmplayer-layout', form!)
                localStorage.setItem('tmplayer-language', lang!)
            }, [size.form, size.lang])
            await page.goto('/video/-1001/1')
            await expect(page.locator('.detail-title')).toHaveText('Harbour Notes')
            if (size.text !== 100) {
                await page.addStyleTag({ content: `html { font-size: ${size.text}% !important; }` })
                // The row measures again when its width changes: turn the screen there and back.
                await page.setViewportSize({ width: size.width + 2, height: size.height })
                // A loaded machine folds both turns into one frame, and the row then sees no change: let one be drawn.
                await page.evaluate(() => new Promise((done) => requestAnimationFrame(() => requestAnimationFrame(done))))
                await page.setViewportSize({ width: size.width, height: size.height })
            }
            const words = await check(page, size.lang === 'ar')
            expect(words.length).toBeGreaterThanOrEqual(4)
            await page.screenshot({ path: `${SHOTS}web-${size.name}.png` })
            await page.locator('.detail-row > .detail-round').last().click()
            await expect(page.locator('dialog.detail-more-menu[open] .menu-row').first()).toBeVisible()
        })
    })
}
