import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createHandler, type Env } from './handler.ts'
import { MATCHER_VERSION } from './match.ts'
import {
    backedYearFor,
    classifyAiError,
    computeResolveSig,
    DEFAULT_AI_MODEL,
    hasInputSeriesBacking,
    isPersonalOrGenericName,
    MAX_RESOLVE_BODY,
    parseAiOutput,
    parseResolveRequest,
    RESOLVE_FOUND_TTL,
    RESOLVE_JSON_SCHEMA,
    RESOLVE_MISS_TTL,
    scrubResolveText,
    shouldSkipResolveItem,
    type D1PreparedStatement,
    type ResolveAi,
    type ResolveD1,
} from './resolve.ts'

interface StoredRow {
    sig: string
    matcher_v: number
    json: string
    expires_at: number
}

function createMemoryCache() {
    const map = new Map<string, Response>()
    return {
        entries: map,
        async match(req: Request): Promise<Response | undefined> {
            const hit = map.get(req.url)
            return hit ? hit.clone() : undefined
        },
        async put(req: Request, res: Response): Promise<void> {
            map.set(req.url, res.clone())
        },
    }
}

function createMemoryD1(initialRows: StoredRow[] = []) {
    const rows = new Map<string, StoredRow>(initialRows.map((r) => [r.sig, { ...r }]))
    let selects = 0
    let writes = 0
    let ddlRuns = 0

    const makeStmt = (sql: string, bound: unknown[] = []): D1PreparedStatement => ({
        bind(...values: unknown[]) {
            return makeStmt(sql, values)
        },
        async all<T>() {
            if (/^SELECT\b/i.test(sql.trim())) {
                selects++
                const found: StoredRow[] = []
                for (const key of bound) {
                    const row = rows.get(String(key))
                    if (row) found.push({ ...row })
                }
                return { results: found as unknown as T[] }
            }
            return { results: [] }
        },
        async first<T>() {
            const res = await this.all<T>()
            return res.results?.[0] ?? null
        },
        async run() {
            const trimmed = sql.trim()
            if (/^CREATE\s+TABLE/i.test(trimmed)) {
                ddlRuns++
                return {}
            }
            if (/^INSERT\s+OR\s+REPLACE/i.test(trimmed)) {
                writes++
                const [sig, matcher_v, json, expires_at] = bound as [string, number, string, number]
                rows.set(sig, { sig, matcher_v, json, expires_at })
                return {}
            }
            return {}
        },
    })

    const db: ResolveD1 & { rows: Map<string, StoredRow>; stats: () => { selects: number; writes: number; ddlRuns: number } } = {
        rows,
        stats: () => ({ selects, writes, ddlRuns }),
        prepare(query: string) {
            return makeStmt(query)
        },
        async batch(statements: D1PreparedStatement[]) {
            const out: unknown[] = []
            for (const s of statements) out.push(await s.run())
            return out
        },
    }
    return db
}

