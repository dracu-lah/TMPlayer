// The sponsor flow on the web (sponsor plan 2026-12-07, S4b; one portrait card 2026-12-08): Home's card,
// the quiet row on Downloads, the sheet (Sponsor and Maybe later, "How do you want to sponsor?", the
// slider inside the UPI step in India, "Did it go through?", the thanks), the Settings row, and the shared clock under all of them (ui/sponsorRules.ts has the rule's unit tests).
// The state is seeded in localStorage where the page keeps it (tmplayer-support); `?sup-region=in|world`
// forces the region in a dev build. With SPONSOR_SHOTS=<dir> each state is also saved as a picture.
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, leftPartWay, noSizeFloor } from './helpers'

const DAY = 86_400_000
const KEY = 'tmplayer-support'
const SHOTS = process.env.SPONSOR_SHOTS
/** SPONSOR_SCHEME=dark draws the pictures in the dark theme. */
const SCHEME = process.env.SPONSOR_SCHEME === 'dark' ? 'dark' : 'light'

/** Home's other question, keeping the place on every device, was asked already: it goes first when pending (below). */
async function syncQuestionAsked(page: Page) {
    await page.evaluate(
        () =>
            new Promise<void>((resolve, reject) => {
                const open = indexedDB.open('tmplayer-app')
                open.onerror = () => reject(open.error)
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    tx.objectStore('kv').put(true, 'sync:card')
                    tx.oncomplete = () => (open.result.close(), resolve())
                }
            }),
    )
}

test.beforeEach(async ({ context, page }) => {
    await fakeCase(context, 'big')
    await page.emulateMedia({ colorScheme: SCHEME })
    await noSizeFloor(page)
    await syncQuestionAsked(page)
})

/** Puts the device's sponsor state in storage (the apps' key names), before the page under test starts. */
async function seed(page: Page, record: Record<string, unknown>) {
    await page.goto('/__e2e/sizes')
    await page.evaluate(([k, v]) => localStorage.setItem(k as string, JSON.stringify(v)), [KEY, record])
}
/** A device that has been used for `days`. */
const usedFor = (days: number, extra: Record<string, unknown> = {}) => ({ support_first_seen: Date.now() - days * DAY, ...extra })
const kept = (page: Page) => page.evaluate((k) => JSON.parse(localStorage.getItem(k) ?? '{}') as Record<string, unknown>, KEY)
async function shot(page: Page, name: string) {
    // The art is drawn once its picture is in.
    if (SHOTS) await page.waitForFunction(() => [...document.images].every((i) => i.complete))
    if (SHOTS) await page.screenshot({ path: `${SHOTS}/${name}-${page.viewportSize()?.width}-${SCHEME}.png` })
}
const sheet = (page: Page) => page.locator('dialog.sponsor-sheet[open]')

test('Home shows the card only after 3 days of use, and never in the first days', async ({ page }) => {
    await seed(page, usedFor(2))
    await page.goto('/')
    await expect(page.locator('.home-row').first()).toBeVisible()
    await expect(page.locator('.sponsor-card')).toHaveCount(0)
    await seed(page, usedFor(4))
    await page.goto('/')
    await expect(page.locator('.sponsor-card')).toBeVisible()
    await page.locator('.sponsor-card').scrollIntoViewIfNeeded()
    await shot(page, 'home-card')
    // Shown once: it started the 7 day gap for every place.
    const state = await kept(page)
    expect(state.support_snoozed_until as number).toBeGreaterThan(Date.now() + 6 * DAY)
    expect(String(state.support_places)).toContain('Web=1,0,0')
})

test('the sync question goes first: Home never asks both in one visit', async ({ page }) => {
    await page.goto('/__e2e/sizes')
    await page.evaluate(() => new Promise<void>((resolve) => { const o = indexedDB.open('tmplayer-app'); o.onsuccess = () => { const tx = o.result.transaction('kv', 'readwrite'); tx.objectStore('kv').delete('sync:card'); tx.oncomplete = () => (o.result.close(), resolve()) } }))
    // The question stands under Continue watching, so there has to be one.
    await leftPartWay(page)
    await seed(page, usedFor(4))
    await page.goto('/')
    await expect(page.locator('.keep-place')).toBeVisible()
    await page.locator('.keep-place').getByRole('button', { name: 'Not now' }).click()
    await expect(page.locator('.sponsor-card')).toHaveCount(0)
    expect((await kept(page)).support_snoozed_until ?? 0).toBe(0)
})

