// WP-60: Reduce animations (one switch; the system's animations off wins), High contrast
// (Automatic follows the system, On and Off are the viewer's word), forced colours, the field edge token, and the Subtitles and audio page with the player's look.
import { expect, test, type Page } from '@playwright/test'

const root = (page: Page, name: string) => page.evaluate((n) => getComputedStyle(document.documentElement).getPropertyValue(n).trim(), name)
const navTransition = (page: Page) => page.locator('.nav-cell').first().evaluate((el) => getComputedStyle(el).transitionDuration)

async function choose(page: Page, group: RegExp | string, word: string) {
    await page.getByRole('radiogroup', { name: group }).locator('label', { hasText: new RegExp(`^${word}$`) }).click()
}

// The row is one switch over three stored words: a word saved by an older version shows, and a press writes a new one.
async function save(page: Page, effects: string | undefined) {
    await page.evaluate(
        (effects) =>
            new Promise<void>((resolve, reject) => {
                const open = indexedDB.open('tmplayer-app')
                open.onerror = () => reject(open.error)
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    tx.objectStore('kv').put(effects === undefined ? {} : { effects }, 'settings')
                    tx.oncomplete = () => (open.result.close(), resolve())
                }
            }),
        effects,
    )
    await page.reload()
}

const reduceSwitch = (page: Page) => page.getByRole('switch', { name: /^Reduce animations/ })
const motionWord = (page: Page) => page.evaluate(() => document.documentElement.dataset.motion ?? '')

test('Reduce animations: off by default, on is Subtle, and the system stillness wins', async ({ page }) => {
    await page.goto('/settings/appearance')
    const row = reduceSwitch(page)
    await expect(row).toHaveAttribute('aria-checked', 'false')
    expect(await motionWord(page)).toBe('')
    expect(await navTransition(page)).not.toBe('0s')
    await row.click()
    await expect(row).toHaveAttribute('aria-checked', 'true')
    await expect.poll(() => motionWord(page)).toBe('subtle')
    if (process.env.WRITE_SHOTS) await page.screenshot({ path: '../design/animations-setting-2026-12-23/row-web.png' })
    expect(await navTransition(page)).not.toBe('0s')
    await page.reload()
    await expect(row).toHaveAttribute('aria-checked', 'true')
    await row.click()
    await expect.poll(() => motionWord(page)).toBe('')
    await page.emulateMedia({ reducedMotion: 'reduce' })
    await expect.poll(() => navTransition(page)).toBe('0s')
    // The row reads the system's setting as the page is drawn.
    await page.reload()
    await expect(row).toContainText('Animations are off in the system settings')
})

test('Reduce animations reads every saved word, and touching it writes a new one', async ({ page }) => {
    await page.goto('/settings/appearance')
    const row = reduceSwitch(page)
    await expect(row).toBeVisible()
    for (const [saved, on, mark] of [['off', 'true', 'reduce'], ['subtle', 'true', 'subtle'], ['full', 'false', ''], ['sparkly', 'false', ''], [undefined, 'false', '']] as const) {
        await save(page, saved)
        await expect(row).toHaveAttribute('aria-checked', on)
        await expect.poll(() => motionWord(page)).toBe(mark)
    }
    await save(page, 'off')
    await row.click()
    await expect(row).toHaveAttribute('aria-checked', 'false')
    await row.click()
    await expect.poll(() => motionWord(page)).toBe('subtle')
})

test('High contrast: Automatic follows prefers-contrast, On forces it, Off beats the system', async ({ page }) => {
    await page.goto('/settings/appearance')
    // The test account has data and no chosen theme, so it follows the system once its settings are read; before
    // that the page is dark. Colours read on either side of that change do not compare.
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'system')
    const normal = await root(page, '--muted')
    const hc = await root(page, '--muted-hc')
    expect(normal).not.toBe(hc)
    await page.emulateMedia({ contrast: 'more' })
    await expect.poll(() => root(page, '--muted')).toBe(hc)
    await choose(page, 'High contrast', 'Off')
    await expect.poll(() => root(page, '--muted')).toBe(normal)
    await choose(page, 'High contrast', 'Automatic')
    await expect.poll(() => root(page, '--muted')).toBe(hc)
    await page.emulateMedia({ contrast: 'no-preference' })
    await expect.poll(() => root(page, '--muted')).toBe(normal)
    await choose(page, 'High contrast', 'On')
    await expect.poll(() => root(page, '--muted')).toBe(hc)
    expect(await root(page, '--line')).toBe(await root(page, '--line-hc'))
})

