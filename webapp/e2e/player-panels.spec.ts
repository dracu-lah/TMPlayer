// The player's panels, sheets and menus turn round halfway (MS-1 M9, apple-design's interrupt-ui): closed at
// 30 and 70 % of the way in and opened again at 30 and 70 % of the way out, the same element goes on from where
// it is. Lengths are slowed tenfold so a jump cannot hide between two frames. PANELS_TABLE=<file> writes the table.
// Every wait is on what the page shows or on its animations, never on a length of time.
import { expect, test, type Page } from '@playwright/test'
import { appendFileSync } from 'node:fs'
import { noSizeFloor } from './helpers'

const SLOW = 10
const SLOWED = `:root { --part-in: ${220 * SLOW}ms; --part-out: ${160 * SLOW}ms; --small-in: ${160 * SLOW}ms; --small-out: ${100 * SLOW}ms; --let-go-in: ${220 * SLOW}ms; --let-go-out: ${220 * SLOW}ms; }`

async function play(page: Page, touch: boolean) {
    await noSizeFloor(page)
    await page.goto('/chat/-1002')
    await page.locator('.card', { hasText: 'Harbour Notes' }).first().click()
    await page.getByRole('button', { name: 'Play', exact: true }).first().click()
    await expect.poll(() => page.locator('video').evaluate((v: HTMLVideoElement) => v.currentTime)).toBeGreaterThan(0.2)
    // The clip is four seconds long: looped, or the player goes on to the next episode in the middle of a case and the
    // whole player, panel included, is drawn anew.
    await page.locator('video').evaluate((v: HTMLVideoElement) => void (v.loop = true))
    if (touch) await page.locator('.pc-picture').tap()
    else await page.locator('.pc').hover()
    await expect(page.locator('.pc.shown')).toBeVisible()
    await page.addStyleTag({ content: SLOWED })
}

/** Toggles at `share` of the move under way and reads what the eye sees on the frames either side. */
function turned(page: Page, opener: string, panel: string, share: number, opening: boolean) {
    return page.evaluate(
        async ({ opener, panel, share, opening }) => {
            const q = (s: string) => document.querySelector<HTMLElement>(s)
            const frame = () => new Promise((r) => requestAnimationFrame(() => r(null)))
            const open = () => q(opener)!.click()
            const close = () => (document.activeElement ?? document.body).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }))
            const seen = () => {
                const el = q(panel)
                if (!el) return null
                const s = getComputedStyle(el)
                const [x, y = '0'] = (s.translate === 'none' ? '0' : s.translate).split(' ')
                const px = (v: string, size: number) => (v.endsWith('%') ? (parseFloat(v) / 100) * size : parseFloat(v))
                return { x: px(x!, el.offsetWidth), y: px(y, el.offsetHeight), scale: s.scale === 'none' ? 1 : parseFloat(s.scale), opacity: Number(s.opacity) }
            }
            const moves = () => document.getAnimations().filter((a) => a instanceof CSSTransition && (a.effect as KeyframeEffect).target === q(panel))
            const whole = () => Math.max(...moves().map((a) => Number(a.effect!.getTiming().duration)), 0)
            const rest = () => Promise.allSettled(moves().map((a) => a.finished))
            /** Frames until the move under way is `ms` in. */
            const reach = async (ms: number) => {
                while (moves().some((a) => a.playState === 'running' && Number(a.currentTime) < ms)) await frame()
            }
            open()
            await frame()
            const inMs = whole()
            if (!opening) {
                await rest()
                close()
                await frame()
            }
            const ms = whole()
            await reach(ms * share)
            const el = q(panel)!
            el.dataset.seen = '1'
            const before = seen()!
            opening ? close() : open()
            // It really turned: closing is the leaving state, opened again is not.
            const leaving = !!q(panel)?.closest('.pc-up.leaving')
            await frame()
            // Read one 60 Hz frame into the new move, whatever this machine took to draw it: headless WebKit draws a
            // frame in 50 to 250 ms, and a move that goes on from where it was has come a long way by then.
            const turnedTo = moves()
            turnedTo.forEach((a) => (a.pause(), (a.currentTime = 1000 / 60)))
            const after = seen()
            turnedTo.forEach((a) => a.play())
            const kept = q(panel)?.dataset.seen === '1'
            const jump = (k: 'x' | 'y' | 'scale' | 'opacity', full: number) => (after ? Math.abs(after[k] - before[k]) / full : 1)
            const size = Math.max(el.offsetWidth, el.offsetHeight)
            const worst = Math.max(jump('x', size), jump('y', size), jump('opacity', 1), jump('scale', 0.1))
            // Gone before the next run: closed, and off the page once its way out is over.
            if (!opening) close()
            while (q(panel)) await frame()
            return { ms, kept, leaving, worst, before, after }
        },
        { opener, panel, share, opening },
    )
}

