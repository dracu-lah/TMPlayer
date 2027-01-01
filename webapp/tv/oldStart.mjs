// Starts the built pages in a real Chromium 69, the engine of a 2020 Samsung TV (not Samsung's own build of it):
// `CHROMIUM=/path/to/chrome node tv/oldStart.mjs <siteDist> <tvDist>`. The pages are served through the Pages route
// itself (functions/_middleware.ts) on 127.0.0.1, and the browser reaches no other host. It also holds every inline
// script of both pages to a hash in the Content Security Policy. SHOTS=<dir> keeps a picture of each start.
//
// With `chrome130` after the two folders, on a real Chrome 130 instead (Samsung Tizen 10, #80): the sign in page of both
// builds must still answer after it is drawn, and so must every @keyframes of the built CSS.
import { spawn } from 'node:child_process'
import { createHash } from 'node:crypto'
import { existsSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync, statSync, writeFileSync } from 'node:fs'
import http from 'node:http'
import { tmpdir } from 'node:os'
import { extname, join, normalize, resolve } from 'node:path'
import { onRequest } from '../functions/_middleware.ts'

const [site, tv] = process.argv.slice(2, 4).map((p) => resolve(p))
const newEngine = process.argv[4] === 'chrome130'
const chrome = process.env.CHROMIUM
if (!chrome || !tv) throw new Error('usage: CHROMIUM=<chrome> node tv/oldStart.mjs <siteDist> <tvDist> [chrome130]')

const headers = readFileSync(join(site, '_headers'), 'utf8')
for (const [dist, page] of [[site, 'index.html'], [tv, 'index.html'], [tv, 'check.html']]) {
    for (const [, script] of readFileSync(join(dist, page), 'utf8').matchAll(/<script(?![^>]*\bsrc=)[^>]*>([\s\S]*?)<\/script>/g)) {
        const hash = `'sha256-${createHash('sha256').update(script).digest('base64')}'`
        if (!headers.includes(hash)) throw new Error(`public/_headers lacks ${hash} (${dist}: ${script.trim().slice(0, 80)})`)
    }
}

const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.wasm': 'application/wasm', '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png', '.woff2': 'font/woff2' }
function file(path) {
    const inTv = path.startsWith('/tv/')
    const root = inTv ? tv : site
    let found = join(root, normalize(inTv ? path.slice(3) : path))
    // Every address is the same page.
    if (!existsSync(found) || statSync(found).isDirectory()) found = join(root, 'index.html')
    // public/_headers lets the TV build's worker take the whole site.
    const allowed = path === '/tv/sw.js' ? { 'Service-Worker-Allowed': '/' } : {}
    return new Response(readFileSync(found), { headers: { 'Content-Type': TYPES[extname(found)] ?? 'application/octet-stream', 'Cache-Control': 'no-store', ...allowed } })
}

// A service worker left from before: it keeps the site's page and answers every page load with it.
const OLD_WORKER = `self.addEventListener('install', (e) => e.waitUntil(caches.open('old').then((c) => c.add('/old-page')).then(() => self.skipWaiting())))
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()))
self.addEventListener('fetch', (e) => { if (e.request.mode === 'navigate') e.respondWith(caches.match('/old-page')) })`

