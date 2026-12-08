// The one-tap Choose chats button in the header of Chats, in the phone and desktop layouts (the
// TV's is walked in tv.spec.ts). Home has none: it is on Chats and in Settings. It goes where the
// Settings row goes, /added-chats.
import { expect, test, type Page } from '@playwright/test'
import { join } from 'node:path'
import { fakeCase } from './helpers'
import { shotsDir, writeShots } from './shots'

test('Home has no Choose chats button', async ({ page }) => {
    await page.goto('/')
    await expect(page.locator('.home-title')).toBeVisible()
    await expect(page.getByRole('link', { name: 'Choose chats' })).toHaveCount(0)
})

for (const [name, path] of [['Chats', '/chats']] as const) {
    test.describe(name, () => {
        test('has a named button that opens the picker once, even on a double click', async ({ page }) => {
            await page.goto(path)
            const button = page.getByRole('link', { name: 'Choose chats' })
            await expect(button).toBeVisible()
            await expect(button).toHaveAttribute('title', 'Choose chats')
            const before = await page.evaluate(() => history.length)
            await button.dblclick()
            await expect(page).toHaveURL(/\/added-chats$/)
            await expect(page.getByRole('heading', { name: /Choose chats/ })).toBeVisible()
            expect(await page.evaluate(() => history.length)).toBe(before + 1)
        })

        test('opens from the keyboard and shows a focus ring', async ({ page }) => {
            await page.goto(path)
            const button = page.getByRole('link', { name: 'Choose chats' })
            await button.focus()
            await page.keyboard.press('Tab')
            await page.keyboard.press('Shift+Tab')
            await expect(button).toBeFocused()
            expect(await button.evaluate((el) => getComputedStyle(el).outlineStyle)).not.toBe('none')
            await page.keyboard.press('Enter')
            await expect(page).toHaveURL(/\/added-chats$/)
        })

        test('at 320 px with large text the header neither wraps nor scrolls sideways, and the button stays clear of the title', async ({ page }) => {
            await page.setViewportSize({ width: 320, height: 640 })
            await page.goto(path)
            await page.addStyleTag({ content: 'html { font-size: 28px !important; }' })
            const button = page.getByRole('link', { name: 'Choose chats' })
            await expect(button).toBeVisible()
            const box = (await button.boundingBox())!
            expect(box.x).toBeGreaterThanOrEqual(0)
            expect(box.x + box.width).toBeLessThanOrEqual(320)
            expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
            const title = page.locator('.list-head .page-title')
            const t = (await title.boundingBox())!
            expect(t.x + t.width).toBeLessThanOrEqual(box.x + 1)
        })

        test('in a right to left page it sits at the start of the line', async ({ page }) => {
            await page.goto(path)
            await page.evaluate(() => document.documentElement.setAttribute('dir', 'rtl'))
            const box = (await page.getByRole('link', { name: 'Choose chats' }).boundingBox())!
            const vw = page.viewportSize()!.width
            expect(box.x + box.width / 2).toBeLessThan(vw / 2)
        })
    })
}

// The picker by keyboard (WB22): Tab reaches the search, every filter, Select all, then the rows' ticks and stars in
// order, Space ticks, and a search that matches nothing says so instead of leaving a blank page.
test.describe('the picker by keyboard', () => {
    // 'picked' (vite.e2e.ts): an answered account with no chats picked, as the test server's default 'all' is the
    // All chats switch on since HX86, every tick disabled.
    test.beforeEach(async ({ context }) => {
        await fakeCase(context, 'picked')
    })
    const activeName = (page: Page) =>
        page.evaluate(() => {
            const a = document.activeElement as HTMLElement | null
            return a ? (a.getAttribute('aria-label') ?? a.textContent?.trim() ?? a.tagName) : ''
        })

    test('Tab walks the search, the filters, Select all, a row and its star; Space ticks; the count follows', async ({ page }) => {
        await page.goto('/added-chats')
        await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeVisible()
        await page.getByRole('searchbox', { name: 'Search chats' }).focus()
        const seen: string[] = []
        for (let i = 0; i < 9; i++) {
            await page.keyboard.press('Tab')
            seen.push(await activeName(page))
        }
        expect(seen.slice(0, 6)).toEqual(['All', 'Archived', 'Channels', 'Groups', 'People', 'Select all'])
        // Then the first row: its tick, and its star.
        expect(seen[6]).toBe('Saved Messages')
        expect(seen[7]).toMatch(/favourites/)
        await page.getByRole('checkbox', { name: 'Test Clips' }).focus()
        await page.keyboard.press('Space')
        await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeChecked()
        await expect(page.locator('.select-count')).toHaveText('1 chat chosen')
        expect(await page.getByRole('checkbox', { name: 'Test Clips' }).evaluate((el) => getComputedStyle(el).outlineStyle)).not.toBe('none')
    })

    test('a search that matches no chat says so, and Select all has nothing to act on', async ({ page }) => {
        await page.goto('/added-chats')
        await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeVisible()
        await page.getByRole('searchbox', { name: 'Search chats' }).fill('zzzz nothing')
        await expect(page.getByText('No chat matches "zzzz nothing".')).toBeVisible()
        await expect(page.getByRole('button', { name: 'Select all' })).toBeDisabled()
        await expect(page.getByRole('checkbox')).toHaveCount(0)
    })
})

