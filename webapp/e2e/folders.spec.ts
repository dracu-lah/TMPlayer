// Home's Folders row, a folder's own page and the Chats page narrowed to a folder. The fake account's folders are behind the `folders` flag
// (e2e/fake/mtcute.ts). WRITE_SHOTS=1 also writes design/web-folders-2026-12-24/.
import { mkdirSync } from 'node:fs'
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

const row = (page: Page) => page.locator('.home-row', { has: page.getByRole('heading', { name: 'Folders' }) })
const names = (page: Page) => page.locator('.chat-name')

test('Home shows the folders as square tiles, and a tap opens the chats one holds', async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/')
    const tiles = row(page).locator('.folder-tile')
    await expect(tiles.locator('.folder-name')).toHaveText(['Shelf', 'Every channel there is in this account', 'Empty'])
    // The name's clapper emoji becomes the white glyph on the folder's colour.
    await expect(tiles.first().locator('.folder-art svg')).toBeVisible()
    await expect(tiles.first().locator('.folder-art')).toHaveAttribute('data-hue', /.+/)
    const art = (await tiles.first().locator('.folder-art').boundingBox())!
    expect(Math.abs(art.width - art.height)).toBeLessThan(1)
    await tiles.first().click()
    await expect(page).toHaveURL(/\/folder\/2$/)
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Shelf')
    // The heading names the page once: no pill beside Back says it again.
    await expect(page.locator('.title-pill')).toBeHidden()
    // Named chats, one of them in the archive.
    await page.locator('.folder-head-words a').click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Shelf')
    await expect(names(page)).toHaveText(['Test Clips', 'Archived Reels'])
    await page.getByRole('link', { name: 'Chats', exact: true }).and(page.locator('.folder-back')).click()
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Chats')
    await expect(names(page).first()).toBeVisible()
    // A folder by kind holds channels only, and an empty one says so.
    await page.goto('/chats?folder=3')
    await expect(names(page).filter({ hasText: 'Archived Reels' })).toBeVisible()
    await expect(names(page).filter({ hasText: /^Group|Old Group/ })).toHaveCount(0)
    await page.goto('/chats?folder=4')
    await expect(page.getByText('No chats', { exact: false })).toBeVisible()
    // One Telegram no longer has: the whole list.
    await page.goto('/chats?folder=99')
    await expect(page).toHaveURL(/\/chats$/)
})

test("a folder's page shows its videos, plays the newest and takes another icon", async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/folder/3')
    await expect(page.locator('.card').first()).toBeVisible({ timeout: 20_000 })
    await expect(page.getByRole('button', { name: 'Play newest' })).toBeVisible()
    await page.getByRole('button', { name: 'Change icon' }).click()
    const dialog = page.getByRole('dialog', { name: 'Change icon' })
    await dialog.getByRole('button', { name: 'Star' }).click()
    await dialog.getByRole('button', { name: 'Slate' }).click()
    await dialog.getByRole('button', { name: 'Done' }).click()
    await expect(page.locator('.folder-head-art')).toHaveAttribute('data-hue', 'slate')
    await page.reload()
    await expect(page.locator('.folder-head-art')).toHaveAttribute('data-hue', 'slate')
    // An empty folder says so.
    await page.goto('/folder/4')
    await expect(page.getByText('No chats', { exact: false })).toBeVisible()
    await page.goto('/folder/99')
    await expect(page).toHaveURL(/\/chats$/)
})

test('a folder stays for the visit, and more than two minutes away goes back to All chats', async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.clock.install()
    await page.goto('/chats?folder=3')
    await expect(names(page).filter({ hasText: 'Archived Reels' })).toBeVisible()
    const away = async (ms: number) => {
        await visibility(page, 'hidden')
        await page.clock.fastForward(ms)
        await visibility(page, 'visible')
    }
    await away(60_000)
    await expect(page).toHaveURL(/\/chats\?folder=3$/)
    await away(121_000)
    await expect(page).toHaveURL(/\/chats$/)
    // From inside a chat, Back to the folder left before the absence shows All chats too.
    await page.goto('/chats?folder=3')
    await names(page).filter({ hasText: 'Archived Reels' }).click()
    await expect(page).toHaveURL(/\/chat\//)
    await away(121_000)
    await page.goBack()
    await expect(page).toHaveURL(/\/chats$/)
})

