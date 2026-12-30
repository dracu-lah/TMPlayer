// Less words, fewer slips (less-words T2): the Start over offer keeps off the player's buttons on a
// phone and takes no press the moment it lands under a finger; lines that only repeated things are gone.
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, leftPartWay, noSizeFloor, openCard, openClips, playsPast } from './helpers'
import { shotsDir } from './shots'

async function resumed(page: Page) {
    await leftPartWay(page)
    await page.goto('/watch/-1001/1')
    // The clip is 4 s long and the saved place is past it: the end card would lie over the offer.
    await page.addStyleTag({ content: '.pc-end { display: none !important; }' })
    await expect(page.locator('.pc-offer')).toBeVisible({ timeout: 20_000 })
}

// A first load of the player on a busy machine is slow.
test.slow()

test.beforeEach(async ({ page }) => {
    await noSizeFloor(page)
})

for (const [width, height] of [[844, 390], [390, 844]]) {
    test.describe(`phone ${width}x${height}`, () => {
        test.use({ viewport: { width, height }, screen: { width, height }, hasTouch: true, isMobile: true })

        test('the offer stands under the top bar, clear of the centre buttons', async ({ page }) => {
            await resumed(page)
            const offer = (await page.locator('.pc-offer').boundingBox())!
            const centre = (await page.locator('.pc-center').boundingBox())!
            await page.screenshot({ path: `${shotsDir('less-words')}/offer-${width}.png` })
            expect(offer.y + offer.height).toBeLessThanOrEqual(centre.y)
            expect(offer.y).toBeGreaterThanOrEqual(56)
            await expect(page.locator('.pc-chipline.loading')).toHaveCount(0)
        })

        test('a finger on the offer the moment it lands does not start over; a little later it does', async ({ page }) => {
            await resumed(page)
            const start = page.locator('.pc-offer button')
            // The page's clock held before the offer came: the machine's speed does not decide what "the moment it lands" is.
            await page.evaluate(() => (performance.now = () => 0))
            await start.tap()
            await expect(page.locator('.pc-offer')).toBeVisible()
            await page.evaluate(() => delete (performance as unknown as { now?: unknown }).now)
            await start.tap()
            await expect(page.locator('.pc-offer')).toHaveCount(0)
        })
    })
}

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