const CASES = [
    { name: 'More panel', touch: false, size: [1280, 800], opener: '[data-shot="more"]', panel: '.pc-panel' },
    { name: 'Speed menu', touch: false, size: [1280, 800], opener: '[data-shot="speed"]', panel: '.pc-menu' },
    { name: 'Episodes panel', touch: false, size: [1280, 800], opener: '[data-shot="episodes"]', panel: '.pc-sheet.pc-episodes' },
    { name: 'Episodes bottom sheet', touch: true, size: [390, 844], opener: '[data-shot="episodes"]', panel: '.pc-sheet.pc-episodes' },
    { name: 'More sheet (phone)', touch: true, size: [390, 844], opener: '[data-shot="more"]', panel: '.pc-sheet' },
] as const

for (const c of CASES) {
    test.describe(c.name, () => {
        test.use({ viewport: { width: c.size[0], height: c.size[1] }, hasTouch: c.touch, isMobile: c.touch })

        test('turns round at 30 and 70 %, in and out, without a jump', async ({ page }) => {
            test.setTimeout(120_000)
            await play(page, c.touch)
            for (const opening of [true, false]) {
                for (const share of [0.3, 0.7]) {
                    const r = await turned(page, c.opener, c.panel, share, opening)
                    const by = `${opening ? 'Escape' : 'Opened again'} at ${share * 100} % ${opening ? 'in' : 'out'}`
                    if (process.env.PANELS_TABLE) appendFileSync(process.env.PANELS_TABLE, `| ${c.name} | ${by} | same element: ${r.kept ? 'yes' : 'no'}; next frame moved ${(r.worst * 100).toFixed(1)} % | ${r.ms / SLOW} ms (slowed ${SLOW}x) |\n`)
                    expect(r.ms, `${by}: it moves`).toBeGreaterThan(0)
                    expect(r.kept, `${by}: the same element`).toBe(true)
                    expect(r.leaving, `${by}: closing`).toBe(opening)
                    expect(r.worst, `${by}: ${JSON.stringify(r)}`).toBeLessThan(0.15)
                }
            }
            await expect(page.locator(c.panel)).toHaveCount(0)
        })

        test('leaving from fully open, it stays for its way out, takes no input and then goes, even when the way changes', async ({ page }) => {
            await play(page, c.touch)
            const panel = page.locator(c.panel)
            await page.locator(c.opener).click()
            await expect.poll(() => panel.evaluate((el) => el.getAnimations().length)).toBe(0)
            const r = await page.evaluate(async (selector) => {
                const frames = async (n: number) => {
                    for (let i = 0; i < n; i++) await new Promise((done) => requestAnimationFrame(done))
                }
                const el = document.querySelector<HTMLElement>(selector)!
                ;(document.activeElement ?? document.body).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }))
                await frames(2)
                const button = el.querySelector('button')!
                button.focus()
                const box = el.getBoundingClientRect()
                const hit = document.elementFromPoint(Math.min(box.right, innerWidth) - 4, box.top + box.height / 2)
                const takes = button === document.activeElement || el.contains(hit)
                // The way out is replaced halfway: the transition under way is cancelled for another.
                const first = el.getAnimations().map((a) => a.finished.then(() => 'finished', () => 'cancelled'))
                el.style.setProperty('translate', '37px 37px', 'important')
                el.style.setProperty('opacity', '0.5', 'important')
                el.style.setProperty('scale', '0.9', 'important')
                await frames(3)
                return { takes, first: await Promise.all(first), there: el.isConnected }
            }, c.panel)
            expect(r.takes, 'no focus and no press while it leaves').toBe(false)
            expect(r.first, 'the first way out was cancelled').toContain('cancelled')
            expect(r.there, 'still on its way out').toBe(true)
            await expect(panel).toHaveCount(0)
        })

        test.describe('with reduced motion', () => {
            test.use({ contextOptions: { reducedMotion: 'reduce' } })

            test('goes at once when it has no way out to run, and opens again', async ({ page }) => {
                await play(page, c.touch)
                const panel = page.locator(c.panel)
                for (let i = 0; i < 3; i++) {
                    await page.locator(c.opener).dispatchEvent('click')
                    await expect(panel).toBeVisible()
                    await page.keyboard.press('Escape')
                    await expect(panel).toHaveCount(0)
                }
            })
        })
    })
}

