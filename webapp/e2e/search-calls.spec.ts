// How often a search asks Telegram (its speed limit): one request per chat and kind added up to "slow down" on almost every search.
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor, workerCalls } from './helpers'

async function chosen(page: Page, n: number) {
    const ids = [-1001, -1002, -1005, ...Array.from({ length: n - 3 }, (_, i) => -5000 - i)]
    await page.evaluate(
        (ids) =>
            new Promise<void>((resolve, reject) => {
                const open = indexedDB.open('tmplayer-app')
                open.onerror = () => reject(open.error)
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    const kv = tx.objectStore('kv')
                    kv.put('picked', 'addedMode')
                    for (const id of ids) kv.put({ chatId: id, title: `Chat ${id}`, time: 1 }, `added:${id}`)
                    tx.oncomplete = () => (open.result.close(), resolve())
                }
            }),
        ids,
    )
}

const searches = (calls: string[]) => calls.filter((c) => /^search(Messages|Global) /.test(c)).length

/** Waits until no new request has gone out for two seconds. */
async function quiet(page: Page) {
    let last = -1
    for (;;) {
        const now = (await workerCalls(page)).length
        if (now === last) return
        last = now
        await page.waitForTimeout(2_000)
    }
}

// The phone's Search page, at phone width.
test.use({ viewport: { width: 390, height: 844 }, screen: { width: 390, height: 844 }, hasTouch: true, isMobile: true })

for (const n of [0, 5, 8, 30, 100]) {
    test(`${n || 'all'} chats: requests for one typed word, for opening Search and for Back`, async ({ page }) => {
        test.slow()
        await noSizeFloor(page)
        if (n) await chosen(page, n)
        await page.goto('/search')
        const field = page.getByRole('searchbox')
        await expect(field).toBeVisible()
        await quiet(page)
        const opened = await workerCalls(page)
        await field.pressSequentially('native cli', { delay: 100 })
        await expect(page.locator('.card').filter({ hasText: 'Native Clip' }).first()).toBeVisible()
        await quiet(page)
        const typed = await workerCalls(page)
        await page.locator('.card').filter({ hasText: 'Native Clip' }).first().click()
        await expect(page).toHaveURL(/\/video\//)
        await quiet(page)
        const before = searches(await workerCalls(page))
        await page.goBack()
        await expect(page.locator('.card').filter({ hasText: 'Native Clip' }).first()).toBeVisible()
        await quiet(page)
        const back = searches(await workerCalls(page)) - before
        const background = typed.slice(opened.length).filter((c) => !/^search(Messages|Global) /.test(c))
        console.log(`CALLS chats=${n || 'all'} open=${searches(opened)} typed=${searches(typed) - searches(opened)} back=${back} other=${JSON.stringify(background.slice(0, 12))} otherN=${background.length}`)
        // A word Telegram answers in full across the account needs a handful of requests however many chats are ticked; Back asks nothing.
        expect(searches(typed) - searches(opened)).toBeLessThanOrEqual(15)
        expect(back).toBe(0)
    })
}

// Telegram's search across the account may stop before a small chat's old video: that chat is then asked by itself.
for (const [name, flags] of [['whole', []], ['more than a page', ['crowded']]] as const) {
    test(`a small group's video is found when the search across chats is ${name}`, async ({ page, context }) => {
        if (flags.length) await fakeCase(context, ...flags)
        await noSizeFloor(page)
        await chosen(page, 8)
        await page.goto('/search')
        await page.getByRole('searchbox').fill('native clip')
        await expect(page.locator('.card').filter({ hasText: 'Native Clip' }).first()).toBeVisible()
        await quiet(page)
        const calls = await workerCalls(page)
        expect(calls.some((c) => c.startsWith('searchMessages -1001 '))).toBe(flags.length > 0)
    })
}

test('a chat that is not ticked stays out of the results of the one search', async ({ page }) => {
    await noSizeFloor(page)
    await chosen(page, 8)
    await page.goto('/search')
    await page.getByRole('searchbox').fill('clip')
    await expect(page.locator('.card').filter({ hasText: 'Native Clip' }).first()).toBeVisible()
    await quiet(page)
    // Saved Clip is in Saved Messages and Locked Clip in a group that was not ticked.
    await expect(page.locator('.card').filter({ hasText: /Saved Clip|Locked Clip/ })).toHaveCount(0)
})
