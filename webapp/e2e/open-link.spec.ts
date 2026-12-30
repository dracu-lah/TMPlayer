// Opening a Telegram link (the apps' CP79): pasted into Search, or in the address as the installed app's share target
// hands it over (`/open?url=&text=&title=`). The fake's Link Room is behind the `links` case (fake/mtcute.ts).
import { expect, test } from '@playwright/test'
import { fakeCase, noSizeFloor } from './helpers'

const ROOM = -1001234567890
/** The ids of Link Room's first video, read off its card: the fake numbers its messages as it makes them. */
async function firstId(page: import('@playwright/test').Page) {
    await page.goto(`/chat/${ROOM}`)
    await page.locator('.card').filter({ hasText: 'Plain Clip' }).click()
    await expect(page).toHaveURL(new RegExp(`/video/${ROOM}/\\d+`))
    return Number(new URL(page.url()).pathname.split('/').pop())
}

test.beforeEach(async ({ context, page }) => {
    await fakeCase(context, 'links')
    await noSizeFloor(page)
})

test('a shared link in the address opens its video, at the time it names', async ({ page }) => {
    const id = await firstId(page)
    await page.goto(`/open?title=Look&text=${encodeURIComponent(`Watch this https://t.me/linkroom/${id}?t=5`)}`)
    await expect(page).toHaveURL(new RegExp(`/video/${ROOM}/${id}$`))
    await expect(page.getByRole('button', { name: /0:05/ }).first()).toBeVisible()
})

test('the link\'s time holds for one Play, not for every return to the page', async ({ page }) => {
    const id = await firstId(page)
    await page.goto(`/open?url=${encodeURIComponent(`https://t.me/linkroom/${id}?t=5`)}`)
    await expect(page).toHaveURL(new RegExp(`/video/${ROOM}/${id}$`))
    await page.getByRole('button', { name: /0:05/ }).first().click()
    await expect(page.locator('video')).toBeAttached()
    await page.goBack()
    await expect(page).toHaveURL(new RegExp(`/video/${ROOM}/${id}$`))
    expect(await page.evaluate(() => history.state?.linkStart)).toBeUndefined()
})

test('the private form of a link, a post that is gone and a look-alike host', async ({ page }) => {
    const id = await firstId(page)
    await page.goto(`/open?url=${encodeURIComponent(`https://t.me/c/1234567890/${id}`)}`)
    await expect(page).toHaveURL(new RegExp(`/video/${ROOM}/${id}$`))
    await page.goto('/open?url=https%3A%2F%2Ft.me%2Flinkroom%2F999999')
    await expect(page).toHaveURL(new RegExp(`/chat/${ROOM}$`))
    await expect(page.locator('.toast')).toContainText('That post is gone')
    for (const bad of ['https://evil-t.me/linkroom/1', 'https://evil.example/t.me/linkroom/1', 'garbage', '']) {
        await page.goto(`/open?text=${encodeURIComponent(bad)}`)
        await expect(page.getByText('TMPlayer opens links to videos in your chats')).toBeVisible()
    }
})

test('an invite is only ever opened in Telegram, on a press', async ({ page }) => {
    await page.goto(`/open?text=${encodeURIComponent('https://t.me/+AbCdEf123456')}`)
    const open = page.getByRole('link', { name: 'Open in Telegram' })
    await expect(open).toHaveAttribute('href', 'https://t.me/+AbCdEf123456')
    await expect(open).toHaveAttribute('rel', /noopener/)
    await expect(page).toHaveURL(/\/open\?/)
})

test('a link pasted into Search is offered, and Enter or the keyboard on the button opens it', async ({ page }) => {
    const id = await firstId(page)
    const link = `https://t.me/linkroom/${id}`
    for (const by of ['enter', 'button']) {
        await page.goto('/search')
        const box = page.getByRole('searchbox')
        await box.fill(link)
        const offer = page.getByRole('button', { name: 'Open this post' })
        await expect(offer).toBeVisible()
        if (by === 'button') {
            await offer.focus()
            await expect(offer).toBeFocused()
            await offer.press('Enter')
        } else await box.press('Enter')
        await expect(page).toHaveURL(new RegExp(`/video/${ROOM}/${id}$`))
    }
})
