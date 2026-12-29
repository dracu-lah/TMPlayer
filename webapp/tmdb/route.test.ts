// The apps' fallback route (/tmdb/raw/3/...) and the picture route over a mocked TMDB: only the calls
// the apps make pass, the server's key is added and the client's is not, nothing of the client's
// request but the allowed parameters reaches TMDB, answers are kept at the edge, each client has an
// allowance, and garbage (path tricks, unknown paths, huge queries, bad methods) is turned away.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createHandler, clientOf, rawTtl, APP_ASKS_LIMIT, IMAGE_LIMIT, RAW_LIMIT, ROUTE_HEADER, type Deps } from './handler.ts'

const KEY = 'server-key-123'
const ORIGIN = 'https://web.example'

function mock(answer: (url: URL, request: Request) => Response | Promise<Response>) {
    const calls: Request[] = []
    const cache = new Map<string, Response>()
    const clock = { t: 1_000_000 }
    const deps: Deps = {
        fetch: async (request) => {
            calls.push(request)
            return answer(new URL(request.url), request)
        },
        cache: {
            match: async (r) => cache.get(r.url)?.clone(),
            put: async (r, res) => void cache.set(r.url, res),
        },
        now: () => clock.t,
        sleep: async (ms) => void (clock.t += ms),
    }
    return { calls, cache, clock, deps, handle: createHandler(deps) }
}

const j = (body: unknown, status = 200, headers: Record<string, string> = {}) => new Response(JSON.stringify(body), { status, headers })
const ask = (handle: ReturnType<typeof createHandler>, path: string, init: RequestInit = {}, env: { TMDB_API_KEY?: string } = { TMDB_API_KEY: KEY }) =>
    handle(new Request(ORIGIN + path, { ...init, headers: { 'cf-connecting-ip': '203.0.113.7', ...(init.headers as Record<string, string> | undefined) } }), env)

test('every call the apps make passes, with the server key added and the answer marked', async () => {
    const m = mock(() => j({ results: [] }))
    const paths = [
        '/tmdb/raw/3/search/movie?query=Clap&include_adult=false&language=en-US&year=2022',
        '/tmdb/raw/3/search/tv?query=Clap&include_adult=false&language=pt-BR&first_air_date_year=2022',
        '/tmdb/raw/3/movie/2?language=es-MX',
        '/tmdb/raw/3/tv/2?language=en-US&append_to_response=episode_groups',
        '/tmdb/raw/3/tv/2?language=en-US&append_to_response=season/1,season/2,season/3',
        '/tmdb/raw/3/movie/2?language=en-US&append_to_response=images&include_image_language=ta,en,null,ml',
        '/tmdb/raw/3/movie/2/images?include_image_language=en,null',
        '/tmdb/raw/3/tv/2/videos',
        '/tmdb/raw/3/tv/2/external_ids',
        '/tmdb/raw/3/movie/2/watch/providers',
        '/tmdb/raw/3/tv/2/season/1?language=en-US',
        '/tmdb/raw/3/tv/2/season/1/episode/3?language=en-US',
        '/tmdb/raw/3/find/tt0111161?external_source=imdb_id',
        '/tmdb/raw/3/find/71663?external_source=tvdb_id',
        '/tmdb/raw/3/tv/episode_group/5b11ba820e0a265b3b001234?language=en-US',
        '/tmdb/raw/3/movie/2?language=en-US&include_video_language=en,en,null&append_to_response=credits,videos,release_dates,recommendations,similar',
        '/tmdb/raw/3/tv/2?language=en-US&include_video_language=ta,en,null&append_to_response=aggregate_credits,videos,content_ratings,recommendations,similar,external_ids,episode_groups',
    ]
    for (const path of paths) {
        const r = await ask(m.handle, path)
        assert.equal(r.status, 200, path)
        assert.equal(r.headers.get(ROUTE_HEADER), '1', path)
        assert.ok(!(await r.text()).includes(KEY))
    }
    assert.equal(m.calls.length, paths.length)
    for (const call of m.calls) {
        const url = new URL(call.url)
        assert.equal(url.hostname, 'api.themoviedb.org')
        assert.equal(url.searchParams.get('api_key'), KEY)
    }
})

