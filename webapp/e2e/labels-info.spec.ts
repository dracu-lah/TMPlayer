// "What the labels mean" on the web: an info button beside a versions list. A pointer on it shows the
// meanings, a press opens them in a dialog of their own that Escape closes alone, and the focus is back
// on the button. A phone taps it. Without WRITE_SHOTS=1 the pictures go to the temp folder.
import { expect, test } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'
import { shotsUrl } from './shots'

const SHOTS = shotsUrl('labels-info-2026-12-31/after')
const shot = (name: string) => new URL(name, SHOTS).pathname

for (const [name, width, height, touch] of [
    ['phone-390', 390, 844, true],
    ['desktop-1280', 1280, 800, false],
] as const) {
    test.describe(name, () => {
        test.use({ viewport: { width, height }, hasTouch: touch, isMobile: touch })

        test('the meanings open from the info button beside the copies and close alone', async ({ page }) => {
            await noSizeFloor(page)
            await page.goto('/chat/-1005')
            await page.locator('.card').filter({ hasText: 'Big Buck Bunny' }).first().click()
            await page.locator('.detail-copy-summary').click()
            const info = page.locator('.detail-versions').getByRole('button', { name: 'What the labels mean' })
            await expect(info).toBeVisible()
            const tip = page.locator('.tags-tip')
            await expect(tip).toBeHidden()
            await page.screenshot({ path: shot(`web-${name}.png`) })
            if (!touch) {
                await info.hover()
                await expect(tip).toBeVisible()
                await expect(tip).toContainText('HEVC')
                await expect(tip).toBeInViewport({ ratio: 1 })
                await page.screenshot({ path: shot(`web-${name}-hover.png`) })
                await info.focus()
                await page.keyboard.press('Escape')
                await expect(tip).toBeHidden()
            }
            await info.click()
            const dialog = page.locator('dialog.tags-dialog[open]')
            await expect(dialog).toContainText('HEVC')
            await page.screenshot({ path: shot(`web-${name}-open.png`), animations: 'disabled' })
            await page.keyboard.press('Escape')
            await expect(dialog).toHaveCount(0)
            await expect(info).toBeFocused()
            await expect(page).toHaveURL(/\/video\//)
        })

        test('in an episode picker, closing the meanings leaves the picker open', async ({ page, context }) => {
            await noSizeFloor(page)
            await fakeCase(context, 'versions')
            await page.goto('/chat/-1002')
            await page.locator('.card', { hasText: 'Harbour Notes' }).first().click()
            await page.locator('.versions-chip').first().click()
            const picker = page.locator('dialog.versions-picker[open]')
            await expect(picker).toBeVisible()
            const info = picker.getByRole('button', { name: 'What the labels mean' })
            await expect(info).toBeVisible()
            await info.click()
            await expect(page.locator('dialog.tags-dialog[open]')).toBeVisible()
            await page.keyboard.press('Escape')
            await expect(page.locator('dialog.tags-dialog[open]')).toHaveCount(0)
            await expect(picker).toBeVisible()
            await expect(info).toBeFocused()
        })
    })
}

// iOS before 15.4 has no modal dialog: the meanings stay hidden until asked for, open in place and close.
test('without showModal the meanings are hidden until the info button and Close hides them', async ({ page }) => {
    await page.addInitScript(() => {
        const proto = HTMLDialogElement.prototype as unknown as { showModal?: unknown; close?: unknown }
        delete proto.showModal
        delete proto.close
    })
    await noSizeFloor(page)
    await page.goto('/chat/-1005')
    await page.locator('.card').filter({ hasText: 'Big Buck Bunny' }).first().click()
    await page.locator('.detail-copy-summary').click()
    const dialog = page.locator('dialog.tags-dialog')
    await expect(dialog.first()).toBeHidden()
    const info = page.locator('.detail-versions').getByRole('button', { name: 'What the labels mean' })
    await info.click()
    const open = page.locator('dialog.tags-dialog[open].confirm-fallback')
    await expect(open).toContainText('HEVC')
    await open.getByRole('button', { name: 'Close' }).click()
    await expect(dialog.first()).toBeHidden()
})
