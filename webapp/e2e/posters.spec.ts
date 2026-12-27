// Posters (plan 8.2): the card asks the /tmdb worker for the app's question, draws the answer over
// its thumbnail, and keeps the thumbnail when TMDB has nothing, fails, or the Settings switch is off.
// The worker is mocked here (its own rules are tested in tmdb/*.test.ts).
import { readFileSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

const PICTURE = readFileSync(new URL('./media/thumb.jpg', import.meta.url))

interface Seen {
    asks: URLSearchParams[]
    pictures: string[]
    others: string[]
}

/** Stands in for the worker: `answer` is its JSON, or a status for a failure. */
async function mockTmdb(page: Page, answer: object | number): Promise<Seen> {
    const seen: Seen = { asks: [], pictures: [], others: [] }
    await page.route('**/*', (route) => {
        const url = new URL(route.request().url())
        // WebKit also routes the page's own blob: and data: pictures; they never leave it.
        if (!url.protocol.startsWith('http')) return route.continue()
        if (url.hostname !== '127.0.0.1') {
            seen.others.push(url.hostname)
            return route.continue()
        }
        if (url.pathname === '/tmdb/poster') {
            seen.asks.push(url.searchParams)
            if (typeof answer === 'number') return route.fulfill({ status: answer, headers: { 'Retry-After': '30' }, body: '{"error":"unavailable"}' })
            return route.fulfill({ json: answer })
        }
        if (url.pathname.startsWith('/tmdb/img/')) {
            seen.pictures.push(url.pathname)
            return route.fulfill({ contentType: 'image/jpeg', body: PICTURE })
        }
        return route.continue()
    })
    return seen
}

async function openShows(page: Page) {
    await noSizeFloor(page)
    await page.goto('/chats')
    await page.getByRole('link', { name: /Test Shows/ }).first().click()
    await expect(page).toHaveURL(/\/chat\/-1002/)
}

const FOUND = { match: true, id: '77', kind: 'show', title: 'Harbour Notes', year: 2019, poster: '/harbournotes0.jpg', backdrop: null, overview: '' }

test('a show card draws the poster for the title the app asks about, and nothing else leaves the page', async ({ page }) => {
    const seen = await mockTmdb(page, FOUND)
    await openShows(page)
    const poster = page.locator('.card-poster')
    await expect(poster).toHaveCount(1)
    await expect.poll(() => poster.evaluate((img: HTMLImageElement) => img.naturalWidth)).toBeGreaterThan(0)
    // The app's question for "Harbour.Notes.S01E01.mkv": the cleaned title, a show, an episode named.
    expect(seen.asks[0].get('t')).toBe('Harbour Notes')
    expect(seen.asks[0].get('k')).toBe('show')
    expect(seen.asks[0].get('s')).toBe('1')
    // One lookup for the show's one card, however many episodes it holds, and its picture at the card's size.
    expect(seen.asks).toHaveLength(1)
    // w185 unless the card's screen pixels need more, as posters.ts picks it.
    const px = await page.locator('.card-art').evaluate((el) => el.getBoundingClientRect().width * Math.min(2, devicePixelRatio))
    expect(seen.pictures).toEqual([`/tmdb/img/${px <= 260 ? 'w185' : 'w342'}/harbournotes0.jpg`])
    // TMDB itself is never contacted by the page: only the worker is, so the key stays there.
    expect(seen.others).toEqual([])
    // The poster carries the title; the name is written under the card, and is the poster's tooltip.
    await expect(page.locator('.card-art.posted')).toHaveAttribute('title', 'Harbour Notes')
    await expect(page.locator('.card-name')).toHaveText('Harbour Notes')
})

test('the answer is kept: a second visit draws the poster without asking again', async ({ page, browserName }) => {
    test.skip(browserName === 'webkit', "Playwright's WebKit forgets the Cache API on every reload (a plain put and match shows it), so the kept answer cannot be seen there")
    const seen = await mockTmdb(page, FOUND)
    await openShows(page)
    await expect(page.locator('.card-poster')).toHaveCount(1)
    expect(seen.asks).toHaveLength(1)
    await page.reload()
    await expect(page.locator('.card-poster')).toHaveCount(1)
    expect(seen.asks).toHaveLength(1)
    expect(seen.pictures).toHaveLength(1)
})

test('nothing matched: the thumbnail stays, and the name stays under it', async ({ page }) => {
    const seen = await mockTmdb(page, { match: false })
    await openShows(page)
    await expect.poll(() => seen.asks.length).toBe(1)
    await expect(page.locator('.card-name')).toBeVisible()
    await expect(page.locator('.card-poster')).toHaveCount(0)
})

test('TMDB down or throttled: the thumbnail stays, and the page stops asking for a while', async ({ page }) => {
    const seen = await mockTmdb(page, 503)
    await openShows(page)
    await expect.poll(() => seen.asks.length).toBeGreaterThan(0)
    await expect(page.locator('.card-name')).toBeVisible()
    await expect(page.locator('.card-poster')).toHaveCount(0)
    await page.reload()
    await expect(page.locator('.card')).toHaveCount(1)
    await page.waitForTimeout(500)
    // A failure is never kept.
    expect(await page.evaluate(async () => (await (await caches.open('tmplayer-posters')).keys()).length)).toBe(0)
})

test('the Settings switch turns lookups off at once, and stays off after a reload', async ({ page }) => {
    const seen = await mockTmdb(page, FOUND)
    await openShows(page)
    await expect(page.locator('.card-poster')).toHaveCount(1)
    // Settings is in the "You" menu, behind the viewer's picture on the main bar (a chat has its own bar).
    await page.goto('/')
    await page.locator('[data-you]').click()
    await page.getByRole('menuitem', { name: 'Settings' }).click()
    // Settings is a list of pages; Posters is on Home and library (one page since WB20).
    await page.getByRole('link', { name: /^Home and library/ }).click()
    await expect(page.getByText('This product uses TMDB and the TMDB APIs but is not endorsed, certified, or otherwise approved by TMDB.')).toBeVisible()
    await expect(page.getByLabel('TMDB').first()).toBeVisible()
    const posters = page.getByRole('switch', { name: /^Posters/ })
    await expect(posters).toHaveAttribute('aria-checked', 'true')
    await posters.click()
    await expect(page.getByText('Off. Nothing is looked up online')).toBeVisible()
    const asked = seen.asks.length
    await page.reload()
    await expect(posters).toHaveAttribute('aria-checked', 'false')
    await page.goBack()
    await page.goto('/chats')
    await page.getByRole('link', { name: /Test Shows/ }).first().click()
    await expect(page.locator('.card')).toHaveCount(1)
    await expect(page.locator('.card-name')).toBeVisible()
    await page.waitForTimeout(500)
    expect(seen.asks).toHaveLength(asked)
    await expect(page.locator('.card-poster')).toHaveCount(0)
})

test('a chat that names no language sends no h=, so its keys stay as they were', async ({ page }) => {
    const seen = await mockTmdb(page, FOUND)
    await openShows(page)
    await expect(page.locator('.card-poster')).toHaveCount(1)
    expect(seen.asks[0].has('h')).toBe(false)
})

test('the chat title names a language: the question carries it as h= (HX24)', async ({ page, context }) => {
    // The rules read "Malayalam" in "Test Shows Malayalam" (ChatLanguageHints), noted as the chat list is read.
    await fakeCase(context, 'hinted')
    const seen = await mockTmdb(page, FOUND)
    await openShows(page)
    await expect(page.locator('.card-poster')).toHaveCount(1)
    expect(seen.asks[0].get('h')).toBe('ml')
    expect(seen.asks[0].get('t')).toBe('Harbour Notes')
    expect(seen.others).toEqual([])
})

test('Poster 1 never remounts, blinks, replays fade, or shifts when Poster 2 stalls and Home refreshes', async ({ page, context }) => {
    await noSizeFloor(page)
    // The two cards are chosen by name from the first row once it has drawn, never by which ask reaches the mock
    // first: asks from several rows overlap, so that order differs per run (and per parallel worker's load).
    let pick!: (names: { first: string; second: string }) => void
    const picked = new Promise<{ first: string; second: string }>((resolve) => (pick = resolve))
    let releaseSecond!: () => void
    const secondReady = new Promise<void>((resolve) => {
        releaseSecond = resolve
    })
    let markSecondStalled!: () => void
    const secondStalled = new Promise<void>((resolve) => {
        markSecondStalled = resolve
    })

    await page.route('**/*', async (route) => {
        const url = new URL(route.request().url())
        if (!url.protocol.startsWith('http') || url.hostname !== '127.0.0.1') return route.continue()
        if (url.pathname === '/tmdb/poster') {
            const title = url.searchParams.get('t') ?? ''
            const { first, second } = await picked
            if (title === second) {
                markSecondStalled()
                await secondReady
            }
            const id = title === first ? '101' : title === second ? '202' : '303'
            return route.fulfill({
                json: { match: true, id, kind: 'film', title, year: 2020, poster: `/p${id}.jpg`, backdrop: null, overview: '' },
            })
        }
        if (url.pathname.startsWith('/tmdb/img/')) {
            return route.fulfill({ contentType: 'image/jpeg', body: PICTURE })
        }
        return route.continue()
    })

    await page.goto('/')
    const row = page.locator('.home-row .strip').first()
    await expect.poll(() => row.locator('.card .card-name').count()).toBeGreaterThanOrEqual(2)
    const names = await row.locator('.card .card-name').allTextContents()
    expect(names[0], 'two cards with one name would share an answer').not.toBe(names[1])
    pick({ first: names[0], second: names[1] })
    await secondStalled

    // Pinned by its link: a name can repeat or be a part of another.
    const card1 = row.locator('.card').first()
    const card1Href = await card1.getAttribute('href')
    expect(card1Href).toBeTruthy()
    const img1 = card1.locator('.card-poster')
    await expect(img1).toHaveCount(1)
    await expect.poll(() => img1.evaluate((el: HTMLImageElement) => el.naturalWidth)).toBeGreaterThan(0)
    // Let the first fade end, so any replay after this point is caught. A cold engine starts it late.
    await img1.evaluate((el) => Promise.all(el.getAnimations().map((a) => a.finished)))

    const initial = await img1.evaluate((el: HTMLImageElement) => {
        const art = el.closest('.card-art')!
        const w = window as unknown as Record<string, unknown>
        w.__p1Img = el
        w.__p1Mutations = 0
        w.__p1Fades = 0
        const mo = new MutationObserver((records) => {
            for (const r of records) {
                if (r.type === 'attributes' && r.target === el && r.attributeName === 'src') {
                    w.__p1Mutations = (w.__p1Mutations as number) + 1
                }
                for (const removed of r.removedNodes) {
                    if (removed === el || (removed instanceof Element && removed.contains(el))) {
                        w.__p1Mutations = (w.__p1Mutations as number) + 1
                    }
                }
            }
        })
        mo.observe(art, { childList: true, subtree: true, attributes: true, attributeFilter: ['src'] })
        w.__p1Observer = mo
        art.addEventListener('animationstart', (e) => {
            if (e.target === el) w.__p1Fades = (w.__p1Fades as number) + 1
        })
        return { src: el.src, y: el.getBoundingClientRect().y }
    })

    // Trigger a progressive Home reload while Poster 2 is still stalled, slow enough for the status line to show
    // (it waits 400 ms): the card must not move while it is up.
    await fakeCase(context, 'slowfolders')
    await page.getByRole('button', { name: 'Refresh' }).click()
    const status = page.locator('.work-status-line')
    await expect(status).toHaveText('Updating…')
    expect(Math.abs((await img1.evaluate((el) => el.getBoundingClientRect().y)) - initial.y)).toBeLessThan(0.5)

    // Release Poster 2 so it loads into the same row.
    releaseSecond()
    await expect.poll(() => row.locator('.card-poster').count()).toBeGreaterThanOrEqual(2)
    await expect.poll(() => row.locator('.card-poster').nth(1).evaluate((el: HTMLImageElement) => el.naturalWidth)).toBeGreaterThan(0)
    await page.waitForTimeout(260)
    // The refresh's last words are up (2 s): measured with them on screen.
    await expect(status).toHaveText('Up to date')

    const img1After = row.locator(`a.card[href="${card1Href}"]`).locator('.card-poster')
    const after = await img1After.evaluate((el: HTMLImageElement) => {
        const w = window as unknown as Record<string, unknown>
        ;(w.__p1Observer as MutationObserver | undefined)?.disconnect()
        return {
            sameNode: el === w.__p1Img,
            src: el.src,
            y: el.getBoundingClientRect().y,
            mutations: w.__p1Mutations as number,
            fades: w.__p1Fades as number,
        }
    })

    expect(after.sameNode).toBe(true)
    expect(after.src).toBe(initial.src)
    expect(after.mutations).toBe(0)
    expect(after.fades).toBe(0)
    expect(Math.abs(after.y - initial.y)).toBeLessThan(0.5)
})
