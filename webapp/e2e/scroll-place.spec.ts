// Back and Forward return to the place in a list (UX T1): a chat, Chats, Recently added, Home and a sideways row,
// by the browser's Back and by the page's own arrow. A link pressed always starts at the top.
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

test.skip(({ browserName }) => browserName !== 'chromium', 'the live cases run in Chromium')

const scrollY = (page: Page) => page.evaluate(() => Math.round(window.scrollY))

/** Scrolls down as a person would leave a list, and answers where it stands. */
async function down(page: Page, to: number) {
    await expect.poll(() => page.evaluate(() => document.documentElement.scrollHeight - window.innerHeight)).toBeGreaterThan(to)
    await page.evaluate((y) => window.scrollTo(0, y), to)
    await page.waitForTimeout(150)
    return scrollY(page)
}

/** Opens a video from the middle of the screen without Playwright scrolling to it first. */
async function openShown(page: Page, link: string) {
    await page.evaluate((selector) => {
        const found = [...document.querySelectorAll<HTMLElement>(selector)].find((a) => {
            const r = a.getBoundingClientRect()
            return r.top > 60 && r.bottom < window.innerHeight - 100 && r.left >= 0 && r.right <= window.innerWidth
        })
        ;(found ?? document.querySelector<HTMLElement>(selector)!).click()
    }, link)
}

const LISTS = [
    { name: 'a chat', path: '/chat/-1001', link: '.vgrid a[href^="/video/"]', flags: ['manyrecent'] },
    { name: 'Recently added', path: '/recent', link: '.vgrid a[href^="/video/"]', flags: ['manyrecent'] },
    { name: 'Chats', path: '/chats', link: 'main a[href^="/chat/"]', flags: ['huge'] },
]

for (const list of LISTS)
    test(`${list.name}: Back, Forward and Back again keep the place; a link starts at the top`, async ({ page, context }) => {
        await fakeCase(context, ...list.flags)
        await noSizeFloor(page)
        await page.goto(list.path)
        await expect(page.locator(list.link).first()).toBeVisible({ timeout: 15_000 })
        const at = await down(page, 1500)
        await openShown(page, list.link)
        await expect(page).not.toHaveURL(new RegExp(`${list.path}$`))
        await expect.poll(() => scrollY(page)).toBe(0)
        await page.goBack()
        await expect.poll(() => scrollY(page), { timeout: 8000 }).toBe(at)
        await page.goForward()
        await expect.poll(() => scrollY(page)).toBe(0)
        await page.goBack()
        await expect.poll(() => scrollY(page), { timeout: 8000 }).toBe(at)
    })

test('a chat keeps the place by the page’s own arrow, and after a reload on the video', async ({ page, context }) => {
    await fakeCase(context, 'manyrecent')
    await noSizeFloor(page)
    await page.goto('/chats')
    await page.locator('main a[href="/chat/-1001"]').first().click()
    const link = '.vgrid a[href^="/video/"]'
    await expect(page.locator(link).first()).toBeVisible({ timeout: 15_000 })
    const at = await down(page, 1500)
    await openShown(page, link)
    await expect(page).toHaveURL(/\/video\//)
    await page.getByRole('button', { name: 'Back' }).first().click()
    await expect.poll(() => scrollY(page), { timeout: 8000 }).toBe(at)
    await openShown(page, link)
    await expect(page).toHaveURL(/\/video\//)
    await page.reload()
    await expect(page.locator('h1').first()).toBeVisible({ timeout: 15_000 })
    await page.goBack()
    await expect.poll(() => scrollY(page), { timeout: 8000 }).toBe(at)
})

test('opening and closing a card’s menu moves nothing', async ({ page, context }) => {
    await fakeCase(context, 'manyrecent')
    await noSizeFloor(page)
    await page.goto('/chat/-1001')
    await expect(page.locator('.vgrid a').first()).toBeVisible({ timeout: 15_000 })
    const at = await down(page, 1500)
    await page.evaluate(() => {
        const card = [...document.querySelectorAll('.vgrid a[href]')].find((a) => a.getBoundingClientRect().top > 100)!
        card.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true }))
    })
    await expect(page.locator('dialog[open]')).toBeVisible()
    await page.goBack()
    await expect(page.locator('dialog[open]')).toHaveCount(0)
    await page.waitForTimeout(300)
    expect(await scrollY(page)).toBe(at)
})

test('a sideways row on Home comes back where it was left', async ({ page, context }) => {
    await fakeCase(context, 'manyrecent')
    await noSizeFloor(page)
    await page.goto('/')
    const row = page.locator('ul.strip[data-strip="recent"]')
    await expect(row.locator('a').first()).toBeVisible({ timeout: 15_000 })
    await row.scrollIntoViewIfNeeded()
    const left = await row.evaluate((el) => {
        el.style.scrollSnapType = 'none'
        el.scrollLeft = 500
        return Math.round(el.scrollLeft)
    })
    expect(left).toBeGreaterThan(100)
    // The place is written by the row's scroll event, which comes a frame later.
    await page.waitForTimeout(150)
    await openShown(page, 'ul.strip[data-strip="recent"] a[href^="/video/"]')
    await expect(page).toHaveURL(/\/video\//)
    await page.goBack()
    // The row's snap may settle a card's edge.
    await expect.poll(() => row.evaluate((el) => el.scrollLeft), { timeout: 8000 }).toBeGreaterThan(left - 120)
})
