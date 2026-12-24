// "Your videos" on Search (discovery-2026-12-22): chips over the videos this session has listed, and
// Pick one for me. The list is the session's own, so every step stays in the app (no reload).
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

/** A step inside the app: a chat has a bar of its own, with no link to Search. */
const goInApp = (page: Page, path: string) =>
    page.evaluate((to) => {
        history.pushState(null, '', to)
        dispatchEvent(new PopStateEvent('popstate'))
    }, path)

/** Lists Test Clips (400 videos more with `manyrecent`) and then goes to Search inside the app. */
async function toSearch(page: Page) {
    await page.goto('/chats')
    await page.getByRole('link', { name: /Test Clips/ }).first().click()
    await expect(page.getByRole('link', { name: /Reel/ }).first()).toBeVisible({ timeout: 20_000 })
    await goInApp(page, '/search')
    await expect(page.getByRole('heading', { name: 'Your videos' })).toBeVisible({ timeout: 20_000 })
}

test.beforeEach(async ({ page, context }) => {
    await fakeCase(context, 'manyrecent', 'sensitive')
    await noSizeFloor(page)
})

test('a chip lists the videos, Back takes it off, and the pick waits for Play', async ({ page }) => {
    await toSearch(page)
    const chips = page.locator('.library-browse .palette-chips')
    await chips.getByRole('button', { name: 'Single videos' }).click()
    await expect(page).toHaveURL(/\/search\?kind=singles$/)
    await expect(page.locator('.library-browse .search-count')).toHaveText(/^\d+ videos in your chats$/)
    await page.goBack()
    await expect(page).toHaveURL(/\/search$/)
    await expect(chips.getByRole('button', { name: 'Everything' })).toHaveAttribute('aria-pressed', 'true')

    await page.getByRole('button', { name: 'Pick one for me' }).click()
    const card = page.locator('dialog.library-pick')
    await expect(card.getByRole('button', { name: 'Play', exact: true })).toBeFocused()
    await expect(page).toHaveURL(/\/search$/)
    const first = await card.locator('h2').textContent()
    await card.getByRole('button', { name: 'Another one' }).click()
    await expect(card.locator('h2')).not.toHaveText(first!)
    await card.getByRole('button', { name: 'Close' }).click()
    await expect(card).toHaveCount(0)
})

test('the chips fit a phone without the page scrolling sideways', async ({ page }) => {
    await page.setViewportSize({ width: 360, height: 740 })
    await toSearch(page)
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(360)
})

test('a chat that is not added is in no chip, count or pick', async ({ page }) => {
    await page.goto('/__e2e/sizes')
    await page.evaluate(
        () =>
            new Promise<void>((resolve, reject) => {
                const open = indexedDB.open('tmplayer-app')
                open.onerror = () => reject(open.error)
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    const kv = tx.objectStore('kv')
                    kv.put('picked', 'addedMode')
                    kv.put({ chatId: -1002, title: 'Test Shows', time: 1 }, 'added:-1002')
                    tx.oncomplete = () => (open.result.close(), resolve())
                }
            }),
    )
    await page.goto('/chat/-1001')
    await expect(page.getByRole('link', { name: /Reel/ }).first()).toBeVisible({ timeout: 20_000 })
    await goInApp(page, '/search')
    await expect(page.locator('.search-field input')).toBeVisible()
    await expect(page.getByRole('heading', { name: 'Your videos' })).toHaveCount(0)
})
