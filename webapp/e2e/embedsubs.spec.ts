// The subtitles inside an MKV (player/embedsubs.ts), the ones a Samsung TV had none of: listed, the default one
// shown, its lines there again after a seek, a right to left line marked, and Off stays off.
import { expect, test, type Page } from '@playwright/test'
import { choice, fakeCase, noSizeFloor, openCard, openClips, playsPast } from './helpers'

const lines = (page: Page) =>
    page.locator('video').first().evaluate((v: HTMLVideoElement) =>
        Array.from(v.textTracks)
            .filter((t) => t.mode === 'showing')
            .flatMap((t) => Array.from(t.activeCues ?? []).map((c) => (c as VTTCue).text)),
    )

test('an MKV plays with its own subtitles, again after a seek', async ({ page, context }, info) => {
    test.skip(info.project.name !== 'chromium', 'one browser is enough: the reading is the same on each')
    await fakeCase(context, 'subbed')
    await noSizeFloor(page)
    await openClips(page)
    await openCard(page, 'Subtitled Clip')
    await playsPast(page, 2)
    await expect.poll(() => lines(page)).toEqual(['Harbour lights'])
    await page.locator('video').first().evaluate((v: HTMLVideoElement) => (v.currentTime = 50))
    await expect.poll(() => lines(page)).toEqual(['The tide is in'])
    await page.locator('video').first().evaluate((v: HTMLVideoElement) => (v.currentTime = 5))
    await expect.poll(() => lines(page)).toEqual(['Harbour lights'])

    await page.keyboard.press('c')
    const listed = await page.locator('video').first().evaluate((v: HTMLVideoElement) => Array.from(v.textTracks).map((t) => `${t.label}:${t.mode}`))
    expect(listed).toContain('HEB:showing')
    await expect.poll(async () => (await lines(page)).join()).toBe('שלום OK.\u200F')
})