const visibility = (page: Page, state: string) =>
    page.evaluate((value) => {
        Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => value })
        document.dispatchEvent(new Event('visibilitychange'))
    }, state)

for (const flag of ['', 'foldersbad']) {
    test(`no folders, no row (${flag || 'none'})`, async ({ page, context }) => {
        await fakeCase(context, ...(flag ? [flag] : []))
        await noSizeFloor(page)
        await page.goto('/')
        await expect(page.locator('.home-row .card').first()).toBeVisible({ timeout: 20_000 })
        await expect(row(page)).toHaveCount(0)
    })
}

test('pictures', async ({ browser, browserName }) => {
    test.skip(!process.env.WRITE_SHOTS || browserName !== 'chromium', 'pictures, on demand')
    test.setTimeout(120_000)
    mkdirSync('../design/web-folders-2026-12-24', { recursive: true })
    for (const [name, width, height, path] of [['phone', 390, 844, '/'], ['desktop', 1280, 800, '/'], ['tv', 1920, 1080, '/?tv=1']] as const) {
        // A narrow window alone keeps the desktop layout: the phone takes a touch screen.
        const phone = name === 'phone'
        const context = await browser.newContext({ viewport: { width, height }, screen: { width, height }, hasTouch: phone, isMobile: phone })
        const page = await context.newPage()
        await fakeCase(context, 'folders')
        await noSizeFloor(page)
        const shot = (file: string) => page.screenshot({ path: `../design/web-folders-2026-12-24/${file}.png` })
        await page.goto(path)
        const first = row(page).locator('.folder-tile').first()
        await expect(first).toBeVisible({ timeout: 20_000 })
        if (name === 'tv') {
            await page.keyboard.press('ArrowDown')
            await first.focus()
        } else await first.scrollIntoViewIfNeeded()
        await shot(`${name}-home`)
        const home = page.url()
        await page.goto(name === 'tv' ? '/chats?folder=2&tv=1' : '/chats?folder=2')
        await expect(page.locator('.chat-name').first()).toBeVisible({ timeout: 20_000 })
        await shot(`${name}-chats`)
        await page.goto(home)
        await first.click()
        await expect(page.locator('.folder-head')).toBeVisible({ timeout: 20_000 })
        await page.waitForTimeout(1500)
        await shot(`${name}-folder`)
        await page.evaluate(() => (document.documentElement.dir = 'rtl'))
        await shot(`${name}-folder-rtl`)
        await page.evaluate(() => (document.documentElement.dir = 'ltr'))
        await page.getByRole('button', { name: 'Change icon' }).click()
        await page.waitForTimeout(400)
        // What the remote shows: the filled, grown cell.
        if (name === 'tv') for (const key of ['ArrowDown', 'ArrowRight']) await page.keyboard.press(key)
        await page.waitForTimeout(400)
        await shot(`${name}-icons`)
        await page.goto(name === 'tv' ? '/settings?tv=1#home_order' : '/settings/home')
        await page.getByRole('button', { name: 'Add a folder' }).click()
        await page.waitForTimeout(800)
        await shot(`${name}-add-folder`)
        await context.close()
    }
})

