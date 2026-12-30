// What the page keeps of the worker's answers (posters.ts): a no-store stopgap is never kept, a
// one season show kept before the split is asked again, and yearless films pass d=<durationMin>.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { stripTypeScriptTypes } from 'node:module'
import { test } from 'node:test'
import { fresh, storable } from './answerRules.ts'

test('an answer the worker marks no-store, no-cache or private is shown, not kept', () => {
    assert.equal(storable('no-store'), false)
    assert.equal(storable('public, no-store'), false)
    assert.equal(storable('No-Cache'), false)
    assert.equal(storable('private, max-age=0'), false)
    assert.equal(storable('public, max-age=3600, s-maxage=5184000'), true)
    assert.equal(storable(null), true)
})

test('a one season show kept before the split is asked again; one with its groups read, or with several seasons, stands', () => {
    const now = Date.now()
    const base = { found: true, logo: null }
    const one = [{ number: 1, episodes: 37, airDate: null }]
    assert.equal(fresh('/tmdb/extras?k=show&id=1', { ...base, seasonList: one }, now), false)
    assert.equal(fresh('/tmdb/extras?k=show&id=1', { ...base, seasonList: one, groupsRead: true }, now), true)
    assert.equal(fresh('/tmdb/extras?k=show&id=1', { ...base, seasonList: [...one, { number: 2, episodes: 3, airDate: null }] }, now), true)
    assert.equal(fresh('/tmdb/extras?k=show&id=1&a=1', { ...base, seasonList: one }, now), true)
})

test('posters.ts passes &d=<durationMin> on yearless films, keeps askOf identity stable, and omits d= when year or episode backs it', () => {
    const src = readFileSync(new URL('./posters.ts', import.meta.url), 'utf8')
    const cut = src
        .slice(0, src.indexOf('export interface Choice'))
        .replace(/^import .*$/gm, '')
        .replace(/^export /gm, '')
    const js = `${stripTypeScriptTypes(cut)}\nconst noMatchOf = () => false; const pickOf = () => null; const withPick = (a) => a;\nreturn { askOf, query, posterKey };`
    const { askOf, query, posterKey } = new Function(js)() as {
        askOf: (item: any) => any
        query: (ask: any) => string
        posterKey: (ask: any) => string
    }

    const yearlessPoster = { title: 'Premalu', year: null, kind: 'film', tmdbId: null, imdbId: null, series: false, anime: false, languages: ['ml'], hints: [], episode: null }
    const item = { chatId: 1, messageId: 10, title: 'Premalu.mkv', duration: 9360, poster: yearlessPoster }
    const a1 = askOf(item)
    const a2 = askOf(item)
    assert.equal(a1, a2, 'WeakMap keeps the exact same object identity across reactive reads')
    assert.equal(a1.durationMin, 156)
    assert.match(query(a1), /(^|&)d=156(&|$)/)
    assert.equal(posterKey(a1), query(a1))
    assert.equal(posterKey({ ...a1 }), posterKey(a1))
    assert.equal(posterKey(null), '')

    const datedPoster = { ...yearlessPoster, year: 2024 }
    const dated = askOf({ ...item, poster: datedPoster })
    assert.equal(dated, datedPoster)
    assert.doesNotMatch(query(dated), /(^|&)d=/)

    const seriesPoster = { ...yearlessPoster, kind: 'show', series: true }
    assert.doesNotMatch(query(askOf({ ...item, poster: seriesPoster })), /(^|&)d=/)
})

function loadPostersPureHelpers() {
    const src = readFileSync(new URL('./posters.ts', import.meta.url), 'utf8')
    const cut = src
        .slice(0, src.indexOf('export interface Choice'))
        .replace(/^import .*$/gm, '')
        .replace(/^export /gm, '')
    const js = `${stripTypeScriptTypes(cut)}\nconst noMatchOf = () => false; const pickOf = () => null; const withPick = (a) => a;\nreturn { askOf, query, posterKey, isPersonalClip, scrubResolveText, scrubChannelTitle, isTvmazeAnswer, extrasUrlFor, createResolveBatcher };`
    return new Function(js)() as {
        askOf: (item: any) => any
        query: (ask: any) => string
        posterKey: (ask: any) => string
        isPersonalClip: (raw: string | null | undefined) => boolean
        scrubResolveText: (raw: string | null | undefined, max?: number) => string
        scrubChannelTitle: (chatId: number, title: string | null | undefined) => string | null
        isTvmazeAnswer: (found: any) => boolean
        extrasUrlFor: (found: any, episode: { season: number; episode: number } | null, region: string) => string | null
        createResolveBatcher: (deps: {
            fetch: (input: string, init: RequestInit) => Promise<Response>
            now: () => number
            schedule: (fn: () => void, ms: number) => unknown
            cancel?: (timer: unknown) => void
            isEnabled: () => boolean
        }) => {
            isPaused: () => boolean
            enqueue: (chatKey: number, payload: any) => Promise<{ status: 'ok'; answer: any } | { status: 'unavailable' }>
        }
    }
}

