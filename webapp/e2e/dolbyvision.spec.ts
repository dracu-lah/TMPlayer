// The note for a Dolby Vision video with no compatible base picture (player/dolbyvision.ts): profile 5 gets it once,
// 8.1 not at all. The clips are plain HEVC test pictures with the label added (testmedia/dvcc.py).
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor, openCard, openClips, playsPast } from './helpers'

/** Counts every time the note appears on the page, from now on. */
const countNotes = (page: Page) =>
    page.evaluate(() => {
        const w = window as unknown as { notes: number }
        w.notes = 0
        let up = false
        new MutationObserver(() => {
            const now = !!document.querySelector('[role=status] .pc-notice')?.textContent?.includes('Dolby Vision')
            if (now && !up) w.notes++
            up = now
        }).observe(document.body, { subtree: true, childList: true, characterData: true })
    })
const notes = (page: Page) => page.evaluate(() => (window as unknown as { notes: number }).notes)
const video = (page: Page) => page.locator('video').first()

test('a Dolby Vision profile 5 video says so once, profile 8.1 says nothing', async ({ page, context }, info) => {
    test.skip(info.project.name !== 'chromium', 'it needs a browser without HEVC that can encode H.264, to play the clips at all')
    test.slow()
    await fakeCase(context, 'dolby')
    await noSizeFloor(page)
    await openClips(page)
    await countNotes(page)
    await openCard(page, 'Dolby Five')
    await playsPast(page, 1)
    await expect(page.locator('[role=status] .pc-notice')).toContainText('Dolby Vision')
    await page.getByRole('button', { name: 'Close' }).click()
    await video(page).evaluate((v: HTMLVideoElement) => v.pause())
    await video(page).evaluate((v: HTMLVideoElement) => ((v.currentTime = 6), v.play()))
    await playsPast(page, 7)
    expect(await notes(page)).toBe(1)

    await page.goBack()
    await page.goBack()
    await openCard(page, 'Dolby Eight')
    await playsPast(page, 2)
    expect(await notes(page)).toBe(1)

    // Opened again in the same visit: already told.
    await page.goBack()
    await page.goBack()
    await openCard(page, 'Dolby Five')
    await playsPast(page, 1)
    await video(page).evaluate((v: HTMLVideoElement) => ((v.currentTime = 2), v.play()))
    await playsPast(page, 4)
    expect(await notes(page)).toBe(1)
})

// Chromium takes a `dvh1` MP4 as it is and plays its sound alone, with no error. The same file with its
// entry named `dvh1`; `canPlayType` is made to say yes, as a TV's does.
test('a dvh1 file the browser shows no picture for is repacked at the same second, once remembered', async ({ page, context }, info) => {
    test.skip(info.project.name !== 'chromium', 'it needs a browser without HEVC that can encode H.264')
    test.slow()
    await page.addInitScript(() => {
        const can = HTMLMediaElement.prototype.canPlayType
        HTMLMediaElement.prototype.canPlayType = function (mime: string) {
            return /hvc1|mp4a/.test(mime) ? 'probably' : can.call(this, mime)
        }
    })
    const said: string[] = []
    page.on('console', (m) => said.push(m.text()))
    await fakeCase(context, 'dolby')
    await noSizeFloor(page)
    await openClips(page)
    await openCard(page, 'Dolby Named')
    await expect.poll(() => video(page).evaluate((v: HTMLVideoElement) => (v.videoWidth > 0 ? v.currentTime : 0)), { timeout: 30_000 }).toBeGreaterThan(4)
    expect(said.join('\n')).toContain('Dolby Vision file played by the browser gave')
    // The reason is still in the details once the repack's picture runs.
    await video(page).evaluate((v: HTMLVideoElement) => (v.pause(), v.play()))
    await page.locator('.pc').focus()
    await page.keyboard.press('i')
    await expect(page.locator('.pc-details')).toContainText('(the browser showed no picture')
    expect(await page.evaluate(() => localStorage.getItem('tmplayer-dolby'))).toContain('"nativeOff":true')

    // The next video does not try the browser's own player again.
    said.length = 0
    await page.goBack()
    await page.goBack()
    await openCard(page, 'Dolby Named')
    await expect.poll(() => video(page).evaluate((v: HTMLVideoElement) => v.videoWidth), { timeout: 30_000 }).toBeGreaterThan(0)
    expect(said.join('\n')).not.toContain('played by the browser gave')
})