test('on a TV the remote walks down to a folder, opens it and comes back to it', async ({ page, context }) => {
    await page.setViewportSize({ width: 1280, height: 720 })
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/?tv=1')
    await expect(row(page).locator('.folder-tile').first()).toBeVisible({ timeout: 20_000 })
    await expect(page.locator('.home-row .card').first()).toBeVisible()
    const on = () => page.evaluate(() => document.activeElement?.getAttribute('href') ?? '')
    await expect(async () => {
        await page.keyboard.press('ArrowDown')
        expect(await on()).toContain('/folder/')
    }).toPass({ timeout: 20_000 })
    await page.keyboard.press('ArrowRight')
    const href = await on()
    await page.keyboard.press('Enter')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Every channel there is in this account', { timeout: 20_000 })
    await page.keyboard.press('Escape')
    await expect.poll(on).toBe(href)
    await page.keyboard.press('Enter')
    await page.getByRole('button', { name: 'Change icon' }).click()
    const cell = page.getByRole('dialog', { name: 'Change icon' }).getByRole('button', { name: 'Star' })
    expect((await cell.boundingBox())!.height).toBeGreaterThanOrEqual(54)
})

test('Chats goes folder by folder, the page reads by chat, and a folder can stand on Home or be hidden', async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/chats')
    const picker = page.locator('.folder-picker')
    await expect(picker.locator('.folder-chip-name')).toHaveText(['All chats', 'Shelf', 'Every channel there is in this account', 'Empty'], { timeout: 20_000 })
    // The side list says how many chats each holds; an empty folder says nothing.
    await expect(picker.getByRole('link', { name: /^Shelf/ }).locator('.folder-count')).toHaveText('2', { timeout: 20_000 })
    await expect(picker.getByRole('link', { name: /^Empty/ }).locator('.folder-count')).toHaveCount(0)
    await picker.getByRole('link', { name: /^Shelf/ }).click()
    await expect(names(page)).toHaveText(['Test Clips', 'Archived Reels'])
    await page.locator('.folder-videos').click()
    await expect(page).toHaveURL(/\/folder\/2$/)
    await page.getByRole('button', { name: 'Newest', exact: true }).click()
    await expect(page.getByRole('button', { name: 'By chat', exact: true })).toBeVisible()
    await expect(page.locator('.home-row h2')).toHaveText(['Test Clips', 'Archived Reels'])
    await expect(page.locator('.home-row .card').first()).toBeVisible({ timeout: 20_000 })
    await page.getByRole('button', { name: 'Add to Home' }).click()
    await page.getByRole('link', { name: 'Home', exact: true }).click()
    const added = page.locator('[data-row="folder-2"]')
    await expect(added.locator('.card').first()).toBeVisible({ timeout: 20_000 })
    await row(page).locator('.folder-tile').first().click({ button: 'right' })
    await page.locator('.folder-menu').getByRole('button', { name: 'Hide folder' }).click()
    await expect(added).toHaveCount(0)
    await expect(row(page).locator('.folder-tile')).toHaveCount(2)
    await page.getByRole('button', { name: 'Undo' }).click()
    await expect(row(page).locator('.folder-tile')).toHaveCount(3)
})

