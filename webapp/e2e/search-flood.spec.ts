// Telegram's "slow down" on the Search page: what did answer stays, nothing is asked while the wait
// runs, the rest is asked once by itself, and focus on Try again is not lost when it goes.
import { expect, test, type BrowserContext, type Page } from '@playwright/test'
import { countCalls, fakeCase, workerCalls } from './helpers'

// The phone's page: a touch screen with no hover.
test.use({ viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true })

const card = (page: Page, name: string) => page.locator('a.card').filter({ hasText: name })
const field = (page: Page) => page.getByRole('searchbox')
const again = (page: Page) => page.getByRole('button', { name: 'Try again' })
const sent = async (page: Page) => countCalls(await workerCalls(page), 'searchGlobal')

async function search(context: BrowserContext, page: Page, flag: string, words: string) {
    await fakeCase(context, flag)
    await page.goto('/search')
    // The first test of a run waits for the server to build the app.
    await field(page).fill(words, { timeout: 30_000 })
}

test('what answered stays, nothing is asked during the wait, and the rest comes once by itself', async ({ context, page }) => {
    test.slow()
    await search(context, page, 'docflood:8', 'clip')
    await expect(card(page, 'Native Clip')).toBeVisible({ timeout: 30_000 })
    await expect(card(page, 'Matroska Clip')).toHaveCount(0)
    await expect(page.getByRole('alert')).toBeVisible()
    const first = await sent(page)
    await again(page).click()
    await page.waitForTimeout(1500)
    expect(await sent(page)).toBe(first)
    await expect(card(page, 'Native Clip')).toBeVisible()

    await again(page).focus()
    await expect(card(page, 'Matroska Clip')).toBeVisible({ timeout: 20_000 })
    await expect(again(page)).toHaveCount(0)
    // The first result that was not listed before has the focus, not the page's body.
    await expect.poll(() => page.evaluate(() => document.activeElement?.matches('.search-top-main, a.card'))).toBe(true)
    await expect(card(page, 'Native Clip')).not.toBeFocused()
    // Only the refused request was sent again, once.
    await page.waitForTimeout(2000)
    expect(await sent(page)).toBe(first + 1)
})

test('focus elsewhere does not move when the rest comes', async ({ context, page }) => {
    test.slow()
    await search(context, page, 'docflood:4', 'clip')
    await expect(again(page)).toBeVisible({ timeout: 30_000 })
    await field(page).focus()
    await expect(card(page, 'Matroska Clip')).toBeVisible({ timeout: 20_000 })
    await expect(field(page)).toBeFocused()
})

test('with nothing to list, new words wait too and only the latest are asked', async ({ context, page }) => {
    test.slow()
    await search(context, page, 'allflood:8', 'clip')
    await expect(page.getByRole('alert')).toBeVisible({ timeout: 30_000 })
    await expect(page.locator('a.card')).toHaveCount(0)
    const first = await sent(page)
    await field(page).fill('native')
    await page.waitForTimeout(1500)
    expect(await sent(page)).toBe(first)
    await again(page).focus()
    await expect(card(page, 'Native Clip')).toBeVisible({ timeout: 20_000 })
    // One run of the latest words: a video, a file and a picture search.
    expect(await sent(page)).toBe(first + 3)
    await expect(again(page)).toHaveCount(0)
    await expect.poll(() => page.evaluate(() => document.activeElement?.matches('.search-top-main, a.card'))).toBe(true)
})
