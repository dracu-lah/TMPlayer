// AN-2: the small motion on a button, a switch and a dialog at Full, Subtle, Off and under the system's reduced motion
// (which wins over Full). WRITE_SHOTS=1 also writes the filmstrip design/motion-2026-12-23/web.png.
import { mkdirSync } from 'node:fs'
import { expect, test, type Locator, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor, openClips } from './helpers'

test.skip(({ browserName }) => browserName !== 'chromium', 'computed values and the filmstrip are read in Chromium')

async function setEffects(page: Page, effects: 'full' | 'subtle' | 'off') {
    await noSizeFloor(page)
    await page.evaluate(
        (effects) =>
            new Promise<void>((resolve, reject) => {
                const open = indexedDB.open('tmplayer-app')
                open.onerror = () => reject(open.error)
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    tx.objectStore('kv').put({ sizeMin: 0, sizeChosen: true, effects }, 'settings')
                    tx.oncomplete = () => (open.result.close(), resolve())
                }
            }),
        effects,
    )
}

const style = (on: Locator, pseudo: string | null = null) =>
    on.evaluate((el, pseudo) => {
        const s = getComputedStyle(el, pseudo)
        return { scale: s.scale, transform: s.transform, duration: s.transitionDuration, translate: s.translate }
    }, pseudo)

async function measure(page: Page) {
    await page.goto('/settings/playback')
    const toggle = page.locator('[role=switch] > .switch').first()
    await expect(toggle).toBeVisible({ timeout: 20_000 })
    const thumb = await style(toggle, '::after')
    await page.goto('/settings')
    await page.getByRole('button', { name: /^Sign out/ }).click()
    const dialog = page.locator('dialog.confirm[open]')
    await expect(dialog).toBeVisible()
    const opened = await style(dialog)
    const button = dialog.locator('button.primary')
    await page.waitForTimeout(400)
    await button.hover()
    await page.mouse.down()
    await page.waitForTimeout(400)
    const pressed = await style(button)
    await page.mouse.move(2, 2)
    await page.mouse.up()
    return { thumb, pressed, dialog: opened }
}

const CASES = [
    { name: 'Full', effects: 'full', reduce: false, sink: '0.98', thumb: '0.16s', dialog: '0.22s' },
    { name: 'Subtle', effects: 'subtle', reduce: false, sink: '1', thumb: '0.1s', dialog: '0.16s' },
    { name: 'Off', effects: 'off', reduce: false, sink: '1', thumb: '0s', dialog: '0s' },
    { name: 'reduced motion over Full', effects: 'full', reduce: true, sink: '1', thumb: '0s', dialog: '0s' },
] as const

for (const c of CASES) {
    test(`${c.name}: a button, a switch and a dialog`, async ({ page, context }) => {
        await page.emulateMedia({ reducedMotion: c.reduce ? 'reduce' : 'no-preference' })
        await fakeCase(context)
        await setEffects(page, c.effects)
        const got = await measure(page)
        expect(got.pressed.scale).toBe(c.sink)
        expect(got.thumb.duration.split(', ')[0]).toBe(c.thumb)
        expect(got.dialog.duration.split(', ')[0]).toBe(c.dialog)
    })
}

test('the filmstrip', async ({ page, context }) => {
    test.skip(!process.env.WRITE_SHOTS, 'a picture, on demand')
    await page.setViewportSize({ width: 1000, height: 720 })
    await fakeCase(context)
    await setEffects(page, 'full')
    const frames: { label: string; png: string }[] = []
    const at = [0, 50, 100, 150, 200]
    /** Holds every running animation and takes a picture at each time. */
    const film = async (label: string, start: () => Promise<unknown>, of?: Locator) => {
        await page.evaluate(() => {
            const w = window as unknown as { hold?: number }
            const hold = () => (document.getAnimations().forEach((a) => a.playState === 'running' && a.pause()), (w.hold = requestAnimationFrame(hold)))
            hold()
        })
        await start()
        await page.waitForTimeout(100)
        for (const ms of at) {
            await page.evaluate((ms) => document.getAnimations().forEach((a) => (a.currentTime = ms)), ms)
            frames.push({ label: `${label} ${ms} ms`, png: (await (of ?? page).screenshot()).toString('base64') })
        }
        await page.evaluate(() => {
            cancelAnimationFrame((window as unknown as { hold: number }).hold)
            document.getAnimations().forEach((a) => a.play())
        })
        await page.waitForTimeout(400)
    }
    await page.goto('/settings/playback')
    const toggle = page.locator('[role=switch]').first()
    await expect(toggle).toBeVisible({ timeout: 20_000 })
    await film('switch', () => toggle.click(), toggle)
    await page.goto('/settings')
    const out = page.getByRole('button', { name: /^Sign out/ })
    await out.scrollIntoViewIfNeeded()
    await film('dialog', () => out.click())
    const cells = frames.map((f) => `<figure><img src="data:image/png;base64,${f.png}"><figcaption>${f.label}</figcaption></figure>`).join('')
    await page.setViewportSize({ width: 1300, height: 900 })
    await page.setContent(`<style>body{margin:0;padding:12px;background:#111;color:#eee;font:14px sans-serif;display:grid;grid-template-columns:repeat(${at.length},1fr);gap:8px;align-content:start}figure{margin:0}img{width:100%;display:block}</style>${cells}`)
    mkdirSync('../design/motion-2026-12-23', { recursive: true })
    await page.screenshot({ path: '../design/motion-2026-12-23/web.png', fullPage: true })
})