test('Edit Home adds a folder, and its row is renamed, switched off and shown again as any row', async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/settings/home')
    await page.getByRole('button', { name: 'Add a folder' }).click()
    const sheet = page.getByRole('dialog', { name: 'Add a folder' })
    const entry = sheet.locator('[data-key="folder-2"]')
    await expect(entry).toContainText('Shelf')
    await expect(entry).toContainText('Off')
    await entry.locator('.order-toggle').click()
    await expect(entry).not.toContainText('Off')
    await sheet.getByRole('button', { name: 'Done' }).click()
    await expect(page.locator('#set-home_order [data-key="folder-2"], [data-key="folder-2"]').first()).toBeVisible()
    await page.getByRole('link', { name: 'Home', exact: true }).click()
    const added = page.locator('[data-row="folder-2"]')
    await expect(added.locator('.card').first()).toBeVisible({ timeout: 20_000 })
    await added.locator('.row-head').click({ button: 'right' })
    const menu = page.locator('.home-row-menu')
    await menu.getByRole('button', { name: 'Rename row' }).click()
    const rename = page.getByRole('dialog', { name: 'Rename row' })
    await expect(rename).toContainText('Folder in Telegram: Shelf')
    await rename.getByRole('textbox').fill('Evenings')
    await rename.getByRole('textbox').press('Enter')
    await expect(added.getByRole('heading')).toHaveText('Evenings')
    await added.locator('.row-head').click({ button: 'right' })
    await menu.getByRole('button', { name: 'Rename row' }).click()
    await rename.getByRole('button', { name: 'Default' }).click()
    await expect(added.getByRole('heading')).toHaveText('Shelf')
    await added.locator('.row-head').click({ button: 'right' })
    await menu.getByRole('button', { name: 'Remove from Home' }).click()
    await expect(added).toHaveCount(0)
    await page.getByRole('button', { name: 'Undo' }).click()
    await expect(added).toHaveCount(1)
    // The Folders row's own menu opens the same sheet.
    await row(page).locator('.row-head').click({ button: 'right' })
    await menu.getByRole('button', { name: 'Add a folder' }).click()
    await expect(sheet.locator('[data-key="folder-2"]')).toBeVisible()
})

test('the sheet of folders opens on the top layer, not inside the card that asks for it', async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/settings/home')
    await page.getByRole('button', { name: 'Add a folder' }).click()
    await expect(page.getByRole('dialog', { name: 'Add a folder' })).toHaveCSS('position', 'fixed')
})

test('a folder page reopened after sign out shows nothing of the account', async ({ page, context }) => {
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    await page.goto('/folder/2')
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Shelf', { timeout: 20_000 })
    await page.goto('/settings')
    await page.getByRole('button', { name: 'Sign out of Telegram' }).click()
    await page.getByRole('button', { name: 'Sign out', exact: true }).click()
    await expect(page).toHaveURL(/\/signin/)
    await page.goBack()
    await expect(page.locator('.folder-head')).toHaveCount(0)
    await expect(page.getByText('Shelf')).toHaveCount(0)
})

test('a whole folder is added, keeps its new chats and a rename, and stops once as another folder', async ({ page, context }) => {
    // Many page loads, each a sign in.
    test.setTimeout(90_000)
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    // Picked, with a chat the folder does not hold.
    await page.goto('/added-chats')
    await page.getByRole('switch', { name: /All chats/ }).click()
    await page.getByRole('checkbox', { name: 'Test Shows' }).check()
    await page.getByRole('button', { name: 'Done' }).click()
    await page.goto('/folder/2')
    await expect(page.getByText('Shelf has 2 chats, none added yet')).toBeVisible({ timeout: 20_000 })
    await page.getByRole('button', { name: 'Add folder' }).click()
    const whole = page.getByRole('switch', { name: /Whole folder/ })
    await expect(whole).toHaveAttribute('aria-checked', 'true', { timeout: 20_000 })
    await expect(page.locator('.card').first()).toBeVisible({ timeout: 20_000 })

    // Renamed while closed, and one chat more: still followed, the newcomer ticked without a pick.
    await fakeCase(context, 'folders', 'folderrenamed', 'folderjoined')
    await page.goto('/folder/2')
    await expect(whole).toHaveAttribute('aria-checked', 'true', { timeout: 20_000 })
    await expect(whole).toContainText('3 chats')
    await page.goto('/added-chats')
    await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeChecked({ timeout: 20_000 })
    // The archive's rows are at the foot of a long list, drawn only when scrolled to: its own filter shows them.
    const archived = () => page.getByRole('button', { name: 'Archived', exact: true }).click()
    await archived()
    await expect(page.getByRole('checkbox', { name: 'Archived Reels' })).toBeChecked()
    // Unticked: left out of the folder, and stays out.
    await page.getByRole('checkbox', { name: 'Archived Reels' }).uncheck()
    await page.getByRole('button', { name: 'Done' }).click()
    await page.goto('/added-chats')
    await expect(page.getByRole('checkbox', { name: 'Test Clips' })).toBeChecked({ timeout: 20_000 })
    await archived()
    await expect(page.getByRole('checkbox', { name: 'Archived Reels' })).not.toBeChecked()

    // The id is another folder now: said once, and nothing of it stays.
    await fakeCase(context, 'folders', 'folderswapped')
    await page.goto('/folder/2')
    await expect(page.getByText('Reels is another folder now')).toBeVisible({ timeout: 20_000 })
    // A folder of one chat says it in the singular.
    await expect(page.getByText('1 chat, not added yet')).toBeVisible()
    await page.reload()
    await expect(page.getByText('1 chat, not added yet')).toBeVisible({ timeout: 20_000 })
    await expect(page.getByText('is another folder now')).toHaveCount(0)
})