test('posters.ts excludes camera clips and 1:1 private chat titles while creating stable resolve asks for channel bare episodes', () => {
    const { askOf, posterKey, isPersonalClip, scrubResolveText, scrubChannelTitle } = loadPostersPureHelpers()

    assert.equal(isPersonalClip('VID_20241013_120000.mp4'), true)
    assert.equal(isPersonalClip('IMG_3936.MOV'), true)
    assert.equal(isPersonalClip('PXL_20240101_093000.mp4'), true)
    assert.equal(isPersonalClip('DSC_0012.MP4'), true)
    assert.equal(isPersonalClip('WhatsApp Video 2024-03-05 at 12.14.50.mp4'), true)
    assert.equal(isPersonalClip('Screen Recording 2024-03-05 at 12.14.50 PM.mov'), true)
    assert.equal(isPersonalClip('S01E01.1080p.mkv'), false)

    assert.equal(scrubResolveText('@ChannelHandle Night Train 2024 +91 98765 43210 a@b.co https://t.me/xyz.mkv'), 'Night Train 2024')

    // 1:1 private people/user chats (positive IDs), Saved Messages, small basic groups and secret chats NEVER emit chat titles.
    assert.equal(scrubChannelTitle(123456789, 'Alice Smith'), null)
    assert.equal(scrubChannelTitle(0, 'Saved Messages'), null)
    assert.equal(scrubChannelTitle(-4242, 'Family Group'), null)
    assert.equal(scrubChannelTitle(-1_999_999_999_000, 'Secret Chat'), null)
    // Channels and supergroups (-100...) emit PII-scrubbed titles.
    assert.equal(scrubChannelTitle(-1001234567890, '@HarbourOfficial Harbour Notes +91 98765 43210'), 'Harbour Notes')

    // Camera clip with null poster stays null.
    assert.equal(
        askOf({ chatId: -1001234567890, messageId: 1, title: 'VID_20241013_120000.mp4', fileName: 'VID_20241013_120000.mp4', chat: 'Harbour Notes', poster: null }),
        null,
    )

    // Bare S01E01 in a 1:1 private user chat (chatId > 0) stays null (never sends private person's name!).
    assert.equal(
        askOf({ chatId: 998877, messageId: 2, title: 'S01E01.1080p.mkv', fileName: 'S01E01.1080p.mkv', chat: 'Alice Smith', poster: null }),
        null,
    )

    // Bare S01E01 in a channel/supergroup (-100...) produces a stable fallback ask with non-empty posterKey.
    const channelItem = {
        chatId: -1001234567890,
        messageId: 3,
        title: 'S01E01.1080p.mkv',
        fileName: 'S01E01.1080p.mkv',
        chat: '@HarbourClub Harbour Notes Season 1',
        duration: 2700,
        poster: null,
    }
    const f1 = askOf(channelItem)
    const f2 = askOf({ ...channelItem })
    assert.ok(f1 !== null)
    assert.equal(f1, f2, 'fallback ask preserves object identity across reactive reads')
    assert.equal(f1.kind, 'show')
    assert.equal(f1.episode, 'S01E01')
    assert.equal(posterKey({ ...f1 }), posterKey(f1))
    assert.match(posterKey(f1), /^r=[0-9a-f]{16}&k=show$/)
})

