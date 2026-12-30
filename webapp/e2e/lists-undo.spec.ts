// A list's removal can be undone, and a press outside leaves typed words alone (ux-basics T6).
import { expect, test, type Page } from '@playwright/test'
import { goTo, noSizeFloor } from './helpers'

async function outside(page: Page) {
    await page.mouse.click(5, 5)
}

async function inNewList(page: Page) {
    await page.goto('/chat/-1001')
    await page.locator('.card').first().click({ button: 'right' })
    await page.locator('dialog.card-menu[open]').getByRole('button', { name: /Add to a list/ }).click()
    await page.getByRole('button', { name: /New list/ }).click()
    await page.getByRole('textbox').fill('Evenings')
    await page.keyboard.press('Enter')
    await goTo(page, '/lists')
    await expect(page.locator('.card')).toHaveCount(1)
}

for (const [form, width, height] of [['phone', 390, 844], ['desktop', 1280, 800]] as const) {
    test.describe(form, () => {
        test.use({ viewport: { width, height }, screen: { width, height }, hasTouch: form === 'phone', isMobile: form === 'phone' })

        test.beforeEach(async ({ page }) => {
            await noSizeFloor(page)
        })

        test('Remove from list, then Undo', async ({ page }) => {
            await inNewList(page)
            await page.locator('.row-more summary, details summary').first().click()
            await page.getByRole('button', { name: 'Remove from list' }).click()
            await expect(page.locator('.card')).toHaveCount(0)
            await page.getByRole('button', { name: 'Undo' }).click()
            await expect(page.locator('.card')).toHaveCount(1)
            await page.reload()
            await expect(page.locator('.card')).toHaveCount(1)
        })

        test('a press outside closes the name box only while nothing is typed', async ({ page }) => {
            await page.goto('/lists')
            await page.getByRole('button', { name: /New list/ }).first().click()
            const box = page.locator('dialog[open]')
            await box.getByRole('textbox').fill('Half typed')
            await outside(page)
            await expect(box.getByRole('textbox')).toHaveValue('Half typed')
            await box.getByRole('textbox').fill('')
            await outside(page)
            await expect(box).toHaveCount(0)
        })
    })
}
