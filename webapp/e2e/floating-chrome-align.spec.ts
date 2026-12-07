// The floating bars' alignment, measured in the browser (user, 2026-12-06: the chat bar's Search, Favourite and Sort looked
// misaligned on the desktop; the account's picture, with no caption, was small). The chat bar's cells are one width with one gap
// and one centre line, the pill is centred with the same margin each side, left to right and right to left; the account's picture
// is the apps' FloatingChrome.Avatar (40 px) in a 48 px target, centred on its cell, on the same centre line as the other places.
// The same numbers are asserted for the desktop app in ChatChromeAlignTest and NavAvatarSizeTest.
import { expect, test, type Page } from '@playwright/test'
import { noSizeFloor } from './helpers'

const WIDTHS = [800, 1280, 1920]
const TOL = 0.75

type Box = { left: number; right: number; top: number; bottom: number; w: number; h: number; cx: number; cy: number }

/** Boxes of everything matching each selector, in document order. */
async function boxes(page: Page, ...selectors: string[]): Promise<Box[][]> {
    return page.evaluate((all) => {
        const box = (el: Element) => {
            const r = el.getBoundingClientRect()
            return { left: r.left, right: r.right, top: r.top, bottom: r.bottom, w: r.width, h: r.height, cx: r.left + r.width / 2, cy: r.top + r.height / 2 }
        }
        return all.map((s) => [...document.querySelectorAll(s)].map(box))
    }, selectors)
}

const spread = (values: number[]) => Math.max(...values) - Math.min(...values)

/** The widths to try: the three desktop ones, or the phone's own where the project is a phone. */
const widthsFor = (page: Page, isMobile: boolean) => (isMobile ? [page.viewportSize()!.width] : WIDTHS)

async function openChat(page: Page, width: number, rtl: boolean) {
    await noSizeFloor(page)
    await page.setViewportSize({ width, height: 800 })
    await page.goto('/chat/-1001')
    await expect(page.locator('nav.chat-bar .nav-cell').first()).toBeVisible()
    if (rtl) await page.evaluate(() => document.documentElement.setAttribute('dir', 'rtl'))
    // Past the bar's own entrance.
    await page.waitForTimeout(500)
}

for (const rtl of [false, true]) {
    test(`the chat bar's cells are one width, one gap and one centre line, centred in the window${rtl ? ' (right to left)' : ''}`, async ({ page, isMobile }) => {
        test.setTimeout(90_000)
        for (const width of widthsFor(page, isMobile)) {
            await openChat(page, width, rtl)
            const [bar, cells] = await boxes(page, 'nav.chat-bar .nav-cells', 'nav.chat-bar .nav-cell')
            const who = `${width} px${rtl ? ' rtl' : ''}`
            expect(cells!.length, `${who}: Search, Favourite and Sort`).toBeGreaterThanOrEqual(3)
            expect(spread(cells!.map((c) => c.w)), `${who}: widths ${cells!.map((c) => c.w)}`).toBeLessThanOrEqual(TOL)
            expect(spread(cells!.map((c) => c.h)), `${who}: heights`).toBeLessThanOrEqual(TOL)
            expect(spread(cells!.map((c) => c.cy)), `${who}: centre lines`).toBeLessThanOrEqual(TOL)
            const ordered = [...cells!].sort((a, b) => a.left - b.left)
            const gaps = ordered.slice(1).map((c, i) => c.left - ordered[i]!.right)
            expect(spread(gaps), `${who}: gaps ${gaps}`).toBeLessThanOrEqual(TOL)
            // The pill: centred in the window, the same room at each end of the cells, and the cells' line is its own.
            const [pill] = bar!
            expect(Math.abs(pill!.left - (width - pill!.right)), `${who}: the pill's margins`).toBeLessThanOrEqual(1.5)
            expect(
                Math.abs(ordered[0]!.left - pill!.left - (pill!.right - ordered[ordered.length - 1]!.right)),
                `${who}: the cells' room at each end`,
            ).toBeLessThanOrEqual(TOL)
            expect(Math.abs(cells![0]!.cy - pill!.cy), `${who}: the cells' line is the pill's`).toBeLessThanOrEqual(TOL)
        }
    })
}

test("the account's picture is the Avatar token in its 48 px target, on the other places' centre line", async ({ page, isMobile }) => {
    test.setTimeout(90_000)
    for (const width of widthsFor(page, isMobile)) {
        await page.setViewportSize({ width, height: 800 })
        await page.goto('/')
        await expect(page.locator('[data-you] .nav-picture')).toBeVisible()
        await page.waitForTimeout(400)
        const [picture, you, places] = await boxes(page, '[data-you] .nav-picture', '[data-you]', '.nav-pill .nav-cell:not([data-you])')
        const who = `${width} px`
        // 40 px, up from 28: the picture, ring included.
        expect(picture![0]!.w, `${who}: picture width`).toBeCloseTo(40, 0)
        expect(picture![0]!.h, `${who}: picture height`).toBeCloseTo(40, 0)
        expect(Math.abs(picture![0]!.cx - you![0]!.cx), `${who}: centred across its cell`).toBeLessThanOrEqual(TOL)
        expect(Math.abs(picture![0]!.cy - you![0]!.cy), `${who}: centred down its cell`).toBeLessThanOrEqual(TOL)
        const lines = [...places!, ...you!].map((c) => c.cy)
        expect(spread(lines), `${who}: the cells' centre lines ${lines}`).toBeLessThanOrEqual(TOL)
        expect(you![0]!.w, `${who}: the account's cell is as wide as the places'`).toBeCloseTo(places![0]!.w, 0)
        expect(picture![0]!.top, `${who}: the picture stays inside its cell`).toBeGreaterThanOrEqual(you![0]!.top)
        expect(picture![0]!.bottom).toBeLessThanOrEqual(you![0]!.bottom)
    }
})