test('createResolveBatcher coalesces up to 8 items per chat, pauses on 503 Retry-After without poisoning, and stays silent when disabled', async () => {
    const { createResolveBatcher } = loadPostersPureHelpers()
    let clock = 1_000_000
    let enabled = true
    let nextTimerId = 1
    const timers = new Map<number, () => void>()
    const batches: { items: any[] }[] = []
    let nextStatus = 200
    let retryAfter = '45'

    const flushTimers = () => {
        const callbacks = [...timers.values()]
        timers.clear()
        for (const cb of callbacks) cb()
    }

    const batcher = createResolveBatcher({
        now: () => clock,
        isEnabled: () => enabled,
        schedule: (fn) => {
            const id = nextTimerId++
            timers.set(id, fn)
            return id
        },
        cancel: (id) => {
            timers.delete(id as number)
        },
        fetch: async (_url, init) => {
            const parsed = JSON.parse(String(init.body)) as { items: any[] }
            batches.push(parsed)
            if (nextStatus !== 200) {
                return new Response(JSON.stringify({ error: 'ai quota' }), {
                    status: nextStatus,
                    headers: { 'Cache-Control': 'no-store', 'Retry-After': retryAfter },
                })
            }
            return new Response(
                JSON.stringify({
                    results: parsed.items.map((it, idx) => ({
                        match: true,
                        id: String(100 + idx),
                        kind: 'film',
                        title: it.name,
                        year: 2024,
                        poster: `/p${idx}.jpg`,
                        backdrop: null,
                        overview: '',
                    })),
                }),
                { status: 200, headers: { 'Content-Type': 'application/json' } },
            )
        },
    })

    // 1. Disabled toggle ("Posters and details" off) sends zero network requests.
    enabled = false
    const offOut = await batcher.enqueue(-1001, { name: 'Noisy.1.2024.mkv', year: 2024 })
    assert.equal(offOut.status, 'unavailable')
    assert.equal(batches.length, 0)
    enabled = true

    // 2. 8 concurrent misses in one chat flush immediately as 1 single batch POST of 8 items!
    const eightPromises = Array.from({ length: 8 }, (_, i) =>
        batcher.enqueue(-1001234567890, { name: `Noisy.Video.${i}.2024.mkv`, year: 2024 }),
    )
    const eightResults = await Promise.all(eightPromises)
    assert.equal(batches.length, 1)
    assert.equal(batches[0].items.length, 8)
    for (let i = 0; i < 8; i++) {
        const out = eightResults[i]
        assert.equal(out.status, 'ok')
        if (out.status === 'ok') assert.equal(out.answer.id, String(100 + i))
    }

    assert.equal(timers.size, 0, 'immediate 8-item flush cancels the pending coalescing timer')

    // 3. Smaller window (< 8 items) coalesces via timer and deduplicates identical items in the same chat.
    const pA = batcher.enqueue(-1009999999999, { name: 'Same.Noisy.2024.mkv', year: 2024 })
    const pB = batcher.enqueue(-1009999999999, { name: 'Same.Noisy.2024.mkv', year: 2024 })
    const pC = batcher.enqueue(-1009999999999, { name: 'Second.Noisy.2024.mkv', year: 2024 })
    assert.equal(timers.size, 1)
    flushTimers()
    const [rA, rB, rC] = await Promise.all([pA, pB, pC])
    assert.equal(batches.length, 2)
    assert.equal(batches[1].items.length, 2, 'duplicate item deduplicated in batch')
    assert.deepEqual(rA, rB)
    assert.equal(rC.status, 'ok')

    // 4. 503 Retry-After pauses cleanly and returns unavailable (never a cacheable miss), then recovers after Retry-After!
    nextStatus = 503
    retryAfter = '45'
    const failP = batcher.enqueue(-1001234567890, { name: 'Quota.Hit.2024.mkv', year: 2024 })
    flushTimers()
    const failRes = await failP
    assert.equal(failRes.status, 'unavailable')
    assert.equal(batcher.isPaused(), true)
    const callsAfter503 = batches.length

    // While paused, new asks skip the network immediately.
    const pausedRes = await batcher.enqueue(-1001234567890, { name: 'During.Pause.2024.mkv', year: 2024 })
    assert.equal(pausedRes.status, 'unavailable')
    assert.equal(batches.length, callsAfter503)

    // Advance past 45s Retry-After: resumes and resolves cleanly!
    clock += 46_000
    nextStatus = 200
    assert.equal(batcher.isPaused(), false)
    const recoveredP = batcher.enqueue(-1001234567890, { name: 'Quota.Hit.2024.mkv', year: 2024 })
    flushTimers()
    const recoveredRes = await recoveredP
    assert.equal(recoveredRes.status, 'ok')
})

