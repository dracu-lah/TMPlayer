// Who may spend our quota: a page of another origin is refused, our own pages and the apps (which
// send no Origin) pass, and each address has an allowance for the calls that reach a service.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createHandler, ANIME_LIMIT, EXTRAS_LIMIT, OMDB_LIMIT, POSTER_LIMIT, SEARCH_LIMIT, SKIP_LIMIT, type Deps } from './handler.ts'

const ORIGIN = 'https://web.tmplayer.org'
const ENV = { TMDB_API_KEY: 'server-key-123', OMDB_API_KEY: 'omdb-key' }

function world(cached = true) {
    const cache = new Map<string, Response>()
    const clock = { t: 1_000_000 }
    const calls: string[] = []
    const deps: Deps = {
        fetch: async (request) => {
            calls.push(request.url)
            const body = request.url.includes('omdbapi') ? { Response: 'True', imdbRating: '8.0' } : { results: [] }
            return new Response(JSON.stringify(body))
        },
        cache: cached ? { match: async (r) => cache.get(r.url)?.clone(), put: async (r, res) => void cache.set(r.url, res) } : undefined,
        now: () => clock.t,
        sleep: async (ms) => void (clock.t += ms),
    }
    const handle = createHandler(deps)
    const get = (path: string, headers: Record<string, string> = {}, base = ORIGIN) =>
        handle(new Request(base + path, { headers: { 'cf-connecting-ip': '203.0.113.7', ...headers } }), ENV)
    return { clock, calls, get }
}

const poster = (n: number) => `/tmdb/poster?k=film&t=Clap${n}&y=2022`

test('an Origin that is not ours is refused on every route, and nothing is asked', async () => {
    const w = world()
    const paths = [poster(1), '/tmdb/search?k=film&t=x', '/tmdb/extras?k=film&id=2', '/tmdb/anime?id=1', '/tmdb/skip?id=1&e=1', '/tmdb/omdb/tt0111161', '/tmdb/raw/3/movie/2', '/tmdb/tvmaze/shows/1']
    const foreign = ['https://player.example', 'http://web.tmplayer.org', 'https://web.tmplayer.org.evil.example', 'http://localhost:8091', 'file://', 'null', '']
    for (const origin of foreign) {
        for (const path of paths) {
            const r = await w.get(path, { Origin: origin })
            assert.equal(r.status, 403, `${origin} ${path}`)
            assert.equal(r.headers.get('cache-control'), 'no-store')
            assert.equal(r.headers.get('access-control-allow-origin'), null)
        }
    }
    assert.equal(w.calls.length, 0)
})

test('our own pages and the apps pass', async () => {
    const w = world()
    // The apps, released ones too: no Origin, no Sec-Fetch-Site.
    for (const path of [poster(1), '/tmdb/omdb/tt0111161', '/tmdb/raw/3/search/movie?query=Clap']) {
        assert.equal((await w.get(path, { 'User-Agent': 'TMPlayer/1.29.12' })).status, 200, path)
    }
    // The web player, and the TV packages, which open it.
    assert.equal((await w.get(poster(2), { Origin: ORIGIN, 'Sec-Fetch-Site': 'same-origin' })).status, 200)
    // A preview deployment, `pnpm dev`, and a TV pointed at this computer: the page's origin is the server's.
    for (const base of ['https://abc.tmplayer-web.pages.dev', 'http://localhost:8091', 'http://10.0.0.5:8092']) {
        assert.equal((await w.get(poster(3), { Origin: base }, base)).status, 200, base)
    }
    // A browser that hides our own page's origin still says where the request came from.
    assert.equal((await w.get(poster(4), { Origin: 'null', 'Sec-Fetch-Site': 'same-origin' })).status, 200)
    assert.equal((await w.get(poster(5), { Origin: 'null', 'Sec-Fetch-Site': 'same-site' })).status, 403)
})

const limited = [
    ['poster', POSTER_LIMIT, poster, 429],
    ['search', SEARCH_LIMIT, (n: number) => `/tmdb/search?k=film&t=x${n}`, 429],
    ['extras', EXTRAS_LIMIT, (n: number) => `/tmdb/extras?k=film&id=${n + 1}`, 429],
    ['anime', ANIME_LIMIT, (n: number) => `/tmdb/anime?id=${n + 1}`, 429],
    ['skip', SKIP_LIMIT, (n: number) => `/tmdb/skip?id=${n + 1}&e=1`, 429],
    // Released apps read any 429 here as OMDb's day being spent, and stop asking until midnight.
    ['omdb', OMDB_LIMIT, (n: number) => `/tmdb/omdb/tt${1_000_000 + n}`, 503],
] as const

for (const [name, limit, path, status] of limited) {
    test(`${name}: an address has an allowance, which comes back`, async () => {
        const w = world(false)
        const over429 = async (r: Response) => r.status === status && (await r.clone().text()).includes('too many requests')
        for (let n = 0; n < limit.capacity; n++) {
            assert.equal(await over429(await w.get(path(n))), false, `${n}`)
            // A retry's sleep moves the mocked clock: put back, so nothing refills while counting.
            w.clock.t = 1_000_000
        }
        const asked = w.calls.length
        const over = await w.get(path(limit.capacity))
        assert.equal(over.status, status)
        assert.deepEqual(await over.json(), { error: 'too many requests' })
        assert.equal(over.headers.get('cache-control'), 'no-store')
        assert.ok(Number(over.headers.get('retry-after')) >= 1)
        assert.equal(w.calls.length, asked)
        // Another address is not held back.
        assert.equal(await over429(await w.get(path(limit.capacity), { 'cf-connecting-ip': '198.51.100.9' })), false)
        w.clock.t += 1000 / limit.perSecond
        assert.equal(await over429(await w.get(path(limit.capacity + 1))), false)
    })
}

test('an answer already kept costs nothing: a family reloading Home is not held back', async () => {
    const w = world()
    for (let n = 0; n < POSTER_LIMIT.capacity; n++) assert.equal((await w.get(poster(n))).status, 200)
    assert.equal((await w.get(poster(POSTER_LIMIT.capacity))).status, 429)
    for (let n = 0; n < POSTER_LIMIT.capacity; n++) assert.equal((await w.get(poster(n))).status, 200)
})