let pages = []
let stalled = null
const server = http.createServer(async (req, res) => {
    const url = new URL(req.url, `http://${req.headers.host}`)
    // Never answered: the start that hangs.
    if (stalled?.test(url.pathname)) return
    let answer
    if (url.pathname === '/old-worker.js') answer = new Response(OLD_WORKER, { headers: { 'Content-Type': 'text/javascript' } })
    else if (url.pathname === '/old-page') answer = new Response(readFileSync(join(site, 'index.html')), { headers: { 'Content-Type': TYPES['.html'] } })
    else if (url.pathname === '/plant') answer = new Response('<script>navigator.serviceWorker.register("/old-worker.js")</script>', { headers: { 'Content-Type': TYPES['.html'] } })
    else {
        const request = new Request(url, { headers: req.headers })
        // Chromium 69 names no fetch mode: a page load is one that asks for HTML.
        if (req.headers.accept?.includes('text/html')) pages.push(url.pathname + url.search)
        answer = await onRequest({ request, env: { ASSETS: { fetch: async (r) => file(new URL(r.url).pathname.replace(/^\/tv\/$/, '/tv/index.html')) } }, next: async () => file(url.pathname) })
    }
    const out = Object.fromEntries(answer.headers)
    // The route's cookies are for https; this server is not.
    const cookies = answer.headers.getSetCookie().map((c) => c.replace('; Secure', ''))
    if (cookies.length) out['set-cookie'] = cookies
    res.writeHead(answer.status, out)
    res.end(Buffer.from(await answer.arrayBuffer()))
})
await new Promise((ok) => server.listen(0, '127.0.0.1', ok))
const ORIGIN = `http://127.0.0.1:${server.address().port}`

const TIZEN = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) 69.0.3497.106.1/5.5 TV Safari/537.36'
const DESKTOP = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/69.0.3497.0 Safari/537.36'
const sleep = (ms) => new Promise((ok) => setTimeout(ok, ms))
const STATE = `({ boot: !!document.getElementById('boot'), old: document.documentElement.getAttribute('data-old'), form: document.documentElement.getAttribute('data-form'),
  tv: !!document.querySelector('script[src^="/tv/"]'), app: (document.getElementById('app') || {}).innerText || '', late: (document.getElementById('boot-late') || {}).innerText || '',
  focus: (document.activeElement || {}).tagName })`

/** A fresh browser; [use] drives one page of it. */
async function browser(ua, use) {
    const profile = mkdtempSync(join(tmpdir(), 'oldstart-'))
    // --no-sandbox: this 2018 build crashes in a current kernel's sandbox. It only ever loads our own build, from this computer.
    const run = spawn(chrome, ['--headless', '--disable-gpu', '--no-sandbox', '--no-first-run', '--remote-debugging-port=0', `--user-data-dir=${profile}`, '--window-size=1920,1080',
        '--host-resolver-rules=MAP * ~NOTFOUND, EXCLUDE 127.0.0.1', `--user-agent=${ua}`, 'about:blank'], { stdio: ['ignore', 'ignore', 'pipe'] })
    const gone = new Promise((ok) => run.on('exit', ok))
    let socket
    try {
        const port = await new Promise((ok, no) => {
            let said = ''
            run.stderr.on('data', (d) => { said += d; const m = /listening on ws:\/\/[^:]+:(\d+)/.exec(said); if (m) ok(m[1]) })
            run.on('exit', (code) => no(new Error(`Chromium left with ${code}: ${said.slice(-800)}`)))
            run.on('error', no)
        })
        // The port answers a moment before the first page is listed.
        let page
        for (let i = 0; !page && i < 50; i++) {
            if (i) await sleep(100)
            page = (await (await fetch(`http://127.0.0.1:${port}/json`)).json()).find((t) => t.type === 'page')
        }
        if (!page) throw new Error('Chromium listed no page in 5 seconds')
        socket = new WebSocket(page.webSocketDebuggerUrl)
        await new Promise((ok, no) => { socket.onopen = ok; socket.onerror = no })
        let id = 0
        const waiting = new Map()
        socket.onmessage = (m) => { const d = JSON.parse(m.data); waiting.get(d.id)?.(d.result ?? {}) }
        // A page whose main thread hangs answers nothing: the time limit is the failure.
        const send = (method, params = {}) => new Promise((ok, no) => {
            const late = setTimeout(() => no(new Error(`the page does not answer (${method}, 20 s): it hangs`)), 20_000)
            waiting.set(++id, (result) => { clearTimeout(late); ok(result) })
            socket.send(JSON.stringify({ id, method, params }))
        })
        const value = async (expression) => (await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true })).result?.value
        await send('Page.enable')
        await use({
            send,
            value,
            go: (path) => send('Page.navigate', { url: ORIGIN + path }),
            async until(what, ok, seconds = 30) {
                let state
                for (let i = 0; i < seconds * 4; i++) {
                    state = await value(STATE)
                    if (state && ok(state)) return state
                    await sleep(250)
                }
                throw new Error(`${what}: not after ${seconds} s. ${JSON.stringify(state)} pages ${JSON.stringify(pages)}`)
            },
            async shot(name) {
                if (!process.env.SHOTS) return
                mkdirSync(process.env.SHOTS, { recursive: true })
                const { data } = await send('Page.captureScreenshot', { format: 'png' })
                writeFileSync(join(process.env.SHOTS, `${name}.png`), Buffer.from(data, 'base64'))
            },
        })
    } finally {
        socket?.close()
        run.kill('SIGKILL')
        await gone
        rmSync(profile, { recursive: true, force: true, maxRetries: 10, retryDelay: 100 })
    }
}

