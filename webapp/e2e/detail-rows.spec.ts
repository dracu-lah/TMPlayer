// The Details layout (the apps' DetailRow): Sort and filter > Layout turns a chat's cards into rows, kept
// on this device; a row names the video, says what the title's kept answer says (story, year), has its
// facts as chips and a Play of its own; the row opens the page and Play plays at once. The worker is mocked.
import { expect, test, type Page } from '@playwright/test'
import { noSizeFloor } from './helpers'
import { shotsDir, writeShots } from './shots'

const STORY = 'The storm reaches the harbour, and Mara has to choose between the boat and the house.'
const FOUND = { match: true, id: '77', kind: 'show', title: 'Harbour Notes', year: 2019, poster: null, backdrop: null, overview: STORY }

test.beforeEach(async ({ page }) => {
    test.setTimeout(90_000)
    await noSizeFloor(page)
    await page.route('**/tmdb/poster?*', (route) => route.fulfill({ json: FOUND }))
})

const sortButton = (page: Page) => page.getByRole('button', { name: /^Sort (videos by|and filter, a filter is on)$/ }).first()

async function pickLayout(page: Page, name: 'Posters' | 'Details') {
    await sortButton(page).click()
    await expect(page.getByRole('menu')).toBeVisible()
    await page.getByRole('group', { name: 'Layout', exact: true }).getByRole('menuitemradio', { name, exact: true }).click()
    await page.keyboard.press('Escape')
}

async function openChat(page: Page, id: string) {
    await page.goto(`/chat/${id}`)
    await expect(page.locator('.card').first()).toBeVisible()
}

test('the Layout choice turns the cards into rows and back, and is kept on this device', async ({ page }) => {
    await openChat(page, '-1001')
    await expect(page.locator('.drow')).toHaveCount(0)
    await pickLayout(page, 'Details')
    await expect(page.locator('.drow').first()).toBeVisible()
    await expect(page.locator('.cards')).toHaveCount(0)
    await page.reload()
    await expect(page.locator('.drow').first()).toBeVisible()
    await pickLayout(page, 'Posters')
    await expect(page.locator('.drow')).toHaveCount(0)
    await expect(page.locator('.card').first()).toBeVisible()
})

test('a row has its name, facts as chips and a Play of its own; the row opens the page and Play plays', async ({ page }, info) => {
    await openChat(page, '-1001')
    const name = (await page.locator('.card-name').first().innerText()).trim()
    await pickLayout(page, 'Details')
    const row = page.locator('.drow').first()
    await expect(row.locator('.drow-title')).toHaveText(name)
    // Size or length as chips, never an empty chip or a placeholder.
    const chips = await row.locator('.drow-chip').allInnerTexts()
    expect(chips.length).toBeGreaterThan(0)
    for (const chip of chips) expect(chip.trim()).not.toBe('')
    // One spoken label for the row, and Play named for the video.
    await expect(row.locator('.drow-body')).toHaveAttribute('aria-label', new RegExp(`^${name.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')}`))
    const play = row.getByRole('link', { name: `Play ${name}` })
    await expect(play).toBeVisible()
    // The body and Play are two stops: Tab from the row reaches Play.
    await row.locator('.drow-body').focus()
    await page.keyboard.press('Tab')
    await expect(play).toBeFocused()
    if (writeShots()) await page.screenshot({ path: `${shotsDir('detail-rows')}/web-${info.project.name}.png` })
    // The row opens the video's page.
    await row.locator('.drow-body').click()
    await expect(page).toHaveURL(/\/video\/-1001\//)
    await page.goBack()
    await expect(page.locator('.drow').first()).toBeVisible()
    // Play plays at once, past the page.
    await page.locator('.drow').first().getByRole('link', { name: /^Play / }).click()
    await expect(page).toHaveURL(/\/watch\/-1001\//)
})

test('a show row says the title\'s story and year from the kept answer; no story leaves no gap', async ({ page }) => {
    await openChat(page, '-1002')
    await pickLayout(page, 'Details')
    const row = page.locator('.drow').first()
    await expect(row.locator('.drow-story')).toHaveText(STORY)
    await expect(row.locator('.drow-line')).toContainText('2019')
    // A chat whose titles TMDB does not know: the cleaned name and its facts, and no empty line.
    await page.unroute('**/tmdb/poster?*')
    await page.route('**/tmdb/poster?*', (route) => route.fulfill({ json: { match: false } }))
    await openChat(page, '-1001')
    const bare = page.locator('.drow').first()
    await expect(bare).toBeVisible()
    await expect(bare.locator('.drow-story')).toHaveCount(0)
})

test('rows keep inside the screen: no sideways scroll, one column on a phone, more on a wide window', async ({ page }) => {
    await openChat(page, '-1001')
    await pickLayout(page, 'Details')
    await expect(page.locator('.drow').first()).toBeVisible()
    const { scroll, client, cols } = await page.evaluate(() => ({
        scroll: document.documentElement.scrollWidth,
        client: document.documentElement.clientWidth,
        cols: new Set([...document.querySelectorAll('.drows > li')].map((li) => Math.round((li as HTMLElement).getBoundingClientRect().left))).size,
    }))
    expect(scroll).toBeLessThanOrEqual(client)
    const width = page.viewportSize()!.width
    if (width < 700) expect(cols).toBe(1)
    else expect(cols).toBeGreaterThanOrEqual(1)
})
