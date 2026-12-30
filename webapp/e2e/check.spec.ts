// The TV's start check (public/check.html), in the TV build it ships in: a full run, a page whose
// process dies on the way, and a signed in browser, which it must leave as it was. The page is built
// here and served by itself: the dev server has no built file names.
import { execFileSync } from 'node:child_process'
import { existsSync, mkdtempSync, readFileSync, rmSync, statSync } from 'node:fs'
import http from 'node:http'
import type { AddressInfo } from 'node:net'
import { tmpdir } from 'node:os'
import { extname, join, normalize } from 'node:path'
import { fileURLToPath } from 'node:url'
import { expect, test, type BrowserContext, type Page } from '@playwright/test'

const WEBAPP = fileURLToPath(new URL('..', import.meta.url))
const TYPES: Record<string, string> = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.wasm': 'application/wasm', '.json': 'application/json' }
// A signed in browser's own service worker, as the site registers one for `/`.
const KEPT_WORKER = `self.addEventListener('fetch', () => {})`

// The site's worker as a deploy writes it, and as the one already out there, without the check's line.
const SITE_WORKER = readFileSync(new URL('../public/sw.js', import.meta.url), 'utf8').replace("const VERSION = 'dev'", "const VERSION = 'e2e'").replace('const SHELL = []', "const SHELL = ['/']")
const OLD_WORKER = SITE_WORKER.replace(/^.*\/\^\\\/tv\\\/check.*\n/m, '')

let out = ''
let origin = ''
let server: http.Server

test.describe.configure({ mode: 'serial' })
test.skip(({ browserName }) => browserName !== 'chromium', 'the TVs run Chromium')