test('the client key, headers and unknown parameters never reach TMDB', async () => {
    const m = mock(() => j({ results: [] }))
    const r = await ask(m.handle, '/tmdb/raw/3/search/movie?query=Clap&api_key=client-key&session_id=abc&page=9&language=en-US', {
        headers: { Cookie: 'tg=secret', 'User-Agent': 'TMPlayer/1.2.3 (Pixel 7; Android 14)', Authorization: 'Bearer client-token', 'X-Forwarded-For': '10.0.0.1', Referer: 'app://x' },
    })
    assert.equal(r.status, 200)
    const call = m.calls[0]
    const url = new URL(call.url)
    assert.equal(url.searchParams.get('api_key'), KEY)
    assert.deepEqual([...url.searchParams.keys()].sort(), ['api_key', 'language', 'query'])
    assert.equal(call.headers.get('cookie'), null)
    assert.equal(call.headers.get('authorization'), null)
    assert.equal(call.headers.get('x-forwarded-for'), null)
    assert.equal(call.headers.get('referer'), null)
    assert.equal(call.headers.get('user-agent'), 'TMPlayer-route')
})

test('a v4 token goes as a bearer header, never in the address', async () => {
    const token = 'x'.repeat(60)
    const m = mock(() => j({}))
    await ask(m.handle, '/tmdb/raw/3/movie/2?language=en-US', {}, { TMDB_API_KEY: token })
    assert.equal(m.calls[0].headers.get('authorization'), `Bearer ${token}`)
    assert.equal(new URL(m.calls[0].url).searchParams.get('api_key'), null)
})

test('an answer is kept at the edge under its sorted parameters, and asked once', async () => {
    const m = mock(() => j({ id: 2 }))
    const a = await ask(m.handle, '/tmdb/raw/3/movie/2?language=en-US&append_to_response=images')
    const b = await ask(m.handle, '/tmdb/raw/3/movie/2?append_to_response=images&language=en-US&junk=1')
    assert.equal(a.status, 200)
    assert.deepEqual(await b.json(), { id: 2 })
    assert.equal(m.calls.length, 1)
    assert.match(a.headers.get('cache-control')!, /max-age=2592000/)
})

test('edge times stay within TMDB six months, shorter for what changes', () => {
    for (const [path, status] of [['search/movie', 200], ['movie/2', 200], ['tv/2', 200], ['tv/2/season/1', 200], ['movie/2/watch/providers', 200], ['movie/9', 404]] as const) {
        const ttl = rawTtl(path, status)
        assert.ok(ttl > 0 && ttl <= 180 * 24 * 60 * 60, path)
    }
    assert.equal(rawTtl('tv/2', 200), 24 * 60 * 60)
    assert.equal(rawTtl('movie/9', 404), 24 * 60 * 60)
})

test("TMDB's 404 passes as TMDB's answer, marked; a failure is a marked 503 and never kept", async () => {
    let status = 404
    const m = mock(() => (status === 404 ? j({ success: false, status_code: 34 }, 404) : status === 0 ? Promise.reject(new Error('down')) : j({}, status)))
    const missing = await ask(m.handle, '/tmdb/raw/3/movie/999')
    assert.equal(missing.status, 404)
    assert.equal(missing.headers.get(ROUTE_HEADER), '1')
    for (status of [500, 0]) {
        const before = m.calls.length
        const r = await ask(m.handle, '/tmdb/raw/3/movie/5')
        assert.equal(r.status, 503)
        assert.equal(r.headers.get(ROUTE_HEADER), '1')
        assert.ok(Number(r.headers.get('retry-after')) > 0)
        // One more try after a second, then give up.
        assert.equal(m.calls.length - before, 2)
    }
    assert.ok(![...m.cache.keys()].some((k) => k.includes('/movie/5')))
})

test('a body that is not JSON (a page in the way) is a 503, not passed on or kept', async () => {
    const m = mock(() => new Response('<html>blocked</html>', { headers: { 'content-type': 'text/html' } }))
    const r = await ask(m.handle, '/tmdb/raw/3/movie/2')
    assert.equal(r.status, 503)
    assert.equal(m.cache.size, 0)
})

test("TMDB refusing the server's key is a 503 for a while, never a 401 the app would take for its own key", async () => {
    const m = mock(() => j({ success: false, status_code: 7 }, 401))
    const r = await ask(m.handle, '/tmdb/raw/3/movie/2')
    assert.equal(r.status, 503)
    assert.equal((await ask(m.handle, '/tmdb/raw/3/movie/3')).status, 503)
    assert.equal(m.calls.length, 1)
})

test("TMDB's 429 pauses the route for the time it names, answered as a marked 429", async () => {
    const m = mock(() => j({}, 429, { 'retry-after': '7' }))
    const r = await ask(m.handle, '/tmdb/raw/3/movie/2')
    assert.equal(r.status, 429)
    assert.equal(r.headers.get('retry-after'), '7')
    const again = await ask(m.handle, '/tmdb/raw/3/movie/3')
    assert.equal(again.status, 429)
    assert.equal(m.calls.length, 1)
    m.clock.t += 8_000
    await ask(m.handle, '/tmdb/raw/3/movie/3')
    assert.equal(m.calls.length, 2)
})