// The All chats switch (HX86): at the top above the search, off by default; on, every chat counts, the ticks and
// Select all are disabled (and kept), the foot says so, and off brings the ticks back.
test.describe('the All chats switch', () => {
    test.beforeEach(async ({ context }) => {
        await fakeCase(context, 'picked')
    })
    test('is off at first, disables the ticks while on, and gives them back when off', async ({ page }) => {
        await page.goto('/added-chats')
        const clips = page.getByRole('checkbox', { name: 'Test Clips' })
        await expect(clips).toBeVisible()
        const all = page.getByRole('switch', { name: /All chats/ })
        await expect(all).toHaveAttribute('aria-checked', 'false')
        await clips.check()
        const before = await page.locator('.select-count').innerText()
        await all.click()
        await expect(all).toHaveAttribute('aria-checked', 'true')
        await expect(clips).toBeDisabled()
        await expect(page.getByRole('button', { name: 'Select all' })).toBeDisabled()
        // The switch above says it: the bar then carries Done alone, not the state a third time.
        await expect(page.locator('.select-count')).toHaveText('')
        await expect(all.locator('.muted')).toHaveText(/^Every chat counts/)
        await all.click()
        await expect(clips).toBeEnabled()
        await expect(clips).toBeChecked()
        await expect(page.locator('.select-count')).toHaveText(before)
    })
})

