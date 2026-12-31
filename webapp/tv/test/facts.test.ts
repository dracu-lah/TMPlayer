import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import vm from 'node:vm'
import { appIsNoHelp, parseTvFacts, takeTvFacts, tvLine } from '../../src/tv/facts.ts'
import { TIZEN_KEYS } from '../../src/tv/remote.ts'
import { parseFragment } from '../../src/stream/tvservice.ts'

const read = (path: string) => readFileSync(new URL(path, import.meta.url), 'utf8')
const UA = 'Mozilla/5.0 (SMART-TV; LINUX; Tizen 5.5) AppleWebKit/537.36 Chrome/69.0 TV Safari/537.36'

test('the shell facts: one strict form, garbage refused', () => {
    assert.deepEqual(parseTvFacts('#tvfacts=1.wgt.1-29-12.7.3ffffff'), { pkg: 'wgt', version: '1.29.12', apis: 7, keys: 0x3ffffff })
    assert.deepEqual(parseTvFacts('#tvsvc=80.abcdef12&tvfacts=1.ipk.1-0-0.8.none'), { pkg: 'ipk', version: '1.0.0', apis: 8, keys: null })
    for (const bad of [
        '', '#', '#tvfacts=', '#tvfacts=2.wgt.1-2-3.7.ff', '#tvfacts=1.apk.1-2-3.7.ff', '#tvfacts=1.wgt.1.2.3.7.ff', '#tvfacts=1.wgt.1-2-3.77.ff',
        '#tvfacts=1.wgt.1-2-3.7.123456789', '#tvfacts=1.wgt.1-2-3.7.ff<img src=x onerror=1>', '#tvfacts=1.wgt.1000-2-3.7.ff', '#tvfacts=1.wgt.1-2-3.7.FF',
        '#tvfacts=%3Cscript%3E', `#tvfacts=1.wgt.1-2-3.7.ff&x=${'a'.repeat(600)}`, 7, null, undefined, {},
    ]) assert.equal(parseTvFacts(bad), null, String(bad).slice(0, 60))
})

test('the line for a report: fixed words and numbers, only on a TV', () => {
    const page = { navigator: { userAgent: UA, serviceWorker: {} } }
    const all = parseTvFacts('#tvfacts=1.wgt.1-29-12.7.3ffffff')
    assert.equal(tvLine(page, all), 'wgt 1.29.12: tizen, key list, exit, keys 26/26, digits 10/10; page: no TV API, sw, no wake lock')
    assert.equal(tvLine(page, parseTvFacts('#tvfacts=1.wgt.1-29-12.1.ffff')), 'wgt 1.29.12: tizen, no key list, no exit, keys 16/26, digits 0/10; page: no TV API, sw, no wake lock')
    const tizen = { getSupportedKeys: () => [{ name: 'MediaPlay' }, { name: '1' }, { name: '<b>' }] }
    assert.equal(tvLine({ ...page, tizen: { tvinputdevice: tizen, application: {} } }, null), 'page: tizen, keys 2/26, exit, sw, no wake lock')
    const refusing = { getSupportedKeys: (): { name: string }[] => { throw new Error('SecurityError') } }
    assert.match(tvLine({ ...page, tizen: { tvinputdevice: refusing } }, null) ?? '', /keys refused/)
    assert.equal(tvLine({ navigator: { userAgent: 'Mozilla/5.0 (X11; Linux x86_64)' } }, null), null)
})

test('the facts leave the address, and the LG service still finds its own', () => {
    const g = globalThis as Record<string, unknown>
    const kept = new Map<string, string>()
    let address = ''
    g.sessionStorage = { getItem: (k: string) => kept.get(k) ?? null, setItem: (k: string, v: string) => void kept.set(k, v) }
    g.location = { pathname: '/', search: '', hash: '#tvsvc=8080.abcdef12&tvfacts=1.ipk.1-2-3.8.none' }
    g.history = { state: null, replaceState: (_: unknown, __: string, to: string) => (address = to) }
    takeTvFacts()
    assert.equal(address, '/#tvsvc=8080.abcdef12')
    assert.ok(parseFragment('#tvsvc=8080.abcdef12'))
    assert.match(tvLine({ navigator: { userAgent: UA } }) ?? '', /^ipk 1\.2\.3: webos; page: /)
    // A reload of the tab has no fragment left: the kept segment answers.
    g.location = { pathname: '/', search: '', hash: '' }
    takeTvFacts()
    assert.match(tvLine({ navigator: { userAgent: UA } }) ?? '', /^ipk 1\.2\.3/)
    delete g.location
    delete g.history
    delete g.sessionStorage
})

