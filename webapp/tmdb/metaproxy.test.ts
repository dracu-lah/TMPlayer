// /tmdb/tvmaze and /tmdb/anilist over mocked upstreams: only the apps' calls pass, the edge cache
// answers a repeat, a 429 pauses that service and is never kept, this server's own allowance and pace
// answer a busy 503, failures, garbage and a slow upstream are 502 and never kept, AniList bodies are kept by a hash of their checked parts, and the queries stay
// word for word the ones core AniListApi sends.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'
import { createHandler, META_LIMIT, ROUTE_HEADER } from './handler.ts'
import { ANILIST_EPISODES, ANILIST_EXTRAS, ANILIST_SEARCH, ANILIST_SEARCH_NO_DAY, BUSY_HEADER, MAX_META_BYTES, META_TTL, UPSTREAM_PACE, UPSTREAM_TIMEOUT_MS } from './metaproxy.ts'

const ORIGIN = 'https://web.example'
const SHOW = { id: 82, name: 'A show', premiered: '2011-04-17', summary: '<p>Words.</p>' }

type Answer = (r: Request) => Response | Promise<Response>

function setup(answer: Answer = () => j(SHOW), start = 1_000_000) {
    const calls: { url: string; method: string; body: string; headers: Headers }[] = []
    const edge = new Map<string, Response>()
    const pending: Promise<unknown>[] = []
    let t = start
    const handle = createHandler({
        fetch: async (r) => {
            calls.push({ url: r.url, method: r.method, body: await r.clone().text(), headers: r.headers })
            return answer(r)
        },
        cache: {
            match: async (r) => edge.get(r.url)?.clone(),
            put: async (r, res) => void edge.set(r.url, res),
        },
        now: () => t,
        later: (w) => void pending.push(w),
    })
    const send = async (request: Request) => {
        const r = await handle(request, {})
        await Promise.all(pending.splice(0))
        return r
    }
    const get = (path: string, ip = '203.0.113.5') => send(new Request(`${ORIGIN}${path}`, { headers: { 'cf-connecting-ip': ip } }))
    const post = (body: unknown, ip = '203.0.113.5') =>
        send(new Request(`${ORIGIN}/tmdb/anilist`, { method: 'POST', headers: { 'Content-Type': 'application/json', 'cf-connecting-ip': ip }, body: typeof body === 'string' ? body : JSON.stringify(body) }))
    return { calls, edge, send, get, post, advance: (ms: number) => void (t += ms) }
}
const j = (body: unknown, status = 200, headers: Record<string, string> = {}) => new Response(JSON.stringify(body), { status, headers })
const maxAge = (r: Response) => Number(/max-age=(\d+)/.exec(r.headers.get('Cache-Control') ?? '')?.[1] ?? -1)

test('a TVmaze search goes to TVmaze as the app asked it, is passed on marked and answered from the edge the second time', async () => {
    const s = setup()
    const first = await s.get('/tmdb/tvmaze/singlesearch/shows?q=a+show')
    assert.equal(first.status, 200)
    assert.deepEqual(await first.json(), SHOW)
    assert.equal(first.headers.get(ROUTE_HEADER), '1')
    assert.equal(maxAge(first), META_TTL.search)
    assert.equal(s.calls.length, 1)
    assert.equal(s.calls[0].url, 'https://api.tvmaze.com/singlesearch/shows?q=a+show')
    assert.equal(s.calls[0].headers.get('cf-connecting-ip'), null)
    assert.match(s.calls[0].headers.get('user-agent') ?? '', /^TMPlayer-proxy/)
    const second = await s.get('/tmdb/tvmaze/singlesearch/shows?q=a%20show')
    assert.equal(second.status, 200)
    assert.equal(second.headers.get('X-Poster-Cache'), 'hit')
    assert.equal(second.headers.get(ROUTE_HEADER), '1')
    assert.equal(s.calls.length, 1)
})

