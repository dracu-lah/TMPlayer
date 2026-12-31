// A saved place past the end of the file (the clip is 4 s): it opens from the beginning, instead of
// ending at once (Chromium) or never starting (WebKit, "This video hasn't started").
import { expect, test } from '@playwright/test'
import { leftPartWay, noSizeFloor, openCard, openClips, playsPast } from './helpers'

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

// An AVI goes to libav.js without the browser's probe, so the file's length is read there.
test('the same for a file libav.js opens', async ({ page }) => {
    await noSizeFloor(page)
    await openClips(page)
    await openCard(page, 'Old Clip')
    await playsPast(page, 0.3)
    const url = page.url()
    // Away from the player first: closing it writes its own place.
    await page.goto('/__e2e/sizes')
    // The first watch's last save is noted there too, and would be folded back over the place put below.
    await page.evaluate(() => localStorage.clear())
    await leftPartWay(page, 20, Number(new URL(url).pathname.split('/').pop()))
    await page.goto(url)
    const video = page.locator('video').first()
    await expect.poll(() => video.evaluate((v: HTMLVideoElement) => v.currentTime), { timeout: 20_000 }).toBeGreaterThan(0.3)
    expect(await video.evaluate((v: HTMLVideoElement) => v.ended)).toBe(false)
    expect(await video.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeLessThan(3)
})
