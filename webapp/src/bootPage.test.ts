// index.html's first script (a browser too old, a start that never ends) and the Pages route that picks the page.
import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { runInNewContext } from 'node:vm'
import { onRequest } from '../functions/_middleware.ts'

const read = (path: string) => readFileSync(new URL(path, import.meta.url), 'utf8')
const SCRIPT = [...read('../index.html').matchAll(/<script[^>]*>([\s\S]*?)<\/script>/g)].map((m) => m[1]).find((s) => s.includes('tmBootError'))!
/** The TV build's copy: vite.config.ts swaps the check. */
const TV_SCRIPT = (() => {
    const config = read('../vite.config.ts')
    const from = /const OLD_CHECK = "(.*)"\n/.exec(config)![1]
    const to = /html\.replace\(OLD_CHECK, '([^']*)'\)/.exec(config)![1]
    assert.ok(SCRIPT.includes(from))
    return SCRIPT.replace(from, to)
})()

const TIZEN = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) 69.0.3497.106.1/5.5 TV Safari/537.36'
const TIZEN_SAMSUNG = 'Mozilla/5.0 (SMART-TV; Linux; Tizen 5.5) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/3.0 Chrome/94.0.4606.31 TV Safari/537.36'
const CHROME_69 = 'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/69.0.3497.0 Safari/537.36'
const SAFARI_15 = 'Mozilla/5.0 (iPhone; CPU iPhone OS 15_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.0 Mobile/15E148 Safari/604.1'

interface El {
    tag: string
    id?: string
    textContent: string
    children: El[]
    focused?: boolean
    onclick?: () => void
}
const element = (tag: string): El & Record<string, unknown> => {
    const el = { tag, textContent: '', children: [] as El[], style: {} as Record<string, string> } as El & Record<string, unknown>
    el.appendChild = (child: El) => void el.children.push(child)
    el.focus = () => void (el.focused = true)
    return el
}
const all = (el: El): El[] => [el, ...el.children.flatMap(all)]
const text = (el: El) => all(el).map((x) => x.textContent).join(' ')

/** Runs the script in a made-up page; [old] is an engine without the site build's parts. */
function page(options: { script?: string; ua?: string; search?: string; old?: boolean; form?: string; storage?: 'kept' | 'throws'; tab?: Map<string, string> } = {}) {
    const { script = SCRIPT, ua = TIZEN, search = '', old = true, form = 'tv', storage = 'kept', tab = new Map<string, string>() } = options
    const attrs = new Map<string, string>([['data-form', form]])
    const words: Record<string, string> = { 'data-build': 'abc1234', 'data-title': 'Too old', 'data-body': 'Update it', 'data-tv-body': 'TV cannot', 'data-get': 'Get the app', 'data-late': 'Still loading', 'data-reload': 'Reload' }
    const app = element('div')
    const boot = element('div')
    let booting = true
    const moved: string[] = []
    let reloaded = 0
    const timers: { ms: number; run: () => void }[] = []
    let fail: (e: { filename: string; message: string }) => void = () => {}
    const document = {
        documentElement: { getAttribute: (n: string) => attrs.get(n) ?? null, setAttribute: (n: string, v: string) => void attrs.set(n, v) },
        currentScript: { getAttribute: (n: string) => words[n] ?? null },
        readyState: 'complete',
        cookie: '',
        getElementById: (id: string) => (id === 'app' ? app : booting ? boot : null),
        createElement: (tag: string) => Object.assign(element(tag), tag === 'script' ? { noModule: false } : {}),
    }
    const window: Record<string, unknown> = old ? { BigInt, Worker: class {}, WebAssembly, indexedDB: {} } : { structuredClone, BigInt, Worker: class {}, WebAssembly, indexedDB: {} }
    const throws = () => {
        throw new Error('SecurityError')
    }
    runInNewContext(script, {
        window,
        document,
        Promise,
        navigator: { userAgent: ua },
        sessionStorage: storage === 'throws' ? { getItem: throws, setItem: throws } : { getItem: (k: string) => tab.get(k) ?? null, setItem: (k: string, v: string) => void tab.set(k, v) },
        location: { origin: 'https://web.tmplayer.org', protocol: 'https:', pathname: '/', search, hash: '', replace: (to: string) => void moved.push(to), reload: () => void reloaded++ },
        setTimeout: (run: () => void, ms: number) => void timers.push({ run, ms }),
        addEventListener: (_: string, listener: typeof fail) => void (fail = listener),
    })
    return {
        app,
        boot,
        moved,
        tab,
        cookie: () => document.cookie,
        reloaded: () => reloaded,
        fail: (filename: string) => fail({ filename, message: 'SyntaxError: x' }),
        late() {
            for (const timer of timers) if (timer.ms === 20000) timer.run()
        },
        booted: () => void (booting = false),
    }
}

