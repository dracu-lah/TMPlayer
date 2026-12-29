// A card asks for its picture a little before it is scrolled to (600 px), and no further.
import { expect, test } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

test('cards just past the screen have their pictures without a scroll, cards far past it do not', async ({ page, context }) => {
    await fakeCase(context, 'manyrecent', 'big')
    await noSizeFloor(page)
    await page.setViewportSize({ width: 390, height: 500 })
    await page.goto('/recent')
    await expect(page.locator('.vgrid .card').first()).toBeVisible()
    const cards = () =>
        page.evaluate(() =>
            [...document.querySelectorAll('.vgrid .card-art')].map((c) => ({ below: c.getBoundingClientRect().top - innerHeight, has: !!c.querySelector('img') })),
        )
    await expect.poll(async () => (await cards()).filter((c) => c.below > 0 && c.below < 500).map((c) => c.has)).not.toContain(false)
    const all = await cards()
    expect(all.some((c) => c.below > 0 && c.below < 500)).toBe(true)
    expect(all.filter((c) => c.below > 700 && c.has)).toEqual([])
    expect(await page.evaluate(() => scrollY)).toBe(0)
})
