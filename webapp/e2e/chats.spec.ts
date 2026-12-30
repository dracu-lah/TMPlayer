// Which chats TMPlayer shows videos from: the chats picker with the archive (HX27, HX32), over the fake Telegram.
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

// 'picked' (vite.e2e.ts): an answered account with no chats picked, as the test server's default 'all' is the
// All chats switch on since HX86, every tick disabled.
test.beforeEach(async ({ context }) => {
    await fakeCase(context, 'picked')
})

test('the picker reads the archive, and its filter lists only archived chats', async ({ page }) => {
    await page.goto('/added-chats')
    await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeVisible()
    await page.getByRole('button', { name: 'Archived', exact: true }).click()
    await expect(page.getByRole('checkbox', { name: 'Archived Reels' })).toBeVisible()
    await expect(page.getByRole('checkbox', { name: 'Old Group' })).toBeVisible()
    await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toHaveCount(0)
    await page.getByRole('button', { name: 'People', exact: true }).click()
    await expect(page.getByRole('checkbox', { name: 'Saved Messages' })).toBeVisible()
    await expect(page.getByRole('checkbox', { name: 'Archived Reels' })).toHaveCount(0)
})

test('an archived chat that was added is browsed in Chats', async ({ page }) => {
    await page.goto('/chats')
    // The empty state's button and the header's round one both open the picker; the empty state's draws once the list has answered.
    await page.locator('a.outline-button', { hasText: 'Choose chats' }).click()
    await page.getByRole('button', { name: 'Archived', exact: true }).click()
    await page.getByRole('checkbox', { name: 'Archived Reels' }).check()
    await page.getByRole('button', { name: 'Done' }).click()
    await expect(page).toHaveURL(/\/chats$/)
    await expect(page.getByRole('link', { name: /Archived Reels/ })).toBeVisible()
    await expect(page.getByRole('link', { name: /Test Clips/ })).toHaveCount(0)
})

test('leaving the picker with ticks not saved asks first', async ({ page }) => {
    await page.goto('/chats')
    await page.locator('a.outline-button', { hasText: 'Choose chats' }).click()
    await page.getByRole('checkbox', { name: 'Test Clips' }).check()
    await page.getByRole('button', { name: 'Back' }).click()
    const ask = page.getByRole('dialog', { name: 'Discard changes?' })
    await expect(ask).toBeVisible()
    await ask.getByRole('button', { name: 'Cancel' }).click()
    await expect(page).toHaveURL(/\/added-chats$/)
    await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeChecked()
    await page.getByRole('button', { name: 'Back' }).click()
    await ask.getByRole('button', { name: 'Discard' }).click()
    await expect(page).toHaveURL(/\/chats$/)
})

test('Select all over a thousand chats asks first', async ({ page }) => {
    await page.goto('/added-chats')
    await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeVisible()
    await page.getByRole('button', { name: 'Select all' }).click()
    const ask = page.getByRole('dialog', { name: /^Select [\d,]+ chats\?$/ })
    await expect(ask).toBeVisible()
    await ask.getByRole('button', { name: 'Select all' }).click()
    await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeChecked()
    await expect(page.getByRole('button', { name: 'Clear' })).toBeVisible()
})

test('a chosen group upgraded to a supergroup keeps its place under the new id, and stays out once taken out', async ({ context, page }) => {
    await fakeCase(context, 'picked', 'upgraded')
    await page.goto('/added-chats')
    await page.getByRole('checkbox', { name: 'Old Yard' }).check()
    await page.getByRole('button', { name: 'Done' }).click()
    await expect(page).toHaveURL(/\/$/)
    // The next visit's read of the chat list carries the choice.
    await page.goto('/chats')
    await expect(page.getByRole('link', { name: /New Yard/ })).toBeVisible()
    await expect(page.getByRole('link', { name: /Old Yard/ })).toBeVisible()
    await page.goto('/added-chats')
    // The list draws only the rows in view: searching brings the chat's row up.
    await page.getByRole('searchbox', { name: 'Search chats' }).fill('Yard')
    await page.getByRole('checkbox', { name: 'New Yard' }).uncheck()
    await page.getByRole('button', { name: 'Done' }).click()
    await page.goto('/chats')
    await expect(page.getByRole('link', { name: /Old Yard/ })).toBeVisible()
    await expect(page.getByRole('link', { name: /New Yard/ })).toHaveCount(0)
})

// UX T3: the name was in the list just pressed, so the chat's page has it at once, with grey cards under it.
test.describe('a chat says its name at once', () => {
    const pill = (page: Page) => page.locator('.page-bar .title-pill')

    test('from the Chats list, before the videos are in', async ({ page, context }) => {
        // Set from the start: the fake reads it once, when its worker starts.
        await fakeCase(context, 'slow')
        await noSizeFloor(page)
        await page.goto('/chats')
        await expect(page.locator('main a[href="/chat/-1001"]').first()).toBeVisible()
        await page.locator('main a[href="/chat/-1001"]').first().click()
        await expect(pill(page)).toContainText('Test Clips', { timeout: 300 })
        await expect(page.locator('.chat-waiting')).toBeVisible()
        await expect(page.locator('.vgrid .card').first()).toBeVisible({ timeout: 15_000 })
        await expect(page.locator('.chat-waiting')).toHaveCount(0)
    })

    test('a pasted address has none until the chat’s own, and a state that is not one shows nothing', async ({ page, context }) => {
        await noSizeFloor(page)
        await fakeCase(context, 'slow')
        await page.goto('/chat/-1001')
        await expect(page.locator('.chat-waiting')).toBeVisible()
        await expect(pill(page)).toBeHidden()
        await page.evaluate(() => history.replaceState({ ...history.state, chat: { title: 7, photo: {} } }, ''))
        await page.reload()
        await expect(page.locator('.chat-waiting')).toBeVisible()
        await expect(pill(page)).toBeHidden()
        await expect(pill(page)).toContainText('Test Clips', { timeout: 15_000 })
    })
})
