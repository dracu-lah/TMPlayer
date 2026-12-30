// Which release takes over without Reload (public/sw.js), and what stays kept for pages still open. The
// worker file runs in a sandbox with a small stand in for the browser's caches.
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'

const SOURCE = readFileSync(new URL('../../public/sw.js', import.meta.url), 'utf8')
const ORIGIN = 'https://example.test'

function fakeCaches() {
    const all = new Map<string, Map<string, Response>>()
    const path = (key: string | Request) => (typeof key === 'string' ? key : new URL(key.url).pathname)
    const open = async (name: string) => {
        const kept = all.get(name) ?? new Map<string, Response>()
        all.set(name, kept)
        return {
            put: async (key: string | Request, value: Response) => void kept.set(path(key), value),
            match: async (key: string | Request) => kept.get(path(key))?.clone(),
            addAll: async (requests: Request[]) => requests.forEach((r) => kept.set(path(r), new Response(`${name} ${path(r)}`))),
        }
    }
    return {
        all,
        open,
        has: async (name: string) => all.has(name),
        keys: async () => [...all.keys()],
        delete: async (name: string) => all.delete(name),
        match: async (key: string | Request) => {
            for (const kept of all.values()) {
                const hit = kept.get(path(key))
                if (hit) return hit.clone()
            }
        },
    }
}

/** Installs and activates release `version` over what `caches` holds. */
async function release(version: string, caches: ReturnType<typeof fakeCaches>) {
    const listeners: Record<string, (event: unknown) => void> = {}
    let skipped = false
    const self = {
        location: { origin: ORIGIN },
        addEventListener: (type: string, fn: (event: unknown) => void) => (listeners[type] = fn),
        clients: { claim: async () => {} },
        skipWaiting: async () => void (skipped = true),
    }
    const source = SOURCE.replace("const VERSION = 'dev'", `const VERSION = '${version}'`).replace('const SHELL = []', `const SHELL = ['/', '/assets/${version}.js']`)
    class AnyRequest {
        url: string
        constructor(url: string) {
            this.url = new URL(url, ORIGIN).href
        }
    }
    const network = async () => new Response('network', { status: 404 })
    runInNewContext(source, { self, URL, Response, Request: AnyRequest, caches, fetch: network, console, indexedDB: {} })
    for (const type of ['install', 'activate']) {
        let done: Promise<unknown> | undefined
        listeners[type]({ waitUntil: (p: Promise<unknown>) => (done = p) })
        await done
    }
    const get = async (path: string) => {
        let answer: Promise<Response> | undefined
        listeners.fetch({ request: { url: ORIGIN + path, method: 'GET', headers: new Headers(), mode: 'cors' }, respondWith: (p: Promise<Response>) => (answer = p) })
        return (await answer!).text()
    }
    return { skipped, get }
}

test('one release takes over by itself and keeps the older files; the next waits for Reload', async () => {
    const caches = fakeCaches()
    await (await caches.open('tmplayer-shell-old')).put('/assets/old.js', new Response('old chunk'))
    const first = await release('one', caches)
    assert.equal(first.skipped, true)
    assert.ok(caches.all.has('tmplayer-shell-old'))
    assert.equal(await first.get('/assets/old.js'), 'old chunk')
    assert.equal(await first.get('/assets/one.js'), 'tmplayer-shell-one /assets/one.js')

    const next = await release('two', caches)
    assert.equal(next.skipped, false)
    assert.deepEqual([...caches.all.keys()].filter((name) => name.startsWith('tmplayer-shell-')), ['tmplayer-shell-two'])
})
