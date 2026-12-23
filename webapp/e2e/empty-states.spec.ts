// WE1 (2026-12-08): the no-match answers of Search, Chats, a chat and Add chats are one EmptyState (an icon on
// a disc, a line, a detail, the ways on), in a phone, a desktop and the TV layout. The words are searched for in
// the fake Telegram; Search's own is `strictsearch` so the added chats can find nothing while the other chats
// are still on offer. WRITE_SHOTS=1 writes the pictures of design/web-empty-states (the after set).
import { expect, test, type Page } from '@playwright/test'
import { join } from 'node:path'
import { fakeCase } from './helpers'
import { shotsDir, writeShots } from './shots'

const WORDS = 'zzzz nothing'

/** The layout and the added chats written where the app keeps them, before it starts. */
async function seed(page: Page, layout: string | null, added: number[]) {
    await page.goto('/__e2e/sizes')
    await page.evaluate(
        ([layout, added]) =>
            new Promise<void>((resolve, reject) => {
                if (layout) localStorage.setItem('tmplayer-layout', layout as string)
                const open = indexedDB.open('tmplayer-app')
                open.onupgradeneeded = () => open.result.createObjectStore('kv')
                open.onerror = () => reject(open.error)
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    const kv = tx.objectStore('kv')
                    kv.put({ sizeMin: 0, sizeChosen: true }, 'settings')
                    if ((added as number[]).length) {
                        kv.put('picked', 'addedMode')
                        for (const id of added as number[]) kv.put({ chatId: id, title: `Chat ${id}`, time: 1 }, `added:${id}`)
                    }
                    tx.oncomplete = () => (open.result.close(), resolve())
                }
            }),
        [layout, added] as const,
    )
}

/** Types into a field the way each layout does it: the TV's is read only until OK. */
async function typeInto(page: Page, selector: string, text: string) {
    const field = page.locator(selector).first()
    await field.focus()
    if (await field.evaluate((el) => (el as HTMLInputElement).readOnly)) await page.keyboard.press('Enter')
    await page.keyboard.type(text)
}

const FORMS = [
    { name: 'phone-390', width: 390, height: 844, layout: null, touch: true },
    { name: 'desktop-1280', width: 1280, height: 800, layout: 'desktop', touch: false },
    { name: 'tv-1920', width: 1920, height: 1080, layout: 'tv', touch: false },
]

interface Scene {
    name: string
    flags: string[]
    added: number[]
    field: string
    go: (page: Page) => Promise<void>
    /** The line the empty state says. */
    title: RegExp
}

const SCENES: Scene[] = [
    {
        name: 'search',
        flags: ['strictsearch'],
        added: [-1001],
        field: '.search-field input',
        go: async (page) => {
            await page.goto('/search')
            await typeInto(page, '.search-field input', WORDS)
        },
        title: /^No video in the chats you added matches “zzzz nothing”$/,
    },
    {
        name: 'chats',
        flags: [],
        added: [],
        field: '.search-field input',
        go: async (page) => {
            await page.goto('/chats')
            await expect(page.locator('.chat-row').first()).toBeVisible()
            await typeInto(page, '.search-field input', WORDS)
        },
        title: /^No video in your chats matches “zzzz nothing”$/,
    },
    {
        name: 'chat',
        flags: [],
        added: [],
        field: '.search-field input',
        go: async (page) => {
            await page.goto(`/chat/-1001?q=${encodeURIComponent(WORDS)}`)
        },
        title: /^Nothing in this chat matches “zzzz nothing”\.$/,
    },
    {
        name: 'addchats',
        flags: [],
        added: [],
        field: 'input[type=search]',
        go: async (page) => {
            await page.goto('/added-chats')
            await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeVisible()
            await typeInto(page, 'input[type=search]', WORDS)
        },
        title: /^No chat matches "zzzz nothing"\.$/,
    },
]

