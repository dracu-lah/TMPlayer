// A release's worker arriving while a video plays: the worker of the last release before the handover
// (read from git; skipped where the checkout has no tags) is replaced by public/sw.js. A small server in
// front of the dev server hands out the worker as a build writes it, a long clip, and one built file
// that is gone after the deploy.
import { execFileSync } from 'node:child_process'
import { readFileSync } from 'node:fs'
import { createServer, request, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'
import { expect, test } from '@playwright/test'
import { noSizeFloor, openCard, openClips, playsPast } from './helpers'

const BEFORE = 'v1.29.12'
const PORT = Number(process.env.E2E_PORT) || 8097
const SECONDS = 120

function workerBefore(): string | null {
    try {
        return execFileSync('git', ['show', `${BEFORE}:webapp/public/sw.js`], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] })
    } catch {
        return null
    }
}

const built = (source: string, version: string) => source.replace("const VERSION = 'dev'", `const VERSION = '${version}'`).replace('const SHELL = []', `const SHELL = ['/assets/part-${version}.js']`)

let server: Server | undefined
let deployed = { version: 'one', source: '' }

test.afterEach(async () => {
    server?.closeAllConnections()
    await new Promise((done) => (server ? server.close(done) : done(null)))
})

test('a new worker takes over a playing video once, and the next one waits', async ({ browser, browserName, isMobile }, testInfo) => {
    test.skip(browserName !== 'chromium' || isMobile, 'the service worker is blocked in the WebKit projects (playwright.config.ts)')
    const before = workerBefore()
    test.skip(!before, `no ${BEFORE} tag in this checkout`)
    test.setTimeout(120_000)
    const now = readFileSync(new URL('../public/sw.js', import.meta.url), 'utf8')

    // Large enough that the element has not read it all when the seek comes.
    const path = testInfo.outputPath('long.mp4')
    execFileSync('ffmpeg', ['-v', 'error', '-y', '-f', 'lavfi', '-i', `testsrc2=size=640x360:rate=25:duration=${SECONDS}`, '-vf', 'noise=alls=40:allf=t', '-c:v', 'libx264', '-preset', 'ultrafast', '-pix_fmt', 'yuv420p', '-b:v', '3M', '-maxrate', '3M', '-bufsize', '3M', '-movflags', '+faststart', path])
    const clip = readFileSync(path)

    deployed = { version: 'one', source: before! }
    server = createServer((req, res) => {
        const url = req.url!.split('?')[0]!
        const send = (status: number, type: string, body: string | Buffer, more: Record<string, string> = {}) =>
            res.writeHead(status, { 'Content-Type': type, 'Content-Length': String(Buffer.byteLength(body)), 'Cache-Control': 'no-cache', ...more }).end(body)
        if (url === '/sw.js') return send(200, 'text/javascript', built(deployed.source, deployed.version))
        if (url.startsWith('/assets/part-')) {
            const there = url === `/assets/part-${deployed.version}.js`
            return send(there ? 200 : 404, 'text/javascript', there ? `export default '${deployed.version}'` : '')
        }
        if (url === '/__e2e/media/h264-aac.mp4') {
            const [, from, to] = /bytes=(\d+)-(\d*)/.exec(req.headers.range ?? '') ?? [null, '0', '']
            const start = Number(from)
            const end = to ? Math.min(Number(to), clip.length - 1) : clip.length - 1
            return send(206, 'video/mp4', clip.subarray(start, end + 1), { 'Content-Range': `bytes ${start}-${end}/${clip.length}`, 'Accept-Ranges': 'bytes' })
        }
        const onward = request({ host: '127.0.0.1', port: PORT, path: req.url, method: req.method, headers: { ...req.headers, host: `127.0.0.1:${PORT}`, 'accept-encoding': 'identity' } }, (answer) => {
            if (url !== '/__e2e/sizes') {
                res.writeHead(answer.statusCode!, answer.headers)
                return void answer.pipe(res)
            }
            let text = ''
            answer.on('data', (d) => (text += d))
            answer.on('end', () => send(200, 'application/json', JSON.stringify({ ...JSON.parse(text), 'h264-aac.mp4': clip.length })))
        })
        onward.on('error', () => res.destroy())
        req.pipe(onward)
    })
    await new Promise<void>((done) => server!.listen(0, '127.0.0.1', done))

    const context = await browser.newContext({ baseURL: `http://127.0.0.1:${(server.address() as AddressInfo).port}` })
    const page = await context.newPage()
    await noSizeFloor(page)
    await openClips(page)
    await expect.poll(() => page.evaluate(() => !!navigator.serviceWorker.controller), { timeout: 15_000 }).toBe(true)
    await openCard(page, 'Native Clip')
    await playsPast(page, 1)
    const video = page.locator('video').first()
    const src = await video.evaluate((v: HTMLVideoElement) => v.currentSrc)
    expect(src).toContain('/stream/')
    // Only the newer worker sends this header: it says which one answers.
    const answeredByNew = () => page.evaluate(async (url) => !!(await fetch(url, { headers: { range: 'bytes=0-9' } })).headers.get('x-content-type-options'), src)
    expect(await answeredByNew()).toBe(false)
    await page.evaluate(() => {
        const w = window as unknown as { changes: number; loads: number }
        w.changes = 0
        w.loads = 0
        navigator.serviceWorker.addEventListener('controllerchange', () => w.changes++)
        document.querySelector('video')!.addEventListener('emptied', () => w.loads++)
    })
    const seen = () => page.evaluate(() => [(window as unknown as { changes: number }).changes, (window as unknown as { loads: number }).loads])
    const update = () => page.evaluate(async () => void (await (await navigator.serviceWorker.getRegistration())!.update()))

    deployed = { version: 'two', source: now }
    await update()
    await expect.poll(seen, { timeout: 20_000 }).toEqual([1, 0])
    expect(await answeredByNew()).toBe(true)

    // It goes on playing, without a new load of the page or the element.
    const at = await video.evaluate((v: HTMLVideoElement) => v.currentTime)
    await playsPast(page, at + 2)

    const target = SECONDS - 20
    const loaded = await video.evaluate((v: HTMLVideoElement, t) => Array.from({ length: v.buffered.length }, (_, i) => v.buffered.start(i) <= t && v.buffered.end(i) >= t).some(Boolean), target)
    expect(loaded).toBe(false)
    await video.evaluate((v: HTMLVideoElement, t) => void (v.currentTime = t), target)
    await playsPast(page, target + 2)
    expect(await video.evaluate((v: HTMLVideoElement) => v.error)).toBeNull()

    // The old version's built file, gone from the server, still loads.
    expect(await page.evaluate(async () => (await import(/* @vite-ignore */ String('/assets/part-one.js'))).default)).toBe('one')

    deployed = { version: 'three', source: now }
    await update()
    await expect.poll(() => page.evaluate(async () => !!(await navigator.serviceWorker.getRegistration())!.waiting), { timeout: 20_000 }).toBe(true)
    await page.waitForTimeout(1000)
    expect(await seen()).toEqual([1, 0])
    await context.close()
})