const signIn = (s) => s.tv && !s.boot && !s.old && /sign in/i.test(s.app)
/** The sign in of the TV build after [loads] page loads, and still those a little later: no loop. */
async function reachesSignIn(tab, name, loads) {
    await tab.until(name, signIn)
    await sleep(2000)
    if (pages.length !== loads) throw new Error(`${name}: ${loads} page loads expected, got ${JSON.stringify(pages)}`)
    await tab.shot(name)
}

const cases = {
    'tv-agent': [TIZEN, async (tab) => { await tab.go('/'); await reachesSignIn(tab, 'tv-agent', 1) }],
    'desktop-agent-moves-once': [DESKTOP, async (tab) => { await tab.go('/'); await reachesSignIn(tab, 'desktop-agent-moves-once', 2) }],
    'old-worker-and-tv-1': [TIZEN, async (tab) => {
        await tab.go('/plant')
        await sleep(1000)
        if (!(await tab.value('navigator.serviceWorker.ready.then(() => !!navigator.serviceWorker.controller)'))) throw new Error('the old worker did not take the page')
        pages = []
        await tab.go('/?tv=1')
        // The worker answers the first load itself, so only the second reaches the server.
        await reachesSignIn(tab, 'old-worker-and-tv-1', 1)
    }],
    'storage-throws': [DESKTOP, async (tab) => {
        await tab.send('Page.addScriptToEvaluateOnNewDocument', { source: `for (const n of ['getItem', 'setItem', 'removeItem']) Storage.prototype[n] = () => { throw new Error('SecurityError') }` })
        await tab.go('/')
        await tab.until('storage-throws', (s) => s.tv && s.old !== '1')
        await sleep(3000)
        if (pages.length !== 2 || !pages[1].includes('moved=1')) throw new Error(`storage-throws: ${JSON.stringify(pages)}`)
        await tab.shot('storage-throws')
    }],
    'start-hangs': [TIZEN, async (tab) => {
        stalled = /^\/tv\/assets\/index-.*\.js$/
        await tab.go('/')
        const s = await tab.until('start-hangs', (x) => x.late !== '', 40)
        if (!/Still loading[\s\S]*Reload[\s\S]*\/[\s\S]*Tizen 5\.5/.test(s.late) || s.focus !== 'BUTTON') throw new Error(`start-hangs: ${JSON.stringify(s)}`)
        await tab.shot('start-hangs')
        // The remote's OK is Enter on the focused button.
        stalled = null
        for (const type of ['keyDown', 'keyUp']) await tab.send('Input.dispatchKeyEvent', { type, key: 'Enter', code: 'Enter', windowsVirtualKeyCode: 13, text: type === 'keyDown' ? '\r' : undefined })
        await reachesSignIn(tab, 'after-reload', 2)
    }],
    // The start check: every step ends, those this engine cannot run saying so.
    'tv-check': [TIZEN, async (tab) => {
        await tab.go('/tv/check.html')
        let said = ''
        for (let i = 0; i < 150 && !/Step 22:/.test(said); i++) {
            await sleep(1000)
            said = (await tab.value('document.body.innerText')) || ''
        }
        await tab.shot('tv-check')
        if (!/Step 22: All steps passed/.test(said)) throw new Error(`tv-check: ${said}`)
    }],
    'tv-without-webassembly': [TIZEN, async (tab) => {
        await tab.send('Page.addScriptToEvaluateOnNewDocument', { source: 'delete window.WebAssembly' })
        await tab.go('/')
        const s = await tab.until('tv-without-webassembly', (x) => x.old === '1' && x.app !== '')
        if (!/This TV's browser cannot run TMPlayer/.test(s.app) || /Update it/.test(s.app)) throw new Error(`tv-without-webassembly: ${s.app}`)
        await tab.shot('tv-too-old')
    }],
}

/** The sign in page drawn, its animations run, and the page still answering; then each keyframe of the built CSS. */
const signInOn = (name) => async (tab) => {
    await tab.go('/signin')
    const drawn = `!!document.querySelector('.qr-layout')`
    let shown = false
    for (let i = 0; !shown && i < 120; i++) {
        await sleep(250)
        shown = await tab.value(drawn)
    }
    if (!shown) throw new Error(`${name}: no sign in page. ${JSON.stringify(await tab.value(STATE))}`)
    await sleep(3000)
    if (!(await tab.value(drawn))) throw new Error(`${name}: the sign in page went away`)
    await tab.shot(name)

    // The build that was served: a page under /tv/ has its own style sheets.
    const isTv = await tab.value(`!!document.querySelector('script[src^="/tv/"]')`)
    if (isTv !== name.startsWith('tv')) throw new Error(`${name}: the other build was served`)
    const assets = join(isTv ? tv : site, 'assets')
    const sheets = readdirSync(assets).filter((f) => f.endsWith('.css'))
    const names = [...new Set(sheets.flatMap((f) => [...readFileSync(join(assets, f), 'utf8').matchAll(/@keyframes\s+([\w-]+)/g)].map((m) => m[1])))]
    if (names.length < 5) throw new Error(`${name}: only ${names.length} keyframes found in ${assets}`)
    const hrefs = sheets.map((f) => `${isTv ? '/tv' : ''}/assets/${f}`)
    await tab.value(`Promise.all(${JSON.stringify(hrefs)}.map((href) => new Promise((ok) => document.head.append(Object.assign(document.createElement('link'), { rel: 'stylesheet', href, onload: ok, onerror: ok })))))`)
    for (const frames of names) {
        try {
            await tab.value(`new Promise((ok) => { const e = document.createElement('div'); e.style.cssText = 'position:fixed;top:0;left:0;width:40px;height:40px;animation:${frames} 130ms linear'; document.body.append(e); setTimeout(() => { e.remove(); ok(1) }, 200) })`)
            await tab.value('1')
        } catch (e) {
            throw new Error(`${name}: @keyframes ${frames}: ${e.message}`)
        }
    }
}

const TIZEN_10 = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 10.0) AppleWebKit/537.36 (KHTML, like Gecko) 130.0.6723.116/10.0 TV Safari/537.36'
const DESKTOP_130 = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.6723.116 Safari/537.36'
const newCases = {
    'tv-sign-in': [TIZEN_10, signInOn('tv-sign-in')],
    'desktop-sign-in': [DESKTOP_130, signInOn('desktop-sign-in')],
}

let failed = 0
for (const [name, [ua, use]] of Object.entries(newEngine ? newCases : cases)) {
    pages = []
    stalled = null
    try {
        await browser(ua, use)
        console.log(`ok ${name}`)
    } catch (e) {
        failed++
        console.error(`FAIL ${name}: ${e.message}`)
    }
}
server.closeAllConnections()
server.close()
process.exit(failed ? 1 : 0)
