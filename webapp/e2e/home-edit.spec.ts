// My channels and Edit Home (the apps' HM-1) and the Chats page's search of chats and videos (CH-1).
// WRITE_SHOTS=1 also writes design/web-home-2026-12-24/.
import { mkdirSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

const row = (page: Page, name: string) => page.locator('.home-row', { has: page.getByRole('heading', { name, exact: true }) })
const names = (page: Page) => row(page, 'My channels').locator('.folder-name')

test('My channels is removed with Undo, renamed, and its channels left out, from the row', async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/')
    await expect(names(page).filter({ hasText: 'Test Clips' })).toBeVisible({ timeout: 20_000 })
    // Removed, and taken back.
    await row(page, 'My channels').locator('.row-head').click({ button: 'right' })
    await page.getByRole('button', { name: 'Remove from Home' }).click()
    await expect(row(page, 'My channels')).toHaveCount(0)
    await page.getByRole('button', { name: 'Undo' }).click()
    await expect(names(page).first()).toBeVisible()
    // Renamed, one channel left out, from a held tile's menu; the choice survives a reload.
    await names(page).first().click({ button: 'right' })
    await page.getByRole('button', { name: 'Choose channels' }).click()
    const editor = page.getByRole('dialog', { name: 'Choose channels' })
    await editor.getByRole('textbox', { name: 'Row name' }).fill('  Shelves  ')
    await editor.getByRole('button', { name: 'Hide: Test Clips' }).click()
    await editor.getByRole('button', { name: 'Done' }).click()
    await expect(row(page, 'Shelves').locator('.folder-name').first()).toBeVisible()
    await expect(row(page, 'Shelves').locator('.folder-name').filter({ hasText: 'Test Clips' })).toHaveCount(0)
    await page.reload()
    await expect(row(page, 'Shelves').locator('.folder-name').first()).toBeVisible({ timeout: 20_000 })
    await expect(row(page, 'Shelves').locator('.folder-name').filter({ hasText: 'Test Clips' })).toHaveCount(0)
})

test('Edit Home lists every row, and a row switched off or moved there is so on Home', async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/')
    await expect(row(page, 'Folders')).toBeVisible({ timeout: 20_000 })
    await page.getByRole('link', { name: 'Edit Home' }).click()
    const list = page.locator('.order-list')
    const titles = list.locator('.set-title')
    await expect(titles).toContainText(['Carousel on Home', 'Continue watching', 'New releases in your chats', 'Recently added', 'My channels', 'Folders'])
    await expect(titles.last()).toHaveText('Tips and cards')
    await list.getByRole('button', { name: 'Hide: My channels' }).click()
    await list.getByRole('button', { name: 'Move up: Folders' }).click()
    await list.getByRole('button', { name: 'Move up: Folders' }).click()
    await expect(titles.nth(3)).toHaveText('Folders')
    await page.goto('/')
    await expect(row(page, 'Folders')).toBeVisible({ timeout: 20_000 })
    await expect(row(page, 'My channels')).toHaveCount(0)
    await expect(page.locator('.home-row h2').first()).toHaveText('Folders')
})

test('one folder is no Folders row', async ({ page, context }) => {
    await fakeCase(context, 'onefolder')
    await noSizeFloor(page)
    await page.goto('/')
    await expect(names(page).first()).toBeVisible({ timeout: 20_000 })
    await expect(row(page, 'Folders')).toHaveCount(0)
})

test('the Chats page searches chats, then videos, and videos stand alone with no chat found', async ({ page, context }) => {
    await noSizeFloor(page)
    await page.goto('/chats')
    const field = page.getByRole('searchbox', { name: 'Search videos and chats' })
    const videos = page.locator('.chats-videos')
    // One letter asks for no videos.
    await field.fill('c')
    await expect(page).toHaveURL(/q=c$/)
    await expect(videos).toHaveCount(0)
    await field.fill('clip')
    await expect(page.locator('.chat-name').filter({ hasText: 'Test Clips' })).toBeVisible()
    await expect(videos.locator('.card').first()).toBeVisible({ timeout: 20_000 })
    // A word in no chat's name: the videos alone, no empty state, no press.
    await field.fill('harbour')
    await expect(videos.locator('.card').first()).toBeVisible({ timeout: 20_000 })
    await expect(page.locator('.chat-name')).toHaveCount(0)
    await expect(page.getByRole('button', { name: 'Clear search' })).toHaveCount(0)
    // Nothing of either: said once, with the way out.
    await field.fill('zzzz nothing')
    await expect(page.getByRole('button', { name: 'Clear search' })).toBeVisible({ timeout: 20_000 })
})

test('pictures', async ({ page, context, browserName }) => {
    test.skip(!process.env.WRITE_SHOTS || browserName !== 'chromium', 'pictures, on demand')
    test.setTimeout(180_000)
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    mkdirSync('../design/web-home-2026-12-24', { recursive: true })
    const shot = (name: string) => page.screenshot({ path: `../design/web-home-2026-12-24/${name}.png` })
    for (const [name, width, height, tv] of [['phone', 390, 844, ''], ['desktop', 1280, 800, ''], ['tv', 1920, 1080, '?tv=1']] as const) {
        await page.setViewportSize({ width, height })
        await page.goto(`/${tv}`)
        const first = names(page).first()
        await expect(first).toBeVisible({ timeout: 20_000 })
        // Every picture is taken at rest.
        const still = () => page.waitForTimeout(800)
        if (tv) await row(page, 'My channels').locator('.channel-tile').first().focus()
        else await row(page, 'My channels').evaluate((el) => el.scrollIntoView({ block: 'center' }))
        await still()
        await shot(`${name}-home`)
        if (tv) await page.keyboard.press('ContextMenu')
        else await first.click({ button: 'right' })
        await expect(page.getByRole('button', { name: 'Remove from Home' })).toBeVisible()
        await still()
        await shot(`${name}-menu`)
        await page.getByRole('button', { name: 'Choose channels' }).click()
        await still()
        await shot(`${name}-channels`)
        await page.getByRole('button', { name: 'Done' }).click()
        await page.goto(tv ? `/settings${tv}#home_order` : '/settings/home')
        const list = page.locator('.order-list')
        await expect(list).toBeVisible({ timeout: 20_000 })
        await list.evaluate((el) => el.scrollIntoView({ block: 'center' }))
        await still()
        await shot(`${name}-edit`)
        // By the address: the TV's field takes letters only after OK.
        await page.goto(`/chats?q=clip${tv && '&tv=1'}`)
        await expect(page.locator('.chats-videos .card').first()).toBeVisible({ timeout: 20_000 })
        await still()
        await shot(`${name}-search`)
    }
})