function makeWorld(opts?: {
    aiHandler?: (model: string, inputs: Record<string, unknown>) => Promise<unknown>
    fetchHandler?: (req: Request) => Promise<Response>
    d1Rows?: StoredRow[]
    nowMs?: number
}) {
    let clock = opts?.nowMs ?? 1_800_000_000_000
    const cache = createMemoryCache()
    const db = createMemoryD1(opts?.d1Rows)
    const pending: Promise<unknown>[] = []
    const aiCalls: { model: string; inputs: Record<string, unknown> }[] = []
    const fetchCalls: string[] = []

    const ai: ResolveAi = {
        async run(model, inputs) {
            aiCalls.push({ model, inputs })
            if (opts?.aiHandler) return opts.aiHandler(model, inputs)
            return { response: { items: [] } }
        },
    }

    const handle = createHandler({
        cache,
        now: () => clock,
        sleep: async (ms) => {
            clock += ms
        },
        later: (work) => {
            pending.push(work)
        },
        fetch: async (req) => {
            fetchCalls.push(req.url)
            if (opts?.fetchHandler) return opts.fetchHandler(req)
            return new Response(JSON.stringify({ results: [] }), { status: 200, headers: { 'Content-Type': 'application/json' } })
        },
    })

    return {
        cache,
        db,
        ai,
        aiCalls,
        fetchCalls,
        advance(ms: number) {
            clock += ms
        },
        nowSec: () => Math.floor(clock / 1000),
        async flush() {
            while (pending.length) {
                const batch = pending.splice(0, pending.length)
                await Promise.all(batch)
            }
        },
        post(body: unknown, env?: Partial<Env>, headers?: Record<string, string>) {
            const fullEnv: Env = {
                TMDB_API_KEY: 'test-tmdb-key',
                RESOLVE_DB: db,
                AI: ai,
                ...env,
            }
            const raw = typeof body === 'string' ? body : JSON.stringify(body)
            return handle(
                new Request('https://web.tmplayer.org/tmdb/resolve', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json', ...headers },
                    body: raw,
                }),
                fullEnv,
            )
        },
        handle,
    }
}

test('PII scrub strips emails, phones, @handles, URLs, hashes and YouTube IDs while keeping dates and years', () => {
    const noisy =
        '@CinemaClub_HD Watch.Night.Train.2024.1080p +91 98765 43210 admin@club.example https://t.me/joinchat/AbCdEf https://dl.example.org/get?tok=secret 9f86d081884c7d659a2feaa0c55ad015 [A1B2C3D4] XEjHWs39Z6A.mkv'
    const scrubbed = scrubResolveText(noisy)
    assert.ok(!scrubbed.includes('@'), `left @handle in "${scrubbed}"`)
    assert.ok(!scrubbed.includes('98765'), `left phone in "${scrubbed}"`)
    assert.ok(!scrubbed.includes('example'), `left email/url in "${scrubbed}"`)
    assert.ok(!scrubbed.includes('t.me'), `left telegram link in "${scrubbed}"`)
    assert.ok(!scrubbed.includes('9f86d081'), `left hex hash in "${scrubbed}"`)
    assert.ok(!scrubbed.includes('A1B2C3D4'), `left CRC in "${scrubbed}"`)
    assert.ok(!scrubbed.includes('XEjHWs39Z6A'), `left YouTube ID in "${scrubbed}"`)
    assert.ok(scrubbed.includes('2024'), `dropped year in "${scrubbed}"`)

    const dailyShow = scrubResolveText('Daily.Report.2024-10-14.720p (555) 123-4567.mp4')
    assert.ok(dailyShow.includes('2024-10-14'), `dropped air date in "${dailyShow}"`)
    assert.ok(!dailyShow.includes('123-4567'), `left US phone in "${dailyShow}"`)
})

