// Bands, hard edges and covered text (visual-gaps V7, V8): at phone width, on the desktop and on the TV layout.
import { readFileSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'
import { shotsDir } from './shots'

const PICTURE = readFileSync(new URL('./media/thumb.jpg', import.meta.url))
const SHOW = { match: true, id: '77', kind: 'show', title: 'Harbour Notes', year: 2019, poster: '/harbournotes0.jpg', backdrop: '/harbourwide00.jpg', overview: 'A harbour town keeps its notes.' }

async function mockShow(page: Page) {
    await page.route('**/tmdb/**', (route) => {
        const url = new URL(route.request().url())
        if (url.pathname === '/tmdb/poster') return route.fulfill({ json: SHOW })
        if (url.pathname === '/tmdb/extras') return route.fulfill({ json: { found: false } })
        return route.fulfill({ contentType: 'image/jpeg', body: PICTURE })
    })
}

async function shots(page: Page, name: string) {
    for (const scheme of ['dark', 'light'] as const) {
        await page.emulateMedia({ colorScheme: scheme })
        await page.screenshot({ path: `${shotsDir('visual-gaps')}/${name}-${scheme}.png`, animations: 'disabled' })
    }
}

test.beforeEach(async ({ page }) => {
    await noSizeFloor(page)
})

test.describe('phone', () => {
    test.use({ viewport: { width: 390, height: 844 }, screen: { width: 390, height: 844 }, hasTouch: true, isMobile: true })

    test('the facts stand right under a one line name, the cards of a row are one height, and the page fades behind the bar', async ({ page }) => {
        await page.goto('/chat/-1001')
        await expect(page.locator('.cards .card').first()).toBeVisible()
        await page.waitForTimeout(800)
        await shots(page, 'phone-chat')
        const cards = await page.locator('.vrow.cards .card').evaluateAll((els) =>
            els.map((c) => {
                const name = c.querySelector('.card-name')!.getBoundingClientRect()
                const facts = c.querySelector('.card-facts')!.getBoundingClientRect()
                return { gap: facts.top - name.bottom, height: Math.round(c.getBoundingClientRect().height) }
            }),
        )
        for (const c of cards) expect(c.gap).toBeLessThan(6)
        expect(new Set(cards.map((c) => c.height)).size).toBe(1)
        const fade = await page.locator('.nav').evaluate((n) => getComputedStyle(n, '::before').backgroundImage)
        expect(fade).toContain('gradient')
    })

    test('home: the wide picture melts into its soft copy', async ({ page, context }) => {
        await fakeCase(context, 'big')
        await mockShow(page)
        await page.goto('/')
        await expect(page.locator('.hero-title')).toBeVisible()
        await page.waitForTimeout(1500)
        await shots(page, 'phone-home')
        const frame = page.locator('.hero-frame').first()
        if (await frame.count()) expect(await frame.evaluate((e) => getComputedStyle(e).getPropertyValue('-webkit-mask-image'))).toContain('gradient')
    })

    test("a show's page takes the title's wide picture", async ({ page }) => {
        await mockShow(page)
        await page.goto('/chat/-1002')
        await page.locator('.card', { hasText: 'Harbour Notes' }).first().click()
        await expect(page.locator('.episode')).toHaveCount(3)
        await page.waitForTimeout(1500)
        await shots(page, 'phone-show')
        await expect(page.locator('img.detail-backdrop')).toBeVisible()
    })
})

test.describe('desktop', () => {
    test.use({ viewport: { width: 1280, height: 800 } })

    test("a show's page takes the wide picture, and a sponsored card starts a row without a hole", async ({ page }) => {
        await mockShow(page)
        await page.goto('/chat/-1002')
        await page.locator('.card', { hasText: 'Harbour Notes' }).first().click()
        await expect(page.locator('.episode')).toHaveCount(3)
        await page.waitForTimeout(1500)
        await shots(page, 'desktop-show')
        await expect(page.locator('img.detail-backdrop')).toBeVisible()
        await page.goto('/chat/-1001')
        await expect(page.locator('.sponsored')).toBeVisible()
        await page.waitForTimeout(800)
        await shots(page, 'desktop-chat')
        // Every row before the sponsored one is full.
        const rows = await page.locator('.vrow.cards').evaluateAll((els) =>
            els
                .map((r) => ({ at: Number((r as HTMLElement).dataset.index), n: r.querySelectorAll(':scope > li').length, ad: !!r.querySelector('.sponsored'), cols: Number((r as HTMLElement).style.getPropertyValue('--cols')) }))
                .sort((a, b) => a.at - b.at),
        )
        const ad = rows.findIndex((r) => r.ad)
        expect(ad).toBeGreaterThan(0)
        for (const r of rows.slice(0, ad)) expect(r.n).toBe(r.cols)
    })
})

test.describe('TV layout', () => {
    test.use({ viewport: { width: 1920, height: 1080 } })

    test('the remote on the first row of a chat leaves the page at its top', async ({ page }) => {
        await page.goto('/chat/-1001?tv=1')
        await expect(page.locator('.cards .card').first()).toBeVisible()
        await page.waitForTimeout(800)
        const first = page.locator('.vrow[data-index="0"] .card').first()
        await first.evaluate((el) => (el as HTMLElement).focus())
        for (const key of ['ArrowDown', 'ArrowDown', 'ArrowUp', 'ArrowUp']) {
            await page.keyboard.press(key)
            await page.waitForTimeout(250)
        }
        await expect(page.locator('.vrow[data-index="0"] .card:focus')).toHaveCount(1)
        await shots(page, 'tv-chat')
        expect(await page.evaluate(() => window.scrollY)).toBe(0)
    })

    test("a show's page takes the wide picture", async ({ page }) => {
        await mockShow(page)
        await page.goto('/chat/-1002?tv=1')
        await page.locator('.card', { hasText: 'Harbour Notes' }).first().click()
        await expect(page.locator('.episode')).toHaveCount(3)
        await page.waitForTimeout(1500)
        await shots(page, 'tv-show')
        await expect(page.locator('img.detail-backdrop')).toBeVisible()
    })
})
