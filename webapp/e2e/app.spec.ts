// The screens and the edge cases of plan sections 4 and 5, over the fake Telegram.
import { expect, test } from '@playwright/test'
import { fakeCase, noSizeFloor, openClips } from './helpers'

test('signed out: sign in, with the unofficial line and the legal link', async ({ page, context }) => {
    await fakeCase(context, 'signedout')
    await page.goto('/chats')
    await expect(page).toHaveURL(/\/signin\?next=%2Fchats/)
    await expect(page).toHaveTitle('Sign in - TMPlayer')
    await expect(page.getByText('TMPlayer is an unofficial app that uses the Telegram API. It is not made by Telegram.')).toBeVisible()
    await expect(page.locator('a[href="https://tmplayer.org/legal"]')).toBeVisible()
})

test('a first visit reads the sign in page while the Telegram worker is still on its way', async ({ page }) => {
    // Never answered: the words must not wait for it.
    await page.route(/\/tg\/worker/, () => {})
    await page.goto('/')
    await expect(page).toHaveURL(/\/signin/)
    await expect(page.getByText('TMPlayer is an unofficial app that uses the Telegram API. It is not made by Telegram.')).toBeVisible()
})

test('a session ended on another device goes back to sign in', async ({ page, context }) => {
    await fakeCase(context, 'revoked')
    await page.goto('/')
    await expect(page).toHaveURL(/\/signin/)
})

test('a chat is arranged by the app rules, with what Telegram restricts left out', async ({ page }) => {
    // Tall enough for the whole grid: a virtual grid draws only the rows near the screen.
    await page.setViewportSize({ width: page.viewportSize()!.width, height: 2400 })
    await noSizeFloor(page)
    await openClips(page)
    const names = page.locator('.card')
    for (const name of ['Native Clip', 'Tail Index', 'Matroska Clip', 'Transport Clip', 'Surround Clip', 'Webm Clip', 'Old Clip', 'Xvid Clip', 'Divx Clip', 'Avc Avi Clip', 'Windows Clip', 'Broken Clip'])
        await expect(names.filter({ hasText: name })).toHaveCount(1)
    // Self-destructing and withheld videos are never listed; the first is counted.
    await expect(names.filter({ hasText: 'Burning Clip' })).toHaveCount(0)
    await expect(names.filter({ hasText: 'Withheld Clip' })).toHaveCount(0)
    await expect(page.getByText('1 self-destructing video is not shown: open it in Telegram.')).toBeVisible()
    // A channel shows Telegram's sponsored message, never as a video.
    await expect(page.getByText('Lantern Maps')).toBeVisible()
    await expect(page.getByText('Sponsored', { exact: true })).toBeVisible()
})

test('videos under 50 MB are left out by default, the chat ends with how many it hid, Show them lists them and the switch turns the floor off', async ({ page }) => {
    // Tall enough for the whole grid: a virtual grid draws only the rows near the screen.
    await page.setViewportSize({ width: page.viewportSize()!.width, height: 2400 })
    await openClips(page)
    // The default smallest size is 50 MB (2026-12): the small test files are left out and the grid ends with how many.
    await expect(page.locator('.card').filter({ hasText: 'Native Clip' })).toHaveCount(0)
    await expect(page.getByText(/^\d+ small videos? hidden$/)).toBeVisible()
    // Show them lists them for this visit.
    await page.getByRole('button', { name: 'Show them' }).click()
    await expect(page.locator('.card').filter({ hasText: 'Native Clip' })).toHaveCount(1)
    await expect(page.getByText(/small videos? hidden/)).toHaveCount(0)
    // A fresh visit: the Sort menu's switch is on by default; turning it off stores Any size and lists them for good.
    await openClips(page)
    await page.getByRole('button', { name: 'Sort videos by' }).first().click()
    const hide = page.getByRole('menuitemcheckbox', { name: /Hide small clips \(under 50 MB\)/ })
    await expect(hide).toHaveAttribute('aria-checked', 'true')
    await hide.click()
    await expect(page.locator('.card').filter({ hasText: 'Native Clip' })).toHaveCount(1)
    await expect(page.getByText(/small videos? hidden/)).toHaveCount(0)
})

/** Puts a saved settings object where the app keeps it, before it starts. */
async function saveSettings(page: import('@playwright/test').Page, value: Record<string, unknown>) {
    await page.goto('/__e2e/sizes')
    await page.evaluate(
        (saved) =>
            new Promise<void>((resolve, reject) => {
                const open = indexedDB.open('tmplayer-app')
                open.onupgradeneeded = () => open.result.createObjectStore('kv')
                open.onerror = () => reject(open.error)
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    tx.objectStore('kv').put(saved, 'settings')
                    tx.oncomplete = () => (open.result.close(), resolve())
                }
            }),
        value,
    )
}