test('a TVmaze search with its other names (embed=akas) passes as asked', async () => {
    const s = setup()
    const r = await s.get('/tmdb/tvmaze/singlesearch/shows?q=a+show&embed=akas')
    assert.equal(r.status, 200)
    assert.equal(s.calls[0].url, 'https://api.tvmaze.com/singlesearch/shows?q=a+show&embed=akas')
})

test('each TVmaze call the apps make passes, with its own cache time', async () => {
    const cases: [string, string, number][] = [
        ['/tmdb/tvmaze/shows/82', 'https://api.tvmaze.com/shows/82', META_TTL.show],
        [
            '/tmdb/tvmaze/shows/82?embed%5B%5D=cast&embed%5B%5D=seasons&embed%5B%5D=nextepisode',
            'https://api.tvmaze.com/shows/82?embed%5B%5D=cast&embed%5B%5D=nextepisode&embed%5B%5D=seasons',
            META_TTL.show,
        ],
        ['/tmdb/tvmaze/shows/82/episodes', 'https://api.tvmaze.com/shows/82/episodes', META_TTL.episodes],
        ['/tmdb/tvmaze/shows/82/episodebynumber?season=2&number=10', 'https://api.tvmaze.com/shows/82/episodebynumber?season=2&number=10', META_TTL.episode],
    ]
    for (const [path, upstream, ttl] of cases) {
        const s = setup(() => j([{ id: 1 }]))
        const r = await s.get(path)
        assert.equal(r.status, 200, path)
        assert.equal(s.calls[0]?.url, upstream, path)
        assert.equal(maxAge(r), ttl, path)
    }
})

test('anything the apps do not send is a marked 400, never a 404, and nothing is asked upstream', async () => {
    const s = setup()
    const refused = [
        '/tmdb/tvmaze/search/shows?q=x',
        '/tmdb/tvmaze/people/1',
        '/tmdb/tvmaze/shows/1/cast',
        '/tmdb/tvmaze/shows/abc',
        '/tmdb/tvmaze/shows/0082',
        '/tmdb/tvmaze/shows/1234567890',
        '/tmdb/tvmaze/shows/1?embed%5B%5D=crew',
        '/tmdb/tvmaze/shows/1?embed%5B%5D=cast&embed%5B%5D=cast',
        '/tmdb/tvmaze/shows/1?api_key=x',
        '/tmdb/tvmaze/shows/1/episodes?specials=1',
        '/tmdb/tvmaze/shows/1/episodebynumber?season=1',
        '/tmdb/tvmaze/shows/1/episodebynumber?season=0&number=1',
        '/tmdb/tvmaze/shows/1/episodebynumber?season=1&number=1&number=2',
        '/tmdb/tvmaze/singlesearch/shows',
        '/tmdb/tvmaze/singlesearch/shows?q=',
        '/tmdb/tvmaze/singlesearch/shows?q=%20%20',
        `/tmdb/tvmaze/singlesearch/shows?q=${'a'.repeat(201)}`,
        '/tmdb/tvmaze/singlesearch/shows?q=x&embed=episodes',
        '/tmdb/tvmaze/singlesearch/shows?q=x&embed=akas&embed=akas',
        '/tmdb/tvmaze/singlesearch/shows?q=x&embed[]=akas',
        `/tmdb/tvmaze/singlesearch/shows?q=x&${'z'.repeat(1100)}`,
        '/tmdb/tvmaze/',
        '/tmdb/tvmaze/https://evil.example/',
    ]
    for (const path of refused) {
        const r = await s.get(path)
        assert.equal(r.status, 400, path)
        assert.equal(r.headers.get(ROUTE_HEADER), '1', path)
        assert.equal(r.headers.get('Cache-Control'), 'no-store', path)
    }
    assert.equal(s.calls.length, 0)
})

