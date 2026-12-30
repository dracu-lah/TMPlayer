// The "Chats tab" setting: Shown, Asks for the PIN and Hidden, met through every door (the bar, a
// typed address, `?setup=1`, a reload, Back, a lock while unlocked, a wrong PIN) on a phone, a
// desktop and the TV.
import { expect, test, type Page } from '@playwright/test'
import { makePin } from '../src/ui/accountBook'
import { fakeCase } from './helpers'

const PIN = '1234'
const HEADING = 'Enter the PIN to open Chats'

/** One account with the PIN 1234, its chats answered, the Chats tab as `tab` (nothing kept is shown). */
async function setUp(page: Page, tab: 'pin' | 'hidden' | undefined, layout?: 'tv', answered = true, second = false) {
    const pin = await makePin(PIN, globalThis.crypto, 2000)
    await page.goto('/__e2e/sizes')
    await page.evaluate(
        ({ pin, tab, layout, answered, second }) =>
            new Promise<void>((resolve, reject) => {
                const profile = { id: 'main', name: 'Dana Test', userId: 1, state: 'ok', pin, fails: 0, lockedUntil: 0, added: 1 }
                // A second account, without a PIN, for a tab of its own.
                const other = { ...profile, id: 'abc123', name: 'Robin Test', userId: 2, pin: null, added: 2 }
                localStorage.setItem('tmplayer-accounts', JSON.stringify({ v: 1, profiles: second ? [profile, other] : [profile], active: 'main' }))
                if (layout) localStorage.setItem('tmplayer-layout', layout)
                if (tab) localStorage.setItem('tmplayer-chats_tab', tab)
                const open = indexedDB.open('tmplayer-app')
                open.onupgradeneeded = () => open.result.createObjectStore('kv')
                open.onerror = () => reject(open.error)
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    if (answered) tx.objectStore('kv').put('all', 'addedMode')
                    if (second) tx.objectStore('kv').put('all', '@abc123:addedMode')
                    tx.objectStore('kv').put({ sizeMin: 0, sizeChosen: true }, 'settings')
                    tx.oncomplete = () => {
                        open.result.close()
                        if (!second) return resolve()
                        // Its Telegram session, where the fake keeps it.
                        const tg = indexedDB.open('tmplayer-abc123', 1)
                        tg.onupgradeneeded = () => tg.result.createObjectStore('fake')
                        tg.onsuccess = () => {
                            const t2 = tg.result.transaction('fake', 'readwrite')
                            t2.objectStore('fake').put({ id: 2 }, 'self')
                            t2.oncomplete = () => (tg.result.close(), resolve())
                        }
                    }
                }
            }),
        { pin, tab, layout, answered, second },
    )
}

/** An address as typed, on a tab whose account PIN was already given (the profile's own lock is not what is tested). */
async function typed(page: Page, path: string) {
    await page.evaluate(() => {
        sessionStorage.setItem('tmplayer-tab-profile', 'main')
        sessionStorage.setItem('tmplayer-tab-unlocked', JSON.stringify({ id: 'main', at: Date.now(), token: 'e2etoken0001' }))
        sessionStorage.setItem('tmplayer-unlock-handoff', 'e2etoken0001')
    })
    await page.goto(path)
}

const pad = (page: Page) => page.locator('dialog.pin-dialog')
const chatLinks = (page: Page) => page.locator('main.page a[href^="/chat/"]')
const barChats = (page: Page) => page.locator('#main-nav a[href="/chats"], .tv-tabs a[href="/chats"]')
const onHome = (page: Page) => expect.poll(() => new URL(page.url()).pathname).toBe('/')

async function enter(page: Page, pin: string) {
    await expect(pad(page).getByRole('heading', { name: HEADING })).toBeVisible()
    // The keyboard's digits: every form's pad takes them.
    for (const n of pin) await page.keyboard.press(n)
}

async function cancel(page: Page) {
    await pad(page).getByRole('button', { name: 'Cancel' }).click()
    await expect(pad(page)).toHaveCount(0)
}

/** The page is up with nothing of it behind the pad. */
async function gated(page: Page) {
    await expect(pad(page).getByRole('heading', { name: HEADING })).toBeVisible()
    await expect(chatLinks(page)).toHaveCount(0)
    await expect(page.locator('main.page .list-head')).toHaveCount(0)
}

