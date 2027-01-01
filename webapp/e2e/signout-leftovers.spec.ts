// What names the account's chats and messages outside the app's database goes with the account.
import { expect, test, type Page } from '@playwright/test'
import { noSizeFloor } from './helpers'

/** The keys of the split parts' first bytes (tg/pieceHeads.ts), after writing `add` under each. */
const headKeys = (page: Page, add: string[] = []) =>
    page.evaluate(
        (add) =>
            new Promise<string[]>((resolve) => {
                const open = indexedDB.open('tmplayer-heads')
                open.onupgradeneeded = () => open.result.createObjectStore('kv')
                open.onsuccess = () => {
                    const tx = open.result.transaction('kv', 'readwrite')
                    for (const key of add) tx.objectStore('kv').put('1:2=w', key)
                    const all = tx.objectStore('kv').getAllKeys()
                    tx.oncomplete = () => (open.result.close(), resolve(all.result.map(String)))
                }
            }),
        add,
    )

test('signing out the only account leaves no release days behind', async ({ page }) => {
    await noSizeFloor(page)
    await page.evaluate(() => localStorage.setItem('tmplayer-release-days', JSON.stringify([{ id: '1:2', show: false, released: '2026-01-02', seasons: [] }])))
    await page.goto('/settings')
    await page.getByRole('button', { name: 'Sign out of Telegram' }).click()
    await page.getByRole('button', { name: 'Sign out', exact: true }).click()
    await expect(page).toHaveURL(/\/signin/)
    await expect.poll(() => page.evaluate(() => localStorage.getItem('tmplayer-release-days'))).toBeNull()
})

test("a removed profile's split part answers go, the others stay", async ({ page }) => {
    await noSizeFloor(page)
    await headKeys(page, ['telegram', 'telegram:abc123'])
    // A second profile left half added long ago: the next start removes it.
    await page.evaluate(() => {
        const profile = { userId: null, pin: null, fails: 0, lockedUntil: 0, added: 1 }
        const book = { v: 1, active: 'main', profiles: [{ ...profile, id: 'main', name: 'Dana Test', userId: 1, state: 'ok' }, { ...profile, id: 'abc123', name: '', state: 'adding' }] }
        localStorage.setItem('tmplayer-accounts', JSON.stringify(book))
        sessionStorage.setItem('tmplayer-tab-profile', 'main')
    })
    await page.goto('/')
    await expect.poll(() => headKeys(page)).toEqual(['telegram'])
})
