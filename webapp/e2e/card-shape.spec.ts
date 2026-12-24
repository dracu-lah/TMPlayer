// Settings > Home, Card shape (the apps' card_shape_landscape): Portrait by default; Landscape draws a
// title's wide picture in a 16:9 card. With SHOTS set, both shapes are written there for the design page.
import { readFileSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

const PICTURE = readFileSync(new URL('./media/thumb.jpg', import.meta.url))
const FOUND = { match: true, id: '77', kind: 'show', title: 'Harbour Notes', year: 2019, poster: '/p.jpg', backdrop: '/b.jpg', overview: '' }

async function mockTmdb(page: Page, pictures: string[]) {
    await page.route('**/tmdb/**', (route) => {
        const url = new URL(route.request().url())
        if (url.pathname === '/tmdb/poster') return route.fulfill({ json: FOUND })
        if (url.pathname.startsWith('/tmdb/img/')) {
            pictures.push(url.pathname)
            return route.fulfill({ contentType: 'image/jpeg', body: PICTURE })
        }
        return route.continue()
    })
}

async function openShows(page: Page) {
    await page.goto('/chats')
    await page.getByRole('link', { name: /Test Shows/ }).first().click()
    await expect(page).toHaveURL(/\/chat\/-1002/)
}

const shape = (page: Page) => page.locator('.cards .card-art').first().evaluate((el) => el.clientWidth / el.clientHeight)

test('Portrait by default, Landscape shows the wide picture in a 16:9 card', async ({ context, page }) => {
    await fakeCase(context, 'big')
    await noSizeFloor(page)
    const pictures: string[] = []
    await mockTmdb(page, pictures)
    await openShows(page)
    await expect(page.locator('.card-poster')).toHaveCount(1)
    expect(await shape(page)).toBeCloseTo(2 / 3, 1)
    if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/web-portrait.png` })

    await page.goto('/settings/home')
    const row = page.getByRole('switch', { name: /^Card shape/ })
    await expect(row).toHaveAttribute('aria-checked', 'false')
    await row.click()
    await expect(row).toHaveAttribute('aria-checked', 'true')

    pictures.length = 0
    await openShows(page)
    await expect(page.locator('.card-poster')).toHaveCount(1)
    expect(await shape(page)).toBeCloseTo(16 / 9, 1)
    expect(pictures.some((p) => p.endsWith('/b.jpg'))).toBe(true)
    expect(pictures.some((p) => p.endsWith('/p.jpg'))).toBe(false)
    if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/web-landscape.png` })
})
