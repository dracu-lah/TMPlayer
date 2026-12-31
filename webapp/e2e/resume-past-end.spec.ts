// A saved place past the end of the file (the clip is 4 s): it opens from the beginning, instead of
// ending at once (Chromium) or never starting (WebKit, "This video hasn't started").
import { expect, test } from '@playwright/test'
import { leftPartWay, noSizeFloor } from './helpers'

test.slow()

test('a saved place past the end opens from the beginning', async ({ page }) => {
    await noSizeFloor(page)
    await leftPartWay(page, 20)
    await page.goto('/watch/-1001/1')
    const video = page.locator('video').first()
    await expect.poll(() => video.evaluate((v: HTMLVideoElement) => v.currentTime), { timeout: 20_000 }).toBeGreaterThan(0.3)
    expect(await video.evaluate((v: HTMLVideoElement) => v.ended)).toBe(false)
    expect(await video.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeLessThan(3)
})
