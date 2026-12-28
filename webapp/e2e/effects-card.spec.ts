// Fast mode on a weak device (deviceMemory 2 GB): the page is marked before it draws, its notice stands below the
// carousel once, "Turn off" writes Off, the soft pictures lose their blur and the posters asked for are the small ones.
// WRITE_SHOTS=1 writes the pictures into design/.
import { readFileSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor, openTvSettingsPage } from './helpers'

test.skip(({ browserName }) => browserName !== 'chromium', 'Chromium alone says how much memory the device has')

const SHOTS = '../design/fast-mode-web-2026-12-28'
const weak = (page: Page) => page.addInitScript(() => Object.defineProperty(navigator, 'deviceMemory', { get: () => 2 }))
const mark = (page: Page) => page.evaluate(() => document.documentElement.hasAttribute('data-fast'))
const cardOf = (page: Page) => page.getByRole('region', { name: 'Fast mode is on' })

for (const [name, width, height] of [['phone', 390, 844], ['desktop', 1280, 800]] as const) {
    test(`the notice at ${name} width: Keep closes it for good`, async ({ page, context }) => {
        await page.setViewportSize({ width, height })
        await weak(page)
        await fakeCase(context)
        await noSizeFloor(page)
        const asked: string[] = []
        context.on('request', (r) => r.url().includes('/tmdb/img/') && asked.push(new URL(r.url()).pathname.split('/')[3]!))
        await page.goto('/')
        const card = cardOf(page)
        await expect(card).toBeVisible({ timeout: 20_000 })
        expect(await mark(page)).toBe(true)
        // The carousel stands still: no Pause button, since nothing turns.
        await expect(page.locator('.hero-pause')).toHaveCount(0)
        if (process.env.WRITE_SHOTS) await page.screenshot({ path: `${SHOTS}/card-${name}.png` })
        await card.getByRole('button', { name: 'Keep' }).click()
        await expect(card).toHaveCount(0)
        await page.reload()
        await expect(page.locator('.nav-cell').first()).toBeVisible()
        expect(await mark(page)).toBe(true)
        await expect(card).toHaveCount(0)
        expect(asked.filter((size) => size === 'w342' || size === 'w780')).toEqual([])
    })
}

test('Turn off takes the mark away and it stays away', async ({ page, context }) => {
    await weak(page)
    await fakeCase(context)
    await noSizeFloor(page)
    await page.goto('/')
    const card = cardOf(page)
    await card.getByRole('button', { name: 'Turn off' }).click({ timeout: 20_000 })
    await expect(card).toHaveCount(0)
    expect(await mark(page)).toBe(false)
    await page.reload()
    await expect(page.locator('.nav-cell').first()).toBeVisible()
    expect(await mark(page)).toBe(false)
    await expect(card).toHaveCount(0)
})

test('blocked storage still starts, and the soft pictures have no blur', async ({ page, context }) => {
    await page.addInitScript(() => {
        const get = Storage.prototype.getItem
        Storage.prototype.getItem = function (key: string) {
            if (key.indexOf('tmplayer-fast') === 0) throw new DOMException('blocked', 'SecurityError')
            return get.call(this, key)
        }
    })
    await weak(page)
    await fakeCase(context)
    await noSizeFloor(page)
    await page.goto('/')
    await expect(cardOf(page)).toBeVisible({ timeout: 20_000 })
    expect(await mark(page)).toBe(true)
    // The soft pictures lose their blur in Fast mode; an 18+ one keeps it, on Home and on a video's page.
    const filters = await page.evaluate(() =>
        [
            ['hero-pic', 'hero-fill'],
            ['detail-pic', 'detail-art'],
            ['detail-pic', 'detail-poster-soft'],
        ].map(([box, img]) =>
            ['', ' blurred'].map((blurred) => {
                const frame = document.createElement('div')
                frame.className = box + blurred
                const picture = document.createElement('img')
                picture.className = img!
                frame.appendChild(picture)
                document.body.appendChild(frame)
                return getComputedStyle(picture).filter
            }),
        ),
    )
    for (const [plain, hidden] of filters) {
        expect(plain).toBe('none')
        expect(hidden).toContain('blur(')
    }
})

/** The TV layout and two starred chats, written where the app keeps them, so Home has its carousel. */
const tvWithStars = async (page: Page) => {
    await page.goto('/__e2e/sizes')
    await page.evaluate(
        () =>
            new Promise<void>((resolve, reject) => {
                localStorage.setItem('tmplayer-layout', 'tv')
                const open = indexedDB.open('tmplayer-app')
                open.onupgradeneeded = () => open.result.createObjectStore('kv')
                open.onerror = () => reject(open.error)
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    const kv = tx.objectStore('kv')
                    kv.put({ sizeMin: 0, sizeChosen: true }, 'settings')
                    kv.put({ chatId: -1001, time: 1 }, 'star:-1001')
                    kv.put({ chatId: -1002, time: 2 }, 'star:-1002')
                    tx.oncomplete = () => (open.result.close(), resolve())
                }
            }),
    )
}

test('a TV remote: Down to Keep, Right to Turn off, and the remote stays on the page', async ({ page, context }) => {
    await page.setViewportSize({ width: 960, height: 540 })
    await weak(page)
    await fakeCase(context, 'big')
    // Every title has a wide picture, so the TV's carousel is there above the card.
    const picture = readFileSync(new URL('./media/thumb.jpg', import.meta.url))
    await page.route('**/tmdb/**', (route) => {
        const path = new URL(route.request().url()).pathname
        if (path === '/tmdb/poster') return route.fulfill({ json: { match: true, id: '77', kind: 'show', title: 'Harbour Notes', poster: '/harbournotes0.jpg', backdrop: '/harbourwide00.jpg', overview: 'A harbour town keeps its notes.' } })
        if (path.startsWith('/tmdb/img/')) return route.fulfill({ contentType: 'image/jpeg', body: picture })
        return route.fulfill({ json: { found: false } })
    })
    await tvWithStars(page)
    await page.goto('/')
    const card = cardOf(page)
    await expect(card).toBeVisible({ timeout: 20_000 })
    const keep = card.getByRole('button', { name: 'Keep' })
    // The card takes no focus by itself; the walk starts from the carousel's Play.
    const play = page.locator('[data-tv-key="hero-play"]')
    await expect(play).toBeVisible({ timeout: 20_000 })
    await expect(keep).not.toBeFocused()
    await play.focus()
    await page.keyboard.press('ArrowDown')
    await expect(keep).toBeFocused()
    await page.keyboard.press('ArrowRight')
    await expect(card.getByRole('button', { name: 'Turn off' })).toBeFocused()
    if (process.env.WRITE_SHOTS) await page.screenshot({ path: `${SHOTS}/card-tv.png` })
    // Down from either answer leaves the card for the first row.
    await page.keyboard.press('ArrowDown')
    await expect(page.locator('.home-row a:focus')).toHaveCount(1)
    await page.keyboard.press('ArrowUp')
    await card.getByRole('button', { name: 'Turn off' }).focus()
    await page.keyboard.press('Enter')
    await expect(card).toHaveCount(0)
    expect(await page.evaluate(() => !!document.activeElement && !!document.activeElement.closest('.page'))).toBe(true)
    await page.goto('/settings')
    await openTvSettingsPage(page, 'appearance')
    await expect(page.getByRole('radiogroup', { name: 'Fast mode' }).getByRole('radio', { name: 'Off' })).toBeChecked()
})
