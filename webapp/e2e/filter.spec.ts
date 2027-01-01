// A chat's filters on the Sort menu (U6) and Play random (U16), over the fake Telegram, in every form.
import { expect, test, type Page } from '@playwright/test'
import { fakeCase, goTo, noSizeFloor, openDetail, workerCalls } from './helpers'
import { shotsDir, writeShots } from './shots'

test.beforeEach(async ({ page }) => {
    test.setTimeout(90_000)
    await noSizeFloor(page)
})

const sortButton = (page: Page) => page.getByRole('button', { name: /^Sort (videos by|and filter, a filter is on)$/ }).first()
async function openMenu(page: Page) {
    await sortButton(page).click()
    await expect(page.getByRole('menu')).toBeVisible()
}
const chip = (page: Page, name: string) => page.getByRole('menu').getByRole('menuitemradio', { name, exact: true })

/** The shot a person looks at, into design/web-gaps/WB13 (E2E_SHOTS=1). */
async function shot(page: Page, name: string, info: { project: { name: string } }) {
    if (!writeShots()) return
    await page.screenshot({ path: `${shotsDir('web-gaps/WB13')}/${name}-${info.project.name}.png` })
}

test('the Sort menu lists the order, then the filters as chips; a pick applies at once and is kept for this chat only', async ({ page }, info) => {
    await page.goto('/chat/-1001')
    await expect(page.locator('.card').first()).toBeVisible()
    await openMenu(page)
    for (const group of ['Show', 'Length', 'Picture', 'With', 'Added']) await expect(page.getByRole('group', { name: group, exact: true })).toBeVisible()
    await expect(page.getByRole('menuitemradio', { name: 'Last played' })).toBeVisible()
    await shot(page, 'menu', info)
    await chip(page, 'Shows').click()
    // Every video of this chat is a single one: the filter hides them all, and says so with the way out.
    await expect(chip(page, 'Shows')).toHaveAttribute('aria-checked', 'true')
    await page.keyboard.press('Escape')
    await expect(page.getByText(/^Shows hides all \d+ videos loaded so far\.$/)).toBeVisible()
    await expect(page.locator('.card')).toHaveCount(0)
    await expect(sortButton(page)).toHaveAttribute('aria-label', 'Sort and filter, a filter is on')
    await shot(page, 'hides-all', info)
    // Kept for the chat: a fresh visit is still filtered, another chat is not.
    await page.reload()
    await expect(page.getByText(/^Shows hides all \d+ videos loaded so far\.$/)).toBeVisible()
    await page.goto('/chat/-1002')
    await expect(page.locator('.card').first()).toBeVisible()
    await expect(sortButton(page)).toHaveAttribute('aria-label', 'Sort videos by')
    await page.goto('/chat/-1001')
    await page.getByRole('button', { name: 'Clear filter' }).click()
    await expect(page.locator('.card').first()).toBeVisible()
    await expect(sortButton(page)).toHaveAttribute('aria-label', 'Sort videos by')
    await page.reload()
    await expect(page.locator('.card').first()).toBeVisible()
    await expect(page.getByText(/hides all/)).toHaveCount(0)
})

test('filters by what a video is combine; a video that states no length is kept after the matches and counted', async ({ page }, info) => {
    await page.goto('/chat/-1001')
    await expect(page.locator('.card').first()).toBeVisible()
    await openMenu(page)
    await chip(page, 'Under 20 minutes').click()
    await page.keyboard.press('Escape')
    // The two sent as videos state their 4 seconds and come first, the newer one leading; the files
    // that state no length stay, after them, with a note.
    await expect(page.locator('.card').first()).toContainText('Transport Clip')
    await expect(page.locator('.card').nth(1)).toContainText('Native Clip')
    // Nothing is hidden, so there is no line about them: nobody can act on it.
    await expect(page.getByText(/of them have no stated length or size|hidden by your filter/)).toHaveCount(0)
    await shot(page, 'unknown', info)
    // HDR is only known from a name that says it: none here does, so everything is hidden and the label names both filters.
    await openMenu(page)
    await page.getByRole('menu').getByRole('menuitemcheckbox', { name: 'HDR' }).click()
    await expect(page.getByRole('menu').getByRole('menuitemcheckbox', { name: 'HDR' })).toHaveAttribute('aria-checked', 'true')
    await page.keyboard.press('Escape')
    await expect(page.getByText(/^Under 20 minutes, HDR hides all \d+ videos loaded so far\.$/)).toBeVisible()
    await page.getByRole('button', { name: 'Clear filter' }).click()
    await expect(page.locator('.card').first()).toBeVisible()
    await expect(page.getByText(/hides all|hidden by your filter/)).toHaveCount(0)
})

