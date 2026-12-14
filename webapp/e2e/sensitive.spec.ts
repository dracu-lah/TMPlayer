// 18+ videos (LG8): a video Telegram marks 18+ is listed with its picture blurred and the 18+ mark.
// Enter (or OK on a TV remote) shows it and the focus stays on the card; the next Enter opens it.
// The setting "Show sensitive media without blur" shows every one. Walked with keys only.
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

const card = (page: Page) => page.getByRole('link', { name: /Sensitive Clip/ })
const focusedName = (page: Page) => page.evaluate(() => document.activeElement?.textContent ?? '')

async function layout(page: Page, form: 'tv' | 'phone') {
    await page.evaluate((f) => localStorage.setItem('tmplayer-layout', f), form)
}

for (const form of ['tv', 'phone'] as const) {
    test.describe(`18+ videos on the ${form} layout`, () => {
        test.skip(({ browserName }) => browserName !== 'chromium', 'runs in Chromium')
        test.beforeEach(async ({ page, context }) => {
            await fakeCase(context, 'sensitive')
            await noSizeFloor(page)
            await layout(page, form)
        })

        test('the picture is blurred with the 18+ mark; Enter shows it and keeps the focus; the next Enter opens it', async ({ page }) => {
            await page.goto('/chat/-1001')
            await expect(card(page)).toBeVisible()
            await expect(card(page).locator('.card-art')).toHaveClass(/blurred/)
            await expect(card(page).locator('.sensitive-label')).toHaveText('18+')
            await expect(card(page).locator('.sensitive-hint')).toHaveText(form === 'tv' ? 'Press OK to show' : 'Tap to show')
            await card(page).focus()
            await page.keyboard.press('Enter')
            await expect(card(page).locator('.card-art')).not.toHaveClass(/blurred/)
            await expect(card(page).locator('.sensitive-veil')).toHaveCount(0)
            await expect(page).toHaveURL(/\/chat\/-1001/)
            expect(await focusedName(page)).toContain('Sensitive Clip')
            await page.keyboard.press('Enter')
            await expect(page).toHaveURL(/\/video\/-1001\//)
        })

        test('Show sensitive media without blur leaves every picture as it is', async ({ page }) => {
            test.skip(form === 'tv', 'the TV panel is the same setting; the phone page draws the switch')
            await page.goto('/settings/account')
            const row = page.getByRole('switch', { name: /Show sensitive media without blur/ })
            await expect(row).toHaveAttribute('aria-checked', 'false')
            await row.click()
            await expect(row).toHaveAttribute('aria-checked', 'true')
            await page.goto('/chat/-1001')
            await expect(card(page)).toBeVisible()
            await expect(card(page).locator('.card-art')).not.toHaveClass(/blurred/)
            await expect(card(page).locator('.sensitive-veil')).toHaveCount(0)
        })
    })
}

test.describe('the account decides', () => {
    test.skip(({ browserName }) => browserName !== 'chromium', 'runs in Chromium')
    test('the setting on, but the Telegram account not allowing 18+, stays blurred', async ({ page, context }) => {
        await fakeCase(context, 'sensitive', 'sensitiveoff')
        await noSizeFloor(page)
        await page.goto('/settings/account')
        await page.getByRole('switch', { name: /Show sensitive media without blur/ }).click()
        await page.goto('/chat/-1001')
        await expect(card(page)).toBeVisible()
        await expect(card(page).locator('.card-art')).toHaveClass(/blurred/)
    })
})