test('a saved 400 MB minimum, the old implicit default, reads as never set: the default 50 MB', async ({ page }) => {
    await saveSettings(page, { sizeMin: 400 * 1024 * 1024 })
    await page.setViewportSize({ width: page.viewportSize()!.width, height: 2400 })
    await openClips(page)
    // Read as 50 MB, not 400 MB and not Any size: the test files (a few bytes) are left out and said so.
    await expect(page.locator('.card').filter({ hasText: 'Native Clip' })).toHaveCount(0)
    await expect(page.getByText(/^\d+ small videos? hidden$/)).toBeVisible()
})

test('a saved 0 without a choice made reads as never set, and one chosen on purpose is Any size', async ({ page }) => {
    await page.setViewportSize({ width: page.viewportSize()!.width, height: 2400 })
    await saveSettings(page, { sizeMin: 0 })
    await openClips(page)
    await expect(page.locator('.card').filter({ hasText: 'Native Clip' })).toHaveCount(0)
    await saveSettings(page, { sizeMin: 0, sizeChosen: true })
    await openClips(page)
    await expect(page.locator('.card').filter({ hasText: 'Native Clip' })).toHaveCount(1)
})

test('Settings has the size limit rows: choices, the smallest kept under the largest, a Reset and the line saying what is left out', async ({ page }) => {
    await page.goto('/settings/home')
    await expect(page.getByText('Videos under 50 MB are left out of chats and Home. Search has its own filter.')).toBeVisible()
    const smallest = page.getByLabel('Smallest video shown')
    const largest = page.getByLabel('Largest video shown')
    await expect(smallest).toHaveValue(String(50 * 1024 * 1024))
    await expect(smallest.locator('option').first()).toHaveText('Any size')
    await expect(largest.locator('option').first()).toHaveText('No limit')
    await smallest.selectOption({ label: '500 MB' })
    await expect(page.getByText('Videos under 500 MB are left out of chats and Home. Search has its own filter.')).toBeVisible()
    await largest.selectOption({ label: '1 GB' })
    await expect(page.getByText('Videos under 500 MB or over 1 GB are left out of chats and Home. Search has its own filter.')).toBeVisible()
    // A smallest not under the largest is refused with a plain line and the old value stays.
    await smallest.selectOption({ label: '1 GB' })
    await expect(page.getByText('The smallest video has to be under the largest (1 GB). Raise the largest first.')).toBeVisible()
    await expect(smallest).toHaveValue(String(500 * 1024 * 1024))
    // Reset puts 50 MB and No limit back and goes.
    await page.getByRole('button', { name: 'Reset size limits' }).click()
    await expect(smallest).toHaveValue(String(50 * 1024 * 1024))
    await expect(largest.locator('option:checked')).toHaveText('No limit')
    await expect(page.getByRole('button', { name: 'Reset size limits' })).toHaveCount(0)
    // The switch is the same state: off is Any size.
    await page.getByRole('switch', { name: /^Hide small clips/ }).click()
    await expect(smallest.locator('option:checked')).toHaveText('Any size')
    await expect(page.getByText(/^Every video is listed, whatever its size\./)).toBeVisible()
})

test('thousands of chats stay a short list on the page', async ({ page }) => {
    await page.goto('/chats')
    await expect(page.getByText('Group 0', { exact: true })).toBeVisible()
    // 1,505 chats, but only the rows near the screen are drawn.
    expect(await page.locator('a[href^="/chat/"]').count()).toBeLessThan(80)
})

test('Back walks back through the pages', async ({ page }) => {
    await noSizeFloor(page)
    await page.goto('/')
    await page.locator('nav a[href="/chats"]').click()
    await page.getByRole('link', { name: /Test Clips/ }).first().click()
    await expect(page).toHaveURL(/\/chat\//)
    await page.goBack()
    await expect(page).toHaveURL(/\/chats$/)
    await page.goBack()
    await expect(page).toHaveURL(/\/$/)
})

test('settings survive a reload, and sign out clears them', async ({ page }) => {
    // A phone draws Settings as a list of pages: the theme is on the Appearance page, Sign out on the list.
    await page.goto('/settings/appearance')
    await page.locator('label').filter({ hasText: /^Light$/ }).click()
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'light')
    await page.reload()
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'light')
    await page.goto('/settings')
    await page.getByRole('button', { name: 'Sign out of Telegram' }).click()
    await page.getByRole('button', { name: 'Sign out', exact: true }).click()
    await expect(page).toHaveURL(/\/signin/)
    await expect(page.locator('html')).not.toHaveAttribute('data-theme', 'light')
    const kept = await page.evaluate(
        () =>
            new Promise<number>((resolve) => {
                const open = indexedDB.open('tmplayer-app')
                open.onsuccess = () => {
                    const db = open.result
                    if (!db.objectStoreNames.contains('kv')) return resolve(0)
                    const count = db.transaction('kv').objectStore('kv').count()
                    count.onsuccess = () => resolve(count.result)
                }
            }),
    )
    expect(kept).toBe(0)
})

