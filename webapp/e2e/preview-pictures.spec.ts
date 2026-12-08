// Preview pictures (TP2 and TP3, owner 2026-12-08) over a fake storyboard (the `storyboard` flag: two
// tiles covering the first 2 s of Native Clip's 4 s, e2e/media/storyboard.*): the seek bar's card shows a
// real frame of the moment, the nearest one dimmed with its time, or the time alone with the switch off;
// a card pointed at (desktop) or focused (TV) steps through the storyboard, one card at a time.
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, openCard, openClips } from './helpers'

/** The settings written where the app keeps them before it starts, and the layout (desktop unless TV). */
async function start(page: Page, settings: Record<string, unknown>, layout: 'desktop' | 'tv' = 'desktop') {
    await page.goto('/__e2e/sizes')
    await page.evaluate(
        ([settings, layout]) =>
            new Promise<void>((resolve, reject) => {
                localStorage.setItem('tmplayer-layout', layout)
                const open = indexedDB.open('tmplayer-app')
                open.onupgradeneeded = () => open.result.createObjectStore('kv')
                open.onerror = () => reject(open.error)
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    tx.objectStore('kv').put({ sizeMin: 0, sizeChosen: true, ...settings }, 'settings')
                    tx.oncomplete = () => (open.result.close(), resolve())
                }
            }),
        [settings, layout] as const,
    )
}

/** Opens Native Clip, lets it start, and holds it near its start so the player's own frames stay in the first slot. */
async function openPaused(page: Page) {
    await openClips(page)
    await openCard(page, 'Native Clip')
    const video = page.locator('video').first()
    await expect.poll(() => video.evaluate((v: HTMLVideoElement) => v.currentTime), { timeout: 20_000 }).toBeGreaterThan(0.1)
    await video.evaluate((v: HTMLVideoElement) => {
        v.pause()
        v.currentTime = 0.2
    })
}

/** Points the mouse at `fraction` of the seek bar. */
async function hoverBar(page: Page, fraction: number) {
    const bar = page.locator('.pc-bar')
    const box = (await bar.boundingBox())!
    await page.mouse.move(box.x + box.width * fraction, box.y + box.height / 2)
}

test.beforeEach(({ browserName }) => test.skip(browserName !== 'chromium', 'engine free: Chromium proves it'))

test('the seek card shows the storyboard tile of the moment, and the nearest one dimmed with its time past the map', async ({ page, context }) => {
    await fakeCase(context, 'storyboard')
    await start(page, {})
    await openPaused(page)
    await hoverBar(page, 0.35)
    const preview = page.locator('.pc-preview')
    await expect(preview).toHaveAttribute('data-face', 'exact')
    await expect(preview.locator('.pc-card-tile')).toBeVisible()
    await expect(preview.locator('.pc-near')).toHaveCount(0)
    // 3.6 s: past the map's last tile (1 s, standing for 1 s to 2 s) and past the player's own first slot.
    await hoverBar(page, 0.9)
    await expect(preview).toHaveAttribute('data-face', 'nearest')
    await expect(preview.locator('.pc-card.near')).toBeVisible()
    await expect(preview.locator('.pc-near')).toHaveText('≈ 0:01')
})

test('a video with no storyboard: the card has the player\'s own first frame, exact near it and dimmed with its time away from it', async ({ page }) => {
    await start(page, {})
    await openPaused(page)
    const preview = page.locator('.pc-preview')
    // The first frame was kept right after the first decoded frame: a picture, never the time alone.
    await hoverBar(page, 0.1)
    await expect(preview).toHaveAttribute('data-face', 'exact')
    await expect(preview.locator('img.pc-card-pic')).toBeVisible()
    // 3.6 s: past the first 3 s slot, so the nearest real frame stands in, dimmed, with its own time.
    await hoverBar(page, 0.9)
    await expect(preview).toHaveAttribute('data-face', 'nearest')
    await expect(preview.locator('.pc-card.near img.pc-card-pic')).toBeVisible()
    await expect(preview.locator('.pc-near')).toHaveText('≈ 0:00')
    await expect(preview.locator('.pc-chip')).toHaveText('0:03')
})

test('with Preview pictures off the seek card is the time alone', async ({ page, context }) => {
    await fakeCase(context, 'storyboard')
    await start(page, { previewPictures: false })
    await openPaused(page)
    await hoverBar(page, 0.35)
    const preview = page.locator('.pc-preview')
    await expect(preview).toHaveAttribute('data-face', 'time')
    await expect(preview.locator('.pc-card')).toHaveCount(0)
    await expect(preview.locator('.pc-chip')).toBeVisible()
})

test('a card pointed at a moment steps through its storyboard, and stops when the mouse leaves', async ({ page, context }) => {
    await fakeCase(context, 'storyboard')
    await start(page, {})
    await openClips(page)
    const card = page.locator('.card').filter({ hasText: 'Native Clip' }).first()
    await card.hover()
    const preview = card.locator('.card-preview')
    await expect(preview).toBeVisible()
    await expect(preview).toHaveAttribute('style', /blob:/)
    // A card with no storyboard shows none.
    const other = page.locator('.card').filter({ hasText: 'Matroska Clip' }).first()
    await other.hover()
    await expect(preview).toHaveCount(0)
    await page.waitForTimeout(800)
    await expect(other.locator('.card-preview')).toHaveCount(0)
})

test('without the storyboard flag no card has a preview', async ({ page }) => {
    await start(page, {})
    await openClips(page)
    const card = page.locator('.card').filter({ hasText: 'Native Clip' }).first()
    await card.hover()
    await page.waitForTimeout(900)
    await expect(card.locator('.card-preview')).toHaveCount(0)
})

test('on the TV a card focused a second shows its storyboard, one card at a time', async ({ page, context }) => {
    await fakeCase(context, 'storyboard')
    await start(page, {}, 'tv')
    await page.goto('/chat/-1001')
    const card = page.locator('.card').filter({ hasText: 'Native Clip' }).first()
    await card.focus()
    const preview = card.locator('.card-preview')
    await expect(preview).toBeVisible({ timeout: 5_000 })
    await page.locator('.card').filter({ hasText: 'Tail Index' }).first().focus()
    await expect(page.locator('.card-preview')).toHaveCount(0)
})
