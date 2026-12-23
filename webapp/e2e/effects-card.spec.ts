// Home's card on a weak device (deviceMemory 2 GB): it stands below the carousel, "Reduce animations" picks
// Subtle and marks the page, and it does not come back. WRITE_SHOTS=1 writes the pictures into design/.
import { expect, test } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

test.skip(({ browserName }) => browserName !== 'chromium', 'Chromium alone says how much memory the device has')

const SHOTS = '../design/animations-setting-2026-12-23'

for (const [name, width, height] of [['phone', 390, 844], ['desktop', 1280, 800]] as const) {
    test(`the weak device card at ${name} width`, async ({ page, context }) => {
        await page.setViewportSize({ width, height })
        await page.addInitScript(() => Object.defineProperty(navigator, 'deviceMemory', { get: () => 2 }))
        await fakeCase(context)
        await noSizeFloor(page)
        await page.goto('/')
        const card = page.getByRole('region', { name: 'Animations are all on' })
        await expect(card).toBeVisible({ timeout: 20_000 })
        if (process.env.WRITE_SHOTS) await page.screenshot({ path: `${SHOTS}/card-web-${name}.png` })
        await card.getByRole('button', { name: 'Reduce animations' }).click()
        await expect(card).toHaveCount(0)
        await expect(page.locator('html')).toHaveAttribute('data-motion', 'subtle')
        await page.reload()
        await expect(page.locator('html')).toHaveAttribute('data-motion', 'subtle')
        await expect(card).toHaveCount(0)
    })
}

test('Not now keeps everything on and the card stays away', async ({ page, context }) => {
    await page.addInitScript(() => Object.defineProperty(navigator, 'deviceMemory', { get: () => 2 }))
    await fakeCase(context)
    await noSizeFloor(page)
    await page.goto('/')
    const card = page.getByRole('region', { name: 'Animations are all on' })
    await card.getByRole('button', { name: 'Not now' }).click({ timeout: 20_000 })
    await page.reload()
    await expect(page.locator('.nav-cell').first()).toBeVisible()
    await expect(card).toHaveCount(0)
    expect(await page.evaluate(() => document.documentElement.dataset.motion ?? '')).toBe('')
})