test('personal and camera filenames are skipped before D1 or Workers AI', async () => {
    const personal = [
        'VID_20241013_120000.mp4',
        'IMG_3936.MOV',
        'PXL_20240101_093000.mp4',
        'DSC_0412.MOV',
        'WhatsApp Video 2024-03-05 at 12.14.50.mp4',
        'WhatsAppVideo2024.mp4',
        'Screen Recording 2024-03-05 at 12.14.50 PM.mov',
        'RPReplay_Final1710001234.MP4',
        'AQPUK8FDgxqQzJvMPqihvWf_xhEFR2j4NIig4HtBv_tQ_psWJPGPKGgT482p2Lj.mp4',
        '9f86d081884c7d659a2feaa0c55ad015.mp4',
        'video.mp4',
    ]
    for (const name of personal) {
        assert.equal(isPersonalOrGenericName(name), true, `expected personal: ${name}`)
    }
    assert.equal(isPersonalOrGenericName('Manjumel.Boys.2024.1080p.WEB-DL.mkv'), false)
    assert.equal(isPersonalOrGenericName('S01E01.1080p.mkv'), false)

    // Bare S01E01 with no channel/group title has nothing to identify a show; with a channel title it is eligible.
    assert.equal(
        shouldSkipResolveItem({
            name: 'S01E01.1080p.mkv',
            caption: null,
            chat: null,
            year: null,
            season: 1,
            episode: 1,
            durationSec: 2400,
            languages: [],
            hints: [],
            anime: false,
        }),
        true,
    )
    assert.equal(
        shouldSkipResolveItem({
            name: 'S01E01.1080p.mkv',
            caption: null,
            chat: 'Harbour Notes Official',
            year: null,
            season: 1,
            episode: 1,
            durationSec: 2400,
            languages: [],
            hints: [],
            anime: false,
        }),
        false,
    )

    const world = makeWorld()
    const res = await world.post({
        items: [
            { name: 'VID_20241013_120000.mp4' },
            { name: 'WhatsApp Video 2024-03-05 at 12.14.50.mp4' },
            { name: 'S01E01.1080p.mkv', season: 1, episode: 1 },
        ],
    })
    await world.flush()
    assert.equal(res.status, 200)
    const body = (await res.json()) as { results: unknown[] }
    assert.deepEqual(body.results, [{ match: false }, { match: false }, { match: false }])
    assert.equal(world.aiCalls.length, 0)
    assert.equal(world.db.stats().selects, 0)
    assert.equal(world.db.stats().writes, 0)
})