test('Maybe later on the card answers warmly with Undo, and Undo puts the ladder back', async ({ page }) => {
    await seed(page, usedFor(4))
    await page.goto('/')
    const card = page.locator('.sponsor-card')
    await card.scrollIntoViewIfNeeded()
    await card.getByRole('button', { name: 'Maybe later' }).click()
    await expect(card.getByText(/ask again in 7 days at the earliest/)).toBeVisible()
    await shot(page, 'home-card-declined')
    expect((await kept(page)).support_snooze_step).toBe(1)
    await card.getByRole('button', { name: 'Undo' }).click()
    await expect(card.getByRole('button', { name: 'Sponsor' })).toBeVisible()
    expect((await kept(page)).support_snooze_step ?? 0).toBe(0)
})

test('the sheet in India: Sponsor opens the ways, UPI holds the slider from 99, and Escape is Maybe later with Undo', async ({ page }) => {
    // The one-time support note was already shown, so this is the plain ask with Maybe later.
    await seed(page, usedFor(4, { support_note_seen: true }))
    await page.goto('/?sup-region=in')
    await page.locator('.sponsor-card').getByRole('button', { name: 'Sponsor', exact: true }).click()
    const dialog = sheet(page)
    await expect(dialog).toBeVisible()
    // The ask is one card: Sponsor and Maybe later, the same size; the quiet exit holds the focus.
    await expect(dialog.getByRole('button', { name: 'Sponsor', exact: true })).toBeVisible()
    await expect(dialog.getByRole('button', { name: 'Maybe later' })).toBeFocused()
    await expect(dialog.getByRole('slider')).toHaveCount(0)
    await shot(page, 'sheet-india')
    await dialog.getByRole('button', { name: 'Sponsor', exact: true }).click()
    await expect(dialog.getByRole('heading', { name: 'How do you want to sponsor?' })).toBeFocused()
    await expect(dialog.getByRole('link', { name: /Buy me a coffee/ })).toHaveAttribute('href', 'https://buymeacoffee.com/nevil.dev')
    await expect(dialog.getByRole('link', { name: /Sponsor on GitHub/ })).toHaveAttribute('href', 'https://github.com/sponsors/dracu-lah')
    await shot(page, 'sheet-ways-india')
    await dialog.getByRole('button', { name: /Pay by UPI/ }).click()
    const range = dialog.getByRole('slider', { name: 'Your amount' })
    await expect(range).toHaveAttribute('aria-valuetext', '99 rupees, suggested')
    await expect(dialog.getByText('Suggested')).toBeVisible()
    await expect(dialog.getByRole('button', { name: 'Sponsor ₹99' })).toBeVisible()
    await shot(page, 'sheet-india-upi')
    await range.focus()
    await page.keyboard.press('ArrowRight')
    await expect(dialog.getByRole('button', { name: 'Sponsor ₹199' })).toBeVisible()
    await expect(dialog.getByText('Suggested')).toHaveCount(0)
    await page.keyboard.press('Home')
    await expect(range).toHaveAttribute('aria-valuetext', 'Nothing for now')
    await expect(dialog.getByRole('button', { name: 'Continue' })).toBeVisible()
    await shot(page, 'sheet-india-zero')
    // Back walks one step back, the amount is not asked anywhere else.
    await dialog.getByRole('button', { name: 'Back' }).click()
    await expect(dialog.getByRole('heading', { name: 'How do you want to sponsor?' })).toBeFocused()
    await page.keyboard.press('Escape')
    await expect(dialog).toHaveCount(0)
    await expect(page.getByText(/ask again in 7 days at the earliest/)).toBeVisible()
    expect((await kept(page)).support_snooze_step).toBe(1)
})