test('an old Chromium or TV browser on the site build moves to the TV build, once', () => {
    for (const ua of [TIZEN, TIZEN_SAMSUNG, CHROME_69]) {
        const first = page({ ua, search: '?tv=1' })
        assert.deepEqual(first.moved, ['/?tv=1'], ua)
        assert.match(first.cookie(), /^tmplayer-tv=1;/)
        const again = page({ ua, search: '?tv=1', tab: first.tab })
        assert.deepEqual(again.moved, [])
        assert.match(text(again.app), /Too old/)
    }
    assert.deepEqual(page({ search: '?tv=0' }).moved, ['/'])
    assert.deepEqual(page({ search: '?chat=1&tv=0' }).moved, ['/?chat=1'])
})

test('storage that throws still moves once: the address remembers it', () => {
    const first = page({ storage: 'throws', search: '?chat=1' })
    assert.deepEqual(first.moved, ['/?chat=1&moved=1'])
    const again = page({ storage: 'throws', search: '?chat=1&moved=1' })
    assert.deepEqual(again.moved, [])
    assert.match(text(again.app), /Too old/)
})

test('a browser that can be updated is told so and not moved; a TV is told what to use instead', () => {
    const phone = page({ ua: SAFARI_15, form: 'phone' })
    assert.deepEqual(phone.moved, [])
    assert.match(text(phone.app), /Too old Update it .*Get the app .*page \/ {2}\/ abc1234 \/ Mozilla/)
    const tv = page({ script: TV_SCRIPT, ua: TIZEN, old: false })
    assert.equal(text(tv.app), '', 'the TV build passes this engine')
    const moved = page({ tab: new Map([['tmplayer-old', '1']]) })
    assert.match(text(moved.app), /TV cannot tmplayer\.org/)
    assert.doesNotMatch(text(moved.app), /Update it|Get the app/)
})

test('a script of the app that fails on the site build says too old; the TV build never moves itself', () => {
    const tv = page({ script: TV_SCRIPT, old: false })
    tv.fail('https://web.tmplayer.org/tv/assets/index-a.js')
    assert.deepEqual(tv.moved, [])
    assert.match(text(tv.app), /Too old TV cannot .*SyntaxError: x/)
})

test('after 20 seconds on the logo the page says so, with a focused Reload; not once the logo is gone', () => {
    for (const script of [SCRIPT, TV_SCRIPT]) {
        const stuck = page({ script, old: false })
        stuck.late()
        assert.match(text(stuck.boot), /Still loading Reload page \/ {2}\/ abc1234 \/ Mozilla/)
        const button = all(stuck.boot).find((e) => e.tag === 'button')!
        assert.equal(button.focused, true)
        button.onclick!()
        assert.equal(stuck.reloaded(), 1)
        const fine = page({ script, old: false })
        fine.booted()
        fine.late()
        assert.equal(fine.boot.children.length, 0)
    }
})

test('a TV gets the TV page, also for / asked as anything; another browser does not', async () => {
    const asked = async (path: string, accept: string, ua: string) => {
        let tv = false
        await onRequest({
            request: new Request(`https://web.tmplayer.org${path}`, { headers: { Accept: accept, 'User-Agent': ua } }),
            env: { ASSETS: { fetch: async (r: Request) => ((tv = new URL(r.url).pathname === '/tv/'), new Response('tv')) } },
            next: async () => new Response('site'),
        })
        return tv
    }
    for (const ua of [TIZEN, TIZEN_SAMSUNG]) {
        assert.equal(await asked('/', 'text/html,*/*', ua), true)
        assert.equal(await asked('/', '*/*', ua), true)
        assert.equal(await asked('/licenses.txt', '*/*', ua), false)
    }
    assert.equal(await asked('/', '*/*', CHROME_69), false)
    assert.equal(await asked('/', 'text/html', CHROME_69), false)
})