/** The package's page run as a TV would, up to the address it opens. */
async function open(pkg: 'wgt' | 'ipk', extra: object): Promise<string> {
    const html = read('../shell/index.html')
    const script = html
        .slice(html.indexOf('<script>') + 8, html.indexOf('</script>'))
        .replace('{{ADDRESS_JS}}', '"https://web.tmplayer.org/"')
        .replace('{{PACKAGE}}', pkg)
        .replace('{{VERSION}}', '1.29.12')
    return new Promise((done) => {
        const element = { className: '', addEventListener() {}, focus() {} }
        const window = { fetch: true, ...extra }
        vm.runInNewContext(script, {
            window,
            tizen: (extra as { tizen?: object }).tizen,
            document: { getElementById: () => element, addEventListener() {} },
            location: { replace: done },
            fetch: () => Promise.resolve(),
            setTimeout: () => 0,
            clearTimeout() {},
        })
    })
}

test('the wrapper measures a Samsung: digits among the keys, a refused key left out', async () => {
    const taken: string[] = []
    const tizen = {
        tvinputdevice: {
            getSupportedKeys: () => TIZEN_KEYS.map((name) => ({ name })),
            registerKey: (name: string) => {
                if (name === 'Info') throw new Error('InvalidValuesError')
                taken.push(name)
            },
        },
        application: { getCurrentApplication: () => ({}) },
    }
    const url = await open('wgt', { tizen })
    assert.equal(taken.length, TIZEN_KEYS.length - 1)
    assert.ok(taken.includes('0') && taken.includes('9'))
    const facts = parseTvFacts(url.slice(url.indexOf('#')))
    assert.deepEqual(facts, { pkg: 'wgt', version: '1.29.12', apis: 7, keys: (2 ** TIZEN_KEYS.length - 1) & ~(1 << TIZEN_KEYS.indexOf('Info')) })
})

test('the wrapper on an LG, and on a TV that answers nothing', async () => {
    assert.equal(await open('ipk', { PalmSystem: {} }), 'https://web.tmplayer.org/#tvfacts=1.ipk.1-29-12.8.none')
    assert.equal(await open('wgt', {}), 'https://web.tmplayer.org/#tvfacts=1.wgt.1-29-12.0.none')
})

test('the packages: https in connect-src, and no wider elsewhere; audio guidance on webOS', () => {
    const config = read('../tizen/config.xml')
    assert.match(config, /connect-src 'self' \{\{ORIGIN\}\} https: ws: wss:;/)
    assert.equal(config.split('https:').length - 1, 1)
    assert.equal(JSON.parse(read('../webos/appinfo.json').replace('{{VERSION}}', '1.0.0')).accessibility.supportsAudioGuidance, true)
})

test('"get the app" is no help on an LG or Samsung TV; a desktop and Android TV keep it', () => {
    const g = globalThis as Record<string, unknown>
    g.location = { hash: '', pathname: '/', search: '' }
    g.sessionStorage = { getItem: () => null }
    takeTvFacts()
    assert.equal(appIsNoHelp('Mozilla/5.0 (Web0S; Linux/SmartTV) Chrome/79.0 Safari/537.36 WebAppManager'), true)
    assert.equal(appIsNoHelp(UA), true)
    assert.equal(appIsNoHelp('Mozilla/5.0 (X11; Linux x86_64) Chrome/130.0 Safari/537.36'), false)
    assert.equal(appIsNoHelp('Mozilla/5.0 (Linux; Android 12; BRAVIA 4K) Chrome/120.0 Safari/537.36'), false)
    delete g.location
    delete g.sessionStorage
})
