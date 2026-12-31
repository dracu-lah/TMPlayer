// WP-60: Reduce animations (one switch; the system's animations off wins), High contrast
// (Automatic follows the system, On and Off are the viewer's word), forced colours, the field edge token, and the Subtitles and audio page with the player's look.
import { expect, test, type Page } from '@playwright/test'

const root = (page: Page, name: string) => page.evaluate((n) => getComputedStyle(document.documentElement).getPropertyValue(n).trim(), name)
const navTransition = (page: Page) => page.locator('.nav-cell').first().evaluate((el) => getComputedStyle(el).transitionDuration)

async function choose(page: Page, group: RegExp | string, word: string) {
    await page.getByRole('radiogroup', { name: group }).locator('label', { hasText: new RegExp(`^${word}$`) }).click()
}

// The row is one switch over three stored words: a word saved by an older version shows, and a press writes a new one.
async function save(page: Page, effects: string | undefined, theme?: string) {
    await page.evaluate(
        ([effects, theme]) =>
            new Promise<void>((resolve, reject) => {
                const open = indexedDB.open('tmplayer-app')
                open.onerror = () => reject(open.error)
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    tx.objectStore('kv').put({ ...(effects ? { effects } : {}), ...(theme ? { theme, sizeChosen: true } : {}) }, 'settings')
                    tx.oncomplete = () => (open.result.close(), resolve())
                }
            }),
        [effects, theme],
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

// The page that is open stays marked among the list's tiles, and on a television its rail item also differs from the
// one under the remote.
for (const theme of ['light', 'dark', 'black']) {
    test.describe(`the open page in ${theme}`, () => {
        test.use({ viewport: { width: 1280, height: 800 } })
        const paint = (page: Page, selector: string) => page.locator(selector).first().evaluate((el) => getComputedStyle(el).backgroundColor)

        for (const layout of ['desktop', 'tv']) {
            test(`is marked on ${layout}`, async ({ page }) => {
                await page.addInitScript((layout) => localStorage.setItem('tmplayer-layout', layout), layout)
                await page.goto('/settings')
                await save(page, undefined, theme)
                await expect(page.locator('html')).toHaveAttribute('data-theme', theme)
                const item = layout === 'tv' ? '.tv-rail-item' : '.set-list .set-card > a.set-row'
                if (layout === 'desktop') await page.locator('.set-list a.set-row[href="/settings/playback"]').click()
                else await page.locator('.tv-rail-item[data-rail=playback]').click()
                await page.mouse.move(1270, 790)
                await expect(page.locator(`${item}[aria-current=page]`)).toContainText('Playback')
                const marked = await paint(page, `${item}[aria-current=page]`)
                expect(marked).not.toBe(await paint(page, `${item}:not([aria-current])`))
                await expect(page.locator(`${item}[aria-current=page]`).locator(layout === 'tv' ? 'xpath=.' : '.set-title')).toHaveCSS('font-weight', '600')
                if (layout === 'tv') {
                    // The remote rests on the next page's item for a moment too short to open it.
                    await page.keyboard.press('ArrowDown')
                    const focused = await page.evaluate(() => getComputedStyle(document.activeElement!).backgroundColor)
                    expect(focused).not.toBe(marked)
                }
            })
        }
    })
}

test('the # anchors of Appearance land on their rows', async ({ page }) => {
    await page.setViewportSize({ width: 1280, height: 800 })
    await page.addInitScript(() => localStorage.setItem('tmplayer-layout', 'desktop'))
    for (const id of ['theme', 'layout', 'fast_mode', 'high_contrast']) {
        await page.goto('/__e2e/sizes')
        await page.goto(`/settings/appearance#${id}`)
        await expect(page.locator(`#row-${id}`)).toHaveClass(/set-found/)
    }
})

// A row of choices takes two rows or one answer a line before it cuts a word (plan settings-expressive 4b).
test.describe('choices on a 320 px phone', () => {
    test.use({ viewport: { width: 320, height: 700 }, hasTouch: true, isMobile: true, locale: 'de-DE' })
    test('no sideways scroll and no word past its cell', async ({ page }) => {
        await page.goto('/settings/appearance')
        await expect(page.locator('input[name=theme]').first()).toBeAttached()
        await expect.poll(() => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)).toBe(0)
        await expect
            .poll(() =>
                page.evaluate(() =>
                    [...document.querySelectorAll('.segmented label')]
                        .filter((cell) => {
                            const a = cell.getBoundingClientRect()
                            const b = cell.querySelector('span')!.getBoundingClientRect()
                            return b.left < a.left + 4 || b.right > a.right - 4
                        })
                        .map((cell) => cell.textContent),
                ),
            )
            .toEqual([])
    })
})

// On a television the chosen answer at rest is a dim tone, not a second white pill beside the focused one.
for (const theme of ['light', 'dark', 'black']) {
    test(`a television's chosen answer at rest is apart from the others and from focus in ${theme}`, async ({ page }) => {
        await page.addInitScript(() => localStorage.setItem('tmplayer-layout', 'tv'))
        await page.goto('/settings/appearance')
        await save(page, undefined, theme)
        await expect(page.locator('html')).toHaveAttribute('data-theme', theme)
        // A television's Settings opens on Account: the rail, not the address, names the page.
        await page.locator('.tv-rail-item[data-rail=appearance]').click()
        const row = page.getByRole('radiogroup').filter({ has: page.locator('input[name="theme"]') })
        await expect(row).toBeVisible()
        // The first key shows the focus; the focused answer is not the chosen one.
        await page.keyboard.press('Shift')
        await page.keyboard.press('ArrowRight')
        await row.locator('input:not(:checked)').first().focus()
        await page.mouse.move(0, 0)
        const ratios = () => row.evaluate((group) => {
            const context = document.createElement('canvas').getContext('2d', { willReadFrequently: true })!
            const light = (color: string) => {
                context.clearRect(0, 0, 1, 1)
                context.fillStyle = color
                context.fillRect(0, 0, 1, 1)
                const [r, g, b] = [...context.getImageData(0, 0, 1, 1).data].map((v) => (v / 255 <= 0.04045 ? v / 255 / 12.92 : ((v / 255 + 0.055) / 1.055) ** 2.4))
                return 0.2126 * r + 0.7152 * g + 0.0722 * b
            }
            const ratio = (a: string, b: string) => {
                const [low, high] = [light(a), light(b)].sort((x, y) => x - y)
                return (high + 0.05) / (low + 0.05)
            }
            const style = (selector: string) => getComputedStyle(group.querySelector(selector)!)
            const chosen = style('label.on')
            const rest = style('label:not(.on):not(:focus-within)')
            const focus = style('label:focus-within')
            return {
                others: ratio(chosen.backgroundColor, rest.backgroundColor),
                focus: ratio(chosen.backgroundColor, focus.backgroundColor),
                words: ratio(chosen.backgroundColor, chosen.color),
            }
        })
        // Read after the colours' fade.
        await expect.poll(async () => {
            const { others, focus, words } = await ratios()
            return others >= 3 && focus >= 3 && words >= 4.5 ? 'apart' : JSON.stringify({ others, focus, words })
        }).toBe('apart')
    })
}