function modes(layout?: 'tv') {
    test.beforeEach(async ({ context }) => {
        await fakeCase(context)
    })

    test('shown: the bar holds Chats and nothing asks', async ({ page }) => {
        await setUp(page, undefined, layout)
        await typed(page, '/chats')
        await expect(chatLinks(page).first()).toBeVisible()
        await expect(barChats(page)).toBeVisible()
        await expect(pad(page)).toHaveCount(0)
    })

    test('asks for the PIN: the bar asks over the page, Cancel stays, a wrong PIN opens nothing', async ({ page }) => {
        await setUp(page, 'pin', layout)
        await typed(page, '/history')
        await barChats(page).click()
        await gated(page)
        await expect.poll(() => new URL(page.url()).pathname).toBe('/history')
        await cancel(page)
        await expect.poll(() => new URL(page.url()).pathname).toBe('/history')
        await barChats(page).click()
        await enter(page, '9999')
        await expect(pad(page).getByText('Wrong PIN. 4 tries left')).toBeVisible()
        await expect(chatLinks(page)).toHaveCount(0)
        await enter(page, PIN)
        await expect(chatLinks(page).first()).toBeVisible()
    })

    test('asks for the PIN: a typed address, `?setup=1` and a reload ask; Cancel goes Home', async ({ page }) => {
        // Six page loads.
        test.setTimeout(90_000)
        await setUp(page, 'pin', layout)
        for (const path of ['/chats', '/chats?folder=1', '/added-chats', '/added-chats?setup=1']) {
            await typed(page, path)
            await gated(page)
            await cancel(page)
            await onHome(page)
        }
        await typed(page, '/chats')
        await enter(page, PIN)
        await expect(chatLinks(page).first()).toBeVisible()
        await page.reload()
        await gated(page)
    })

    test('asks for the PIN: after Cancel, Back does not come back to the pad', async ({ page }) => {
        await setUp(page, 'pin', layout)
        await typed(page, '/history')
        // By address, then by reload: both times one Cancel and one Back are enough.
        await typed(page, '/chats')
        for (const again of [async () => {}, async () => void (await typed(page, '/chats'), await page.reload())]) {
            await again()
            await gated(page)
            await cancel(page)
            await onHome(page)
            await page.goBack()
            await expect.poll(() => new URL(page.url()).pathname).not.toBe('/chats')
            await page.waitForTimeout(500)
            await expect(pad(page)).toHaveCount(0)
        }
    })

    test('asks for the PIN: Cancel on the first page of a tab leaves no pad behind Back', async ({ page, context }) => {
        await setUp(page, 'pin', layout)
        const [tab] = await Promise.all([
            context.waitForEvent('page'),
            page.evaluate(() => {
                const a = Object.assign(document.createElement('a'), { href: '/chats', target: '_blank', rel: 'noopener' })
                document.body.append(a)
                a.click()
            }),
        ])
        await tab.bringToFront()
        // A tab of its own holds no unlock: the account's lock comes first.
        await tab.getByRole('button', { name: /^Dana Test/ }).click()
        for (const n of PIN) await tab.keyboard.press(n)
        await gated(tab)
        expect(await tab.evaluate(() => history.length)).toBeLessThanOrEqual(2)
        await cancel(tab)
        await onHome(tab)
        await tab.evaluate(() => history.back())
        await tab.waitForTimeout(1000)
        await expect(pad(tab)).toHaveCount(0)
        expect(new URL(tab.url()).pathname).not.toBe('/chats')
    })

    test('asks for the PIN: a chat from Chats belongs to the visit, Home ends it, Back asks', async ({ page }) => {
        await setUp(page, 'pin', layout)
        await typed(page, '/chats')
        await enter(page, PIN)
        await chatLinks(page).first().click()
        await expect.poll(() => new URL(page.url()).pathname).toMatch(/^\/chat\//)
        await page.goBack()
        await expect(chatLinks(page).first()).toBeVisible()
        await expect(pad(page)).toHaveCount(0)
        await page.locator('#main-nav a[href="/"], .tv-tabs a[href="/"]').click()
        await onHome(page)
        await page.goBack()
        await gated(page)
        await cancel(page)
        await onHome(page)
    })

    test('asks for the PIN: Back to a scrolled Chats page returns to the place once the PIN is in', async ({ page, context }) => {
        // A TV keeps its own place (tv/focus.ts).
        test.skip(layout === 'tv')
        await fakeCase(context, 'huge')
        await setUp(page, 'pin', layout)
        await typed(page, '/chats')
        await enter(page, PIN)
        await expect(chatLinks(page).first()).toBeVisible()
        await expect.poll(() => page.evaluate(() => document.documentElement.scrollHeight - window.innerHeight)).toBeGreaterThan(1500)
        await page.evaluate(() => window.scrollTo(0, 1500))
        await page.waitForTimeout(150)
        await page.locator('#main-nav a[href="/"]').click()
        await onHome(page)
        await page.goBack()
        await gated(page)
        await enter(page, PIN)
        await expect.poll(() => page.evaluate(() => Math.round(window.scrollY)), { timeout: 8000 }).toBe(1500)
    })

    test('asks for the PIN: a reload asks over an empty page, then returns to the place', async ({ page, context }) => {
        test.skip(layout === 'tv')
        await fakeCase(context, 'huge')
        await setUp(page, 'pin', layout)
        await typed(page, '/chats')
        await enter(page, PIN)
        await expect(chatLinks(page).first()).toBeVisible()
        await expect.poll(() => page.evaluate(() => document.documentElement.scrollHeight - window.innerHeight)).toBeGreaterThan(1500)
        await page.evaluate(() => window.scrollTo(0, 1500))
        await page.waitForTimeout(150)
        // Says whether any chat was ever in the page before the pad came.
        await page.addInitScript(() => {
            new MutationObserver(() => {
                if (!document.querySelector('dialog.pin-dialog') && document.querySelector('main.page a[href^="/chat/"]')) sessionStorage.setItem('e2e-seen', '1')
            }).observe(document, { childList: true, subtree: true })
        })
        await page.evaluate(() => sessionStorage.removeItem('e2e-seen'))
        await page.reload()
        await gated(page)
        // Longer than a place waits for its page (scrollPlace WAIT_MS).
        await page.waitForTimeout(5000)
        expect(await page.evaluate(() => sessionStorage.getItem('e2e-seen'))).toBeNull()
        await enter(page, PIN)
        await expect.poll(() => page.evaluate(() => Math.round(window.scrollY)), { timeout: 8000 }).toBe(1500)
    })

    test('asks for the PIN: a lock while unlocked asks again', async ({ page }) => {
        await setUp(page, 'pin', layout)
        await page.clock.install()
        await typed(page, '/chats')
        await enter(page, PIN)
        await expect(chatLinks(page).first()).toBeVisible()
        const shown = (state: 'hidden' | 'visible') =>
            page.evaluate((s) => {
                Object.defineProperty(document, 'visibilityState', { value: s, configurable: true })
                document.dispatchEvent(new Event('visibilitychange'))
            }, state)
        await shown('hidden')
        await page.clock.fastForward(61_000)
        await shown('visible')
        await expect(chatLinks(page)).toHaveCount(0)
        const picker = page.getByRole('dialog', { name: "Who's watching?" })
        await picker.getByRole('button', { name: /^Dana Test/ }).click()
        for (const n of PIN) await page.keyboard.press(n)
        await gated(page)
    })

    test('hidden: the bar closes up and `/chats` goes Home', async ({ page }) => {
        await setUp(page, 'hidden', layout)
        for (const path of ['/chats', '/chats?folder=1']) {
            await typed(page, path)
            await onHome(page)
        }
        await expect(barChats(page)).toHaveCount(0)
        await expect(pad(page)).toHaveCount(0)
        // Choose chats stays, without a PIN.
        await typed(page, '/added-chats')
        await expect(page.getByRole('heading', { name: 'Choose chats' })).toBeVisible()
        await expect(pad(page)).toHaveCount(0)
    })
}

test.describe('Chats tab', () => {
    modes()

    test('setup before the account answered asks nothing', async ({ page, context }) => {
        // The test server answers the chats question itself unless told not to.
        await fakeCase(context, 'unanswered')
        await setUp(page, 'pin', undefined, false)
        await typed(page, '/added-chats?setup=1')
        await expect(page.getByRole('heading', { name: 'Which chats have your videos?' })).toBeVisible()
        await expect(pad(page)).toHaveCount(0)
    })

    test('another account in a second tab: the choice made in one holds in the other, and its changes keep it', async ({ page, context }) => {
        await setUp(page, undefined, undefined, true, true)
        await typed(page, '/settings/account')
        const other = await context.newPage()
        await other.goto('/__e2e/sizes')
        await other.evaluate(() => sessionStorage.setItem('tmplayer-tab-profile', 'abc123'))
        await other.goto('/settings/account')
        await expect(barChats(other)).toBeVisible()
        await page.getByRole('radiogroup', { name: 'Chats tab' }).getByRole('radio', { name: 'Hidden' }).click({ force: true })
        await expect(barChats(page)).toHaveCount(0)
        await expect(barChats(other)).toHaveCount(0)
        // A setting changed in the second tab does not bring the old choice back.
        await other.getByRole('switch', { name: /Show sensitive media/ }).click()
        await typed(page, '/chats')
        await onHome(page)
    })

    test('Settings asks before the choice moves, and Cancel leaves it', async ({ page }) => {
        await setUp(page, 'pin')
        await typed(page, '/settings/account')
        const row = page.getByRole('radiogroup', { name: 'Chats tab' })
        await expect(row.getByRole('radio', { name: 'Asks for the PIN' })).toBeChecked()
        await row.getByRole('radio', { name: 'Hidden' }).click({ force: true })
        await expect(pad(page)).toBeVisible()
        await cancel(page)
        await expect(row.getByRole('radio', { name: 'Asks for the PIN' })).toBeChecked()
        await row.getByRole('radio', { name: 'Hidden' }).click({ force: true })
        await enter(page, PIN)
        await expect(row.getByRole('radio', { name: 'Hidden' })).toBeChecked()
        await expect(barChats(page)).toHaveCount(0)
    })
})

test.describe('Chats tab on the TV', () => {
    test.skip(({ browserName, isMobile }) => browserName !== 'chromium' || isMobile, 'the TV layout runs in desktop Chromium')
    test.use({ viewport: { width: 1280, height: 720 } })
    modes('tv')
})
