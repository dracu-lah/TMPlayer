// A search inside a chat keeps what Telegram found by a caption: a tag on its own line (cut from what is kept of a
// video) and a tag only on an album's picture. The fake's Caption Room (`tagged`) holds one of the first, eight of the
// second, and two videos that must stay out.
import { expect, test, type Page } from '@playwright/test'
import { countCalls, fakeCase, noSizeFloor, workerCalls } from './helpers'

const ALBUMS = ['Amber', 'Birch', 'Cedar', 'Dune', 'Ember', 'Fern', 'Grove', 'Heron']
const photoSearches = async (page: Page) => (await workerCalls(page)).filter((c) => c.startsWith('searchMessages -1013 inputMessagesFilterPhotos'))
const card = (page: Page, name: string) => page.locator('.card').filter({ hasText: name })

test('words find videos by their captions and album pictures, page by page to the end', async ({ context, page }) => {
    await fakeCase(context, 'tagged')
    await noSizeFloor(page)
    await page.goto(`/chat/-1013?q=${encodeURIComponent('#lanterns')}`)
    // The tag on a line of the video's own caption, and on the newest album's picture.
    // The first test of a run waits for the server to build the app.
    test.slow()
    await expect(card(page, 'Harbour')).toHaveCount(1, { timeout: 30_000 })
    await expect(card(page, 'Heron')).toHaveCount(1)
    // Six pictures a page: the two oldest albums come as the person scrolls.
    await expect
        .poll(async () => {
            await page.mouse.wheel(0, 4000)
            return page.locator('.card').count()
        })
        .toBe(ALBUMS.length + 1)
    for (const name of ALBUMS) await expect(card(page, name)).toHaveCount(1)
    await expect(card(page, 'Meadow')).toHaveCount(0)
    await expect(card(page, 'Plain')).toHaveCount(0)
    // Telegram has no more: nothing is offered and nothing more is asked.
    await expect(page.getByRole('button', { name: 'Keep looking' })).toHaveCount(0)
    const asked = countCalls(await workerCalls(page), 'searchMessages')
    await page.mouse.wheel(0, 4000)
    await page.waitForTimeout(1500)
    expect(countCalls(await workerCalls(page), 'searchMessages')).toBe(asked)
    expect((await photoSearches(page)).map((c) => c.split(' ').pop())).toEqual(['0', '6'])
})

test('a newer search never shows what an older one finds late', async ({ context, page }) => {
    await fakeCase(context, 'tagged', 'taggedslow')
    await noSizeFloor(page)
    await page.goto(`/chat/-1013?q=${encodeURIComponent('#lanterns')}`)
    const field = page.locator('input[type=search]')
    await expect(field).toBeVisible()
    // The older search is on its way to Telegram when the words change.
    await expect.poll(async () => (await photoSearches(page)).length).toBeGreaterThan(0)
    await field.fill('#rivers')
    await expect(card(page, 'Meadow')).toHaveCount(1)
    // Past the slow answers (and the pages they would lead to).
    await page.waitForTimeout(4000)
    await expect(card(page, 'Meadow')).toHaveCount(1)
    await expect(page.locator('.card')).toHaveCount(1)
})