test('only one tab uses the session; the other offers Use it here', async ({ page, context }) => {
    await page.goto('/')
    await expect(page.locator('nav.nav')).toBeVisible()
    const second = await context.newPage()
    await second.goto('/')
    await expect(second.getByText('TMPlayer is open in another tab')).toBeVisible()
    await second.getByRole('button', { name: 'Use it here' }).click()
    await expect(second.locator('nav.nav')).toBeVisible()
    await expect(second.getByText('TMPlayer is open in another tab')).toHaveCount(0)
    await expect(page.getByText('TMPlayer is open in another tab')).toBeVisible()
    // Once that tab closes, this one carries on by itself.
    await second.close()
    await expect(page.getByText('TMPlayer is open in another tab')).toHaveCount(0)
    await expect(page.locator('nav.nav')).toBeVisible()
})

test('offline shows a line, which goes once the connection is back', async ({ page, context }) => {
    await page.goto('/')
    await expect(page.locator('nav.nav')).toBeVisible()
    await context.setOffline(true)
    await expect(page.getByText('Offline. TMPlayer carries on once the connection is back.')).toBeVisible()
    await context.setOffline(false)
    await expect(page.getByText('Offline. TMPlayer carries on once the connection is back.')).toHaveCount(0)
})

test('a browser that refuses storage still works, and Settings says so', async ({ page }) => {
    await page.addInitScript(() => {
        IDBFactory.prototype.open = () => {
            throw new DOMException('refused', 'InvalidStateError')
        }
    })
    // Nothing is kept, so the chats gate asks on every visit; the answer holds until the page reloads.
    const passGate = async () => {
        await expect(page).toHaveURL(/\/added-chats\?setup=1/)
        await page.getByRole('checkbox', { name: 'Test Clips' }).check()
        await page.getByRole('button', { name: 'Done' }).click()
    }
    await page.goto('/settings/storage')
    await passGate()
    await expect(page.getByText(/This browser keeps no TMPlayer data/)).toBeVisible()
    await page.goto('/settings/appearance')
    await passGate()
    await page.locator('label').filter({ hasText: /^Dark$/ }).click()
    await page.locator('nav a[href="/chats"]').click()
    await expect(page.getByRole('link', { name: /Test Clips/ }).first()).toBeVisible()
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'dark')
})

test('a browser too old for the app gets a sentence and the apps', async ({ page }) => {
    await page.addInitScript(() => delete (window as { structuredClone?: unknown }).structuredClone)
    await page.goto('/')
    await expect(page.getByRole('heading', { name: 'This browser is too old for TMPlayer' })).toBeVisible()
    await expect(page.locator('a[href="https://tmplayer.org/#download"]')).toBeVisible()
})

test('an address with nothing at it', async ({ page }) => {
    await page.goto('/nowhere')
    await expect(page.getByText('There is nothing at this address.')).toBeVisible()
})

test('a chat that is gone says so', async ({ page }) => {
    await page.goto('/chat/-777')
    await expect(page.getByText("That chat isn't there any more. It was deleted, or you left it.")).toBeVisible()
})

test('?msone=1 says MSone is on only when it turns it on, not at every launch with the flag', async ({ page }) => {
    // The TV app opens every launch with ?msone=1: a toast on Home each time is noise. MSone is
    // on by default, so the first ?msone=1 changes nothing and says nothing.
    await page.goto('/?msone=1')
    await page.waitForTimeout(1500)
    await expect(page.locator('.toast').filter({ hasText: 'MSone' })).toHaveCount(0)
    await page.goto('/?msone=0')
    await expect(page.locator('.toast').filter({ hasText: 'MSone search is off' })).toBeVisible()
    await page.goto('/?msone=1')
    await expect(page.locator('.toast').filter({ hasText: 'MSone search is on' })).toBeVisible()
    await page.goto('/?msone=1')
    await page.waitForTimeout(1500)
    await expect(page.locator('.toast').filter({ hasText: 'MSone' })).toHaveCount(0)
})