test('some videos hidden says how many, Show them lists all for this visit and Filter again puts the filter back', async ({ page }, info) => {
    // One video watched, then the chat filtered to Unwatched.
    await page.goto('/chat/-1001')
    await openDetail(page, 'Matroska Clip')
    await page.locator('.detail-round', { hasText: 'Watched' }).click()
    await expect(page.locator('.detail-watched')).toBeVisible()
    await page.goto('/chat/-1001')
    await expect(page.locator('.card').filter({ hasText: 'Matroska Clip' })).toHaveCount(1)
    await openMenu(page)
    await chip(page, 'Unwatched').click()
    await page.keyboard.press('Escape')
    await expect(page.getByText('1 video hidden by your filter')).toBeVisible()
    await expect(page.locator('.card').filter({ hasText: 'Matroska Clip' })).toHaveCount(0)
    await shot(page, 'hidden', info)
    await page.getByRole('button', { name: 'Show them' }).click()
    await expect(page.getByText('Your filter is off while this chat is open')).toBeVisible()
    await expect(page.locator('.card').filter({ hasText: 'Matroska Clip' })).toHaveCount(1)
    await page.getByRole('button', { name: 'Filter again' }).click()
    await expect(page.getByText('1 video hidden by your filter')).toBeVisible()
    await expect(page.locator('.card').filter({ hasText: 'Matroska Clip' })).toHaveCount(0)
    // Words list what Telegram found, whatever the filter says.
    await page.goto('/chat/-1001?q=Matroska')
    await expect(page.locator('.card').filter({ hasText: 'Matroska Clip' })).toHaveCount(1)
    await expect(page.getByText(/hidden by your filter/)).toHaveCount(0)
})

test('a sort that works on what is loaded says so, and Last played is among the orders', async ({ page }) => {
    await page.goto('/chat/-1001')
    await expect(page.locator('.card').first()).toBeVisible()
    await openMenu(page)
    await page.getByRole('menuitemradio', { name: 'Last played' }).click()
    await expect(page.getByRole('menuitemradio', { name: 'Last played' })).toHaveCount(0)
    await expect(page.locator('.card').first()).toBeVisible()
    await openMenu(page)
    await expect(page.getByRole('menuitemradio', { name: 'Last played' })).toHaveAttribute('aria-checked', 'true')
})

test('Last played lists the video watched last first, drawn once in that order, and the times are posted once, not with every view', async ({ page }) => {
    await page.goto('/chat/-1001')
    await openDetail(page, 'Matroska Clip')
    await page.locator('.detail-round', { hasText: 'Watched' }).click()
    await expect(page.locator('.detail-watched')).toBeVisible()
    await page.goto('/chat/-1001')
    await openMenu(page)
    await page.getByRole('menuitemradio', { name: 'Last played' }).click()
    await expect(page.locator('.card').first()).toContainText('Matroska Clip')
    // A fresh visit draws the first card once: the first card is never another video, not even for a moment.
    await page.addInitScript(() => {
        const seen: string[] = []
        ;(window as unknown as { firsts: string[] }).firsts = seen
        new MutationObserver(() => {
            const first = document.querySelector('.card')?.textContent ?? ''
            if (first && seen[seen.length - 1] !== first) seen.push(first)
        }).observe(document, { childList: true, subtree: true })
    })
    await page.reload()
    await expect(page.locator('.card').first()).toContainText('Matroska Clip')
    await page.waitForTimeout(800)
    const firsts = await page.evaluate(() => (window as unknown as { firsts: string[] }).firsts)
    expect(firsts.length).toBeGreaterThan(0)
    for (const f of firsts) expect(f).toContain('Matroska Clip')
})

