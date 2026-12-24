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

test('Year and Genre come from the answers the cards asked for, on the chat and on Search (DSC-C)', async ({ page, context }) => {
    await fakeCase(context, 'genres')
    await page.route('**/tmdb/**', (route) => {
        const url = new URL(route.request().url())
        if (url.pathname !== '/tmdb/poster') return route.fulfill({ status: 404 })
        const year = Number(url.searchParams.get('y')) || 2000
        return route.fulfill({ json: { match: true, id: String(year), kind: 'film', title: `Paper Kite ${year}`, year, poster: null, overview: '', genreIds: [35] } })
    })
    await page.setViewportSize({ width: 1280, height: 4000 })
    await page.goto('/chats')
    await page.getByRole('link', { name: /Quiet Room/ }).first().click()
    await expect(page.getByRole('link', { name: /Paper Kite/ }).first()).toBeVisible({ timeout: 20_000 })

    // The menu reads the genres as it opens; opened again until the cards' answers are all in.
    const sort = page.getByRole('button', { name: /^Sort/ }).first()
    await expect(async () => {
        await sort.click()
        await expect(page.getByRole('group', { name: 'Genre' })).toBeVisible({ timeout: 1000 })
    }).toPass({ timeout: 20_000 })
    await expect(page.getByRole('group', { name: 'Year' })).toBeVisible()
    await page.getByRole('group', { name: 'Year' }).getByRole('menuitemradio', { name: '2015' }).click()
    await expect(page.getByRole('link', { name: /Paper Kite/ })).toHaveCount(1)

    await goInApp(page, '/search')
    const chips = page.locator('.library-browse')
    await chips.getByRole('button', { name: 'Genre' }).click()
    await chips.getByRole('group', { name: 'Genre' }).getByRole('button', { name: 'Comedy' }).click()
    await expect(page).toHaveURL(/\/search\?gen=\d+$/)
    await expect(chips.locator('.search-count')).toHaveText('24 videos in your chats')
})

test('Read all videos in this chat reads to the start (DSC-G)', async ({ page }) => {
    await page.goto('/chats')
    await page.getByRole('link', { name: /Test Clips/ }).first().click()
    await expect(page.getByRole('link', { name: /Reel/ }).first()).toBeVisible({ timeout: 20_000 })
    const sort = page.getByRole('button', { name: /^Sort/ }).first()
    const readAll = page.getByRole('menuitem', { name: 'Read all videos in this chat' })
    await sort.click()
    await readAll.click()
    await expect(page.getByRole('button', { name: 'Stop', exact: true })).toHaveCount(0, { timeout: 20_000 })
    await sort.click()
    await expect(page.getByRole('menu')).toBeVisible()
    await expect(readAll).toHaveCount(0)
})

test('the Home rows that start off show once switched on (DSC-F)', async ({ page }) => {
    await page.goto('/')
    await expect(page.getByRole('heading', { name: /Recently added/ })).toBeVisible({ timeout: 20_000 })
    await expect(page.getByRole('heading', { name: 'Unwatched videos' })).toHaveCount(0)
    await page.goto('/settings/home')
    await page.getByRole('button', { name: 'Show: Unwatched videos' }).click()
    await page.goto('/')
    await expect(page.getByRole('heading', { name: 'Unwatched videos' })).toBeVisible({ timeout: 20_000 })
})
