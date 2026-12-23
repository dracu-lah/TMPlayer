// Home's Folders row, a folder's own page and the Chats page narrowed to a folder. The fake account's folders are behind the `folders` flag
// (e2e/fake/mtcute.ts). WRITE_SHOTS=1 also writes design/web-folders-2026-12-24/.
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
    // The name's clapper emoji becomes the white glyph on the folder's colour.
    await expect(tiles.first().locator('.folder-art svg')).toBeVisible()
    await expect(tiles.first().locator('.folder-art')).toHaveAttribute('data-hue', /.+/)
    const art = (await tiles.first().locator('.folder-art').boundingBox())!
    expect(Math.abs(art.width - art.height)).toBeLessThan(1)
    await tiles.first().click()
    await expect(page).toHaveURL(/\/folder\/2$/)
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Shelf')
    // The heading names the page once: no pill beside Back says it again.
    await expect(page.locator('.title-pill')).toBeHidden()
    // Named chats, one of them in the archive.
    await page.locator('.folder-head-words a').click()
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

test("a folder's page shows its videos, plays the newest and takes another icon", async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/folder/3')
    await expect(page.locator('.card').first()).toBeVisible({ timeout: 20_000 })
    await expect(page.getByRole('button', { name: 'Play newest' })).toBeVisible()
    await page.getByRole('button', { name: 'Change icon' }).click()
    const dialog = page.getByRole('dialog', { name: 'Change icon' })
    await dialog.getByRole('button', { name: 'Star' }).click()
    await dialog.getByRole('button', { name: 'Slate' }).click()
    await dialog.getByRole('button', { name: 'Done' }).click()
    await expect(page.locator('.folder-head-art')).toHaveAttribute('data-hue', 'slate')
    await page.reload()
    await expect(page.locator('.folder-head-art')).toHaveAttribute('data-hue', 'slate')
    // An empty folder says so.
    await page.goto('/folder/4')
    await expect(page.getByText('No chats', { exact: false })).toBeVisible()
    await page.goto('/folder/99')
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
    mkdirSync('../design/web-folders-2026-12-24', { recursive: true })
    const shot = (name: string) => page.screenshot({ path: `../design/web-folders-2026-12-24/${name}.png` })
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
        const home = page.url()
        await page.goto(name === 'tv' ? '/chats?folder=2&tv=1' : '/chats?folder=2')
        await expect(page.locator('.chat-name').first()).toBeVisible({ timeout: 20_000 })
        await shot(`${name}-chats`)
        await page.goto(home)
        await first.click()
        await expect(page.locator('.folder-head')).toBeVisible({ timeout: 20_000 })
        await page.waitForTimeout(1500)
        await shot(`${name}-folder`)
        await page.evaluate(() => (document.documentElement.dir = 'rtl'))
        await shot(`${name}-folder-rtl`)
        await page.evaluate(() => (document.documentElement.dir = 'ltr'))
        await page.getByRole('button', { name: 'Change icon' }).click()
        await page.waitForTimeout(400)
        await shot(`${name}-icons`)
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
        expect(await on()).toContain('/folder/')
    }).toPass({ timeout: 20_000 })
    await page.keyboard.press('ArrowRight')
    const href = await on()
    await page.keyboard.press('Enter')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Every channel there is in this account', { timeout: 20_000 })
    await page.keyboard.press('Escape')
    await expect.poll(on).toBe(href)
})

test('Chats goes folder by folder, the page reads by chat, and a folder can stand on Home or be hidden', async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/chats')
    const picker = page.locator('.folder-picker')
    await expect(picker.locator('a')).toHaveText(['All chats', 'Shelf', 'Every channel there is in this account', 'Empty'], { timeout: 20_000 })
    await picker.getByRole('link', { name: 'Shelf' }).click()
    await expect(names(page)).toHaveText(['Test Clips', 'Archived Reels'])
    await page.locator('.folder-videos').click()
    await expect(page).toHaveURL(/\/folder\/2$/)
    await page.getByRole('button', { name: 'Newest', exact: true }).click()
    await expect(page.getByRole('button', { name: 'By chat', exact: true })).toBeVisible()
    await expect(page.locator('.home-row h2')).toHaveText(['Test Clips', 'Archived Reels'])
    await expect(page.locator('.home-row .card').first()).toBeVisible({ timeout: 20_000 })
    await page.getByRole('button', { name: 'Add to Home' }).click()
    await page.getByRole('link', { name: 'Home', exact: true }).click()
    const added = page.locator('[data-row="folder-2"]')
    await expect(added.locator('.card').first()).toBeVisible({ timeout: 20_000 })
    await row(page).locator('.folder-tile').first().click({ button: 'right' })
    await page.locator('.folder-menu').getByRole('button', { name: 'Hide folder' }).click()
    await expect(added).toHaveCount(0)
    await expect(row(page).locator('.folder-tile')).toHaveCount(2)
    await page.getByRole('button', { name: 'Undo' }).click()
    await expect(row(page).locator('.folder-tile')).toHaveCount(3)
})

test('a folder page reopened after sign out shows nothing of the account', async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/folder/2')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Shelf', { timeout: 20_000 })
    await page.goto('/settings')
    await page.getByRole('button', { name: 'Sign out of Telegram' }).click()
    await page.getByRole('button', { name: 'Sign out', exact: true }).click()
    await expect(page).toHaveURL(/\/signin/)
    await page.goBack()
    await expect(page.locator('.folder-head')).toHaveCount(0)
    await expect(page.getByText('Shelf')).toHaveCount(0)
})