test.beforeAll(async () => {
    test.setTimeout(240_000)
    out = mkdtempSync(join(tmpdir(), 'tmplayer-check-'))
    // Any api_id: the check never connects.
    execFileSync('pnpm', ['exec', 'vite', 'build', '--mode', 'tv', '--outDir', out, '--emptyOutDir'], { cwd: WEBAPP, env: { ...process.env, TG_API_ID: '1', TG_API_HASH: 'x', TV_BASE: '/tv/' }, stdio: 'pipe' })
    server = http.createServer((req, res) => {
        const path = new URL(req.url!, 'http://x').pathname
        if (path === '/kept-worker.js') return void res.writeHead(200, { 'Content-Type': TYPES['.js'] }).end(KEPT_WORKER)
        if (path === '/sw.js' || path === '/old-sw.js') return void res.writeHead(200, { 'Content-Type': TYPES['.js'] }).end(path === '/sw.js' ? SITE_WORKER : OLD_WORKER)
        if (path === '/') return void res.writeHead(200, { 'Content-Type': TYPES['.html'] }).end('<title>the app</title>')
        // Pages drops `.html`, and the deploy job puts the check's copy under /libav/ (webapp.yml).
        if (path === '/libav/check.html') return void res.writeHead(308, { Location: '/libav/check' }).end()
        if (path === '/libav/check') return void res.writeHead(200, { 'Content-Type': TYPES['.html'] }).end(readFileSync(join(out, 'check.html')))
        if (path === '/blank') return void res.writeHead(200, { 'Content-Type': TYPES['.html'] }).end('<title>blank</title>')
        const found = join(out, normalize(path.replace(/^\/tv\//, '/')))
        if (!path.startsWith('/tv/') || !existsSync(found) || !statSync(found).isFile()) return void res.writeHead(404).end()
        res.writeHead(200, { 'Content-Type': TYPES[extname(found)] ?? 'application/octet-stream', 'Service-Worker-Allowed': '/' }).end(readFileSync(found))
    })
    await new Promise<void>((ok) => server.listen(0, '127.0.0.1', ok))
    origin = `http://127.0.0.1:${(server.address() as AddressInfo).port}`
})

test.afterAll(() => {
    server?.close()
    if (out) rmSync(out, { recursive: true, force: true })
})

/** Every address asked for that is not this server's. */
function outside(context: BrowserContext): string[] {
    const seen: string[] = []
    context.on('request', (r) => {
        if (!r.url().startsWith(origin) && !r.url().startsWith(`blob:${origin}`)) seen.push(r.url())
    })
    return seen
}

const last = (page: Page) => page.getByText(/^Step 11:/)
const step = (page: Page, n: number) => page.getByText(new RegExp(`^Step ${n}:`))

/** What the browser keeps: every database with its rows, both storages, the caches and the workers. */
function state(page: Page) {
    return page.evaluate(async () => {
        const ask = <T>(r: IDBRequest<T>) => new Promise<T>((ok, no) => ((r.onsuccess = () => ok(r.result)), (r.onerror = () => no(r.error))))
        const databases: Record<string, unknown> = {}
        for (const { name } of await indexedDB.databases()) {
            const db = await ask(indexedDB.open(name!))
            const stores: Record<string, unknown> = {}
            for (const store of Array.from(db.objectStoreNames)) {
                const s = db.transaction(store).objectStore(store)
                stores[store] = [await ask(s.getAllKeys()), await ask(s.getAll())]
            }
            databases[name!] = { version: db.version, stores }
            db.close()
        }
        const workers = (await navigator.serviceWorker.getRegistrations()).map((r) => [r.scope, r.active?.scriptURL])
        return { databases, local: { ...localStorage }, session: { ...sessionStorage }, caches: await caches.keys(), workers }
    })
}

test('every step passes, and nothing of it stays', async ({ page, context }) => {
    test.setTimeout(150_000)
    const asked = outside(context)
    const errors: string[] = []
    page.on('pageerror', (e) => errors.push(e.message))
    await page.goto(`${origin}/tv/check.html`)
    await expect(last(page)).toHaveText('Step 11: All steps passed', { timeout: 120_000 })
    await expect(page.getByText(/... ok$/)).toHaveCount(10)
    expect(await state(page)).toEqual({ databases: {}, local: {}, session: {}, caches: [], workers: [] })
    expect(errors).toEqual([])
    expect(asked).toEqual([])
})

test("a page whose process dies says where, and does not start again by itself", async ({ page, context }) => {
    test.setTimeout(150_000)
    await page.goto(`${origin}/tv/check.html`)
    await expect(step(page, 6)).toBeVisible({ timeout: 60_000 })
    const gone = page.waitForEvent('crash')
    const cdp = await context.newCDPSession(page)
    void cdp.send('Page.crash').catch(() => {})
    await gone
    const again = await context.newPage()
    await again.goto(`${origin}/tv/check.html`)
    await expect(again.locator('#last')).toHaveText('Last time it stopped at step 6: wasm with SIMD')
    await expect(again.getByRole('button', { name: 'Press OK to run again' })).toBeFocused()
    // Longer than a step: nothing started.
    await again.waitForTimeout(5_000)
    await expect(again.getByText(/^Step /)).toHaveCount(0)
    await again.keyboard.press('Enter')
    await expect(step(again, 1)).toBeVisible()
})

test('a signed in browser is left as it was', async ({ page, context }) => {
    test.setTimeout(150_000)
    await page.goto(`${origin}/blank`)
    await page.evaluate(async () => {
        const put = (name: string, key: string, value: unknown) =>
            new Promise<void>((ok, no) => {
                const open = indexedDB.open(name)
                open.onupgradeneeded = () => void open.result.createObjectStore('kv')
                open.onerror = () => no(open.error)
                open.onsuccess = () => {
                    const t = open.result.transaction('kv', 'readwrite')
                    t.objectStore('kv').put(value, key)
                    t.oncomplete = () => (open.result.close(), ok())
                }
            })
        // The adopted profile's session and settings, and a second profile's.
        await put('tmplayer', 'auth_key', new Uint8Array([1, 2, 3]))
        await put('tmplayer-app', 'settings', { theme: 'black' })
        await put('tmplayer-abc123', 'auth_key', new Uint8Array([4, 5, 6]))
        localStorage.setItem('tmplayer-accounts', '{"v":1,"profiles":[{"id":"main"},{"id":"abc123"}]}')
        localStorage.setItem('tmplayer-start', 'done')
        await (await caches.open('tmplayer-thumbs')).put('/thumb', new Response('picture'))
        await navigator.serviceWorker.register('/kept-worker.js', { scope: '/' })
        await navigator.serviceWorker.ready
    })
    const before = await state(page)
    await page.goto(`${origin}/tv/check.html`)
    await expect(last(page)).toHaveText('Step 11: All steps passed, 1 skipped', { timeout: 120_000 })
    await expect(step(page, 9)).toContainText('skipped: one is there already')
    expect(await state(page)).toEqual(before)
})

/** Leaves `script` in control of every page of this origin, as a visit to the site does. */
async function control(page: Page, script: string) {
    await page.goto(`${origin}/blank`)
    await page.evaluate(async (url) => {
        await navigator.serviceWorker.register(url, { scope: '/' })
        await navigator.serviceWorker.ready
        if (!navigator.serviceWorker.controller) await new Promise((ok) => navigator.serviceWorker.addEventListener('controllerchange', ok, { once: true }))
    }, script)
}

const controller = (page: Page) => page.evaluate(() => navigator.serviceWorker.controller?.scriptURL)

test("the site's worker leaves the check page to the network", async ({ page }) => {
    await control(page, '/sw.js')
    await page.goto(`${origin}/tv/check.html`)
    await expect(page).toHaveTitle('TMPlayer start check')
    await expect(step(page, 1)).toBeVisible()
    expect(await controller(page)).toBe(`${origin}/sw.js`)
})

test('with the worker from before the check in control, /libav/check still opens it', async ({ page }) => {
    test.setTimeout(150_000)
    expect(OLD_WORKER).not.toBe(SITE_WORKER)
    await control(page, '/old-sw.js')
    // Why the second address: that worker answers the first one with the app.
    await page.goto(`${origin}/tv/check.html`)
    await expect(page).toHaveTitle('the app')
    await page.goto(`${origin}/libav/check.html`)
    await expect(page).toHaveURL(`${origin}/libav/check`)
    await expect(last(page)).toHaveText('Step 11: All steps passed, 1 skipped', { timeout: 120_000 })
    await expect(step(page, 9)).toContainText('skipped: one is there already')
    expect(await controller(page)).toBe(`${origin}/old-sw.js`)
})
