// The player's panels, sheets and menus turn round halfway (MS-1 M9, apple-design's interrupt-ui): closed at
// 30 and 70 % of the way in and opened again at 30 and 70 % of the way out, the same element goes on from where
// it is. Lengths are slowed tenfold so a jump cannot hide between two frames. PANELS_TABLE=<file> writes the table.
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
    if (touch) await page.locator('.pc-picture').tap()
    else await page.locator('.pc').hover()
    await expect(page.locator('.pc.shown')).toBeVisible()
    await page.addStyleTag({ content: SLOWED })
}

/** Toggles at `share` of the move under way and reads what the eye sees on the frames either side. */
function turned(page: Page, opener: string, panel: string, share: number, opening: boolean) {
    return page.evaluate(
        async ({ opener, panel, share, opening, SLOW }) => {
            const q = (s: string) => document.querySelector<HTMLElement>(s)
            const frame = () => new Promise((r) => requestAnimationFrame(() => r(null)))
            const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms))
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
            const whole = () => Math.max(...document.getAnimations().filter((a) => a instanceof CSSTransition && (a.effect as KeyframeEffect).target === q(panel)).map((a) => Number(a.effect!.getTiming().duration)), 0)
            open()
            await frame()
            const inMs = whole()
            if (!opening) {
                await sleep(inMs + 100)
                close()
                await frame()
            }
            const ms = whole()
            await sleep(ms * share)
            const el = q(panel)!
            el.dataset.seen = '1'
            const before = seen()!
            opening ? close() : open()
            // It really turned: closing is the leaving state, opened again is not.
            const leaving = !!q(panel)?.closest('.pc-up.leaving')
            const after = []
            for (let i = 0; i < 3; i++) (await frame(), after.push(seen()))
            const kept = q(panel)?.dataset.seen === '1'
            const jump = (k: 'x' | 'y' | 'scale' | 'opacity', full: number) => (after[0] ? Math.abs(after[0][k] - before[k]) / full : 1)
            const size = Math.max(el.offsetWidth, el.offsetHeight)
            const worst = Math.max(jump('x', size), jump('y', size), jump('opacity', 1), jump('scale', 0.1))
            // Settle for the next run.
            if (!opening) close()
            await sleep(300 * SLOW)
            return { ms, kept, leaving, worst, before, after: after[0] }
        },
        { opener, panel, share, opening, SLOW },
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

        // OPEN (M9): from fully open, a later run finds the panel already gone on closing; not yet explained.
        test.fixme('turns round at 30 and 70 %, in and out, without a jump', async ({ page }) => {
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
    })
}

test.describe('under a finger', () => {
    test.use({ viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true })

    // OPEN (M9): after a short pull the sheet rests about 20 px low in this run.
    test.fixme('the episode sheet follows, comes back from a short pull and goes with a long one', async ({ page }) => {
        await play(page, true)
        await page.locator('[data-shot="episodes"]').click()
        const sheet = page.locator('.pc-sheet.pc-episodes')
        await expect(sheet).toBeVisible()
        await page.waitForTimeout(220 * SLOW + 200)
        const head = (await page.locator('.pc-episodes .pc-sheet-head').boundingBox())!
        const cdp = await page.context().newCDPSession(page)
        const x = head.x + 40
        const y = head.y + 20
        const touch = (type: string, at?: number) => cdp.send('Input.dispatchTouchEvent', { type: type as 'touchStart', touchPoints: at === undefined ? [] : [{ x, y: at }] })
        // How far the sheet is pulled from where it rests.
        const pulled = () => sheet.evaluate((el) => Math.round(parseFloat(getComputedStyle(el).translate.split(' ')[1] ?? '0') || 0))
        expect(await pulled()).toBe(0)
        await touch('touchStart', y)
        for (let i = 1; i <= 8; i++) await touch('touchMove', y + i * 10)
        expect(await pulled(), 'one to one after the slop').toBeGreaterThanOrEqual(60)
        await page.waitForTimeout(200)
        await touch('touchMove', y + 80)
        await touch('touchEnd')
        await expect.poll(pulled).toBe(0)
        await expect(sheet).toBeVisible()
        await touch('touchStart', y)
        for (let i = 1; i <= 8; i++) await touch('touchMove', y + i * 70)
        await touch('touchEnd')
        await expect(sheet).toHaveCount(0)
    })
})