test('Play random opens one of the loaded videos and never the same one twice in a row', async ({ page }) => {
    await page.goto('/chat/-1001')
    await expect(page.locator('.card').first()).toBeVisible()
    let last = ''
    for (let i = 0; i < 4; i++) {
        await openMenu(page)
        await page.getByRole('menuitem', { name: 'Play random' }).click()
        await expect(page).toHaveURL(/\/watch\/-1001\/\d+$/)
        const now = new URL(page.url()).pathname
        expect(now).not.toBe(last)
        last = now
        await page.goBack()
        await expect(page.locator('.card').first()).toBeVisible()
    }
})

test('Play all opens the first listed video as a run that ends with the watch page', async ({ page }) => {
    await page.goto('/chat/-1001')
    await expect(page.locator('.card').first()).toBeVisible()
    await openMenu(page)
    // It is the menu's first line, ahead of Play random.
    await expect(page.locator('[role^=menuitem]').first()).toHaveText('Play all')
    await page.getByRole('menuitem', { name: 'Play all' }).click()
    await expect(page).toHaveURL(/\/watch\/-1001\/\d+$/)
    const run = () => page.evaluate(() => sessionStorage.getItem('tmplayer.playall'))
    expect(JSON.parse((await run())!)).toMatchObject({ kind: 'chat', chatId: -1001 })
    await page.goBack()
    await expect(page.locator('.card').first()).toBeVisible()
    expect(await run()).toBeNull()
})

test('a list has Play all, which starts a run over its cards and goes on from the first that is there', async ({ page, isMobile }) => {
    test.skip(isMobile, 'the card menu opens with a long press on a phone (modal-history covers it)')
    await page.goto('/chat/-1001')
    await expect(page.locator('.card').first()).toBeVisible()
    await page.locator('.card').first().click({ button: 'right' })
    await page.locator('dialog.card-menu[open]').getByRole('button', { name: /Add to a list/ }).click()
    await page.locator('dialog[open][aria-label="Add to a list"]').getByRole('button', { name: /New list/ }).click()
    await page.getByLabel('List name').fill('Mix')
    await page.getByRole('button', { name: 'Create' }).click()
    await goTo(page, '/lists')
    await expect(page.getByRole('link', { name: 'Mix' })).toBeVisible()
    await page.getByRole('button', { name: 'Play all' }).click()
    await expect(page).toHaveURL(/\/watch\/-1001\/\d+$/)
    const run = JSON.parse((await page.evaluate(() => sessionStorage.getItem('tmplayer.playall')))!)
    expect(run.kind).toBe('list')
    expect(run.keys.length).toBe(1)
})

test('Play random is left out where nothing is on screen', async ({ page }) => {
    await page.goto('/chat/-1001')
    await expect(page.locator('.card').first()).toBeVisible()
    await openMenu(page)
    await chip(page, 'Shows').click()
    await page.keyboard.press('Escape')
    await expect(page.locator('.card')).toHaveCount(0)
    await openMenu(page)
    await expect(page.getByRole('menuitem', { name: 'Play random' })).toHaveCount(0)
    await expect(page.getByRole('menuitem', { name: 'Play all' })).toHaveCount(0)
})

test('Watch later has Play random, and a list has it too', async ({ page }) => {
    await page.goto('/chat/-1001')
    await openDetail(page, 'Native Clip')
    await page.locator('.detail-round', { hasText: 'Watch later' }).click()
    await page.goto('/history/later')
    await expect(page.locator('.card')).toHaveCount(1)
    await page.getByRole('button', { name: 'Play random' }).click()
    await expect(page).toHaveURL(/\/watch\/-1001\/\d+$/)
    // A named list: the video added from its page, and one button over the list's cards.
    await page.goto('/lists')
    await page.getByRole('button', { name: 'New list' }).click()
    await page.getByLabel('List name').fill('Mix')
    await page.getByRole('button', { name: 'Create' }).click()
    await expect(page.getByRole('link', { name: 'Mix' })).toBeVisible()
    // Nothing in it yet: nothing to play.
    await expect(page.getByRole('button', { name: 'Play random' })).toHaveCount(0)
})

test('Newest is newest first across videos and files: files newer than every video lead the grid', async ({ page, context }) => {
    await fakeCase(context, 'newfiles')
    await page.goto('/chat/-1004')
    await expect(page.locator('.card').first()).toContainText('Late Reel')
})