test('TVmaze answers from /tmdb/resolve short-circuit loadExtras and keptExtras instead of querying TMDB by TVmaze ID', async () => {
    const { isTvmazeAnswer, extrasUrlFor } = loadPostersPureHelpers()

    // Pure URL builder checks
    assert.equal(isTvmazeAnswer({ match: true, provider: 'tvmaze', id: '4455', kind: 'show' }), true)
    assert.equal(isTvmazeAnswer({ match: true, source: 'tvmaze', id: '4455', kind: 'show' }), true)
    assert.equal(isTvmazeAnswer({ match: true, provider: 'tmdb', id: '4455', kind: 'show' }), false)
    assert.equal(isTvmazeAnswer({ match: true, provider: 'anilist', source: 'anilist', id: '4455', kind: 'show' }), false)

    assert.equal(extrasUrlFor({ match: true, provider: 'tvmaze', id: '4455', kind: 'show' }, { season: 1, episode: 2 }, 'US'), null)
    assert.equal(extrasUrlFor({ match: true, source: 'tvmaze', id: '4455', kind: 'show' }, null, 'US'), null)
    assert.equal(extrasUrlFor({ match: false }, null, 'US'), null)
    assert.equal(extrasUrlFor({ match: true, provider: 'tmdb', id: '1399', kind: 'show' }, { season: 1, episode: 2 }, 'US'), '/tmdb/extras?k=show&id=1399&r=US&s=1&e=2')
    assert.equal(extrasUrlFor({ match: true, source: 'anilist', id: '154587', kind: 'show' }, null, 'GB'), '/tmdb/extras?k=show&id=154587&r=GB&a=1')

    // End-to-end check on loadExtras and keptExtras body from posters.ts with mocked fetch/caches: 0 network calls for TVmaze.
    const src = readFileSync(new URL('./posters.ts', import.meta.url), 'utf8')
        .replace(/^import .*$/gm, '')
        .replace(/^export /gm, '')
    let fetchCount = 0
    const fn = new Function(
        'fetch',
        `${stripTypeScriptTypes(src)}
        const noMatchOf = () => false; const pickOf = () => null; const withPick = (a) => a;
        const POSTERS = 'posters'; const touch = () => {}; const settings = () => ({ posters: true });
        const fresh = () => true; const storable = () => true; const isPick = () => true;
        const episodeFor = () => null; const overlay = (x) => x; const readAnswer = () => null; const readSkips = () => [];
        return { loadExtras, keptExtras };`,
    )
    const { loadExtras, keptExtras } = fn(async () => {
        fetchCount++
        throw new Error('fetch must not be called for TVmaze extras')
    }) as {
        loadExtras: (found: any, ep: { season: number; episode: number } | null) => Promise<{ found: boolean }>
        keptExtras: (found: any, ep: { season: number; episode: number } | null) => Promise<unknown>
    }

    const tvmazeMatch = { match: true, provider: 'tvmaze', id: '4455', kind: 'show', title: 'Harbour Notes', year: 2022 }
    assert.deepEqual(await loadExtras(tvmazeMatch, { season: 1, episode: 1 }), { found: false })
    assert.equal(await keptExtras(tvmazeMatch, { season: 1, episode: 1 }), null)
    assert.equal(fetchCount, 0)
})

test('an answer with a missing, broken or future saved time is expired, so its genres are not kept for ever', () => {
    const body = { match: true, overview: '' }
    const day = 24 * 60 * 60 * 1000
    for (const saved of [NaN, 0, -1, Number(null), Number('soon'), Infinity, Date.now() + day, Date.now() - 181 * day]) {
        assert.equal(fresh('/tmdb/poster?t=a', body, saved), false, String(saved))
    }
    assert.equal(fresh('/tmdb/poster?t=a', body, Date.now() - day), true)
})

test('posters.ts reads an episode mark between underscores as between dots', () => {
    const { askOf } = loadPostersPureHelpers()
    const ask = askOf({ chatId: -1001234567890, messageId: 4, title: 'Harbour_Notes_S02E03_.mkv', fileName: 'Harbour_Notes_S02E03_.mkv', chat: 'Harbour', duration: 2700, poster: null })
    assert.equal(ask?.kind, 'show')
    assert.equal(ask?.episode, 'S02E03')
})

test("an ask's other names are part of what the session keys it by, and are asked as films", () => {
    const src = readFileSync(new URL('./posters.ts', import.meta.url), 'utf8')
    const cut = src
        .slice(0, src.indexOf('export interface Choice'))
        .replace(/^import .*$/gm, '')
        .replace(/^export /gm, '')
    const js = `${stripTypeScriptTypes(cut)}\nreturn { query, posterKey, otherAsks };`
    const { query, posterKey, otherAsks } = new Function(js)() as {
        query: (ask: any) => string
        posterKey: (ask: any) => string
        otherAsks: (ask: any) => any[]
    }
    const ask = { title: '01 A Saga Nome', year: null, kind: 'film', tmdbId: null, imdbId: null, series: false, anime: false, languages: [], hints: [], episode: null }
    const captioned = { ...ask, others: [{ title: 'Nome Longo', year: 2009 }] }
    assert.equal(posterKey({ ...ask, others: [] }), query(ask))
    assert.notEqual(posterKey(captioned), query(ask))
    assert.deepEqual(otherAsks(captioned).map(query), ['k=film&t=Nome+Longo&y=2009'])
    assert.deepEqual(otherAsks({ ...captioned, picked: true }), [])
})

