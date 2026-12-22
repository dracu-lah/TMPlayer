// TitleLogo's wait-then-text slot rules (T1.24): shows NameMark after CEILING_MS while keeping
// the reserved `.title-logo-slot` height until a late logo arrives or no-match settles, and resets
// the timer per title when reused across carousel slides.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { stripTypeScriptTypes } from 'node:module'
import { test } from 'node:test'
import { CEILING_MS, createLogoSlot, type LogoSlotView, type LogoTimers } from './titleLogoSlot.ts'

interface FakeExtras {
    logo?: string | null
}

function clock() {
    let now = 0
    let next = 1
    const pending = new Map<number, { at: number; fn: () => void }>()
    const timers: LogoTimers = {
        set: (fn, ms) => (pending.set(next, { at: now + ms, fn }), next++),
        clear: (h) => void pending.delete(h as number),
    }
    const tick = (ms: number) => {
        const end = now + ms
        for (;;) {
            const due = [...pending.entries()].filter(([, t]) => t.at <= end).sort((a, b) => a[1].at - b[1].at)[0]
            if (!due) break
            pending.delete(due[0])
            now = due[1].at
            due[1].fn()
        }
        now = end
    }
    return { timers, tick, pending: () => pending.size }
}

test('lookups off or already unmatched shows NameMark at once with no skeleton or reserved slot', () => {
    const c = clock()
    let latest: LogoSlotView = { src: null, waiting: true, slot: true }
    const slot = createLogoSlot<FakeExtras>((v) => (latest = v), async () => null, c.timers)
    slot.update({ name: 'Indias Got Latent', pending: false, extras: null })
    assert.deepEqual(latest, { src: null, waiting: false, slot: false })
    slot.dispose()
    assert.equal(c.pending(), 0)
})

test('a hung lookup shows NameMark after 2.5 s while keeping reserved height, and swaps in a late logo at 10 s without flashing skeleton', async () => {
    const c = clock()
    let latest: LogoSlotView = { src: null, waiting: false, slot: false }
    let resolveLogo: (url: string | null) => void = () => {}
    const slot = createLogoSlot<FakeExtras>(
        (v) => (latest = v),
        () => new Promise<string | null>((r) => (resolveLogo = r)),
        c.timers,
    )

    slot.update({ name: 'Night Train', pending: true, extras: null })
    assert.deepEqual(latest, { src: null, waiting: true, slot: true })

    c.tick(CEILING_MS - 1)
    assert.equal(latest.waiting, true)
    assert.equal(latest.slot, true)

    // Past 2.5 s (e.g. at 3 s): skeleton gone (NameMark shown), reserved slot height kept.
    c.tick(501)
    assert.deepEqual(latest, { src: null, waiting: false, slot: true })

    // At 10 s: extras arrive with a logo path; while the image decodes, NameMark stays up (no skeleton flash) and slot stays reserved.
    c.tick(7_000)
    slot.update({ name: 'Night Train', pending: false, extras: { logo: '/nt.png' } })
    assert.deepEqual(latest, { src: null, waiting: false, slot: true })

    resolveLogo('blob:nt-logo')
    await Promise.resolve()
    assert.deepEqual(latest, { src: 'blob:nt-logo', waiting: false, slot: true })

    slot.dispose()
})

test('a no-match settling at 2 s shows NameMark immediately and releases the slot', () => {
    const c = clock()
    let latest: LogoSlotView = { src: null, waiting: false, slot: false }
    const slot = createLogoSlot<FakeExtras>((v) => (latest = v), async () => null, c.timers)

    slot.update({ name: 'Local Clip', pending: true, extras: null })
    c.tick(2_000)
    assert.equal(latest.waiting, true)

    slot.update({ name: 'Local Clip', pending: false, extras: null })
    assert.deepEqual(latest, { src: null, waiting: false, slot: false })
    slot.dispose()
})