test('AI JSON schema batch resolution verifies against TMDB, AniList and TVmaze, then serves L1 and D1 hits', async () => {
    const world = makeWorld({
        aiHandler: async (model, inputs) => {
            assert.equal(model, DEFAULT_AI_MODEL)
            assert.deepEqual((inputs.response_format as any)?.json_schema, RESOLVE_JSON_SCHEMA)
            const userMsg = JSON.parse((inputs.messages as { content: string }[])[1].content) as Record<string, unknown>[]
            // Verify PII was scrubbed from prompt before reaching Workers AI!
            const rawPrompt = JSON.stringify(userMsg)
            assert.ok(!rawPrompt.includes('@UploadBot'))
            assert.ok(!rawPrompt.includes('98765'))
            return {
                response: {
                    items: [
                        {
                            i: 0,
                            title: 'Manjummel Boys',
                            alt_title: null,
                            year: 2024,
                            kind: 'film',
                            anime: false,
                            season: null,
                            episode: null,
                        },
                        {
                            i: 1,
                            title: 'Harbour Notes',
                            alt_title: null,
                            year: null,
                            kind: 'show',
                            anime: false,
                            season: 1,
                            episode: 1,
                        },
                        {
                            i: 2,
                            title: 'Sousou no Frieren',
                            alt_title: 'Frieren: Beyond Journeys End',
                            year: null,
                            kind: 'show',
                            anime: true,
                            season: 1,
                            episode: 5,
                        },
                    ],
                },
            }
        },
        fetchHandler: async (req) => {
            const u = new URL(req.url)
            if (u.hostname === 'api.themoviedb.org' && u.pathname === '/3/search/movie' && u.searchParams.get('query') === 'Manjummel Boys') {
                return new Response(
                    JSON.stringify({
                        results: [
                            {
                                id: 991122,
                                title: 'Manjummel Boys',
                                original_title: 'Manjummel Boys',
                                release_date: '2024-02-22',
                                poster_path: '/manjummelPoster123.jpg',
                                backdrop_path: '/manjummelBackdrop123.jpg',
                                original_language: 'ml',
                                overview: 'Friends travel to Kodaikanal.',
                            },
                        ],
                    }),
                    { status: 200 },
                )
            }
            if (u.hostname === 'api.themoviedb.org' && u.pathname === '/3/search/tv' && u.searchParams.get('query') === 'Harbour Notes') {
                return new Response(JSON.stringify({ results: [] }), { status: 200 })
            }
            if (u.hostname === 'api.tvmaze.com' && u.pathname === '/singlesearch/shows') {
                return new Response(
                    JSON.stringify({
                        id: 4455,
                        name: 'Harbour Notes',
                        premiered: '2022-09-10',
                        summary: '<p>A coastal drama.</p>',
                        image: { original: 'https://static.tvmaze.com/uploads/images/original_untouched/10/25000.jpg' },
                        externals: {},
                    }),
                    { status: 200 },
                )
            }
            if (u.hostname === 'graphql.anilist.co') {
                return new Response(
                    JSON.stringify({
                        data: {
                            Page: {
                                media: [
                                    {
                                        id: 154587,
                                        format: 'TV',
                                        seasonYear: 2023,
                                        title: { romaji: 'Sousou no Frieren', english: "Frieren: Beyond Journey's End", native: '葬送のフリーレン' },
                                        synonyms: [],
                                        description: 'An elf mage journeys north.',
                                        coverImage: { large: 'https://s4.anilist.co/file/anilistcdn/media/anime/cover/large/bx154587-abc12345.jpg' },
                                        bannerImage: 'https://s4.anilist.co/file/anilistcdn/media/anime/banner/154587-def67890.jpg',
                                    },
                                ],
                            },
                        },
                    }),
                    { status: 200 },
                )
            }
            return new Response(JSON.stringify({ results: [] }), { status: 200 })
        },
    })

    const batchPayload = {
        items: [
            {
                name: '@UploadBot Superhit_Malayalam_Full_Video_Manjumel_Boys_2024_1080p +91 98765 43210.mkv',
                year: 2024,
                languages: ['ml'],
            },
            // Duplicate of item 0 to test intra-batch sig deduplication!
            {
                name: 'Superhit Malayalam Full Video Manjumel Boys 2024 1080p.mkv',
                year: 2024,
                languages: ['ml'],
            },
            {
                name: 'S01E01.1080p.WEB-DL.mkv',
                chat: '@HarbourChannel Harbour Notes Official',
                season: 1,
                episode: 1,
            },
            {
                name: '[SubsGroup] Frieren_ep_05_XEjHWs39Z6A.mkv',
                episode: 5,
                anime: true,
            },
        ],
    }

    const res1 = await world.post(batchPayload)
    await world.flush()
    assert.equal(res1.status, 200)
    assert.equal(res1.headers.get('X-TMPlayer-Route'), '1')
    assert.equal(res1.headers.get('X-Resolve-Cache'), 'miss')
    const json1 = (await res1.json()) as { results: any[] }
    assert.equal(json1.results.length, 4)
    assert.equal(json1.results[0].match, true)
    assert.equal(json1.results[0].provider, 'tmdb')
    assert.equal(json1.results[0].id, '991122')
    assert.deepEqual(json1.results[1], json1.results[0])
    assert.equal(json1.results[2].match, true)
    assert.equal(json1.results[2].provider, 'tvmaze')
    assert.equal(json1.results[2].id, '4455')
    assert.equal(json1.results[0].released, '2024-02-22')
    assert.equal(json1.results[2].released, '2022-09-10')
    assert.ok(!('released' in json1.results[3]), 'no day given, none made up')
    assert.equal(json1.results[3].match, true)
    assert.equal(json1.results[3].provider, 'anilist')
    assert.equal(json1.results[3].source, 'anilist')
    assert.equal(json1.results[3].id, '154587')
    assert.equal(world.aiCalls.length, 1)
    assert.equal(world.db.rows.size, 3)

    // Check 60-day D1 TTL and MATCHER_VERSION tag.
    for (const row of world.db.rows.values()) {
        assert.equal(row.matcher_v, MATCHER_VERSION)
        assert.equal(row.expires_at, world.nowSec() + RESOLVE_FOUND_TTL)
    }

    // Second ask: L1 `caches.default` hit -> 0 D1 reads, 0 AI calls!
    const selectsBeforeL1 = world.db.stats().selects
    const res2 = await world.post(batchPayload)
    assert.equal(res2.status, 200)
    assert.equal(res2.headers.get('X-Resolve-Cache'), 'hit')
    assert.deepEqual(await res2.json(), json1)
    assert.equal(world.aiCalls.length, 1)
    assert.equal(world.db.stats().selects, selectsBeforeL1)

    // Clear L1 edge cache (simulating a different Cloudflare PoP): D1 L2 hit answers with 0 AI calls and backfills L1!
    world.cache.entries.clear()
    const res3 = await world.post(batchPayload)
    await world.flush()
    assert.equal(res3.status, 200)
    assert.equal(res3.headers.get('X-Resolve-Cache'), 'hit')
    assert.deepEqual(await res3.json(), json1)
    assert.equal(world.aiCalls.length, 1)
    assert.equal(world.cache.entries.size, 3)
})

