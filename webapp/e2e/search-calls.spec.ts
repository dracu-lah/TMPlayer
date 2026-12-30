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
        // Each ticked chat is still asked (the search across the account may miss it), within a budget: 30 chats' typed words, 24 other spellings.
        expect(searches(typed) - searches(opened)).toBeLessThanOrEqual(n ? 3 + Math.min(n, 30) * 3 + 24 + 8 : 8)
        expect(back).toBe(0)
    })
}

// What the search across the account leaves out, and each chat's own search finds.
for (const [name, flag, words, title] of [
    ['has more than a page', 'crowded', 'native clip', 'Native Clip'],
    ['says it sent all and did not', 'inexact', 'native clip', 'Native Clip'],
    ['does not list an archived group', 'archived', 'cellar notes', 'Cellar Notes'],
    ['takes longer than a chat is given', 'slowacross', 'native clip', 'Native Clip'],
] as const) {
    test(`a ticked chat's video is found when the search across chats ${name}`, async ({ page, context }) => {
        test.slow()
        await fakeCase(context, flag)
        await noSizeFloor(page)
        await chosen(page, 8)
        await page.goto('/search')
        await page.getByRole('searchbox').fill(words)
        await expect(page.locator('.card').filter({ hasText: title }).first()).toBeVisible({ timeout: 30_000 })
        // No chat is said to have been too slow.
        await expect(page.getByRole('button', { name: 'Try again' })).toHaveCount(0)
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