test('the wrong method is a 405: TVmaze is GET, AniList is POST', async () => {
    const s = setup()
    const got = await s.get('/tmdb/anilist')
    assert.equal(got.status, 405)
    assert.equal(got.headers.get('Allow'), 'POST')
    const posted = await s.send(new Request(`${ORIGIN}/tmdb/tvmaze/shows/1`, { method: 'POST', body: '{}' }))
    assert.equal(posted.status, 405)
    assert.equal(posted.headers.get('Allow'), 'GET')
    assert.equal(s.calls.length, 0)
})

test("upstream's 404 is passed on and kept a day; a 404 that is not JSON becomes {}", async () => {
    const s = setup(() => new Response('Not Found', { status: 404 }))
    const r = await s.get('/tmdb/tvmaze/shows/9/episodebynumber?season=9&number=99')
    assert.equal(r.status, 404)
    assert.deepEqual(await r.json(), {})
    assert.equal(r.headers.get(ROUTE_HEADER), '1')
    assert.equal(maxAge(r), META_TTL.missing)
    await s.get('/tmdb/tvmaze/shows/9/episodebynumber?season=9&number=99')
    assert.equal(s.calls.length, 1)
})

test("a 429 is passed on with Retry-After, never kept, and pauses only that service", async () => {
    let tvmaze = 0
    const s = setup((r) => (r.url.includes('tvmaze') ? (tvmaze++, j({}, 429)) : j({ data: {} })))
    const r = await s.get('/tmdb/tvmaze/shows/1')
    assert.equal(r.status, 429)
    assert.equal(r.headers.get('Retry-After'), '10')
    assert.equal(r.headers.get(ROUTE_HEADER), '1')
    assert.equal(r.headers.get(BUSY_HEADER), null)
    assert.equal(s.edge.size, 0)
    // Paused: TVmaze is not asked again, AniList still is.
    assert.equal((await s.get('/tmdb/tvmaze/shows/2')).status, 429)
    assert.equal(tvmaze, 1)
    assert.equal((await s.post({ query: ANILIST_EXTRAS, variables: { id: 1 } })).status, 200)
    s.advance(11_000)
    await s.get('/tmdb/tvmaze/shows/2')
    assert.equal(tvmaze, 2)
})

test('Jikan is not carried: the apps ask it directly', async () => {
    const s = setup()
    const r = await s.get('/tmdb/jikan/anime/1/episodes?page=1')
    assert.equal(r.status, 404)
    assert.equal(r.headers.get(ROUTE_HEADER), null)
    assert.equal(s.calls.length, 0)
})

test("upstream's own Retry-After is kept to, within ten minutes", async () => {
    const s = setup(() => j({}, 429, { 'Retry-After': '99999' }))
    const r = await s.post({ query: ANILIST_EXTRAS, variables: { id: 1 } })
    assert.equal(r.status, 429)
    assert.equal(r.headers.get('Retry-After'), '600')
})

test('a failure, a server error and garbage are a 502 and never kept', async () => {
    const answers: Answer[] = [
        () => {
            throw new TypeError('network')
        },
        () => j({ error: 'x' }, 500),
        () => j({ error: 'x' }, 503),
        () => j({}, 401),
        () => new Response('<html>blocked</html>', { status: 200 }),
        () => new Response('', { status: 200 }),
        () => new Response('{"id": 1', { status: 200 }),
        () => new Response('"text"', { status: 200 }),
        () => new Response('null', { status: 200 }),
        () => new Response('x', { status: 200, headers: { 'content-length': String(MAX_META_BYTES + 1) } }),
        () => new Response(`[${'1,'.repeat(MAX_META_BYTES / 2)}1]`, { status: 200 }),
    ]
    for (const [i, answer] of answers.entries()) {
        const s = setup(answer)
        const r = await s.get(`/tmdb/tvmaze/shows/${i + 1}`)
        assert.equal(r.status, 502, `answer ${i}`)
        assert.equal(r.headers.get(ROUTE_HEADER), '1')
        assert.equal(s.edge.size, 0, `answer ${i}`)
    }
})