test('reusing TitleLogo across slides resets the 2.5 s ceiling per title and ignores stale loads', async () => {
    const c = clock()
    let latest: LogoSlotView = { src: null, waiting: false, slot: false }
    const resolvers = new Map<string, (url: string | null) => void>()
    const slot = createLogoSlot<FakeExtras>(
        (v) => (latest = v),
        (x) => new Promise<string | null>((r) => resolvers.set(x.logo ?? '', r)),
        c.timers,
    )

    // Slide 1 times out at 3 s and shows NameMark.
    slot.update({ name: 'Slide One', pending: true, extras: { logo: '/one.png' } })
    c.tick(3_000)
    assert.deepEqual(latest, { src: null, waiting: false, slot: true })

    // Carousel turns to Slide 2 on the same TitleLogo instance: Slide 2 gets a fresh 2.5 s wait.
    slot.update({ name: 'Slide Two', pending: true, extras: null })
    assert.deepEqual(latest, { src: null, waiting: true, slot: true })

    // Stale logo from Slide 1 resolving now must not overwrite Slide 2.
    resolvers.get('/one.png')?.('blob:one')
    await Promise.resolve()
    assert.equal(latest.src, null)

    c.tick(CEILING_MS - 100)
    assert.equal(latest.waiting, true)
    c.tick(100)
    assert.deepEqual(latest, { src: null, waiting: false, slot: true })

    slot.dispose()
    assert.equal(c.pending(), 0)
})

test('styles.css keeps flex bottom alignment on .title-logo-slot when NameMark renders inside it', () => {
    const css = readFileSync(new URL('../styles.css', import.meta.url), 'utf8').replace(/\/\*[\s\S]*?\*\//g, '')
    assert.match(css, /:not\(\.title-logo-slot\):has\(>\s*\.title-mark\)\s*\{[^}]*display:\s*block/)
})

test('TitleLogo scanLogoPixels auto-crops transparent margins and classifies bright and dark ink', () => {
    const src = readFileSync(new URL('./TitleLogo.tsx', import.meta.url), 'utf8')
    const pureSection = src
        .slice(0, src.indexOf('interface CachedScan'))
        .replace(/^import .*$/gm, '')
        .replace(/^export /gm, '')
    const js = `${stripTypeScriptTypes(pureSection)}\nreturn { LIGHT_PAGE, DARK_PAGE, reads, scanLogoPixels };`
    type Tone = { light: number; shade: number }
    const { LIGHT_PAGE, DARK_PAGE, reads, scanLogoPixels } = new Function(js)() as {
        LIGHT_PAGE: number
        DARK_PAGE: number
        reads: (tone: Tone, ground: number) => boolean
        scanLogoPixels: (px: Uint8ClampedArray, w: number, h: number) => { tone: Tone | null; crop: { x: number; y: number; w: number; h: number } | null }
    }

    // 20x12 image with dark ink (RGB 10,12,16) inside (4..15, 3..8) and alpha=4 export dust at (0,0).
    const darkPx = new Uint8ClampedArray(20 * 12 * 4)
    darkPx[3] = 4
    for (let y = 3; y <= 8; y++) {
        for (let x = 4; x <= 15; x++) {
            const i = (y * 20 + x) * 4
            darkPx[i] = 10
            darkPx[i + 1] = 12
            darkPx[i + 2] = 16
            darkPx[i + 3] = 255
        }
    }
    const darkRes = scanLogoPixels(darkPx, 20, 12)
    assert.ok(darkRes.tone !== null && !reads(darkRes.tone, DARK_PAGE) && reads(darkRes.tone, LIGHT_PAGE))
    assert.deepEqual(darkRes.crop, { x: 4, y: 3, w: 12, h: 6 })

    // Already-tight white logo (> BRIGHT) returns crop: null so no redundant data URL is generated.
    const whitePx = new Uint8ClampedArray(10 * 6 * 4)
    for (let i = 0; i < whitePx.length; i += 4) {
        whitePx[i] = 250
        whitePx[i + 1] = 250
        whitePx[i + 2] = 250
        whitePx[i + 3] = 255
    }
    const whiteRes = scanLogoPixels(whitePx, 10, 6)
    assert.ok(whiteRes.tone !== null && !reads(whiteRes.tone, LIGHT_PAGE) && reads(whiteRes.tone, DARK_PAGE))
    assert.equal(whiteRes.crop, null)

    // Fully transparent / empty buffers never throw.
    assert.deepEqual(scanLogoPixels(new Uint8ClampedArray(10 * 6 * 4), 10, 6), { tone: null, crop: null })
    assert.deepEqual(scanLogoPixels(new Uint8ClampedArray(0), 0, 0), { tone: null, crop: null })
})