// A touch phone hands the upi: link to its UPI app by navigating; headless Chromium has no app to answer it and the page
// stalls on that navigation (the same as the Settings row always did). So the pay flow runs with a mouse at the project's width.
test.describe('the pay flow', () => {
    test.use({ hasTouch: false })
    test('the pay button opens the UPI window with the amount, and the sheet asks "Did it go through?" behind it', async ({ page }) => {
        await seed(page, usedFor(4))
        await page.goto('/?sup-region=in')
        await page.locator('.sponsor-card').getByRole('button', { name: 'Sponsor', exact: true }).click()
        await sheet(page).getByRole('button', { name: 'Sponsor', exact: true }).click()
        await sheet(page).getByRole('button', { name: /Pay by UPI/ }).click()
        await sheet(page).getByRole('button', { name: 'Sponsor ₹99' }).click()
        const upi = page.locator('dialog.upi-dialog[open]')
        await expect(upi).toBeVisible()
        await expect(upi.getByText('nevilnicks4321@okaxis')).toBeVisible()
        await shot(page, 'upi')
        await upi.getByRole('button', { name: 'Close' }).click()
        await expect(sheet(page).getByRole('heading', { name: 'Did it go through?' })).toBeFocused()
        await shot(page, 'sheet-return')
        // Not this time: back to the ask, nothing lost.
        await sheet(page).getByRole('button', { name: 'Not this time' }).click()
        await expect(sheet(page).getByText('Nothing lost. Thank you for trying.')).toBeVisible()
        await sheet(page).getByRole('button', { name: 'Sponsor', exact: true }).click()
        await sheet(page).getByRole('button', { name: /Pay by UPI/ }).click()
        await sheet(page).getByRole('button', { name: 'Sponsor ₹99' }).click()
        await page.locator('dialog.upi-dialog[open]').getByRole('button', { name: 'Close' }).click()
        await sheet(page).getByRole('button', { name: 'Yes, I supported' }).click()
        const thanks = sheet(page).getByRole('heading', { name: 'Thank you' })
        await expect(thanks).toBeFocused()
        // The thank you is the picture, the words and Done: nothing else.
        await expect(sheet(page).locator('.sponsor-state[data-state="thanks"] p')).toHaveCount(0)
        await shot(page, 'sheet-thanks')
        await sheet(page).getByRole('button', { name: 'Done' }).click()
        await expect(sheet(page)).toHaveCount(0)
        // A supporter is only ever thanked: no card on the next visit, the badge kept.
        const state = await kept(page)
        expect(state.support_supporter).toBe(true)
        await page.goto('/')
        await expect(page.locator('.home-row').first()).toBeVisible()
        await expect(page.locator('.sponsor-card')).toHaveCount(0)
    })
    })

test('outside India the ways are Buy Me a Coffee and GitHub: no slider, no UPI', async ({ page }) => {
    await seed(page, usedFor(4))
    await page.goto('/?sup-region=world')
    await page.locator('.sponsor-card').getByRole('button', { name: 'Sponsor', exact: true }).click()
    const dialog = sheet(page)
    await dialog.getByRole('button', { name: 'Sponsor', exact: true }).click()
    await expect(dialog.getByRole('link', { name: /Buy me a coffee/ })).toHaveAttribute('href', 'https://buymeacoffee.com/nevil.dev')
    await expect(dialog.getByRole('link', { name: /Sponsor on GitHub/ })).toHaveAttribute('href', 'https://github.com/sponsors/dracu-lah')
    await expect(dialog.getByRole('slider')).toHaveCount(0)
    await expect(dialog.getByText(/UPI/)).toHaveCount(0)
    await shot(page, 'sheet-world')
})

test('the sheet has no never-ask-again answer and no price note', async ({ page }) => {
    await seed(page, usedFor(4))
    await page.goto('/')
    await page.locator('.sponsor-card').getByRole('button', { name: 'Sponsor', exact: true }).click()
    const dialog = sheet(page)
    await expect(dialog.getByRole('button', { name: "Don't ask again" })).toHaveCount(0)
    await expect(dialog.getByRole('button', { name: /Remind me/ })).toHaveCount(0)
    await expect(dialog.getByText('One time. No subscription.')).toHaveCount(0)
    expect((await kept(page)).support_never ?? false).toBe(false)
})

test('the ladder ends after the 30 day reminder: no card ever returns, Settings stays', async ({ page }) => {
    await seed(page, usedFor(400, { support_snooze_step: 3, support_snoozed_until: 1 }))
    await page.goto('/')
    await expect(page.locator('.home-row').first()).toBeVisible()
    await expect(page.locator('.sponsor-card')).toHaveCount(0)
    await page.goto('/settings/about')
    await page.getByRole('button', { name: /Keep TMPlayer going/ }).click()
    const dialog = sheet(page)
    // Opened from Settings: only Close, no Maybe later, and the clock is not touched.
    await expect(dialog.getByRole('button', { name: 'Close' })).toBeFocused()
    await expect(dialog.getByRole('button', { name: 'Maybe later' })).toHaveCount(0)
    await page.keyboard.press('Escape')
    await expect(dialog).toHaveCount(0)
    expect((await kept(page)).support_snooze_step).toBe(3)
})