test('a page of the panel replaces the one before where it is; opened again at once, the panel slides in', async ({ page }) => {
    // Room for WebKit on a slow machine, as the turn-round cases above have: starting the video alone has taken 23 s
    // there, and all of it is needed before the panel can open. A panel that never goes still fails, only later.
    test.setTimeout(120_000)
    await play(page, false)
    const panel = page.locator('.pc-panel')
    await page.locator('[data-shot="more"]').click()
    await panel.getByText('Playback options').click()
    await expect(panel).toHaveAttribute('aria-label', 'Playback options')
    await expect(panel).not.toHaveClass(/opening/)
    // Gone and opened again in two frames: still an opening.
    const moves = await page.evaluate(async () => {
        const frame = () => new Promise((done) => requestAnimationFrame(done))
        document.querySelector<HTMLElement>('.pc-panel .pc-sheet-close')!.click()
        while (document.querySelector('.pc-panel')) await frame()
        document.querySelector<HTMLElement>('[data-shot="more"]')!.click()
        await frame()
        return document.querySelector('.pc-panel')!.getAnimations().length
    })
    expect(moves).toBeGreaterThan(0)
})

test.describe('under a finger', () => {
    test.use({ viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true })

    test('the episode sheet follows, comes back from a short pull and goes with a long one', async ({ page, browserName }) => {
        // The finger is sent through CDP, which gives each touch its own time and which only Chromium has.
        test.skip(browserName !== 'chromium', 'CDP touch events are Chromium only')
        await play(page, true)
        await page.locator('[data-shot="episodes"]').click()
        const sheet = page.locator('.pc-sheet.pc-episodes')
        await expect(sheet).toBeVisible()
        const still = () => expect.poll(() => sheet.evaluate((el) => el.getAnimations().length)).toBe(0)
        await still()
        const place = await sheet.boundingBox()
        const head = (await page.locator('.pc-episodes .pc-sheet-head').boundingBox())!
        const cdp = await page.context().newCDPSession(page)
        const x = head.x + 40
        const y = head.y + 20
        // Each event has its own time, in seconds, so the finger's speed does not hang on how fast they are sent.
        let now = Date.now() / 1000
        const touch = (type: string, at?: number, after = 0.02) => cdp.send('Input.dispatchTouchEvent', { type: type as 'touchStart', touchPoints: at === undefined ? [] : [{ x, y: at }], timestamp: (now += after) })
        // How far the sheet is pulled from where it rests.
        const pulled = () => sheet.evaluate((el) => Math.round(parseFloat(getComputedStyle(el).translate.split(' ')[1] ?? '0') || 0))
        expect(await pulled()).toBe(0)
        await touch('touchStart', y)
        for (let i = 1; i <= 8; i++) await touch('touchMove', y + i * 10)
        expect(await pulled(), 'one to one after the slop').toBeGreaterThanOrEqual(60)
        // Held still before it is let go: a short pull with no speed left.
        await touch('touchMove', y + 80, 0.5)
        await touch('touchEnd')
        await still()
        expect(await pulled()).toBe(0)
        expect(await sheet.boundingBox(), 'exactly back in its place').toEqual(place)
        await touch('touchStart', y)
        for (let i = 1; i <= 8; i++) await touch('touchMove', y + i * 70)
        await touch('touchEnd')
        await expect(sheet).toHaveCount(0)
    })
})