test('another name is asked only with a year or a video of a minute or more, and its failure leaves the first answer', async () => {
    const src = readFileSync(new URL('./posters.ts', import.meta.url), 'utf8')
    const cut = src
        .slice(0, src.indexOf('let imageActive'))
        .replace(/^import .*$/gm, '')
        .replace(/^export /gm, '')
    const asked: string[] = []
    const fetch = async (url: string) => {
        asked.push(url)
        if (url.includes('Nome+Longo')) return new Response('', { status: 500 })
        return new Response('{"match":false}')
    }
    const js = `${stripTypeScriptTypes(cut)}\nreturn { askOf, answer, otherAsks, unsettledPosterUrls, query };`
    const settings = () => ({ posters: true })
    const { askOf, answer, otherAsks, unsettledPosterUrls, query } = new Function('fetch', 'settings', 'noMatchOf', 'pickOf', 'touch', 'fresh', 'storable', 'POSTERS', js)(
        fetch, settings, () => false, () => null, () => {}, () => false, () => true, 'p',
    ) as { askOf: (item: any) => any; answer: (ask: any) => Promise<any>; otherAsks: (ask: any) => any[]; unsettledPosterUrls: Set<string>; query: (ask: any) => string }

    const poster = { title: 'Saga', year: 2009, kind: 'film', tmdbId: null, imdbId: null, series: false, anime: false, languages: [], hints: [], episode: null, others: [{ title: 'Nome Longo', year: null }] }
    const item = { chatId: 1, messageId: 1, title: 'Saga.mkv', duration: 45, poster }
    assert.deepEqual(otherAsks(askOf(item)), [], 'a short clip and no year')
    const long = askOf({ ...item, duration: 6000 })
    assert.deepEqual(otherAsks(long).map(query), ['k=film&t=Nome+Longo&d=100'])
    assert.deepEqual(await answer(long), { match: false })
    assert.equal(asked.length, 2)
    assert.equal(unsettledPosterUrls.has(`/tmdb/poster?${query(long)}`), true, 'the session asks again')
})

test("a caption with a year gets its poster: alone, after a miss, and over another video's title", async () => {
    const src = readFileSync(new URL('./posters.ts', import.meta.url), 'utf8')
    const cut = src
        .slice(0, src.indexOf('let imageActive'))
        .replace(/^import .*$/gm, '')
        .replace(/^export /gm, '')
    const titles: Record<string, object> = {
        'O Farol: A Última Maré': { match: true, id: 1, title: 'O Farol: A Última Maré', year: 2009 },
        'Pedra Azul': { match: true, id: 3, title: 'Pedra Azul', year: 1999 },
    }
    const fetch = async (url: string, init?: RequestInit) => {
        if (url === '/tmdb/resolve') {
            const { items } = JSON.parse(String(init?.body)) as { items: unknown[] }
            return new Response(JSON.stringify({ results: items.map(() => ({ match: false })) }))
        }
        return new Response(JSON.stringify(titles[new URL(url, 'http://x').searchParams.get('t') ?? ''] ?? { match: false }))
    }
    const js = `${stripTypeScriptTypes(cut)}\nreturn { askOf, answer };`
    const { askOf, answer } = new Function('fetch', 'settings', 'noMatchOf', 'pickOf', 'touch', 'fresh', 'storable', 'POSTERS', js)(
        fetch, () => ({ posters: true }), () => false, () => null, () => {}, () => false, () => true, 'p',
    ) as { askOf: (item: any) => any; answer: (ask: any) => Promise<any> }

    const ask = { title: 'O Farol: A Última Maré', year: 2009, kind: 'film', tmdbId: null, imdbId: null, series: false, anime: false, languages: [], hints: [], episode: null, others: [] }
    const caption = { title: 'O Farol: A Última Maré', year: 2009 }
    const got = async (poster: object) => (await answer(askOf({ chatId: 1, messageId: 1, title: 'x', duration: 6000, poster }))).id
    assert.equal(await got(ask), 1, 'no file name')
    assert.equal(await got({ ...ask, title: '01-05 A Saga Nome', year: null, others: [caption] }), 1, 'a name that finds nothing')
    assert.equal(await got({ ...ask, title: 'Pedra Azul', year: null, others: [caption] }), 1, 'a name that finds another video')
    assert.equal(await got({ ...ask, title: 'Pedra Azul', year: null, others: [{ title: 'Bons Momentos', year: 2009 }] }), 3, 'the caption finds nothing')
})