test('Settings opens the sheet without spending the shared clock', async ({ page }) => {
    await seed(page, usedFor(1))
    await page.goto('/settings/about')
    await expect(page.getByRole('button', { name: /Keep TMPlayer going/ })).toBeVisible()
    await shot(page, 'settings-about')
    await page.getByRole('button', { name: /Keep TMPlayer going/ }).click()
    await expect(sheet(page)).toBeVisible()
    await page.getByRole('button', { name: 'Close' }).click()
    await expect(sheet(page)).toHaveCount(0)
    const state = await kept(page)
    expect(state.support_snoozed_until).toBe(0)
    expect(state.support_snooze_step).toBe(0)
})

test('an empty Downloads page carries the quiet line after 3 days of use', async ({ page }) => {
    await seed(page, usedFor(4))
    await page.goto('/downloads')
    const line = page.locator('.sponsor-quiet')
    await expect(line).toContainText('Free for everyone, made by one person.')
    await shot(page, 'downloads-quiet')
    await line.getByRole('button', { name: 'Sponsor' }).click()
    await expect(sheet(page)).toBeVisible()
    await page.keyboard.press('Escape')
    await expect.poll(async () => (await kept(page)).support_snooze_step).toBe(1)
})

test('Chats carries the same quiet line at its top', async ({ page }) => {
    await seed(page, usedFor(4))
    await page.goto('/chats')
    await expect(page.locator('.sponsor-quiet')).toContainText('Free for everyone, made by one person.')
    await expect(page.getByRole('heading', { name: 'Chats', level: 1 })).toBeVisible()
    await shot(page, 'chats-quiet')
})

test('one ask per run: the card and the quiet line never both appear', async ({ page }) => {
    await seed(page, usedFor(4))
    await page.goto('/')
    await expect(page.locator('.sponsor-card')).toBeVisible()
    await page.goto('/downloads')
    await expect(page.locator('.sponsor-quiet')).toHaveCount(0)
})

test('after the card spent the run\'s ask, watches add no second sheet', async ({ page }) => {
    // Five finished videos on a device a few days old: the apps' "finished video, back on the list".
    await seed(page, usedFor(4, { support_watches: 5 }))
    await page.goto('/')
    await expect(page.locator('.home-row').first()).toBeVisible()
    // Home's card spent this run's ask; the sheet after a watch is a later run's.
    await expect(page.locator('.sponsor-card')).toBeVisible()
    await expect(sheet(page)).toHaveCount(0)
})

test('the open sheet traps the keyboard inside it', async ({ page }) => {
    await seed(page, usedFor(4))
    await page.goto('/')
    const open = page.locator('.sponsor-card').getByRole('button', { name: 'Sponsor', exact: true })
    await open.click()
    await expect(sheet(page)).toBeVisible()
    for (let i = 0; i < 12; i++) {
        await page.keyboard.press('Tab')
        // Inside the sheet, or on the browser's own bar (the body): never on the page behind it.
        expect(await page.evaluate(() => document.activeElement === document.body || !!document.activeElement?.closest('dialog.sponsor-sheet'))).toBe(true)
    }
})

test('Reduce motion stops the art floating', async ({ page }) => {
    await seed(page, usedFor(4))
    await page.emulateMedia({ reducedMotion: 'reduce' })
    await page.goto('/')
    const art = page.locator('.sponsor-card .sponsor-art')
    await expect(art).toBeVisible()
    expect(await art.evaluate((el) => getComputedStyle(el).animationName)).toBe('none')
})

test('garbage in the stored record is no crash: the defaults stand', async ({ page }) => {
    await page.goto('/__e2e/sizes')
    await page.evaluate((k) => localStorage.setItem(k, '{"support_never":"yes","support_snooze_step":-9,"support_places":{"a":1}'), KEY)
    await page.goto('/')
    await expect(page.locator('.home-row').first()).toBeVisible()
    await expect(page.locator('.sponsor-card')).toHaveCount(0)
})