for (const f of FORMS) {
    test.describe(`empty states, ${f.name}`, () => {
        test.skip(({ browserName }) => browserName !== 'chromium', 'the layouts are walked in Chromium')
        test.use({ viewport: { width: f.width, height: f.height }, hasTouch: f.touch, isMobile: f.touch })

        for (const s of SCENES) {
            test(`${s.name}: the no-match answer is one empty state with Clear search, which clears and returns to the box`, async ({ page, context }) => {
                await fakeCase(context, ...s.flags)
                await seed(page, f.layout, s.added)
                await s.go(page)
                const state = page.locator('.empty-state')
                await expect(state).toBeVisible({ timeout: 20_000 })
                await expect(state.locator('.empty-disc')).toBeVisible()
                await expect(state.locator('.empty-title')).toHaveText(s.title)
                // The strong title, the quiet detail and a primary Clear search, in a row that stays on the screen.
                const clear = state.getByRole('button', { name: 'Clear search' })
                await expect(clear).toBeVisible()
                const box = (await state.boundingBox())!
                expect(box.x).toBeGreaterThanOrEqual(0)
                expect(box.x + box.width).toBeLessThanOrEqual(f.width + 0.5)
                expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true)
                const title = await state.locator('.empty-title').evaluate((el) => parseFloat(getComputedStyle(el).fontSize))
                // 16 px on a phone and a desktop; the TV's 20 dp, at its window (960 x 540 dp).
                if (f.layout === 'tv') expect(title).toBeGreaterThanOrEqual(f.width / 960 * 20 - 0.5)
                else expect(title).toBe(16)

                if (s.name === 'search') {
                    // The live region stays: the empty answer is said inside it, and the line shows the other chats on offer once.
                    await expect(page.locator('.search-status[role=status] .empty-state')).toHaveCount(1)
                    await expect(state.locator('.empty-detail').first()).toHaveText('Check the spelling, or try fewer words.')
                    await expect(state.getByRole('link', { name: 'Add more chats' })).toHaveAttribute('href', '/added-chats')
                    await expect(state.getByRole('button', { name: 'Search my other chats' })).toBeVisible()
                    // Never Nothing found beside Try again.
                    await expect(page.getByRole('button', { name: 'Try again' })).toHaveCount(0)
                }

                // Pictures for the preview page (design/web-empty-states): the light and the dark of each layout.
                if (writeShots()) {
                    for (const scheme of f.layout === 'tv' ? (['dark'] as const) : (['light', 'dark'] as const)) {
                        await page.emulateMedia({ colorScheme: scheme })
                        await page.waitForTimeout(300)
                        await page.screenshot({ path: join(shotsDir('web-empty-states'), `after-${s.name}-${f.name}-${scheme}.png`) })
                    }
                    await page.emulateMedia({ colorScheme: null })
                }

                // Clear search: the box and the words go, the empty state with them, and the cursor is back in the box.
                await clear.click()
                await expect(state).toHaveCount(0)
                await expect(page.locator(s.field).first()).toHaveValue('')
                await expect(page.locator(s.field).first()).toBeFocused()
            })
        }

        test('search: Search my other chats runs the words over every chat once, and the offer is then gone', async ({ page, context }) => {
            await fakeCase(context, 'strictsearch')
            await seed(page, f.layout, [-1001])
            await page.goto('/search')
            await typeInto(page, '.search-field input', WORDS)
            const state = page.locator('.search-status .empty-state')
            await expect(state.getByRole('button', { name: 'Search my other chats' })).toBeVisible({ timeout: 20_000 })
            await expect(state.locator('.empty-detail')).toHaveCount(2)
            await state.getByRole('button', { name: 'Search my other chats' }).click()
            await expect(state.getByRole('button', { name: 'Search my other chats' })).toHaveCount(0)
            await expect(state.locator('.empty-detail')).toHaveCount(1)
            await expect(state.getByRole('link', { name: 'Add more chats' })).toBeVisible()
        })
    })
}