test('without a key the route says so with a 503 and asks nobody', async () => {
    const m = mock(() => j({}))
    const r = await ask(m.handle, '/tmdb/raw/3/movie/2', {}, {})
    assert.equal(r.status, 503)
    assert.equal(r.headers.get(ROUTE_HEADER), '1')
    assert.equal(m.calls.length, 0)
})

test('each client address has an allowance; above it a quiet 429, while another address goes on', async () => {
    const m = mock(() => j({}))
    for (let i = 0; i < RAW_LIMIT.capacity; i++) assert.equal((await ask(m.handle, `/tmdb/raw/3/movie/${i + 1}`)).status, 200)
    const over = await ask(m.handle, '/tmdb/raw/3/movie/9999')
    assert.equal(over.status, 429)
    assert.equal(over.headers.get(ROUTE_HEADER), '1')
    assert.ok(Number(over.headers.get('retry-after')) >= 1)
    assert.equal(m.calls.length, RAW_LIMIT.capacity)
    const other = await ask(m.handle, '/tmdb/raw/3/movie/9999', { headers: { 'cf-connecting-ip': '198.51.100.1' } })
    assert.equal(other.status, 200)
    // The allowance comes back with time.
    m.clock.t += 2_000
    assert.equal((await ask(m.handle, '/tmdb/raw/3/movie/9998')).status, 200)
})

test('a kept answer uses up no allowance, and is still given to a caller who has used it all', async () => {
    const m = mock(() => j({}))
    for (let i = 0; i < RAW_LIMIT.capacity * 2; i++) assert.equal((await ask(m.handle, '/tmdb/raw/3/movie/1')).status, 200)
    for (let i = 1; i < RAW_LIMIT.capacity; i++) assert.equal((await ask(m.handle, `/tmdb/raw/3/movie/${i + 1}`)).status, 200)
    assert.equal((await ask(m.handle, '/tmdb/raw/3/movie/9999')).status, 429)
    assert.equal((await ask(m.handle, '/tmdb/raw/3/movie/1')).status, 200)
    assert.equal(m.calls.length, RAW_LIMIT.capacity)
})

test('the allowance comes back four calls a second, and Retry-After says when the next one is due', async () => {
    const m = mock(() => j({}))
    let id = 0
    const next = () => ask(m.handle, `/tmdb/raw/3/movie/${++id}`)
    for (let i = 0; i < RAW_LIMIT.capacity; i++) await next()
    const over = await next()
    assert.equal(over.status, 429)
    assert.equal(over.headers.get('retry-after'), '1')
    m.clock.t += 1_000
    for (let i = 0; i < 4; i++) assert.equal((await next()).status, 200)
    assert.equal((await next()).status, 429)
})

test("a flood of kept answers is still bounded, over the raw and picture routes together", async () => {
    const m = mock(() => j({}))
    for (let i = 0; i < APP_ASKS_LIMIT.capacity; i++) assert.equal((await ask(m.handle, '/tmdb/raw/3/movie/1')).status, 200)
    for (const path of ['/tmdb/raw/3/movie/1', '/tmdb/img/w342/abcdefgh12.jpg']) {
        const over = await ask(m.handle, path)
        assert.equal(over.status, 429)
        assert.equal(over.headers.get('retry-after'), '1')
    }
    assert.equal(m.calls.length, 1)
    m.clock.t += 1_000
    assert.equal((await ask(m.handle, '/tmdb/raw/3/movie/1')).status, 200)
})

test('an IPv6 client is counted by its /64', () => {
    const of = (ip: string) => clientOf(new Request(ORIGIN, { headers: { 'cf-connecting-ip': ip } }))
    assert.equal(of('2001:db8:1:2:aaaa::1'), of('2001:db8:1:2:bbbb:cccc:dddd:eeee'))
    assert.notEqual(of('2001:db8:1:2::1'), of('2001:db8:1:3::1'))
    assert.equal(of('2001:db8::1'), '2001:db8:0:0::/64')
    assert.equal(of('203.0.113.7'), '203.0.113.7')
    assert.equal(clientOf(new Request(ORIGIN)), 'unknown')
})

