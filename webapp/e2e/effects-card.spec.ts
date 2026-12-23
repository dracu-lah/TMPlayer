// Home's card on a weak device (deviceMemory 2 GB): it stands below the carousel, "Use recommended" picks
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
        const card = page.getByRole('region', { name: 'Animations and effects are all on' })
        await expect(card).toBeVisible({ timeout: 20_000 })
        if (process.env.WRITE_SHOTS) await page.screenshot({ path: `${SHOTS}/card-web-${name}.png` })
        await card.getByRole('button', { name: 'Use recommended' }).click()
        await expect(card).toHaveCount(0)
        await expect(page.locator('html')).toHaveAttribute('data-motion', 'subtle')
        await page.reload()
        await expect(page.locator('html')).toHaveAttribute('data-motion', 'subtle')
        await expect(card).toHaveCount(0)
    })
}