test('the three AniList queries pass; equal bodies in another order or spacing are one cache entry', async () => {
    const s = setup(() => j({ data: { Page: { media: [] } } }))
    const r = await s.post({ query: ANILIST_SEARCH, variables: { search: 'frieren' } })
    assert.equal(r.status, 200)
    assert.equal(maxAge(r), META_TTL.search)
    assert.equal(s.calls[0].url, 'https://graphql.anilist.co/')
    assert.equal(s.calls[0].method, 'POST')
    assert.equal(s.calls[0].headers.get('content-type'), 'application/json')
    assert.deepEqual(JSON.parse(s.calls[0].body), { query: ANILIST_SEARCH, variables: { search: 'frieren' } })
    const again = await s.post(`{ "variables" : {"search":"frieren"}, "query": ${JSON.stringify(ANILIST_SEARCH)} }`)
    assert.equal(again.headers.get('X-Poster-Cache'), 'hit')
    assert.equal(s.calls.length, 1)
    assert.equal(maxAge(await s.post({ query: ANILIST_EPISODES, variables: { id: 154587 } })), META_TTL.anilistEpisodes)
    assert.equal(maxAge(await s.post({ query: ANILIST_EXTRAS, variables: { id: 154587 } })), META_TTL.anilistExtras)
    assert.equal(s.calls.length, 3)
    // Another search is another entry.
    await s.post({ query: ANILIST_SEARCH, variables: { search: 'frieren 2' } })
    assert.equal(s.calls.length, 4)
})

test('any other AniList body is a 400 and nothing is asked', async () => {
    const s = setup()
    const bodies: unknown[] = [
        'not json',
        '',
        '[]',
        'null',
        { query: '{ Viewer { id } }', variables: {} },
        { query: ANILIST_SEARCH.replace('perPage: 5', 'perPage: 50'), variables: { search: 'x' } },
        { query: ANILIST_SEARCH },
        { query: ANILIST_SEARCH, variables: { search: '' } },
        { query: ANILIST_SEARCH, variables: { search: 7 } },
        { query: ANILIST_SEARCH, variables: { search: 'x'.repeat(201) } },
        { query: ANILIST_SEARCH, variables: { search: 'x', id: 1 } },
        { query: ANILIST_SEARCH, variables: { search: 'x' }, operationName: 'x' },
        { query: ANILIST_EXTRAS, variables: { id: 0 } },
        { query: ANILIST_EXTRAS, variables: { id: '1' } },
        { query: ANILIST_EXTRAS, variables: { id: 1.5 } },
        { query: ANILIST_EXTRAS, variables: { id: 1e12 } },
        { query: ANILIST_EPISODES, variables: [1] },
        { query: ANILIST_SEARCH, variables: { search: 'x'.repeat(5000) } },
    ]
    for (const body of bodies) {
        const r = await s.post(body)
        assert.equal(r.status, 400, JSON.stringify(body).slice(0, 80))
        assert.equal(r.headers.get(ROUTE_HEADER), '1')
    }
    const withQuery = await createHandler({ fetch: async () => j({}) })(
        new Request(`${ORIGIN}/tmdb/anilist?x=1`, { method: 'POST', body: JSON.stringify({ query: ANILIST_EXTRAS, variables: { id: 1 } }) }),
        {},
    )
    assert.equal(withQuery.status, 400)
    assert.equal(s.calls.length, 0)
})

test("AniList's 200 with errors is passed on but not kept", async () => {
    const s = setup(() => j({ errors: [{ message: 'x' }], data: { Media: null } }))
    const r = await s.post({ query: ANILIST_EXTRAS, variables: { id: 5 } })
    assert.equal(r.status, 200)
    assert.equal(r.headers.get('Cache-Control'), 'no-store')
    assert.equal(s.edge.size, 0)
})

