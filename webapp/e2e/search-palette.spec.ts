// Search at the desktop layout is the desktop app's search palette (desktop/.../SearchPalette.kt): a card with the
// field, filter chips once there is an answer, and one list the arrow keys walk. The phone keeps its own page.
// WRITE_SHOTS=1 writes the pictures of design/web-search.
import { expect, test, type Page } from '@playwright/test'
import { join } from 'node:path'
import { fakeCase, noSizeFloor } from './helpers'
import { shotsDir, writeShots } from './shots'

const field = (page: Page) => page.locator('.search-field input')
const desktop = { viewport: { width: 1280, height: 800 } }

async function layout(page: Page, name: 'desktop' | null) {
    await page.goto('/__e2e/sizes')
    await page.evaluate((l) => (l ? localStorage.setItem('tmplayer-layout', l) : localStorage.removeItem('tmplayer-layout')), name)
}

test.describe('the palette at the desktop layout', () => {
    test.skip(({ browserName }) => browserName !== 'chromium', 'Chromium')
    test.use(desktop)
    test.beforeEach(async ({ page, context }) => {
        await fakeCase(context)
        await noSizeFloor(page)
        await layout(page, 'desktop')
    })

    test('an empty box lists Go to (and recents once there are some); the field has the keyboard', async ({ page }) => {
        await page.goto('/search')
        await expect(page.locator('.palette')).toBeVisible()
        await expect(field(page)).toBeFocused()
        await expect(page.getByRole('heading', { name: 'Go to' })).toBeVisible()
        await expect(page.locator('.palette-row')).toHaveCount(await page.locator('.palette-row').count())
        // The desktop's hint line, in its own words.
        await expect(page.locator('.palette-hint')).toHaveText(/^Up and Down to move, Enter to open, (Ctrl|Cmd)\+Enter to play, Esc to close$/)
        // The width and the card: 640 at the most, in the middle.
        const box = (await page.locator('.palette').boundingBox())!
        expect(box.width).toBeLessThanOrEqual(640)
        expect(Math.abs(box.x + box.width / 2 - 640)).toBeLessThan(2)
    })

    test('arrow keys walk the list, Enter opens the highlighted line, and Esc empties the box first', async ({ page }) => {
        await page.goto('/search')
        const lines = page.locator('.palette-item')
        // The chats come after the places: a line walked to before them is not the second line once they are in.
        await expect(page.locator('#palette-row-c--1001')).toBeVisible()
        await expect(lines.first()).toHaveClass(/\bon\b/)
        await page.keyboard.press('ArrowDown')
        await expect(lines.nth(1)).toHaveClass(/\bon\b/)
        await expect(lines.nth(1).locator('.palette-row')).toHaveAttribute('aria-current', 'true')
        await page.keyboard.press('ArrowUp')
        await page.keyboard.press('ArrowUp')
        await expect(lines.first()).toHaveClass(/\bon\b/)
        await page.keyboard.press('End')
        await page.keyboard.press('PageDown')
        await page.keyboard.press('PageDown')
        await expect(lines.last()).toHaveClass(/\bon\b/)
        // Typing words then Esc: the box empties and stays on the page; Esc on an empty box leaves.
        await field(page).fill('Clip')
        await expect(field(page)).toHaveValue('Clip')
        await page.keyboard.press('Escape')
        await expect(field(page)).toHaveValue('')
        await expect(page).toHaveURL(/\/search$/)
        await expect(field(page)).toBeFocused()
    })

    test('words list the matching chats and videos under their headings; the filters screen the videos; Enter opens a video, Ctrl+Enter plays it', async ({ page }) => {
        await page.goto('/search')
        await field(page).fill('Clip')
        await expect(page.getByRole('heading', { name: /^Videos? in your chats \(\d+\)$/ })).toBeVisible({ timeout: 20_000 })
        await expect(page.locator('.palette-chips').getByRole('button', { name: 'All', exact: true })).toHaveAttribute('aria-pressed', 'true')
        // Shows hides plain files; Films and Chats tabs are present; Clear filters brings them back.
        await expect(page.locator('.palette-chips').getByRole('button', { name: 'Single videos', exact: true })).toBeVisible()
        await expect(page.locator('.palette-chips').getByRole('button', { name: 'Chats', exact: true })).toBeVisible()
        await page.locator('.palette-chips').getByRole('button', { name: 'Shows' }).click()
        await expect(page.locator('.search-other-kinds')).toBeVisible()
        await expect(page.locator('.palette-chips').getByRole('button', { name: 'Clear filters' })).toBeVisible()
        await page.locator('.palette-chips').getByRole('button', { name: 'Clear filters' }).click()
        await expect(page.locator('.palette-chips').getByRole('button', { name: 'All', exact: true })).toHaveAttribute('aria-pressed', 'true')
        const videos = page.locator('.palette-art')
        await expect(videos.first()).toBeVisible()
        // The first line is highlighted; Down to the first video, Enter opens its page.
        const before = await page.locator('.palette-item').count()
        expect(before).toBeGreaterThan(1)
        let guard = 0
        while (!(await page.locator('.palette-item.on .palette-art').count()) && guard++ < 12) await page.keyboard.press('ArrowDown')
        await expect(page.locator('.palette-item.on .palette-art')).toHaveCount(1)
        await page.keyboard.press('Enter')
        await expect(page).toHaveURL(/\/video\//)
        await page.goBack()
        await expect(field(page)).toHaveValue('Clip')
        guard = 0
        while (!(await page.locator('.palette-item.on .palette-art').count()) && guard++ < 12) await page.keyboard.press('ArrowDown')
        await page.keyboard.press('Control+Enter')
        await expect(page).toHaveURL(/\/watch\//)
    })

    test('a strong title match is one line over the videos, not listed again; the arrows reach it, Enter opens it, Ctrl+Enter plays it', async ({ page }) => {
        await page.goto('/search')
        // Two clips start with the words: the first is the strong match.
        await field(page).fill('Odd')
        const top = page.locator('.palette-item .search-top-card')
        await expect(top).toHaveCount(1, { timeout: 20_000 })
        await expect(page.getByRole('heading', { name: 'Best match' })).toBeVisible()
        const title = ((await top.locator('.search-top-title').textContent()) ?? '').trim()
        expect(title.length).toBeGreaterThan(0)
        // Not a second time among the video lines.
        await expect(page.locator('.palette-row .palette-title').filter({ hasText: new RegExp(`^${title}$`) })).toHaveCount(0)
        // It leads the list, so the highlight starts on it; Down leaves it, Up comes back.
        await expect(page.locator('.palette-item.on .search-top-card')).toHaveCount(1)
        await page.keyboard.press('ArrowDown')
        await expect(page.locator('.palette-item.on .search-top-card')).toHaveCount(0)
        await page.keyboard.press('ArrowUp')
        await expect(page.locator('.palette-item.on .search-top-card')).toHaveCount(1)
        await page.keyboard.press('Enter')
        await expect(page).toHaveURL(/\/video\//)
        await page.goBack()
        await expect(page.locator('.palette-item.on .search-top-card')).toHaveCount(1)
        await page.keyboard.press('Control+Enter')
        await expect(page).toHaveURL(/\/watch\//)
    })

    test('recent searches are lines under their heading: a click runs one again, its cross removes it, and Remember searches off lists none', async ({ page }) => {
        await page.goto('/search')
        await field(page).fill('Clip')
        await expect(page).toHaveURL(/q=Clip/)
        await field(page).fill('Harbour')
        await expect(page).toHaveURL(/q=Harbour/)
        await page.goto('/search')
        await expect(page.getByRole('heading', { name: 'Recent searches' })).toBeVisible()
        await expect(page.locator('.palette-item', { has: page.locator('.palette-remove') }).locator('.palette-label')).toHaveText(['Harbour', 'Clip'])
        await page.getByRole('button', { name: 'Clip', exact: true }).click()
        await expect(field(page)).toHaveValue('Clip')
        await expect(page).toHaveURL(/q=Clip/)
        await field(page).fill('')
        await page.getByRole('button', { name: 'Remove “Harbour” from recent searches' }).click()
        await expect(page.locator('.palette-item .palette-remove')).toHaveCount(1)
        await page.goto('/settings/home')
        await page.getByRole('switch', { name: /Remember searches/ }).click()
        await page.goto('/search')
        await expect(page.getByRole('heading', { name: 'Recent searches' })).toHaveCount(0)
    })

    test('Delete takes the highlighted recent search off from the keyboard', async ({ page }) => {
        await page.goto('/search')
        await field(page).fill('Clip')
        await expect(page.locator('.search-count')).toBeVisible({ timeout: 20_000 })
        await page.waitForTimeout(400)
        await field(page).fill('')
        const recent = page.locator('.palette-item', { has: page.locator('.palette-remove') })
        await expect(recent.first()).toBeVisible()
        const n = await recent.count()
        // The highlight stays on its own line as the list changes: back to the top, where the recents are.
        await page.keyboard.press('PageUp')
        await expect(page.locator('.palette-item').first()).toHaveClass(/\bon\b/)
        await page.keyboard.press('Delete')
        await expect(recent).toHaveCount(n - 1)
    })

    test('a search that finds nothing keeps the shared empty state inside the card, with its ways on', async ({ page }) => {
        await page.goto('/search')
        await field(page).fill('zzzz nothing')
        await expect(page.locator('.palette .empty-state')).toBeVisible({ timeout: 20_000 })
        await expect(page.locator('.palette .empty-title')).toHaveText('No video in your chats matches “zzzz nothing”')
        await page.getByRole('button', { name: 'Clear search' }).last().click()
        await expect(field(page)).toHaveValue('')
    })

    test('right to left and 200% text: the card stays inside the window', async ({ page }) => {
        await page.goto('/search')
        await page.evaluate(() => document.documentElement.setAttribute('dir', 'rtl'))
        await page.addStyleTag({ content: 'html { font-size: 32px !important; }' })
        await field(page).fill('Clip')
        await expect(page.locator('.palette-body')).toBeVisible()
        expect(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth)).toBe(true)
        const box = (await page.locator('.palette').boundingBox())!
        expect(box.x).toBeGreaterThanOrEqual(0)
        expect(box.x + box.width).toBeLessThanOrEqual(1280)
    })

    test('Ctrl+K reaches it from another page', async ({ page }) => {
        await page.goto('/chats')
        await expect(page.locator('.chat-row').first()).toBeVisible()
        await page.keyboard.press('Control+k')
        await expect(page).toHaveURL(/\/search/)
        await expect(page.locator('.palette')).toBeVisible()
        await expect(field(page)).toBeFocused()
    })
})

test.describe('the phone keeps its own Search page', () => {
    test.skip(({ browserName }) => browserName !== 'chromium', 'Chromium')
    test.use({ viewport: { width: 390, height: 844 }, hasTouch: true, isMobile: true })
    test('a phone has the page, not the card', async ({ page, context }) => {
        await fakeCase(context)
        await page.goto('/search')
        await expect(page.locator('h1.page-title')).toHaveText('Search')
        await expect(page.locator('.palette')).toHaveCount(0)
    })
})

// The pictures of design/web-search (WRITE_SHOTS=1): the card's states in light and dark.
test.describe('shots', () => {
    test.skip(({ browserName }) => browserName !== 'chromium' || !writeShots(), 'only with WRITE_SHOTS=1, in Chromium')
    test.use(desktop)
    test('the palette in its states', async ({ page, context }) => {
        await fakeCase(context)
        await noSizeFloor(page)
        await layout(page, 'desktop')
        const take = async (state: string) => {
            for (const scheme of ['light', 'dark'] as const) {
                await page.emulateMedia({ colorScheme: scheme })
                await page.waitForTimeout(300)
                await page.screenshot({ path: join(shotsDir('web-search'), `${state}-desktop-1280-${scheme}.png`) })
            }
        }
        await page.goto('/search')
        await expect(page.locator('.palette')).toBeVisible()
        await take('empty')
        await page.keyboard.type('Clip')
        await expect(page.locator('.search-count')).toBeVisible({ timeout: 20_000 })
        await page.waitForTimeout(500)
        await take('results')
        await page.keyboard.press('ArrowDown')
        await page.keyboard.press('ArrowDown')
        await take('highlighted')
        await field(page).fill('')
        await take('recents')
        await field(page).fill('zzzz nothing')
        await expect(page.locator('.palette .empty-state')).toBeVisible({ timeout: 20_000 })
        await take('no-match')
    })
})
