// New releases on Home, and Recently added's See all with its filters kept in the address.
import { expect, test } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

const shot = async (page: import('@playwright/test').Page, name: string) => {
    if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/${test.info().project.name}-${name}.png` })
}

test('New releases: the row says what it is, See all opens filtered, and Back from a video keeps the filters', async ({ page, context }) => {
    await fakeCase(context, 'releases')
    await noSizeFloor(page)
    await page.goto('/')
    const row = page.locator('.home-row[data-row="new-releases"]')
    await expect(row.locator('.card')).toHaveCount(5)
    await expect(row.locator('.row-note')).toContainText('released in the past year')
    await row.scrollIntoViewIfNeeded()
    await shot(page, 'home')
    await page.goto('/recent?new=1')
    await expect(page.locator('.see-all-line')).toContainText('New releases: 5 videos')
    await shot(page, 'seeall')
    await page.locator('.see-all-chips button', { hasText: 'Unwatched' }).click()
    await expect(page).toHaveURL(/un=1/)
    await page.locator('.vgrid .card').first().click()
    await expect(page).not.toHaveURL(/\/recent/)
    await page.goBack()
    await expect(page).toHaveURL(/new=1/)
    await expect(page.locator('.see-all-line')).toContainText('New releases, Unwatched')
    await page.locator('.page-bar .bar-actions button').click()
    await expect(page.locator('.sort-menu')).toContainText('Release date')
    await shot(page, 'menu')
    await page.locator('.sort-menu [role^=menuitem]', { hasText: 'Release date' }).click()
    await expect(page.locator('.see-all-line')).toContainText('Release date, newest first')
})

test('junk in the address reads as no filter', async ({ page, context }) => {
    await fakeCase(context, 'releases')
    await noSizeFloor(page)
    await page.goto('/recent?new=yes&type=zz&chat=abc&f=%3Cx%3E')
    await expect(page.locator('.vgrid .card').first()).toBeVisible()
    await expect(page.locator('.see-all-line')).toContainText('Newest added first')
    await expect(page.locator('.see-all-chips .sort-chip.on')).toHaveCount(0)
})

test('every other row off and too few releases: Home says everything is off', async ({ page, context }) => {
    await noSizeFloor(page)
    await page.goto('/__e2e/sizes')
    await page.evaluate(
        () =>
            new Promise<void>((resolve) => {
                const open = indexedDB.open('tmplayer-app')
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    tx.objectStore('kv').put({ sizeMin: 0, sizeChosen: true, carousel: false, homeContinue: false, homeRecent: false, homeStarred: false, homeReleases: 'on', homeOff: 'my-channels,folders,hints' }, 'settings')
                    tx.oncomplete = () => resolve()
                }
            }),
    )
    await page.goto('/')
    await expect(page.getByRole('link', { name: /settings/i }).last()).toBeVisible()
    await expect(page.locator('.home-row')).toHaveCount(0)
    await shot(page, 'alloff')
})

test('TV: Up from the first card reaches the chips, and OK turns one off', async ({ page, context }) => {
    await fakeCase(context, 'releases')
    await noSizeFloor(page)
    await page.goto('/recent?new=1&tv=1')
    await expect(page.locator('.vgrid .card').first()).toBeVisible()
    await page.locator('.vgrid .card').first().focus()
    await page.keyboard.press('ArrowUp')
    await expect(page.locator('.see-all-chips .sort-chip:focus')).toBeVisible()
    await page.locator('.see-all-chips .sort-chip', { hasText: 'New releases' }).focus()
    await page.keyboard.press('Enter')
    await expect(page).not.toHaveURL(/new=1/)
})

test('Release date reads six pages, then offers Keep looking, and scrolling adds nothing', async ({ page, context }) => {
    test.setTimeout(90_000)
    await fakeCase(context, 'hugerecent')
    await noSizeFloor(page)
    await page.goto('/recent')
    await page.locator('.page-bar .bar-actions button').click()
    await page.locator('.sort-menu [role^=menuitem]', { hasText: 'Release date' }).click()
    const keep = page.getByRole('button', { name: 'Keep looking' })
    await expect(keep).toBeVisible({ timeout: 40_000 })
    const note = page.locator('.list-foot')
    const before = await note.innerText()
    for (let i = 0; i < 5; i++) {
        await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight))
        await page.waitForTimeout(300)
    }
    expect(await note.innerText()).toBe(before)
    await keep.click()
    await expect.poll(() => note.innerText(), { timeout: 20_000 }).not.toBe(before)
})

test('TV: the remote’s Back closes the panel, then takes the filters off, then leaves', async ({ page, context }) => {
    await fakeCase(context, 'releases')
    await noSizeFloor(page)
    await page.goto('/?tv=1')
    const row = page.locator('.home-row[data-row="new-releases"]')
    // Five videos, then See all's card, the strip's last on a TV.
    await expect(row.locator('.card:not(.see-all-card)')).toHaveCount(5)
    await expect(row.locator('.see-all-card')).toHaveAttribute('href', /\/recent\?new=1/)
    await row.locator('.card').first().focus()
    await page.waitForTimeout(800)
    if (process.env.SHOTS) await page.screenshot({ path: `${process.env.SHOTS}/tv-row.png` })
    await page.goto('/recent?new=1&tv=1')
    await expect(page.locator('.vgrid .card').first()).toBeVisible()
    await page.locator('.page-bar .bar-actions button').click()
    await expect(page.locator('.sort-menu')).toBeVisible()
    await page.keyboard.press('Backspace')
    await expect(page.locator('.sort-menu')).toHaveCount(0)
    await expect(page).toHaveURL(/new=1/)
    await page.keyboard.press('Backspace')
    await expect(page).not.toHaveURL(/new=1/)
    await expect(page.locator('.see-all-chips [data-fresh]')).toBeFocused()
    await page.keyboard.press('Backspace')
    await expect(page).not.toHaveURL(/recent/)
})