test('one address above its allowance gets a busy 503, not a throttle; cached answers count too', async () => {
    const s = setup()
    for (let i = 0; i < META_LIMIT.capacity; i++) assert.equal((await s.get('/tmdb/tvmaze/shows/1')).status, 200)
    const over = await s.get('/tmdb/tvmaze/shows/1')
    assert.equal(over.status, 503)
    assert.equal(over.headers.get(BUSY_HEADER), 'busy')
    assert.equal(over.headers.get(ROUTE_HEADER), '1')
    assert.ok(Number(over.headers.get('Retry-After')) >= 1)
    assert.equal((await s.get('/tmdb/tvmaze/shows/1', '198.51.100.9')).status, 200)
    assert.equal(s.calls.length, 1)
})

test('the upstream pace per isolate: above it a busy 503 without asking, so AniList is never hammered', async () => {
    const s = setup(() => j({ data: {} }))
    const n = UPSTREAM_PACE.anilist.capacity
    for (let id = 1; id <= n; id++) assert.equal((await s.post({ query: ANILIST_EXTRAS, variables: { id } })).status, 200)
    const over = await s.post({ query: ANILIST_EXTRAS, variables: { id: n + 1 } })
    assert.equal(over.status, 503)
    assert.equal(over.headers.get(BUSY_HEADER), 'busy')
    assert.equal(s.calls.length, n)
    // A cached answer still comes.
    assert.equal((await s.post({ query: ANILIST_EXTRAS, variables: { id: 1 } })).status, 200)
    s.advance(2_000)
    assert.equal((await s.post({ query: ANILIST_EXTRAS, variables: { id: n + 1 } })).status, 200)
})

test('upstream gets a few seconds: the call carries a timeout signal, and a slow answer is a 502 not kept', async () => {
    assert.ok(UPSTREAM_TIMEOUT_MS <= 4_000)
    const s = setup(
        (r) =>
            new Promise<Response>((_, reject) => {
                assert.ok(r.signal, 'a signal')
                assert.equal(r.signal.aborted, false)
                r.signal.addEventListener('abort', () => reject(r.signal.reason))
            }),
    )
    const started = Date.now()
    const r = await s.get('/tmdb/tvmaze/shows/1')
    assert.equal(r.status, 502)
    assert.ok(Date.now() - started >= UPSTREAM_TIMEOUT_MS - 100)
    assert.equal(s.edge.size, 0)
})

test('another site may not use the routes', async () => {
    const handle = createHandler({ fetch: async () => j(SHOW) })
    const r = await handle(new Request(`${ORIGIN}/tmdb/tvmaze/shows/1`, { headers: { 'sec-fetch-site': 'cross-site' } }), {})
    assert.equal(r.status, 403)
})

/** A Kotlin `const val NAME = "..." + "..."` read back as its text. */
function kotlinConst(source: string, name: string): string {
    const m = new RegExp(`const val ${name} =\\s*((?:"(?:[^"\\\\]|\\\\.)*"\\s*\\+?\\s*)+)`).exec(source)
    assert.ok(m, name)
    return [...m[1].matchAll(/"((?:[^"\\]|\\.)*)"/g)].map((p) => p[1].replace(/\\\$/g, '$').replace(/\\"/g, '"')).join('')
}

test('the allowed AniList queries are word for word the ones core AniListApi sends', () => {
    const kotlin = readFileSync(new URL('../../core/src/pureMain/kotlin/com/tmplayer/online/MetaApis.kt', import.meta.url), 'utf8')
    const aniList = kotlin.slice(kotlin.indexOf('class AniListApi('))
    // Either form: the apps gain the release day in their own change (NR-1); both are allowed.
    assert.ok([ANILIST_SEARCH, ANILIST_SEARCH_NO_DAY].includes(kotlinConst(aniList, 'QUERY')))
    assert.equal(kotlinConst(aniList, 'EPISODES_QUERY'), ANILIST_EPISODES)
    assert.equal(kotlinConst(aniList, 'EXTRAS_QUERY'), ANILIST_EXTRAS)
    assert.ok(kotlin.includes('const val BASE = "https://api.tvmaze.com"'))
})
