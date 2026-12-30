// Another sound track, proven by the sound itself: the two test files carry a 440 Hz tone in English and a
// 1000 Hz tone in French (testmedia/make-media.sh), and an analyser on the element says which one is heard.
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor, openCard, openClips, playsPast } from './helpers'

/** How long the new tone may take, seconds. */
const WITHIN = 2.5

const video = (page: Page) => page.locator('video').first()

/** Puts an analyser between the element and the speakers. */
async function listen(page: Page) {
    await video(page).evaluate(async (v: HTMLVideoElement) => {
        const ctx = new AudioContext()
        const analyser = ctx.createAnalyser()
        analyser.fftSize = 2048
        analyser.smoothingTimeConstant = 0
        ctx.createMediaElementSource(v).connect(analyser)
        analyser.connect(ctx.destination)
        await ctx.resume()
        const bins = new Uint8Array(analyser.frequencyBinCount)
        ;(window as unknown as { tone: () => number }).tone = () => {
            analyser.getByteFrequencyData(bins)
            let top = 0
            for (let i = 1; i < bins.length; i++) if (bins[i] > bins[top]) top = i
            return bins[top] < 60 ? 0 : (top * ctx.sampleRate) / analyser.fftSize
        }
    })
}

const tone = (page: Page) => page.evaluate(() => (window as unknown as { tone: () => number }).tone())
const hears = (page: Page, hz: number, timeout = 8000) => expect.poll(async () => Math.abs((await tone(page)) - hz) < 60, { timeout, intervals: [50] }).toBe(true)

/** The Audio list: its own button on a wide screen, under More on a phone. */
async function audioList(page: Page) {
    await page.mouse.move(5, 5)
    await video(page).dispatchEvent('pointermove')
    const own = page.getByRole('button', { name: /^Audio/ }).first()
    if (!(await own.isVisible())) {
        const more = page.getByRole('button', { name: /^More/ }).first()
        if (!(await more.isVisible())) await page.locator('video').first().click({ force: true })
        await more.click()
    }
    await own.click()
}

const track = (page: Page, language: 'ENG' | 'FRA') => page.getByRole('menuitemradio', { name: language }).or(page.getByRole('radio', { name: language })).first()

async function pick(page: Page, language: 'ENG' | 'FRA') {
    await audioList(page)
    await track(page, language).click()
}

/** Opens the file and waits for its first tone, with a few seconds of sound queued behind it. */
async function open(page: Page, ext: 'mkv' | 'mp4') {
    await openCard(page, ext === 'mkv' ? 'Sound Matroska Pair' : 'Sound Four Pair')
    await playsPast(page, 0.5)
    await listen(page)
    // WebKit on Linux can give the analyser nothing from a Media Source: then this cannot be told here.
    const heard = await hears(page, 440, 5000).then(() => true, () => false)
    test.skip(!heard, 'this browser gives the analyser no sound')
    await playsPast(page, 3)
}

test.beforeEach(async ({ page, context }) => {
    await fakeCase(context, 'twosound')
    await noSizeFloor(page)
    await openClips(page)
})

for (const ext of ['mkv', 'mp4'] as const) {
    test(`another sound track is heard at once, at the same place (${ext})`, async ({ page }, info) => {
        await open(page, ext)
        await audioList(page)
        // The browser that plays the MP4 itself gives it its first track only: the choice says so.
        if (await track(page, 'FRA').isDisabled()) {
            expect(ext).toBe('mp4')
            return
        }
        const before = await video(page).evaluate((v: HTMLVideoElement) => v.currentTime)
        const t0 = Date.now()
        await track(page, 'FRA').click()
        await hears(page, 1000)
        const took = (Date.now() - t0) / 1000
        const after = await video(page).evaluate((v: HTMLVideoElement) => v.currentTime)
        info.annotations.push({ type: 'switch', description: `${took.toFixed(2)} s` })
        console.log(`[audio-switch] ${info.project.name} ${ext}: French after ${took.toFixed(2)} s, ${before.toFixed(1)} s to ${after.toFixed(1)} s`)
        expect(took).toBeLessThan(WITHIN)
        expect(after - before).toBeGreaterThan(-0.3)
        expect(after - before).toBeLessThan(took + 0.5)
        await audioList(page)
        await expect(track(page, 'FRA')).toHaveAttribute('aria-checked', 'true')
    })
}

test('of two quick picks the second wins', async ({ page }) => {
    await open(page, 'mkv')
    await pick(page, 'FRA')
    await pick(page, 'ENG')
    await playsPast(page, 6)
    await hears(page, 440)
    await audioList(page)
    await expect(track(page, 'ENG')).toHaveAttribute('aria-checked', 'true')
})

// The iPhone's Media Source (ManagedMediaSource) keeps playing queued sound until a seek, so the player asks
// for its own second again. Chromium has no such source: it is given one by name, to run that path for real.
test('over a ManagedMediaSource the switch asks for the same second once, and reads on', async ({ page, browserName }) => {
    test.skip(browserName !== 'chromium', 'WebKit has its own')
    await page.addInitScript(() => Object.assign(window, { ManagedMediaSource: class extends MediaSource {} }))
    await page.reload()
    await open(page, 'mkv')
    await video(page).evaluate((v: HTMLVideoElement) => {
        const seeks: number[] = []
        v.addEventListener('seeking', () => seeks.push(v.currentTime))
        Object.assign(window, { seeks })
    })
    await audioList(page)
    const before = await video(page).evaluate((v: HTMLVideoElement) => v.currentTime)
    await track(page, 'FRA').click()
    await hears(page, 1000)
    await playsPast(page, before + 3)
    const seeks = await page.evaluate(() => (window as unknown as { seeks: number[] }).seeks)
    expect(seeks).toHaveLength(1)
    expect(Math.abs(seeks[0] - before)).toBeLessThan(1)
})