test('a field and an outlined button have an edge you can see, 3:1 against the page', async ({ page }) => {
    await page.goto('/settings/storage')
    const edge = await page.getByRole('button', { name: 'Back up' }).evaluate((el) => getComputedStyle(el).borderTopColor)
    const field = await root(page, '--field-line')
    const line = await root(page, '--line')
    expect(field).not.toBe(line)
    const rgb = (hex: string) => `rgb(${[1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16)).join(', ')})`
    expect(edge).toBe(rgb(field))
})

test('forced colours: the bar highlight is a border, not only a background', async ({ page }) => {
    await page.emulateMedia({ forcedColors: 'active' })
    await page.goto('/chats')
    await expect(page.locator('.nav-highlight')).toHaveCSS('border-top-width', '2px')
})

test('Subtitles and audio holds the player look, kept over a reload, with a way back to the default', async ({ page }) => {
    await page.goto('/settings/subtitles')
    await expect(page.getByRole('heading', { level: 1, name: 'Subtitles and audio' }).or(page.getByRole('heading', { name: /Subtitles/ })).first()).toBeVisible()
    await expect(page.locator('.look-frame-line')).toContainText('This is how subtitles will look.')
    await page.getByRole('radiogroup', { name: 'Size' }).locator('label', { hasText: /^Large$/ }).click()
    await page.getByRole('radiogroup', { name: 'Colour' }).locator('label', { hasText: /^Yellow$/ }).click()
    await page.reload()
    await expect(page.getByRole('radiogroup', { name: 'Size' }).locator('label.on')).toHaveText('Large')
    await expect(page.getByRole('radiogroup', { name: 'Colour' }).locator('label.on')).toHaveText('Yellow')
    await page.getByRole('button', { name: 'Back to the default look' }).click()
    await page.reload()
    await expect(page.getByRole('radiogroup', { name: 'Size' }).locator('label.on')).toHaveText('Medium')
    // The online subtitles row lives here now, and Settings' list names the page.
    await expect(page.getByRole('heading', { name: /SubMaker|Online subtitles/ }).first()).toBeVisible()
})

// The chosen answer of a row of choices is one solid accent to its edges (user, 2026-12-31: "the fill after
// selection is not pure fill"), in every theme.
test('the chosen theme is filled with the accent in light, dark and black', async ({ page }) => {
    await page.goto('/settings/appearance')
    const row = page.getByRole('radiogroup').filter({ has: page.locator('input[name="theme"]') })
    for (const word of ['Light', 'Dark', 'Black']) {
        // The radio itself takes no pointer: its label does.
        await row.locator('label', { hasText: new RegExp(`^${word}$`) }).click()
        const chosen = row.locator('label.on')
        await expect(chosen).toHaveText(word)
        // Read after the colours' fade, both as the browser computes them.
        await expect.poll(() => chosen.evaluate((el) => {
            const probe = el.appendChild(document.createElement('i'))
            probe.style.cssText = 'background: var(--accent); color: var(--on-accent)'
            const want = getComputedStyle(probe)
            const have = getComputedStyle(el)
            const got = have.backgroundColor === want.backgroundColor && have.color === want.color
                ? 'accent'
                : `${have.backgroundColor} / ${have.color}`
            probe.remove()
            return got
        })).toBe('accent')
    }
    if (process.env.WRITE_SHOTS) await row.screenshot({ path: '../design/settings-expressive-2026-12-31/fill/web-theme.png' })
})
