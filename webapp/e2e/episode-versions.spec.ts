// Issue #43 on the web: an episode posted in 1080p and 720p is one row with a versions chip. The chip sits
// under the facts on a phone width and at the row's end on the desktop and the TV; it opens the picker (a
// sheet on a phone, a dialog beside it), whose focus lands on the version playing; the choice is remembered on
// this browser; and the setting "Group versions of an episode" turns the grouping off. Chromium only.
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'
import { shotsUrl, writeShots } from './shots'

const SHOTS = shotsUrl('episodes/web')

async function showPage(page: Page) {
    await noSizeFloor(page)
    await page.goto('/chat/-1002')
    await page.locator('.card', { hasText: 'Harbour Notes' }).first().click()
    await expect(page).toHaveURL(/\/video\//)
    await expect(page.locator('.episode')).toHaveCount(3)
}

const first = (page: Page) => page.locator('.episode-list li').first()

for (const [name, width, height, touch, form] of [
    ['phone-390', 390, 844, true, 'phone'],
    ['desktop-1280', 1280, 800, false, 'desktop'],
] as const) {
    test.describe(name, () => {
        test.use({ viewport: { width, height }, hasTouch: touch, isMobile: touch })

        test.beforeEach(async ({ context }) => {
            await fakeCase(context, 'versions')
        })

        test('one row with a chip, a picker with the playing version focused, the choice remembered', async ({ page }) => {
            await showPage(page)
            const row = first(page)
            const chip = row.locator('.versions-chip')
            await expect(chip).toHaveCount(1)
            await expect(chip).toContainText('2 versions')
            await expect(page.locator('.versions-chip')).toHaveCount(1)
            // The chip is its own control beside the row's link, and a finger's 48 px tall.
            const box = (await chip.boundingBox())!
            expect(box.height).toBeGreaterThanOrEqual(47.5)
            const link = row.locator('a.episode')
            const rowBox = (await link.boundingBox())!
            if (form === 'phone') {
                // Under the facts, in the text column: below the name, inside the row's own box.
                const nameBox = (await row.locator('.episode-name').boundingBox())!
                expect(box.y).toBeGreaterThan(nameBox.y + nameBox.height - 1)
                expect(box.x).toBeGreaterThan(nameBox.x - 2)
            } else {
                // At the row's end, beside the link, vertically centred on it.
                expect(box.x).toBeGreaterThanOrEqual(rowBox.x + rowBox.width - 1)
                expect(Math.abs(box.y + box.height / 2 - (rowBox.y + rowBox.height / 2))).toBeLessThan(3)
            }
            const before = await link.getAttribute('href')
            await chip.click()
            const dialog = page.locator('dialog.versions-picker[open]')
            await expect(dialog).toBeVisible()
            await expect(dialog.getByRole('option')).toHaveCount(2)
            await expect(dialog.getByRole('option').first()).toContainText('1080p')
            // The focus is on the version playing.
            const playing = dialog.locator('[role=option][aria-selected=true]')
            await expect(playing).toHaveCount(1)
            await expect(playing).toBeFocused()
            const sheet = (await dialog.boundingBox())!
            if (form === 'phone') {
                expect(sheet.y + sheet.height, 'a sheet resting on the bottom edge').toBeGreaterThanOrEqual(height - 1)
                expect(sheet.width, 'the full width').toBeGreaterThanOrEqual(width - 1)
            } else {
                expect(sheet.width, 'a dialog, not the whole window').toBeLessThanOrEqual(520)
                expect(sheet.x).toBeGreaterThan(100)
            }
            if (writeShots()) await page.screenshot({ path: new URL(`versions-${name}.png`, SHOTS).pathname })
            // Choose the other one: the picker closes, the focus returns to the chip, the row plays it.
            const other = dialog.locator('[role=option][aria-selected=false]')
            await other.click()
            await expect(dialog).toHaveCount(0)
            // The page reads again and draws the row anew: what is asked from here on is asked of that row.
            await expect(link).not.toHaveAttribute('href', before!)
            await expect(chip).toBeFocused()
            const after = await link.getAttribute('href')
            // The row does not move.
            const rowAfter = (await link.boundingBox())!
            expect(Math.abs(rowAfter.height - rowBox.height)).toBeLessThan(1)
            // Remembered on this browser: a reload plays the same one.
            await page.reload()
            await expect(first(page).locator('a.episode')).toHaveAttribute('href', after!)
            // And the row's own link plays it.
            await first(page).locator('a.episode').click()
            await expect(page).toHaveURL(new RegExp(after!.replace(/[.*+?^${}()|[\]\\/]/g, '\\$&').replace(/^\\\//, '')))
        })

        // The dialog, the marks and the setting are one code path in both forms (src/tg/episodeVersions.test.ts holds the rules): the phone runs them.
        if (form === 'phone') {
            test('Escape closes the picker without choosing and the focus is back on the chip', async ({ page }) => {
                await showPage(page)
                const chip = first(page).locator('.versions-chip')
                const before = await first(page).locator('a.episode').getAttribute('href')
                await chip.click()
                await expect(page.locator('dialog.versions-picker[open]')).toBeVisible()
                await page.keyboard.press('Escape')
                await expect(page.locator('dialog.versions-picker[open]')).toHaveCount(0)
                await expect(chip).toBeFocused()
                await expect(first(page).locator('a.episode')).toHaveAttribute('href', before!)
            })

            test('an episode is watched as a whole: marking the season ticks it once and the picker says Watched on every version', async ({ page }) => {
                await showPage(page)
                await page.locator('.show-actions .detail-round', { hasText: 'Mark episodes' }).click()
                await page.locator('dialog[open] .menu-row', { hasText: 'Mark season 1 as watched' }).click()
                await expect(page.locator('.episode-watched')).toHaveCount(3)
                await first(page).locator('.versions-chip').click()
                const options = page.locator('dialog.versions-picker[open] [role=option]')
                await expect(options).toHaveCount(2)
                for (const o of await options.all()) await expect(o).toContainText('Watched')
            })

            test('turned off, every version is a row of its own and there is no chip', async ({ page }) => {
                await noSizeFloor(page)
                await page.goto('/settings/home')
                const toggle = page.getByRole('switch', { name: /Group versions of an episode/ })
                await expect(toggle).toBeVisible()
                await expect(toggle).toHaveAttribute('aria-checked', 'true')
                await toggle.click()
                await expect(toggle).toHaveAttribute('aria-checked', 'false')
                await page.goto('/chat/-1002')
                await page.locator('.card', { hasText: 'Harbour Notes' }).first().click()
                await expect(page.locator('.episode')).toHaveCount(4)
                await expect(page.locator('.versions-chip')).toHaveCount(0)
                await expect(page.locator('.episode-facts', { hasText: '1080p' })).toHaveCount(1)
                await expect(page.locator('.episode-facts', { hasText: '720p' })).toHaveCount(1)
            })
        }
    })
}

// A phone width in German, in Arabic (right to left) and with the text 30 percent larger: the chip stays in
// the row's text column, inside the row, a finger's height, and the picker's options and chip never overflow.
for (const [name, tag, scale] of [
    ['German', 'de', 1],
    ['Arabic right to left', 'ar', 1],
    ['font scale 1.3', 'en', 1.3],
] as const) {
    test.describe(`phone-360 ${name}`, () => {
        test.use({ viewport: { width: 360, height: 740 }, hasTouch: true, isMobile: true })

        test.beforeEach(async ({ context }) => {
            await fakeCase(context, 'versions')
        })

        test('the chip and the picker fit', async ({ page }) => {
            await noSizeFloor(page)
            await page.evaluate((tag) => localStorage.setItem('tmplayer-language', tag), tag)
            await page.goto('/chat/-1002')
            await page.locator('.card').filter({ hasText: 'Harbour Notes' }).first().click()
            await expect(page.locator('.episode')).toHaveCount(3)
            if (scale !== 1) await page.evaluate((s) => (document.documentElement.style.fontSize = `${s * 100}%`), scale)
            await expect(page.locator('html')).toHaveAttribute('dir', tag === 'ar' ? 'rtl' : 'ltr')
            const row = first(page)
            const chip = row.locator('.versions-chip')
            await expect(chip).toBeVisible()
            const rowBox = (await row.boundingBox())!
            const box = (await chip.boundingBox())!
            expect(box.height).toBeGreaterThanOrEqual(47.5)
            expect(box.x).toBeGreaterThanOrEqual(rowBox.x - 1)
            expect(box.x + box.width).toBeLessThanOrEqual(rowBox.x + rowBox.width + 1)
            // Under the row's text, never over the still: on the text side of the picture in either direction.
            const still = (await row.locator('.episode-still').boundingBox())!
            if (tag === 'ar') expect(box.x + box.width).toBeLessThanOrEqual(still.x + 1)
            else expect(box.x).toBeGreaterThanOrEqual(still.x + still.width - 1)
            expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1)).toBe(true)
            await chip.click()
            const dialog = page.locator('dialog.versions-picker[open]')
            await expect(dialog).toBeVisible()
            await expect(dialog.locator('[role=option][aria-selected=true]')).toBeFocused()
            const sheet = (await dialog.boundingBox())!
            expect(sheet.x).toBeGreaterThanOrEqual(-1)
            expect(sheet.x + sheet.width).toBeLessThanOrEqual(360 + 1)
            for (const o of await dialog.getByRole('option').all()) {
                const b = (await o.boundingBox())!
                expect(b.x).toBeGreaterThanOrEqual(sheet.x - 1)
                expect(b.x + b.width).toBeLessThanOrEqual(sheet.x + sheet.width + 1)
            }
            const written = writeShots()
            if (written) await page.screenshot({ path: new URL(`versions-phone360-${tag}-${scale}.png`, SHOTS).pathname })
        })
    })
}

// The TV layout, keys only: Right from the row reaches the chip, OK opens the picker with the focus on the
// version playing, Down moves to the other, OK chooses it, and the focus is back on the chip.
test.describe('tv layout', () => {
    test.use({ viewport: { width: 1920, height: 1080 } })

    test.beforeEach(async ({ context }) => {
        await fakeCase(context, 'versions')
    })

    test('the remote reaches the chip, the picker lands on the playing version, Down and OK choose the other', async ({ page }) => {
        await noSizeFloor(page)
        await page.evaluate(() => localStorage.setItem('tmplayer-layout', 'tv'))
        await page.goto('/chat/-1002')
        await page.locator('.card', { hasText: 'Harbour Notes' }).first().click()
        await expect(page).toHaveURL(/\/video\//)
        await expect(page.locator('html')).toHaveAttribute('data-form', 'tv')
        const link = first(page).locator('a.episode')
        const chip = first(page).locator('.versions-chip')
        await expect(chip).toBeVisible()
        // The chip's hit target is 48 dp tall (the TV scales its dp by the screen).
        const dp = await page.evaluate(() => parseFloat(getComputedStyle(document.documentElement).getPropertyValue('--dp')) || 1)
        expect((await chip.boundingBox())!.height).toBeGreaterThanOrEqual(48 * dp - 1)
        await link.focus()
        await page.keyboard.press('ArrowRight')
        await expect(chip).toBeFocused()
        const before = await link.getAttribute('href')
        await page.keyboard.press('Enter')
        const dialog = page.locator('dialog.versions-picker[open]')
        await expect(dialog).toBeVisible()
        const playing = dialog.locator('[role=option][aria-selected=true]')
        await expect(playing).toBeFocused()
        // The picker is a dialog beside the page, not a sheet.
        expect((await dialog.boundingBox())!.width).toBeLessThan(1920 * 0.6)
        // The picker's own order: 1080p first. Down goes to the other (or up, from the last).
        const options = dialog.getByRole('option')
        const firstIsPlaying = (await options.first().getAttribute('aria-selected')) === 'true'
        await page.keyboard.press(firstIsPlaying ? 'ArrowDown' : 'ArrowUp')
        await expect(dialog.locator('[role=option][aria-selected=false]')).toBeFocused()
        await page.keyboard.press('Enter')
        await expect(dialog).toHaveCount(0)
        await expect(chip).toBeFocused()
        expect(await link.getAttribute('href')).not.toBe(before)
    })

    test('Back closes the picker and the remote is on the chip again', async ({ page }) => {
        await noSizeFloor(page)
        await page.evaluate(() => localStorage.setItem('tmplayer-layout', 'tv'))
        await page.goto('/chat/-1002')
        await page.locator('.card', { hasText: 'Harbour Notes' }).first().click()
        const chip = first(page).locator('.versions-chip')
        await chip.focus()
        await page.keyboard.press('Enter')
        await expect(page.locator('dialog.versions-picker[open]')).toBeVisible()
        await page.keyboard.press('Escape')
        await expect(page.locator('dialog.versions-picker[open]')).toHaveCount(0)
        await expect(chip).toBeFocused()
    })
})