test('stale matcher_v < MATCHER_VERSION or expired expires_at rows in D1 are bypassed and re-resolved', async () => {
    const askItem = {
        name: 'Noisy.Release.Title.2024.1080p.mkv',
        caption: null,
        chat: null,
        year: 2024,
        season: null,
        episode: null,
        durationSec: 0,
        languages: [],
        hints: [],
        anime: false,
    }
    const sig = await computeResolveSig(askItem)
    const nowMs = 1_800_000_000_000
    const nowSec = Math.floor(nowMs / 1000)

    const world = makeWorld({
        nowMs,
        d1Rows: [
            {
                sig,
                matcher_v: MATCHER_VERSION - 1,
                json: JSON.stringify({ match: false }),
                expires_at: nowSec + 86_400,
            },
        ],
        aiHandler: async () => ({
            response: {
                items: [{ i: 0, title: 'Harbour Dawn', alt_title: null, year: 2024, kind: 'film', anime: false, season: null, episode: null }],
            },
        }),
        fetchHandler: async () =>
            new Response(
                JSON.stringify({
                    results: [
                        {
                            id: 7788,
                            title: 'Harbour Dawn',
                            original_title: 'Harbour Dawn',
                            release_date: '2024-05-01',
                            poster_path: '/harbourDawn123.jpg',
                            original_language: 'en',
                            overview: 'Dawn at the harbour.',
                        },
                    ],
                }),
                { status: 200 },
            ),
    })

    const res = await world.post({ items: [{ name: askItem.name, year: 2024 }] })
    await world.flush()
    assert.equal(res.status, 200)
    const body = (await res.json()) as { results: any[] }
    assert.equal(body.results[0].match, true)
    assert.equal(body.results[0].id, '7788')
    assert.equal(world.aiCalls.length, 1)
    assert.equal(world.db.rows.get(sig)?.matcher_v, MATCHER_VERSION)

    // Advance past 60d expiry and clear L1: expired D1 row is also bypassed and re-resolved.
    world.advance((RESOLVE_FOUND_TTL + 10) * 1000)
    world.cache.entries.clear()
    const resExpired = await world.post({ items: [{ name: askItem.name, year: 2024 }] })
    await world.flush()
    assert.equal(resExpired.status, 200)
    assert.equal(world.aiCalls.length, 2)
})

