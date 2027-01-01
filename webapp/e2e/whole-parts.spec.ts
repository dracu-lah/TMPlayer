// Whole videos named "Name.part001.mkv" are not joined as bytes: one head of the later file is read and they are two
// files of one video. Byte pieces under the same kind of name still play as one stream. The fake Telegram's `wholeparts`
// chat.
import { expect, test } from '@playwright/test'
import { countCalls, fakeCase, noSizeFloor, openCard, playsPast, workerCalls } from './helpers'

test.beforeEach(async ({ page, context }) => {
    await fakeCase(context, 'wholeparts')
    await noSizeFloor(page)
    await page.goto('/chat/-1014')
    await expect(page.locator('.card')).toHaveCount(2)
})

const duration = (page: import('@playwright/test').Page) => page.locator('video').first().evaluate((v: HTMLVideoElement) => v.duration)

test('one head per upload is read, a reload reads none, and each kind plays as what it is', async ({ page }) => {
    const whole = page.locator('.card').filter({ hasText: 'Paper Boat' })
    await expect(whole).toHaveCount(1)
    await expect(whole).toContainText('2 parts')
    expect(countCalls(await workerCalls(page), 'head')).toBe(2)

    await page.reload()
    await expect(page.locator('.card')).toHaveCount(2)
    expect(countCalls(await workerCalls(page), 'head')).toBe(0)

    // The first file alone: its own length, not two files' bytes.
    await openCard(page, 'Paper Boat')
    await playsPast(page, 1)
    expect(await duration(page)).toBeLessThan(5)
    await page.goto('/chat/-1014')
    await openCard(page, 'Raw Clip')
    await playsPast(page, 1)
})