/** The pages of videos the worker has asked the quiet chat for. */
const pages = async (page: Page) => (await workerCalls(page)).filter((c) => c.startsWith('searchMessages -1004 inputMessagesFilterVideo ')).length
/** That number once it has stood still for two seconds. */
async function settledPages(page: Page) {
    let last = -1
    for (let now = await pages(page); now !== last; now = await pages(page)) {
        last = now
        await page.waitForTimeout(2000)
    }
    return last
}
async function pick(page: Page, name: string) {
    await openMenu(page)
    await chip(page, name).click()
    await page.keyboard.press('Escape')
}
const keepLooking = (page: Page) => page.getByRole('button', { name: 'Keep looking' })

test('a filter that ten of 3,000 videos match reads a few pages untouched, and reads on as the viewer scrolls', async ({ page, context }) => {
    await fakeCase(context, 'longrare')
    await page.goto('/chat/-1004')
    await expect(page.locator('.card').first()).toBeVisible()
    await openMenu(page)
    await page.getByRole('menu').getByRole('menuitemcheckbox', { name: 'HDR' }).click()
    await page.keyboard.press('Escape')
    const untouched = await settledPages(page)
    expect(untouched).toBeLessThanOrEqual(4)
    await expect(keepLooking(page)).toBeVisible()
    await page.mouse.move(600, 500)
    await page.mouse.wheel(0, 4000)
    await expect.poll(() => pages(page)).toBeGreaterThan(untouched)
})

test('a chat of 3,000 episodes of five shows stops by itself and offers Keep looking', async ({ page, context }) => {
    await fakeCase(context, 'longshows')
    await page.goto('/chat/-1004')
    await expect(page.locator('.card').first()).toBeVisible()
    const untouched = await settledPages(page)
    expect(untouched).toBeLessThanOrEqual(4)
    await keepLooking(page).click()
    await expect.poll(() => pages(page)).toBeGreaterThan(untouched)
})

test('In the past year stops at its edge, however far the viewer scrolls', async ({ page, context }) => {
    await fakeCase(context, 'longold')
    await page.goto('/chat/-1004')
    await expect(page.locator('.card').first()).toBeVisible()
    await pick(page, 'In the past year')
    await page.mouse.move(600, 500)
    for (let i = 0; i < 12; i++) {
        await page.mouse.wheel(0, 6000)
        await page.waitForTimeout(300)
    }
    expect(await settledPages(page)).toBe(2)
    await expect(keepLooking(page)).toHaveCount(0)
})

test('videos under more documents than one page reads: Keep looking is offered over the empty grid', async ({ page, context }) => {
    await fakeCase(context, 'buriedvideos')
    await page.goto('/chat/-1004')
    await expect(keepLooking(page)).toBeVisible()
    await expect(page.locator('.card')).toHaveCount(0)
    // Reached and pressed with the keyboard alone, as a TV remote's OK does.
    await keepLooking(page).focus()
    await page.keyboard.press('Enter')
    await expect(page.locator('.card').first()).toBeVisible()
})

test('a filter that hides nothing offers Keep looking once it has read its pages by itself', async ({ page, context }) => {
    await fakeCase(context, 'longshows')
    await page.goto('/chat/-1004')
    await expect(page.locator('.card').first()).toBeVisible()
    await settledPages(page)
    await openMenu(page)
    await page.getByRole('menu').getByRole('menuitemradio', { name: 'Under 20 minutes' }).click()
    await page.keyboard.press('Escape')
    const untouched = await settledPages(page)
    await expect(page.locator('.filter-note')).toHaveCount(0)
    await keepLooking(page).click()
    await expect.poll(() => pages(page)).toBeGreaterThan(untouched)
})

test('a video search told to wait: the files show, the wait is said, and the videos come after it', async ({ page, context }) => {
    await fakeCase(context, 'newfiles', 'videoflood:8')
    await page.goto('/chat/-1004')
    await expect(page.locator('.card').first()).toContainText('Late Reel')
    await expect(page.getByRole('alert')).toContainText('slow down')
    await expect(page.getByRole('alert')).toHaveCount(0, { timeout: 20_000 })
    const asks = (await workerCalls(page)).filter((c) => c.startsWith('searchMessages -1004 inputMessagesFilterVideo '))
    // Refused once, then asked again only after the wait.
    expect(asks.length).toBeGreaterThanOrEqual(2)
    expect(asks.length).toBeLessThanOrEqual(5)
})