test('hallucination defense rejects AI-invented years, invented episodes, and runtime mismatches as 7-day misses', async () => {
    const world = makeWorld({
        aiHandler: async (_model, inputs) => {
            const userMsg = JSON.parse((inputs.messages as { content: string }[])[1].content) as unknown[]
            assert.equal(userMsg.length, 3)
            return {
                response: {
                    items: [
                        // Item 0: Input has NO year, NO episode, NO duration -> AI hallucinates a real 1998 film!
                        { i: 0, title: 'Wedding Party', alt_title: null, year: 1998, kind: 'film', anime: false, season: null, episode: null },
                        // Item 1: Input has NO episode marker and NO year -> AI hallucinates season 1 episode 1 of a real show!
                        { i: 1, title: 'Harbour Notes', alt_title: null, year: null, kind: 'show', anime: false, season: 1, episode: 1 },
                        // Item 2: Input is yearless with durationSec = 7200 (120m) -> AI names a film whose TMDB runtime is 122m (within 5%: accepted!)
                        { i: 2, title: 'Silent Harbor', alt_title: null, year: 2021, kind: 'film', anime: false, season: null, episode: null },
                    ],
                },
            }
        },
        fetchHandler: async (req) => {
            const u = new URL(req.url)
            if (u.pathname === '/3/search/movie' && u.searchParams.get('query') === 'Silent Harbor') {
                return new Response(
                    JSON.stringify({
                        results: [{ id: 3344, title: 'Silent Harbor', original_title: 'Silent Harbor', release_date: '2021-04-01', poster_path: '/silentHarbor.jpg', original_language: 'en' }],
                    }),
                    { status: 200 },
                )
            }
            if (u.pathname === '/3/movie/3344') {
                return new Response(
                    JSON.stringify({
                        id: 3344,
                        title: 'Silent Harbor',
                        original_title: 'Silent Harbor',
                        release_date: '2021-04-01',
                        runtime: 122,
                        poster_path: '/silentHarbor.jpg',
                        original_language: 'en',
                    }),
                    { status: 200 },
                )
            }
            return new Response(
                JSON.stringify({
                    results: [{ id: 1111, title: 'Wedding Party', name: 'Harbour Notes', release_date: '1998-01-01', first_air_date: '2020-01-01', poster_path: '/hallucinated.jpg', original_language: 'en' }],
                }),
                { status: 200 },
            )
        },
    })

    const res = await world.post({
        items: [
            { name: 'Uncle_Bob_Wedding_Toast_Clip.mp4', durationSec: 0 },
            { name: 'Random_Backyard_Clip.mp4', durationSec: 0 },
            { name: 'Superhit_Full_HD_Silent_Harbor_Dual_Audio.mkv', durationSec: 7200 },
        ],
    })
    await world.flush()
    assert.equal(res.status, 200)
    const body = (await res.json()) as { results: any[] }
    assert.deepEqual(body.results[0], { match: false })
    assert.deepEqual(body.results[1], { match: false })
    assert.equal(body.results[2].match, true)
    assert.equal(body.results[2].id, '3344')

    // Verified misses are cached 7 days, verified hits 60 days.
    const ttls = [...world.db.rows.values()].map((r) => r.expires_at - world.nowSec()).sort((a, b) => a - b)
    assert.deepEqual(ttls, [RESOLVE_MISS_TTL, RESOLVE_MISS_TTL, RESOLVE_FOUND_TTL])
})

test('Workers AI 3036, 5028, 410, 429, timeouts and unbound RESOLVE_DB or AI return 503 no-store without poisoning cache', async () => {
    // 1. Unbound AI or RESOLVE_DB -> 503 no-store.
    const unboundWorld = makeWorld()
    const noAi = await unboundWorld.post({ items: [{ name: 'Noisy.Title.2024.mkv', year: 2024 }] }, { AI: undefined })
    assert.equal(noAi.status, 503)
    assert.equal(noAi.headers.get('Cache-Control'), 'no-store')
    assert.ok(Number(noAi.headers.get('Retry-After')) >= 60)

    const noDb = await unboundWorld.post({ items: [{ name: 'Noisy.Title.2024.mkv', year: 2024 }] }, { RESOLVE_DB: undefined })
    assert.equal(noDb.status, 503)
    assert.equal(noDb.headers.get('Cache-Control'), 'no-store')

    // 2. Error codes 3036 (daily Neurons cap), 5028 / 410 (deprecated model), 429 (rate limit), timeout -> 503 no-store, 0 D1 writes.
    for (const err of [
        Object.assign(new Error('InferenceUpstreamError: 3036 daily free Neurons allocation exceeded'), { code: 3036 }),
        Object.assign(new Error('Model retired (410 Gone)'), { status: 410, code: 5028 }),
        Object.assign(new Error('Too Many Requests'), { status: 429 }),
        new Error('AI timeout'),
    ]) {
        const w = makeWorld({
            aiHandler: async () => {
                throw err
            },
        })
        const res = await w.post({ items: [{ name: 'Noisy.Title.2024.mkv', year: 2024 }] }, { AI_MODEL: '@cf/zai-org/glm-4.7-flash' })
        await w.flush()
        assert.equal(res.status, 503)
        assert.equal(res.headers.get('Cache-Control'), 'no-store')
        assert.ok(Number(res.headers.get('Retry-After')) >= 1)
        assert.equal(w.db.rows.size, 0, 'must never poison D1 on AI failure')
        assert.equal(w.cache.entries.size, 0, 'must never poison L1 cache on AI failure')
    }
})

