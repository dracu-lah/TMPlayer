// Less words, fewer slips (less-words T2): no Start over line at a resume (More keeps it); lines that only repeated things are gone.
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, leftPartWay, noSizeFloor, openCard, openClips, playsPast } from './helpers'
import { shotsDir } from './shots'

async function resumed(page: Page) {
    await leftPartWay(page)
    await page.goto('/watch/-1001/1')
    // The clip is 4 s long and the saved place is past it: the end card would lie over the controls.
    await page.addStyleTag({ content: '.pc-end { display: none !important; }' })
    await playsPast(page, 0.3)
}

// A first load of the player on a busy machine is slow.
test.slow()

test.beforeEach(async ({ page }) => {
    await noSizeFloor(page)
})

for (const [width, height] of [[844, 390], [390, 844]]) {
    test.describe(`phone ${width}x${height}`, () => {
        test.use({ viewport: { width, height }, screen: { width, height }, hasTouch: true, isMobile: true })

        test('a resume offers nothing over the picture; Start over is in More', async ({ page }) => {
            await resumed(page)
            await expect(page.getByRole('button', { name: 'Start over' })).toHaveCount(0)
            await expect(page.locator('.pc-chipline.loading')).toHaveCount(0)
        })
    })
}

test('More, Playback options, Start over plays from the beginning', async ({ page }) => {
    await resumed(page)
    const video = page.locator('video')
    await expect.poll(() => video.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(1)
    await video.evaluate((v: HTMLVideoElement) => v.pause())
    await page.mouse.move(200, 200)
    await page.locator('[data-shot="more"]').click()
    await page.getByText('Playback options').click()
    await page.getByRole('button', { name: 'Start over' }).click()
    await expect.poll(() => video.evaluate((v: HTMLVideoElement) => v.currentTime)).toBeLessThan(0.5)
})

test('the card menu explains nothing under its rows, and Settings does not say that changes save', async ({ page }) => {
    await page.goto('/chat/-1001')
    await page.locator('.card').first().click({ button: 'right' })
    const menu = page.locator('dialog.card-menu[open]')
    await expect(menu.getByRole('button', { name: /Add to a list/ })).toBeVisible()
    await expect(menu.getByText(/Keep it in a list of your own/)).toHaveCount(0)
    await page.goto('/settings')
    await expect(page.locator('.set-head h1')).toBeVisible()
    await expect(page.getByText('Changes save as you make them.')).toHaveCount(0)
})

test('picking a quality says nothing over the picture', async ({ page, context }) => {
    await fakeCase(context, 'qualities')
    await openClips(page)
    await openCard(page, 'Native Clip')
    await playsPast(page, 0.3)
    await page.mouse.move(200, 200)
    // The versions stand in More, with the one playing named beside the entry.
    const versions = page.getByRole('menuitem', { name: /^Versions/ })
    await page.getByRole('button', { name: 'More', exact: true }).click()
    await versions.click()
    await page.getByRole('menuitemradio', { name: /480p/ }).or(page.getByRole('radio', { name: /480p/ })).click()
    await page.mouse.move(220, 220)
    await page.getByRole('button', { name: 'More', exact: true }).click()
    await expect(versions).toContainText('480p')
    await expect(page.getByText(/Now playing/)).toHaveCount(0)
})
