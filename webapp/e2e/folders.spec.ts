// Home's Folders row and the Chats page narrowed to a folder. The fake account's folders are behind the `folders` flag
// (e2e/fake/mtcute.ts). WRITE_SHOTS=1 also writes design/web-folders-2026-12-23/.
import { mkdirSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

const row = (page: Page) => page.locator('.home-row', { has: page.getByRole('heading', { name: 'Folders' }) })
const names = (page: Page) => page.locator('.chat-name')

test('Home shows the folders as square tiles, and a tap opens the chats one holds', async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/')
    const tiles = row(page).locator('.folder-tile')
    await expect(tiles.locator('.folder-name')).toHaveText(['Shelf', 'Every channel there is in this account', 'Empty'])
    await expect(tiles.first().locator('.folder-art')).toHaveText('\u{1F3AC}')
    const art = (await tiles.first().locator('.folder-art').boundingBox())!
    expect(Math.abs(art.width - art.height)).toBeLessThan(1)
    // Named chats, one of them in the archive.
    await tiles.first().click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('\u{1F3AC} Shelf')
    await expect(names(page)).toHaveText(['Test Clips', 'Archived Reels'])
    await page.getByRole('link', { name: 'Chats', exact: true }).and(page.locator('.folder-back')).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Chats')
    await expect(names(page).first()).toBeVisible()
    // A folder by kind holds channels only, and an empty one says so.
    await page.goto('/chats?folder=3')
    await expect(names(page).filter({ hasText: 'Archived Reels' })).toBeVisible()
    await expect(names(page).filter({ hasText: /^Group|Old Group/ })).toHaveCount(0)
    await page.goto('/chats?folder=4')
    await expect(page.getByText('No chats', { exact: false })).toBeVisible()
    // One Telegram no longer has: the whole list.
    await page.goto('/chats?folder=99')
    await expect(page).toHaveURL(/\/chats$/)
})

for (const flag of ['', 'foldersbad']) {
    test(`no folders, no row (${flag || 'none'})`, async ({ page, context }) => {
        await fakeCase(context, ...(flag ? [flag] : []))
        await noSizeFloor(page)
        await page.goto('/')
        await expect(page.locator('.home-row .card').first()).toBeVisible({ timeout: 20_000 })
        await expect(row(page)).toHaveCount(0)
    })
}

test('pictures', async ({ page, context, browserName }) => {
    test.skip(!process.env.WRITE_SHOTS || browserName !== 'chromium', 'pictures, on demand')
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    mkdirSync('../design/web-folders-2026-12-23', { recursive: true })
    const shot = (name: string) => page.screenshot({ path: `../design/web-folders-2026-12-23/${name}.png` })
    for (const [name, width, height, path] of [['phone', 390, 844, '/'], ['desktop', 1280, 800, '/'], ['tv', 1920, 1080, '/?tv=1']] as const) {
        await page.setViewportSize({ width, height })
        await page.goto(path)
        const first = row(page).locator('.folder-tile').first()
        await expect(first).toBeVisible({ timeout: 20_000 })
        if (name === 'tv') {
            await page.keyboard.press('ArrowDown')
            await first.focus()
        } else await first.scrollIntoViewIfNeeded()
        await shot(`${name}-home`)
        await first.click()
        await expect(names(page).first()).toBeVisible()
        await shot(`${name}-folder`)
    }
})

test('on a TV the remote walks down to a folder, opens it and comes back to it', async ({ page, context }) => {
    await page.setViewportSize({ width: 1280, height: 720 })
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/?tv=1')
    await expect(row(page).locator('.folder-tile').first()).toBeVisible({ timeout: 20_000 })
    await expect(page.locator('.home-row .card').first()).toBeVisible()
    const on = () => page.evaluate(() => document.activeElement?.getAttribute('href') ?? '')
    await expect(async () => {
        await page.keyboard.press('ArrowDown')
        expect(await on()).toContain('/chats?folder=')
    }).toPass({ timeout: 20_000 })
    await page.keyboard.press('ArrowRight')
    const href = await on()
    await page.keyboard.press('Enter')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Every channel there is in this account')
    await page.keyboard.press('Escape')
    await expect.poll(on).toBe(href)
})