test('strict request validation enforces 8-item cap, size limits, method checks, and survives garbage inputs', async () => {
    const world = makeWorld()

    // GET -> 405
    const getRes = await world.handle(new Request('https://web.tmplayer.org/tmdb/resolve', { method: 'GET' }), { TMDB_API_KEY: 'k', RESOLVE_DB: world.db, AI: world.ai })
    assert.equal(getRes.status, 405)

    // Cross-site -> 403
    const cross = await world.post({ items: [{ name: 'Test.2024.mkv' }] }, {}, { 'sec-fetch-site': 'cross-site' })
    assert.equal(cross.status, 403)

    // 0 items -> 400
    assert.equal((await world.post({ items: [] })).status, 400)

    // 9 items -> 400 (cap is 8)
    const nine = Array.from({ length: 9 }, (_, i) => ({ name: `Noisy.File.${i}.2024.mkv`, year: 2024 }))
    assert.equal((await world.post({ items: nine })).status, 400)

    // Oversized body -> 400
    assert.equal((await world.post('x'.repeat(MAX_RESOLVE_BODY + 100))).status, 400)

    // Malformed / wrong-typed / unknown fields -> 400
    const badBodies: unknown[] = [
        'not json {',
        null,
        [],
        { items: [null] },
        { items: [{ name: '' }] },
        { items: [{ name: 123 }] },
        { items: [{ name: 'a'.repeat(301) }] },
        { items: [{ name: 'Valid.mkv', unknownField: true }] },
        { items: [{ name: 'Valid.mkv', year: '2024' }] },
        { items: [{ name: 'Valid.mkv', year: 1500 }] },
        { items: [{ name: 'Valid.mkv', durationSec: -5 }] },
        { items: [{ name: 'Valid.mkv', languages: ['not-iso-code'] }] },
        { items: [{ name: 'Valid.mkv' }], extra: 1 },
    ]
    for (const bad of badBodies) {
        const res = await world.post(bad)
        assert.equal(res.status, 400, `expected 400 for ${JSON.stringify(bad)}`)
    }

    // Pure parser / helper garbage fuzzing never throws.
    const garbage = ['', '{}', '[]', '\u0000\uD800', 'a'.repeat(50_000), 'x@' + 'a.'.repeat(20_000), '{"items":[{"i":0,"title":123}]}']
    for (const g of garbage) {
        parseResolveRequest(g)
        scrubResolveText(g)
        isPersonalOrGenericName(g)
        parseAiOutput(g, 8)
        classifyAiError(g, Date.now())
        backedYearFor({ name: g, caption: g, chat: g, year: null, season: null, episode: null, durationSec: 0, languages: [], hints: [], anime: false }, 2024)
        hasInputSeriesBacking({ name: g, caption: g, chat: null, year: null, season: null, episode: null, durationSec: 0, languages: [], hints: [], anime: false })
    }
})