test('garbage is turned away before TMDB is asked: unknown paths, path tricks, bad values, huge queries, bad methods', async () => {
    const m = mock(() => j({}))
    const refused: [string, number][] = [
        ['/tmdb/raw/3/', 404],
        ['/tmdb/raw/3/account', 404],
        ['/tmdb/raw/3/authentication/token/new', 404],
        ['/tmdb/raw/3/movie/2/account_states', 404],
        ['/tmdb/raw/3/movie/2/rating', 404],
        ['/tmdb/raw/3/list/1', 404],
        ['/tmdb/raw/3/movie/abc', 404],
        ['/tmdb/raw/3/movie/1234567890', 404],
        ['/tmdb/raw/3/movie/2/', 404],
        ['/tmdb/raw/3/movie/2%2F..%2F..%2Faccount', 404],
        ['/tmdb/raw/3/movie/%2e%2e/account', 404],
        ['/tmdb/raw/3/../../tmdb/raw/3/account', 404],
        ['/tmdb/raw/3/find/nm0000001', 404],
        ['/tmdb/raw/3/tv/episode_group/../../account', 404],
        ['/tmdb/raw/3/search/movie', 400],
        ['/tmdb/raw/3/search/movie?query=', 400],
        ['/tmdb/raw/3/search/movie?query=' + 'a'.repeat(201), 400],
        ['/tmdb/raw/3/search/movie?query=x&include_adult=true', 400],
        ['/tmdb/raw/3/search/movie?query=x&year=20222', 400],
        ['/tmdb/raw/3/movie/2?language=../../x', 400],
        ['/tmdb/raw/3/movie/2?append_to_response=account_states', 400],
        ['/tmdb/raw/3/movie/2?append_to_response=' + Array.from({ length: 21 }, (_, i) => `season/${i}`).join(','), 400],
        ['/tmdb/raw/3/movie/2?include_image_language=<script>', 400],
        ['/tmdb/raw/3/find/tt0111161?external_source=tvdb_id', 400],
        ['/tmdb/raw/3/find/71663?external_source=imdb_id', 400],
        ['/tmdb/raw/3/find/71663', 400],
        ['/tmdb/raw/3/find/12345678901?external_source=tvdb_id', 404],
        ['/tmdb/raw/3/find/-1?external_source=tvdb_id', 404],
        ['/tmdb/raw/3/search/movie?query=x&pad=' + 'b'.repeat(5_000), 414],
    ]
    for (const [path, status] of refused) {
        const r = await ask(m.handle, path)
        assert.equal(r.status, status, path)
    }
    for (const method of ['POST', 'PUT', 'DELETE', 'HEAD', 'OPTIONS']) {
        assert.equal((await ask(m.handle, '/tmdb/raw/3/movie/2', { method })).status, 405, method)
    }
    // Another site's page may not spend the key.
    assert.equal((await ask(m.handle, '/tmdb/raw/3/movie/2', { headers: { 'sec-fetch-site': 'cross-site' } })).status, 403)
    assert.equal(m.calls.length, 0)
})

test('the picture route takes the apps sizes and PNG logos, keeps each picture at the edge and asks TMDB once', async () => {
    const m = mock((u) => (u.pathname.startsWith('/t/p/') ? new Response('bytes', { headers: { 'content-type': u.pathname.endsWith('.png') ? 'image/png' : 'image/jpeg' } }) : new Response('', { status: 404 })))
    for (const size of ['w92', 'w154', 'w185', 'w300', 'w342', 'w500', 'w780', 'w1280']) {
        const r = await ask(m.handle, `/tmdb/img/${size}/abcdefgh12.jpg`)
        assert.equal(r.status, 200, size)
        assert.equal(r.headers.get(ROUTE_HEADER), '1')
    }
    const logo = await ask(m.handle, '/tmdb/img/w500/logoabcdefgh.png')
    assert.equal(logo.headers.get('content-type'), 'image/png')
    const before = m.calls.length
    const again = await ask(m.handle, '/tmdb/img/w500/logoabcdefgh.png')
    assert.equal(await again.text(), 'bytes')
    assert.equal(m.calls.length, before)
    assert.equal((await ask(m.handle, '/tmdb/img/original/abcdefgh12.jpg')).status, 404)
    assert.equal((await ask(m.handle, '/tmdb/img/w342/abcdefgh12.svg')).status, 404)
    assert.equal((await ask(m.handle, '/tmdb/img/w342/..%2F..%2Fabcdefgh12.jpg')).status, 404)
    assert.ok(m.calls.every((c) => new URL(c.url).hostname === 'image.tmdb.org' && !new URL(c.url).search))
})

test('the picture route has an allowance per client too', async () => {
    const m = mock(() => new Response('bytes', { headers: { 'content-type': 'image/jpeg' } }))
    for (let i = 0; i < IMAGE_LIMIT.capacity; i++) await ask(m.handle, `/tmdb/img/w342/abcdefgh${i}.jpg`)
    const over = await ask(m.handle, '/tmdb/img/w342/zzzzzzzz12.jpg')
    assert.equal(over.status, 429)
    assert.ok(Number(over.headers.get('retry-after')) >= 1)
    // A kept picture costs nothing.
    assert.equal((await ask(m.handle, '/tmdb/img/w342/abcdefgh0.jpg')).status, 200)
})