/** Presses the open dialog's Cancel and reads the dialog open and 10 and 60 ms into its fade. */
const closing = (dialog: Locator) =>
    dialog.evaluate(async (el) => {
        const read = () => {
            // The box before the scale a closing Part takes on.
            const box = { x: (el as HTMLElement).offsetLeft, y: (el as HTMLElement).offsetTop, width: (el as HTMLElement).offsetWidth, height: (el as HTMLElement).offsetHeight }
            const s = getComputedStyle(el)
            return { shown: s.display, direction: s.flexDirection, gap: s.rowGap, position: s.position, text: el.textContent, width: Math.round(box.width), height: Math.round(box.height), x: box.x, y: box.y }
        }
        await Promise.all(el.getAnimations().map((a) => a.finished))
        const open = read()
        const buttons = [...el.querySelectorAll<HTMLButtonElement>('.confirm-buttons button')]
        buttons.find((b) => b.textContent === 'Cancel')!.click()
        const faded = []
        for (const ms of [10, 50]) {
            await new Promise((r) => setTimeout(r, ms))
            faded.push(read())
        }
        return { open, faded }
    })

function holds({ open, faded }: Awaited<ReturnType<typeof closing>>) {
    expect(open.direction).toBe('column')
    for (const now of faded) {
        const { y, ...rest } = now
        const { y: was, ...before } = open
        expect(rest).toEqual(before)
        // It leaves from where it stands.
        expect(Math.abs(y - was)).toBeLessThanOrEqual(9)
    }
}

test('a closing question and card menu keep their shape, words and place', async ({ page, context }) => {
    await page.setViewportSize({ width: 1000, height: 500 })
    await fakeCase(context)
    await setEffects(page, 'full')
    await page.goto('/settings')
    const out = page.getByRole('button', { name: /^Sign out/ })
    await out.click()
    holds(await closing(page.locator('dialog.confirm[open]')))
    await openClips(page)
    const card = page.locator('.card').first()
    await expect(card).toBeVisible({ timeout: 20_000 })
    await page.evaluate(() => window.scrollBy(0, 120))
    await card.click({ button: 'right' })
    const menu = page.locator('dialog.card-menu[open]')
    await expect(menu.locator('.menu-row').first()).toBeVisible()
    // Copy link's rows arrive once Telegram has answered.
    await page.waitForTimeout(500)
    holds(await closing(menu))
    await expect(page.locator('dialog.card-menu .menu-row')).toHaveCount(0)
})

/** Presses one row of the open mark menu and reads its words open and on each frame of its fade. */
const chosen = (dialog: Locator, row: string) =>
    dialog.evaluate(async (el, row) => {
        await Promise.all(el.getAnimations().map((a) => a.finished))
        const open = el.textContent
        const faded: (string | null)[] = []
        const seen = new MutationObserver(() => {
            if (getComputedStyle(el).display !== 'none') faded.push(el.textContent)
        })
        seen.observe(el, { subtree: true, childList: true, characterData: true })
        ;[...el.querySelectorAll<HTMLButtonElement>('.menu-row')].find((b) => b.textContent!.includes(row))!.click()
        await new Promise((r) => setTimeout(r, 300))
        seen.disconnect()
        return { open, faded: [...faded, open] }
    }, row)

test('a mark menu keeps what it showed while it fades after a choice', async ({ page, context }) => {
    await fakeCase(context)
    await setEffects(page, 'full')
    await page.goto('/chat/-1002')
    await page.locator('.card', { hasText: 'Harbour Notes' }).first().click()
    await expect(page.locator('.episode')).toHaveCount(3)
    // The fade is held long enough for the watched list to answer inside it, on any machine.
    await page.addStyleTag({ content: 'dialog.card-menu { transition-duration: 1s !important; }' })
    const dialog = page.locator('dialog.card-menu[open]')
    // The held episode's menu.
    await page.locator('.episode').nth(1).click({ button: 'right' })
    const held = await chosen(dialog, 'and earlier')
    expect(held.faded).toEqual(held.faded.map(() => held.open))
    await expect(page.locator('.episode-watched')).toHaveCount(2)
    // The show's own.
    await page.locator('.show-actions .detail-round', { hasText: 'Mark episodes' }).click()
    const whole = await chosen(dialog, 'Mark season 1 as watched')
    expect(whole.faded).toEqual(whole.faded.map(() => whole.open))
    await expect(page.locator('.episode-watched')).toHaveCount(3)
})
