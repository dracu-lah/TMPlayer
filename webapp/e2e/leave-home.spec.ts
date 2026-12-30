// The way out of a video opened from Continue watching, or first in its tab (30 Dec 2026): the card replaced Home in the
// history, so Esc, the player's arrow and the browser's Back had no page to go to. A Playwright tab starts on about:blank,
// which counts as an earlier page, so these open a tab of their own whose first page is the app's.
import { expect, test, type BrowserContext, type Page } from '@playwright/test'
import { noSizeFloor, playsPast } from './helpers'

const SHOW = -1002
const EPISODE = 19

/** A tab as a link opened in a new one, a bookmark or an app window makes it: nothing before `path`. */
async function tab(context: BrowserContext, seed: Page, path: string) {
    const [page] = await Promise.all([
        context.waitForEvent('page'),
        seed.evaluate((url) => {
            const a = Object.assign(document.createElement('a'), { href: url, target: '_blank', rel: 'noopener' })
            document.body.append(a)
            a.click()
        }, new URL(path, seed.url()).href),
    ])
    await page.bringToFront()
    await expect.poll(() => page.evaluate(() => history.length)).toBe(1)
    return page
}

/** A stored resume point, so that Home has a Continue watching card. */
async function seed(page: Page) {
    await noSizeFloor(page)
    await page.evaluate(
        ([chatId, messageId]) =>
            new Promise<void>((resolve, reject) => {
                const open = indexedDB.open('tmplayer-app')
                open.onerror = () => reject(open.error)
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    tx.objectStore('kv').put({ chatId, messageId, position: 2, length: 1700, time: Date.now() }, `resume:${chatId}:${messageId}`)
                    tx.oncomplete = () => (open.result.close(), resolve())
                }
            }),
        [SHOW, EPISODE] as const,
    )
}

/** Paused, so the controls stay up. */
async function playing(page: Page) {
    await expect(page).toHaveURL(/\/watch\//)
    await playsPast(page, 0.2)
    await page.locator('video').first().evaluate((v: HTMLVideoElement) => v.pause())
    await expect(page.locator('.pc.shown')).toBeVisible()
}

const card = (page: Page) => page.locator(`main a[href="/watch/${SHOW}/${EPISODE}"]:not(.hero-play)`).first()

const WAYS = {
    Esc: (page: Page) => page.keyboard.press('Escape'),
    'the arrow': (page: Page) => page.locator('.pc-top .pc-btn').first().click(),
    'the browser’s Back': (page: Page) => page.evaluate(() => history.back()),
}

/** Leaves the player. A TV's first Back may only put the controls away, so up to three presses. */
async function out(page: Page, way: keyof typeof WAYS) {
    for (let i = 0; i < 3 && (await page.locator('.watch').count()); i++) {
        await WAYS[way](page)
        await page.locator('.watch').waitFor({ state: 'detached', timeout: 3000 }).catch(() => {})
    }
    await expect(page.locator('.watch')).toHaveCount(0)
}

const path = (page: Page) => new URL(page.url()).pathname

function flows(ways: (keyof typeof WAYS)[]) {
    for (const way of ways) {
        test(`Continue watching on Home, first in the tab: ${way} leads Home`, async ({ page, context }) => {
            await seed(page)
            const own = await tab(context, page, '/')
            await card(own).click()
            await playing(own)
            await out(own, way)
            expect(path(own)).toBe('/')
        })

        test(`Continue watching after an earlier page: ${way} does not skip Home`, async ({ page, context }) => {
            await seed(page)
            const own = await tab(context, page, '/chats')
            await own.locator('a[href="/"]:visible').first().click()
            await card(own).click()
            await playing(own)
            await out(own, way)
            expect(path(own)).toBe('/')
        })
    }

    test('the next episode at a shared address still leaves to Home', async ({ page, context }) => {
        await seed(page)
        const own = await tab(context, page, `/watch/${SHOW}/${EPISODE}`)
        await playing(own)
        await own.keyboard.press('Shift+N')
        await expect.poll(() => path(own)).not.toBe(`/watch/${SHOW}/${EPISODE}`)
        await playing(own)
        await out(own, 'Esc')
        expect(path(own)).toBe('/')
    })
}

test.describe('on a phone and a desktop', () => {
    test.beforeEach(({}, info) => test.skip(!['phone-390', 'desktop-1280'].includes(info.project.name), 'the two forms have their own projects'))

    flows(['Esc', 'the arrow', 'the browser’s Back'])

    test('Continue watching in History: the arrow leads back to History', async ({ page, context }) => {
        await seed(page)
        const own = await tab(context, page, '/history/continue')
        await card(own).click()
        await playing(own)
        await out(own, 'the arrow')
        expect(path(own)).toBe('/history/continue')
    })
})

test.describe('on the TV layout', () => {
    test.use({ viewport: { width: 1280, height: 720 } })
    test.beforeEach(async ({ context }, info) => {
        test.skip(info.project.name !== 'chromium', 'the TV walk runs in the desktop Chromium')
        await context.addInitScript(() => localStorage.setItem('tmplayer-layout', 'tv'))
    })

    flows(['Esc', 'the browser’s Back'])
})