test.describe('the keys', () => {
    test.skip(({ browserName }) => browserName !== 'chromium', 'Chromium')

    test('keyboard: Tab reaches Clear search and shows a focus ring; Enter clears', async ({ page, context }) => {
        await fakeCase(context)
        await seed(page, 'desktop', [])
        await page.goto('/chats')
        await expect(page.locator('.chat-row').first()).toBeVisible()
        await typeInto(page, '.search-field input', WORDS)
        const clear = page.locator('.empty-state').getByRole('button', { name: 'Clear search' })
        await expect(clear).toBeVisible()
        await page.keyboard.press('Tab')
        await expect(clear).toBeFocused()
        expect(await clear.evaluate((el) => getComputedStyle(el).outlineStyle)).not.toBe('none')
        await page.keyboard.press('Enter')
        await expect(page.locator('.empty-state')).toHaveCount(0)
        await expect(page.locator('.search-field input')).toHaveValue('')
    })

    test('right to left: the empty state is centred and stays on the screen', async ({ page, context }) => {
        await fakeCase(context)
        await seed(page, 'desktop', [])
        await page.goto('/chats')
        await expect(page.locator('.chat-row').first()).toBeVisible()
        await page.evaluate(() => (document.documentElement.dir = 'rtl'))
        await typeInto(page, '.search-field input', WORDS)
        const state = page.locator('.empty-state')
        await expect(state).toBeVisible()
        const box = (await state.boundingBox())!
        const disc = (await state.locator('.empty-disc').boundingBox())!
        const clear = (await state.getByRole('button', { name: 'Clear search' }).boundingBox())!
        // The disc and the button sit on the state's middle line, whichever way the page reads.
        expect(Math.abs(disc.x + disc.width / 2 - (box.x + box.width / 2))).toBeLessThan(2)
        expect(Math.abs(clear.x + clear.width / 2 - (box.x + box.width / 2))).toBeLessThan(2)
    })

    test('a narrow window with large text neither scrolls sideways nor cuts the buttons', async ({ page, context }) => {
        await fakeCase(context, 'strictsearch')
        await seed(page, null, [-1001])
        await page.setViewportSize({ width: 320, height: 640 })
        await page.goto('/search')
        await page.evaluate(() => (document.documentElement.style.fontSize = '24px'))
        await typeInto(page, '.search-field input', WORDS)
        const state = page.locator('.search-status .empty-state')
        await expect(state).toBeVisible({ timeout: 20_000 })
        expect(await page.evaluate(() => document.documentElement.scrollWidth <= document.documentElement.clientWidth)).toBe(true)
        for (const name of ['Clear search', 'Add more chats', 'Search my other chats']) {
            const b = (await state.getByText(name, { exact: true }).boundingBox())!
            expect(b.x, name).toBeGreaterThanOrEqual(0)
            expect(b.x + b.width, name).toBeLessThanOrEqual(320.5)
        }
    })
})

test.describe('the TV remote', () => {
    test.skip(({ browserName }) => browserName !== 'chromium', 'Chromium')
    test.use({ viewport: { width: 1920, height: 1080 } })

    /** What has the focus, by its words. */
    const focusedText = (page: Page) => page.evaluate(() => (document.activeElement as HTMLElement | null)?.textContent?.trim() ?? '')

    test('Down from the field reaches the empty state buttons in reading order, Enter on Clear search gives the field back', async ({ page, context }) => {
        await fakeCase(context, 'strictsearch')
        await seed(page, 'tv', [-1001])
        await page.goto('/search')
        await typeInto(page, '.search-field input', WORDS)
        const state = page.locator('.search-status .empty-state')
        await expect(state.getByRole('button', { name: 'Clear search' })).toBeVisible({ timeout: 20_000 })
        // Down from the field (as in the results) walks to the buttons.
        await page.keyboard.press('ArrowDown')
        await expect.poll(() => focusedText(page)).toBe('Clear search')
        await page.keyboard.press('ArrowRight')
        await expect.poll(() => focusedText(page)).toBe('Add more chats')
        await page.keyboard.press('ArrowRight')
        await expect.poll(() => focusedText(page)).toBe('Search my other chats')
        // The focused button shows the TV's focus fill, not only a ring.
        const fill = await page.evaluate(() => getComputedStyle(document.activeElement as HTMLElement).backgroundColor)
        expect(fill).not.toBe('rgba(0, 0, 0, 0)')
        await page.keyboard.press('ArrowLeft')
        await page.keyboard.press('ArrowLeft')
        await expect.poll(() => focusedText(page)).toBe('Clear search')
        await page.keyboard.press('Enter')
        await expect(state).toHaveCount(0)
        await expect(page.locator('.search-field input')).toBeFocused()
    })

    test('the TV sizes: the disc, the title and the buttons are in dp, and the buttons are as tall as the TV buttons', async ({ page, context }) => {
        await fakeCase(context)
        await seed(page, 'tv', [])
        await page.goto('/chats')
        await expect(page.locator('.chat-row').first()).toBeVisible()
        await typeInto(page, '.search-field input', WORDS)
        const state = page.locator('.empty-state')
        await expect(state).toBeVisible()
        const dp = 1920 / 960
        const disc = (await state.locator('.empty-disc').boundingBox())!
        expect(Math.round(disc.width)).toBe(Math.round(72 * dp))
        const button = (await state.getByRole('button', { name: 'Clear search' }).boundingBox())!
        expect(button.height).toBeGreaterThanOrEqual(40 * dp - 0.5)
    })
})