// One grid (2026-12-08): the blurb, the All chats row, the search, the chips row and the rows start and end on the page's two
// gutters at every width; the search is not Search's 720 px pill. The foot bar shows only once there is something to save.
test.describe('the picker grid and its bar', () => {
    test.beforeEach(async ({ context }) => {
        await fakeCase(context, 'picked')
    })
    const edges = (page: Page) =>
        page.evaluate(() => {
            const r = (sel: string) => {
                const b = document.querySelector(sel)!.getBoundingClientRect()
                return { left: Math.round(b.left), right: Math.round(b.right), top: b.top, bottom: b.bottom }
            }
            return { all: r('.picker-all'), search: r('.picker-search'), actions: r('.picker-actions'), blurb: r('.picker-blurb'), scopes: r('.picker-scopes .history-tab'), link: r('.picker-actions > .link') }
        })

    test('the switch row, the search and the chips row share one left and one right edge', async ({ page }) => {
        await page.goto('/added-chats')
        await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeVisible()
        const e = await edges(page)
        expect(e.search.left).toBe(e.all.left)
        expect(e.search.right).toBe(e.all.right)
        expect(e.actions.left).toBe(e.all.left)
        expect(e.actions.right).toBe(e.all.right)
        expect(e.blurb.left).toBe(e.all.left)
        // The first chip starts on the edge (its focus ring has its own room), and Select all ends on it.
        expect(e.scopes.left).toBe(e.all.left)
        expect(e.link.right).toBe(e.all.right)
        // The chips and Select all are on one centre line.
        const mid = (b: { top: number; bottom: number }) => (b.top + b.bottom) / 2
        expect(Math.abs(mid(e.scopes) - mid(e.link))).toBeLessThanOrEqual(1)
        expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    })

    test('the same edges in a right to left page and at 200% text', async ({ page }) => {
        await page.goto('/added-chats')
        await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeVisible()
        await page.evaluate(() => document.documentElement.setAttribute('dir', 'rtl'))
        let e = await edges(page)
        expect(e.search.left).toBe(e.all.left)
        expect(e.search.right).toBe(e.all.right)
        // Mirrored: the chips start on the right edge, Select all ends on the left one.
        expect(e.scopes.right).toBe(e.all.right)
        expect(e.link.left).toBe(e.all.left)
        await page.evaluate(() => document.documentElement.removeAttribute('dir'))
        await page.addStyleTag({ content: 'html { font-size: 32px !important; }' })
        e = await edges(page)
        expect(e.search.left).toBe(e.all.left)
        expect(e.search.right).toBe(e.all.right)
        expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    })

    test('the bar is hidden until a tick changes the choice, then shows the count and Done, and goes again when undone', async ({ page }) => {
        await page.goto('/added-chats')
        const clips = page.getByRole('checkbox', { name: 'Test Clips' })
        await expect(clips).toBeVisible()
        await expect(page.locator('.picker-bar')).toBeHidden()
        await clips.check()
        await expect(page.locator('.picker-bar')).toBeVisible()
        await expect(page.locator('.select-count')).toHaveText('1 chat chosen')
        await expect(page.getByRole('button', { name: 'Done' })).toBeVisible()
        await clips.uncheck()
        await expect(page.locator('.picker-bar')).toBeHidden()
    })

    test('with the bar shown the last row can scroll clear of it and of the floating bar', async ({ page }) => {
        await page.goto('/added-chats')
        const clips = page.getByRole('checkbox', { name: 'Test Clips' })
        await clips.check()
        const room = await page.evaluate(() => parseFloat(getComputedStyle(document.querySelector('.page')!).paddingBottom))
        expect(room).toBeGreaterThanOrEqual(98 + 58)
    })

    test('a search with no match puts the answer right under the chips', async ({ page }) => {
        await page.goto('/added-chats')
        await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeVisible()
        await page.getByRole('searchbox', { name: 'Search chats' }).fill('zzzz nothing')
        const state = page.locator('.empty-state')
        await expect(state).toBeVisible()
        const gap = await page.evaluate(() => document.querySelector('.empty-disc')!.getBoundingClientRect().top - document.querySelector('.picker-actions')!.getBoundingClientRect().bottom)
        expect(gap).toBeLessThanOrEqual(40)
    })

    test('a very long chat name stays on its row and the page does not scroll sideways', async ({ page }) => {
        await page.goto('/added-chats')
        await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeVisible()
        await page.evaluate(() => {
            const n = document.querySelector('.chat-name')!
            n.textContent = 'An extremely long chat name '.repeat(12)
        })
        expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
    })
})

// The pictures of design/web-choose-chats (WRITE_SHOTS=1): the picker at a phone, a tablet and a desktop width, light and dark, in
// its three states (resting, with a change and the bar, and no match), and the desktop at 200% text.
const SHOT_FORMS = [
    { name: 'phone-390', width: 390, height: 844, layout: null as string | null, touch: true },
    { name: 'tablet-768', width: 768, height: 1024, layout: 'desktop', touch: false },
    { name: 'desktop-1280', width: 1280, height: 800, layout: 'desktop', touch: false },
]
for (const f of SHOT_FORMS) {
    test.describe(`shots, ${f.name}`, () => {
        test.skip(({ browserName }) => browserName !== 'chromium' || !writeShots(), 'only with WRITE_SHOTS=1, in Chromium')
        test.use({ viewport: { width: f.width, height: f.height }, hasTouch: f.touch, isMobile: f.touch })
        test('the picker in its states', async ({ page, context }) => {
            await fakeCase(context, 'picked')
            if (f.layout) await page.addInitScript((l) => localStorage.setItem('tmplayer-layout', l), f.layout)
            await page.goto('/added-chats')
            const clips = page.getByRole('checkbox', { name: 'Test Clips' })
            await expect(clips).toBeVisible()
            const take = async (state: string) => {
                for (const scheme of ['light', 'dark'] as const) {
                    await page.emulateMedia({ colorScheme: scheme })
                    await page.waitForTimeout(250)
                    await page.screenshot({ path: join(shotsDir('web-choose-chats'), `${state}-${f.name}-${scheme}.png`) })
                }
            }
            await take('resting')
            await clips.check()
            await take('changed')
            await clips.uncheck()
            await page.getByRole('searchbox', { name: 'Search chats' }).fill('zzzz nothing')
            await expect(page.locator('.empty-state')).toBeVisible()
            await take('no-match')
            if (f.name === 'desktop-1280') {
                await page.getByRole('button', { name: 'Clear search' }).click()
                await page.addStyleTag({ content: 'html { font-size: 32px !important; }' })
                await page.waitForTimeout(250)
                await take('text-200')
            }
        })
    })
}
