// The TV package hands the page its facts in the address fragment (tv/facts.ts): read once, taken out of
// the address, kept for the tab.
import { expect, test } from '@playwright/test'
import { fakeCase } from './helpers'

test("the TV package's facts leave the address and survive a reload", async ({ page, context }) => {
    await fakeCase(context)
    await page.goto('/#tvfacts=1.ipk.1-29-15.8.none')
    const kept = () => page.evaluate(() => sessionStorage.getItem('tmplayer-tvfacts'))
    await expect.poll(kept).toBe('tvfacts=1.ipk.1-29-15.8.none')
    expect(new URL(page.url()).hash).toBe('')
    await page.reload()
    await expect.poll(kept).toBe('tvfacts=1.ipk.1-29-15.8.none')
    expect(new URL(page.url()).hash).toBe('')
})