test('Select all leaves a followed chat to its folder, Clear unticks it, and it stays out after a reload', async ({ page, context }) => {
    // Many page loads, each a sign in.
    test.setTimeout(90_000)
    await fakeCase(context, 'folders')
    await noSizeFloor(page)
    // Picked with nothing of the folder, then the folder added whole.
    await page.goto('/added-chats')
    await page.getByRole('switch', { name: /All chats/ }).click()
    await page.getByRole('checkbox', { name: 'Test Shows' }).check()
    await page.getByRole('button', { name: 'Done' }).click()
    await page.goto('/folder/2')
    await page.getByRole('button', { name: 'Add folder' }).click()
    const whole = page.getByRole('switch', { name: /Whole folder/ })
    await expect(whole).toHaveAttribute('aria-checked', 'true', { timeout: 20_000 })
    const followed = page.getByRole('checkbox', { name: 'Test Clips' })
    const done = () => page.getByRole('button', { name: /^(Done|Save with no chats)$/ }).click()
    const all = page.getByRole('button', { name: 'Select all' })
    const confirm = page.getByRole('dialog').getByRole('button', { name: 'Select all' })

    // Select all, then the folder off: the followed chat was never a pick.
    await page.goto('/added-chats')
    await expect(followed).toBeChecked({ timeout: 20_000 })
    await all.click()
    if (await confirm.isVisible()) await confirm.click()
    await done()
    // Select all took the whole list, the rows far below the drawn ones too.
    await page.goto('/added-chats')
    await page.getByRole('button', { name: 'Archived', exact: true }).click()
    await expect(page.getByRole('checkbox', { name: 'Old Group' })).toBeChecked({ timeout: 20_000 })
    await page.goto('/folder/2')
    await whole.click()
    await expect(whole).toHaveAttribute('aria-checked', 'false', { timeout: 20_000 })
    await page.goto('/added-chats')
    await expect(page.getByRole('checkbox', { name: 'Test Shows' })).toBeChecked({ timeout: 20_000 })
    await expect(followed).not.toBeChecked()

    // Followed again, then Clear: everything unticked, at once and after a reload. With none of the folder's
    // chats added its page offers Add folder, as the apps do (their FolderAdd), not the switch.
    await page.goto('/folder/2')
    await page.getByRole('button', { name: 'Add folder' }).click()
    await expect(whole).toHaveAttribute('aria-checked', 'true', { timeout: 20_000 })
    await page.goto('/added-chats')
    await expect(followed).toBeChecked({ timeout: 20_000 })
    if (await all.isVisible()) {
        await all.click()
        if (await confirm.isVisible()) await confirm.click()
    }
    await page.getByRole('button', { name: 'Clear', exact: true }).click()
    await expect(followed).not.toBeChecked()
    await done()
    await page.reload()
    await page.goto('/added-chats')
    await expect(page.getByRole('checkbox', { name: 'Test Shows' })).not.toBeChecked({ timeout: 20_000 })
    await expect(followed).not.toBeChecked()
})
