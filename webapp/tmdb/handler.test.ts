// The poster worker over a mocked TMDB: the app's lookup order, what is cached and what is not, a
// throttle, a refused key, a missing key, and that the key is only ever sent to TMDB.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { commonsAddress, commonsLogoPath, createHandler, FOUND_TTL, IMAGE_HOSTS, MISS_TTL, type Deps } from './handler.ts'
import { MATCHER_VERSION } from './match.ts'

const KEY = 'test-key-123'
const ORIGIN = 'https://web.example'

interface Mock {
    calls: URL[]
    cache: Map<string, Response>
    deps: Deps
    clock: { t: number }
    /** The next answers by path prefix: a function of the request URL. */
    answer: (url: URL) => Response
}

function mock(answer: (url: URL) => Response): Mock {
    const m: Mock = { calls: [], cache: new Map(), clock: { t: 1_000_000 }, answer } as unknown as Mock
    m.deps = {
        fetch: async (request) => {
            const url = new URL(request.url)
            m.calls.push(url)
            return m.answer(url)
        },
        cache: {
            match: async (r) => m.cache.get(r.url)?.clone(),
            put: async (r, res) => void m.cache.set(r.url, res),
        },
        now: () => m.clock.t,
        sleep: async (ms) => void (m.clock.t += ms),
    }
    return m
}

const j = (body: unknown, status = 200, headers: Record<string, string> = {}) => new Response(JSON.stringify(body), { status, headers })
const get = (handle: ReturnType<typeof createHandler>, path: string, env: { TMDB_API_KEY?: string } = { TMDB_API_KEY: KEY }, headers: Record<string, string> = {}) =>
    handle(new Request(ORIGIN + path, { headers }), env)

const film = (id: number, title: string, year: number, poster: string | null = `/p${id}abcdefgh.jpg`, language = 'en') => ({
    id,
    title,
    overview: id === 2 ? ' A gentle giant of a rabbit. ' : '',
    backdrop_path: id === 2 ? '/b2abcdefghij.jpg' : null,
    original_title: title,
    release_date: `${year}-05-01`,
    poster_path: poster,
    original_language: language,
})
const show = (id: number, name: string, year: number) => ({ id, name, original_name: name, first_air_date: `${year}-01-10`, poster_path: `/s${id}abcdefgh.jpg`, original_language: 'en' })

test('a film is found by its title and year and answered with the poster path', async () => {
    const m = mock((u) => (u.pathname.endsWith('/search/movie') ? j({ results: [film(1, 'Clap', 2021), film(2, 'Clap', 2022)] }) : j({}, 500)))
    const handle = createHandler(m.deps)
    const r = await get(handle, '/tmdb/poster?k=film&t=Clap&y=2022')
    assert.equal(r.status, 200)
    assert.deepEqual(await r.json(), { match: true, id: '2', kind: 'film', title: 'Clap', year: 2022, released: '2022-05-01', poster: '/p2abcdefgh.jpg', backdrop: '/b2abcdefghij.jpg', overview: 'A gentle giant of a rabbit.' })
    assert.equal(m.calls.length, 1)
    assert.equal(m.calls[0].searchParams.get('query'), 'Clap')
    assert.equal(m.calls[0].searchParams.get('year'), '2022')
    assert.equal(m.calls[0].searchParams.get('language'), 'en-US')
    assert.match(r.headers.get('cache-control')!, new RegExp(`s-maxage=${FOUND_TTL}`))
})

test('the key goes to TMDB alone, never back to the page', async () => {
    const m = mock(() => j({ results: [film(2, 'Clap', 2022)] }))
    const handle = createHandler(m.deps)
    const r = await get(handle, '/tmdb/poster?k=film&t=Clap&y=2022')
    assert.ok(!(await r.text()).includes(KEY))
    assert.ok([...r.headers.values()].every((v) => !v.includes(KEY)))
    assert.ok(m.calls.every((u) => u.hostname === 'api.themoviedb.org'))
    assert.equal(m.calls[0].searchParams.get('api_key'), KEY)
})

test('a v4 read token goes as a bearer header', async () => {
    const token = 'x'.repeat(60)
    const seen: string[] = []
    const m = mock(() => j({ results: [film(2, 'Clap', 2022)] }))
    const inner = m.deps.fetch
    m.deps.fetch = (request) => (seen.push(request.headers.get('authorization') ?? ''), inner(request))
    const r = await get(createHandler(m.deps), '/tmdb/poster?k=film&t=Clap&y=2022', { TMDB_API_KEY: token })
    assert.equal(r.status, 200)
    assert.deepEqual(seen, [`Bearer ${token}`])
    assert.equal(m.calls[0].searchParams.get('api_key'), null)
})

test('a year one off is asked again without the year', async () => {
    const m = mock((u) => j({ results: u.searchParams.has('year') ? [] : [film(3, 'Festival Piece', 2021)] }))
    const r = await get(createHandler(m.deps), '/tmdb/poster?k=film&t=Festival+Piece&y=2022')
    const body = await r.json()
    assert.equal(body.match, true)
    assert.equal(m.calls.length, 2)
    assert.equal(m.calls[1].searchParams.has('year'), false)
})

test('a name with no episode is asked as a film and then as a show', async () => {
    const m = mock((u) => j({ results: u.pathname.endsWith('/search/tv') ? [show(9, 'Scam 1992', 2020)] : [] }))
    const r = await get(createHandler(m.deps), '/tmdb/poster?k=film&t=Scam+1992&y=2020')
    const body = await r.json()
    assert.deepEqual([body.match, body.kind], [true, 'show'])
    assert.deepEqual(m.calls.map((u) => u.pathname.split('/').pop()), ['movie', 'movie', 'tv'], 'the film with its year, without it, then the show')
    assert.equal(m.calls[2].searchParams.get('first_air_date_year'), '2020')
})

test('a show for a file that names its episode is trusted without a year', async () => {
    const m = mock(() => j({ results: [show(5, 'Harbour Notes', 2019)] }))
    const r = await get(createHandler(m.deps), '/tmdb/poster?k=show&t=Harbour+Notes&s=1')
    assert.equal((await r.json()).match, true)
    assert.equal(m.calls.length, 1)
    assert.ok(m.calls[0].pathname.endsWith('/search/tv'))
})

test('a film with no year to back it keeps the video\'s own picture', async () => {
    const m = mock(() => j({ results: [film(4, 'Night Train', 2019)] }))
    const r = await get(createHandler(m.deps), '/tmdb/poster?k=film&t=Night+Train')
    assert.deepEqual(await r.json(), { match: false })
    assert.match(r.headers.get('cache-control')!, new RegExp(`s-maxage=${MISS_TTL}`))
})

test('{tmdb-123} in the name fetches that title by id', async () => {
    const m = mock((u) => (u.pathname.endsWith('/movie/603') ? j(film(603, 'The Matrix', 1999)) : j({}, 404)))
    const r = await get(createHandler(m.deps), '/tmdb/poster?k=film&t=Matrix&y=1999&id=603')
    assert.equal((await r.json()).id, '603')
    const gone = await get(createHandler(mock(() => j({}, 404)).deps), '/tmdb/poster?k=film&t=Matrix&y=1999&id=1')
    assert.deepEqual(await gone.json(), { match: false })
})

test('an answer is kept and asked for once; the cache key is the cleaned title', async () => {
    const m = mock(() => j({ results: [film(2, 'Clap', 2022)] }))
    const handle = createHandler(m.deps)
    await get(handle, '/tmdb/poster?k=film&t=Clap&y=2022')
    const again = await get(handle, '/tmdb/poster?k=film&t=%20the+CLAP!&y=2022')
    assert.equal(again.headers.get('x-poster-cache'), 'hit')
    assert.equal((await again.json()).id, '2')
    assert.equal(m.calls.length, 1)
})

test('a miss is kept under the matcher version: an older one is asked again, a found answer is not versioned', async () => {
    const m = mock(() => j({ results: [] }))
    const handle = createHandler(m.deps)
    await get(handle, '/tmdb/poster?k=film&t=Nothing+Here&y=2022')
    const keys = [...m.cache.keys()]
    assert.equal(keys.length, 1)
    assert.match(keys[0] ?? '', new RegExp(`[?&]m=${MATCHER_VERSION}(&|$)`))
    const again = await get(handle, '/tmdb/poster?k=film&t=Nothing+Here&y=2022')
    assert.equal(again.headers.get('x-poster-cache'), 'hit')
    // A miss written by an older matcher sits under another key and is not read.
    const stale = mock(() => j({ results: [] }))
    const old = keys[0]?.replace(`m=${MATCHER_VERSION}`, `m=${MATCHER_VERSION - 1}`) ?? ''
    stale.cache.set(old, j({ match: false }))
    const r = await get(createHandler(stale.deps), '/tmdb/poster?k=film&t=Nothing+Here&y=2022')
    assert.equal(r.headers.get('x-poster-cache'), 'miss')
    const found = mock(() => j({ results: [film(2, 'Clap', 2022)] }))
    await get(createHandler(found.deps), '/tmdb/poster?k=film&t=Clap&y=2022')
    assert.ok([...found.cache.keys()].every((k) => !k.includes('m=')))
})

test('a server error is tried once more after a second, then not cached', async () => {
    let n = 0
    const m = mock(() => (n++ < 1 ? j({}, 500) : j({ results: [film(2, 'Clap', 2022)] })))
    const handle = createHandler(m.deps)
    const t0 = m.clock.t
    const r = await get(handle, '/tmdb/poster?k=film&t=Clap&y=2022')
    assert.equal(r.status, 200)
    assert.equal(m.clock.t - t0, 1000)
    const m2 = mock(() => j({}, 500))
    const bad = await get(createHandler(m2.deps), '/tmdb/poster?k=film&t=Clap&y=2022')
    assert.equal(bad.status, 503)
    assert.equal(bad.headers.get('cache-control'), 'no-store')
    assert.equal(m2.cache.size, 0)
})

test('a throttle pauses asking for the time TMDB names, and is not cached', async () => {
    const m = mock(() => j({}, 429, { 'Retry-After': '20' }))
    const handle = createHandler(m.deps)
    const first = await get(handle, '/tmdb/poster?k=film&t=Clap&y=2022')
    assert.equal(first.status, 503)
    assert.equal(first.headers.get('retry-after'), '20')
    const calls = m.calls.length
    const paused = await get(handle, '/tmdb/poster?k=film&t=Other&y=2020')
    assert.equal(paused.status, 503)
    assert.equal(m.calls.length, calls, 'nothing is asked while paused')
    m.clock.t += 21_000
    m.answer = () => j({ results: [film(2, 'Clap', 2022)] })
    assert.equal((await get(handle, '/tmdb/poster?k=film&t=Clap&y=2022')).status, 200)
    assert.equal(m.cache.size, 1)
})

test('a refused key is not asked with again for a day', async () => {
    const m = mock(() => j({}, 401))
    const handle = createHandler(m.deps)
    assert.equal((await get(handle, '/tmdb/poster?k=film&t=Clap&y=2022')).status, 503)
    const calls = m.calls.length
    assert.equal((await get(handle, '/tmdb/poster?k=film&t=Other&y=2020')).status, 503)
    assert.equal(m.calls.length, calls)
    m.clock.t += 24 * 3600 * 1000 + 1
    m.answer = () => j({ results: [film(2, 'Clap', 2022)] })
    assert.equal((await get(handle, '/tmdb/poster?k=film&t=Clap&y=2022')).status, 200)
})

test('without the secret every lookup is a 503 and TMDB is never asked', async () => {
    const m = mock(() => j({}))
    const r = await get(createHandler(m.deps), '/tmdb/poster?k=film&t=Clap&y=2022', {})
    assert.equal(r.status, 503)
    assert.equal(m.calls.length, 0)
})

test('bad questions, other sites and other methods are turned away', async () => {
    const m = mock(() => j({}))
    const handle = createHandler(m.deps)
    for (const q of ['', '?k=film', '?k=film&t=', '?k=movie&t=x', '?k=film&t=x&y=abc', '?k=film&t=x&id=-4', `?k=film&t=${'x'.repeat(201)}`]) {
        assert.equal((await get(handle, '/tmdb/poster' + q)).status, 400, q)
    }
    assert.equal((await get(handle, '/tmdb/poster?k=film&t=x', { TMDB_API_KEY: KEY }, { 'Sec-Fetch-Site': 'cross-site' })).status, 403)
    assert.equal((await handle(new Request(ORIGIN + '/tmdb/poster?k=film&t=x', { method: 'POST' }), { TMDB_API_KEY: KEY })).status, 405)
    assert.equal((await get(handle, '/tmdb/other')).status, 404)
    assert.equal(m.calls.length, 0)
})

test('the image route passes on jpeg, png and webp only', async () => {
    for (const [type, status] of [['image/jpeg', 200], ['image/png', 200], ['image/webp', 200], ['image/svg+xml', 503], ['text/html; charset=utf-8', 503], ['application/octet-stream', 503]] as const) {
        const handle = createHandler(mock(() => new Response('x', { headers: { 'content-type': type } })).deps)
        assert.equal((await get(handle, '/tmdb/img/w342/abcdefgh12.jpg')).status, status, type)
    }
})

test('posters come through the image route at the sizes the page uses, and nothing else does', async () => {
    const m = mock((u) => (u.pathname === '/t/p/w342/abcdefgh12.jpg' ? new Response('jpeg', { headers: { 'content-type': 'image/jpeg' } }) : new Response('', { status: 404 })))
    const handle = createHandler(m.deps)
    const ok = await get(handle, '/tmdb/img/w342/abcdefgh12.jpg')
    assert.equal(await ok.text(), 'jpeg')
    assert.equal(ok.headers.get('content-type'), 'image/jpeg')
    assert.match(ok.headers.get('cache-control')!, /immutable/)
    assert.equal((await get(handle, '/tmdb/img/original/abcdefgh12.jpg')).status, 404)
    assert.equal((await get(handle, '/tmdb/img/w342/..%2Fx.jpg')).status, 404)
    assert.equal((await get(handle, '/tmdb/img/w342/short.jpg')).status, 404)
    assert.equal((await get(handle, '/tmdb/img/w342/missingfile1.jpg')).status, 404)
    assert.ok(m.calls.every((u) => u.hostname === 'image.tmdb.org'))
    // No key is needed, or sent, for a picture.
    assert.equal((await get(handle, '/tmdb/img/w342/abcdefgh12.jpg', {})).status, 200)
    assert.ok(m.calls.every((u) => !u.search))
})

const FILM_PAGE = {
    id: 2,
    genres: [{ id: 16, name: 'Animation' }, { id: 35, name: 'Comedy' }],
    runtime: 24,
    vote_average: 6.46,
    vote_count: 3100,
    imdb_id: 'tt1254207',
    credits: {
        cast: [
            { name: 'Second', character: 'Frank', order: 1, profile_path: '/second0123.jpg' },
            { name: 'First', character: 'Big Buck', order: 0, profile_path: null },
        ],
        crew: [{ name: 'Sacha', job: 'Director' }, { name: 'Sacha', job: 'Director' }, { name: 'Someone', job: 'Editor' }],
    },
    videos: { results: [{ site: 'YouTube', key: 'teaser1', type: 'Teaser', official: true, iso_639_1: 'en', published_at: '2020-01-01' }, { site: 'YouTube', key: 'trailer1', type: 'Trailer', official: true, iso_639_1: 'en', published_at: '2019-01-01' }, { site: 'Vimeo', key: 'v', type: 'Trailer' }] },
    release_dates: { results: [{ iso_3166_1: 'US', release_dates: [{ certification: 'G', type: 3 }, { certification: 'PG', type: 4 }] }, { iso_3166_1: 'GB', release_dates: [{ certification: 'U', type: 3 }] }] },
}

test('the extras: genres, length, rating, age rating, directors, cast in order, the trailer on YouTube', async () => {
    const m = mock((u) => (u.pathname.endsWith('/movie/2') ? j(FILM_PAGE) : j({}, 500)))
    const r = await get(createHandler(m.deps), '/tmdb/extras?k=film&id=2&r=GB')
    assert.equal(r.status, 200)
    const body = await r.json()
    assert.deepEqual(body, {
        found: true,
        genres: ['Animation', 'Comedy'],
        runtime: 24,
        seasons: null,
        rating: 6.5,
        certification: 'U',
        directors: ['Sacha'],
        creators: [],
        cast: [{ name: 'First', role: 'Big Buck', photo: null }, { name: 'Second', role: 'Frank', photo: '/second0123.jpg' }],
        trailer: 'trailer1',
        ended: false,
        seasonList: [],
        next: null,
        imdb: 'tt1254207',
        logo: null,
        seasonGroup: null,
        listedSeasons: [],
        listedNext: null,
        groupsRead: true,
    })
    assert.match(m.calls[0].searchParams.get('append_to_response')!, /credits,videos,release_dates/)
    assert.match(r.headers.get('cache-control')!, new RegExp(`s-maxage=${FOUND_TTL}`))
})

test('too few votes say nothing: no rating', async () => {
    const m = mock(() => j({ ...FILM_PAGE, vote_count: 24 }))
    const body = await (await get(createHandler(m.deps), '/tmdb/extras?k=film&id=2')).json()
    assert.equal(body.rating, null)
    assert.equal(body.certification, 'G', 'the US one when the region has none given')
})

test('a show with an episode asks for the episode too, and a failed episode keeps the show', async () => {
    const page = { id: 9, genres: [], episode_run_time: [0, 45], number_of_seasons: 3, status: 'Ended', created_by: [{ name: 'Maker' }], aggregate_credits: { cast: [{ name: 'A', total_episode_count: 3, roles: [{ character: 'x', episode_count: 1 }, { character: 'y', episode_count: 2 }] }] }, content_ratings: { results: [{ iso_3166_1: 'US', rating: 'TV-14' }] }, external_ids: { imdb_id: 'tt1' } }
    const m = mock((u) => (u.pathname.endsWith('/episode/4') ? j({ name: 'The Lighthouse', overview: 'Words.', still_path: '/still01234.jpg' }) : j(page)))
    const handle = createHandler(m.deps)
    const body = await (await get(handle, '/tmdb/extras?k=show&id=9&s=1&e=4')).json()
    assert.deepEqual([body.runtime, body.seasons, body.ended, body.creators, body.certification, body.cast[0].role], [45, 3, true, ['Maker'], 'TV-14', 'y'])
    assert.deepEqual(body.episode, { name: 'The Lighthouse', overview: 'Words.', still: '/still01234.jpg' })
    const m2 = mock((u) => (u.pathname.endsWith('/episode/4') ? j({}, 404) : j(page)))
    const again = await (await get(createHandler(m2.deps), '/tmdb/extras?k=show&id=9&s=1&e=4')).json()
    assert.equal(again.found, true)
    assert.equal(again.episode, undefined)
})

test('extras: nothing is kept for a failure, a missing title is kept as a miss, the key stays in the worker', async () => {
    const down = mock(() => j({}, 500))
    const r = await get(createHandler(down.deps), '/tmdb/extras?k=film&id=2')
    assert.equal(r.status, 503)
    assert.equal(down.cache.size, 0)
    const gone = mock(() => j({}, 404))
    const g = await get(createHandler(gone.deps), '/tmdb/extras?k=film&id=2')
    assert.deepEqual(await g.json(), { found: false })
    assert.match(g.headers.get('cache-control')!, new RegExp(`s-maxage=${MISS_TTL}`))
    const ok = mock(() => j(FILM_PAGE))
    const h = createHandler(ok.deps)
    const first = await get(h, '/tmdb/extras?k=film&id=2')
    assert.ok(!(await first.text()).includes(KEY))
    await get(h, '/tmdb/extras?k=film&id=2')
    assert.equal(ok.calls.length, 1, 'the second answer comes from the cache')
    assert.equal((await get(h, '/tmdb/extras?k=film&id=abc')).status, 400)
    assert.equal((await get(createHandler(ok.deps), '/tmdb/extras?k=film&id=2', {})).status, 503)
})

test('an IMDb id in the words is found once and names the film, with the data\'s own title', async () => {
    const m = mock((u) => {
        if (u.pathname.endsWith('/find/tt0111161')) return j({ movie_results: [{ id: 278 }], tv_results: [] })
        if (u.pathname.endsWith('/movie/278')) return j(film(278, 'The Shawshank Redemption', 1994))
        return j({}, 500)
    })
    const handle = createHandler(m.deps)
    const r = await get(handle, '/tmdb/poster?k=film&t=clip&i=tt0111161')
    assert.equal(r.status, 200)
    const body = (await r.json()) as { match: boolean; title: string }
    assert.equal(body.match, true)
    assert.equal(body.title, 'The Shawshank Redemption')
    assert.equal(m.calls.filter((u) => u.pathname.includes('/find/')).length, 1)
    assert.equal(m.calls.filter((u) => u.pathname.includes('/search/')).length, 0)
})

test('an IMDb id TMDB does not know, or a malformed one, falls back to the title search', async () => {
    const m = mock((u) => (u.pathname.includes('/find/') ? j({ movie_results: [], tv_results: [] }) : u.pathname.endsWith('/search/movie') ? j({ results: [film(2, 'Clap', 2022)] }) : j({}, 500)))
    const handle = createHandler(m.deps)
    const r = await get(handle, '/tmdb/poster?k=film&t=Clap&y=2022&i=tt0000000')
    assert.equal(((await r.json()) as { id: string }).id, '2')
    const bad = await get(handle, '/tmdb/poster?k=film&t=Clap&y=2022&i=tt12')
    assert.equal(bad.status, 200)
    assert.equal(m.calls.filter((u) => u.pathname.includes('/find/')).length, 1)
})

// HX24: the chat's language hints (h=) reach the pick, and the cache key carries them only when present.
const bigg = () => [
    { ...show(1, 'Bigg Boss', 2017), original_language: 'ta' },
    { ...show(2, 'Bigg Boss', 2018), original_language: 'ml' },
    { ...show(3, 'Bigg Boss', 2017), original_language: 'te' },
    { ...show(4, 'Bigg Boss', 2013), original_language: 'kn' },
]
const biggAnswer = (u: URL) => (u.pathname.endsWith('/search/tv') ? j({ results: bigg() }) : j({}, 500))

test('h= breaks a tie between shows of one name toward the chat language', async () => {
    const plain = await get(createHandler(mock(biggAnswer).deps), '/tmdb/poster?k=show&t=Bigg+Boss&s=1')
    assert.equal(((await plain.json()) as { id: string }).id, '1')
    const hinted = await get(createHandler(mock(biggAnswer).deps), '/tmdb/poster?k=show&t=Bigg+Boss&s=1&h=ml')
    assert.equal(((await hinted.json()) as { id: string }).id, '2')
    // The file's own language word outweighs the chat's.
    const own = await get(createHandler(mock(biggAnswer).deps), '/tmdb/poster?k=show&t=Bigg+Boss&s=1&l=te&h=ml')
    assert.equal(((await own.json()) as { id: string }).id, '3')
})

test('garbage and huge h= are ignored, not an error', async () => {
    for (const h of ['', 'zzz', '%00', 'ml%2Cta%2Cte%2Chi%2Ckn', 'x'.repeat(50_000), '../..']) {
        const r = await get(createHandler(mock(biggAnswer).deps), `/tmdb/poster?k=show&t=Bigg+Boss&s=1&h=${h}`)
        assert.equal(r.status, 200, h)
    }
    // Only the first four codes count: the fifth (kn) is dropped, the answer is the ml show.
    const five = await get(createHandler(mock(biggAnswer).deps), '/tmdb/poster?k=show&t=Bigg+Boss&s=1&h=hi,hr,ml,fr,kn')
    assert.equal(((await five.json()) as { id: string }).id, '2')
    const none = await get(createHandler(mock(biggAnswer).deps), '/tmdb/poster?k=show&t=Bigg+Boss&s=1&h=kn')
    assert.equal(((await none.json()) as { id: string }).id, '4')
})

test('the cache key holds hints only when there are some, and a renamed chat asks again', async () => {
    const m = mock(biggAnswer)
    const handle = createHandler(m.deps)
    await get(handle, '/tmdb/poster?k=show&t=Bigg+Boss&s=1')
    const plainKeys = [...m.cache.keys()]
    assert.equal(plainKeys.length, 1)
    assert.ok(!plainKeys[0].includes('h='), 'the old key is unchanged when no hint is sent')
    assert.equal((await get(handle, '/tmdb/poster?k=show&t=Bigg+Boss&s=1&h=')).headers.get('x-poster-cache'), 'hit', 'an empty h is the old key')
    const hinted = await get(handle, '/tmdb/poster?k=show&t=Bigg+Boss&s=1&h=ml')
    assert.equal(hinted.headers.get('x-poster-cache'), 'miss')
    assert.equal((await get(handle, '/tmdb/poster?k=show&t=Bigg+Boss&s=1&h=ml')).headers.get('x-poster-cache'), 'hit')
    assert.equal((await get(handle, '/tmdb/poster?k=show&t=Bigg+Boss&s=1&h=ta')).headers.get('x-poster-cache'), 'miss', 'another chat name is another key')
})

test('one set of hints is one key: order and case do not matter, an invalid h is no hint, and a pick by id has none', async () => {
    const m = mock(biggAnswer)
    const handle = createHandler(m.deps)
    assert.equal((await get(handle, '/tmdb/poster?k=show&t=Bigg+Boss&s=1&h=ta,ml')).headers.get('x-poster-cache'), 'miss')
    assert.equal((await get(handle, '/tmdb/poster?k=show&t=Bigg+Boss&s=1&h=ml,ta')).headers.get('x-poster-cache'), 'hit')
    assert.equal((await get(handle, '/tmdb/poster?k=show&t=Bigg+Boss&s=1&h=ML,TA')).headers.get('x-poster-cache'), 'hit')
    assert.equal(m.cache.size, 1)
    const plain = createHandler(mock(biggAnswer).deps)
    await get(plain, '/tmdb/poster?k=show&t=Bigg+Boss&s=1')
    assert.equal((await get(plain, '/tmdb/poster?k=show&t=Bigg+Boss&s=1&h=zzz,%00')).headers.get('x-poster-cache'), 'hit', 'an invalid h is the key with no hint')
    // A pick by id names its title: hints never split its key.
    const tv = { id: 2, name: 'Bigg Boss', original_name: 'Bigg Boss', first_air_date: '2018-01-10', poster_path: '/s2abcdefgh.jpg', original_language: 'ml' }
    const picked = createHandler(mock((u) => (u.pathname.includes('/tv/') ? j(tv) : j({}, 404))).deps)
    await get(picked, '/tmdb/poster?k=show&t=Bigg+Boss&id=2&p=1')
    assert.equal((await get(picked, '/tmdb/poster?k=show&t=Bigg+Boss&id=2&p=1&h=ml')).headers.get('x-poster-cache'), 'hit')
})

test('a yearless film with d= verifies against TMDB runtime, caches per duration, and ignores garbage d=', async () => {
    const m = mock((u) => {
        if (u.pathname.endsWith('/search/movie')) return j({ results: [film(4, 'Night Train', 2019)] })
        if (u.pathname.endsWith('/movie/4')) return j({ ...film(4, 'Night Train', 2019), runtime: 116 })
        return j({ results: [] })
    })
    const handle = createHandler(m.deps)

    const matched = await get(handle, '/tmdb/poster?k=film&t=Night+Train&d=118')
    assert.equal((await matched.json()).match, true)

    // A short clip of the same name fails the runtime check and is kept under its own d= miss key.
    const wrongLen = await get(handle, '/tmdb/poster?k=film&t=Night+Train&d=45')
    assert.equal((await wrongLen.json()).match, false)

    // Re-asking d=118 still hits the cached match.
    const hit = await get(handle, '/tmdb/poster?k=film&t=Night+Train&d=118')
    assert.equal(hit.headers.get('x-poster-cache'), 'hit')
    assert.equal((await hit.json()).match, true)

    // Garbage d= is ignored cleanly rather than throwing or returning 400.
    for (const bad of ['0', '-5', 'abc', '99999999', '%00']) {
        const r = await get(handle, `/tmdb/poster?k=film&t=Night+Train&d=${bad}`)
        assert.equal(r.status, 200, bad)
        assert.equal((await r.json()).match, false)
    }
})

test('extras leaves include_image_language unfiltered, bridges AniList to TMDB clearlogos, and serves Commons P154 logos', async () => {
    const bouma = mock((u) =>
        u.pathname.endsWith('/tv/1733518')
            ? j({ id: 1733518, genres: [], images: { logos: [{ file_path: '/bouma_ml01.svg', iso_639_1: 'ml', aspect_ratio: 2.5, width: 500, height: 200, vote_average: 6, vote_count: 4 }] } })
            : j({}, 404),
    )
    const boumaBody = await (await get(createHandler(bouma.deps), '/tmdb/extras?k=show&id=1733518')).json()
    assert.equal(boumaBody.logo, '/bouma_ml01.png')
    assert.equal(bouma.calls[0].searchParams.has('include_image_language'), false)

    // AniList extras bridge via IdMapApi to TMDB /images when TMDB_API_KEY is configured.
    const ani = mock((u) => {
        if (u.hostname === 'graphql.anilist.co') {
            return j({ data: { Media: { idMal: 52991, genres: ['Fantasy'], averageScore: 91, duration: 24, characters: { edges: [] } } } })
        }
        if (u.hostname === 'arm.haglund.dev') return j({ myanimelist: 52991, themoviedb: 209867 })
        if (u.pathname.endsWith('/tv/209867/images')) {
            return j({ logos: [{ file_path: '/frieren_en.svg', iso_639_1: 'en', aspect_ratio: 2.8, width: 600, height: 214, vote_average: 8, vote_count: 5 }] })
        }
        return j({}, 404)
    })
    const aniBody = await (await get(createHandler(ani.deps), '/tmdb/extras?k=show&id=154587&a=1')).json()
    assert.equal(aniBody.logo, '/frieren_en.png')

    // Wikimedia Commons P154 allowlist and /wm/ image route.
    assert.ok(IMAGE_HOSTS.has('commons.wikimedia.org'))
    assert.ok(IMAGE_HOSTS.has('upload.wikimedia.org'))
    assert.equal(commonsLogoPath('http://commons.wikimedia.org/wiki/Special:FilePath/The%20Matrix%20logo.svg'), '/wm/The_Matrix_logo.svg')
    assert.equal(commonsLogoPath('File:RRR Logo.png'), '/wm/RRR_Logo.png')
    for (const bad of ['', null, 42, 'https://evil.example/wiki/Special:FilePath/a.svg', '../../etc/passwd.png', 'File:photo.jpg']) {
        assert.equal(commonsLogoPath(bad), null, String(bad))
    }
    assert.equal(commonsAddress('The_Matrix_logo.svg'), 'https://commons.wikimedia.org/wiki/Special:FilePath/The_Matrix_logo.svg?width=500')
    assert.equal(commonsAddress('../../etc/passwd.png'), null)

    const wm = mock((u) =>
        u.href === 'https://commons.wikimedia.org/wiki/Special:FilePath/The_Matrix_logo.svg?width=500'
            ? new Response('png-bytes', { headers: { 'content-type': 'image/png' } })
            : new Response('', { status: 404 }),
    )
    const wmHandle = createHandler(wm.deps)
    const wmOk = await get(wmHandle, '/tmdb/img/w500/wm/The_Matrix_logo.svg')
    assert.equal(wmOk.status, 200)
    assert.equal(await wmOk.text(), 'png-bytes')
    assert.equal((await get(wmHandle, '/tmdb/img/w342/wm/The_Matrix_logo.svg')).status, 404)
    assert.equal((await get(wmHandle, '/tmdb/img/w500/wm/..%2F..%2Fetc.png')).status, 404)
})

test('T1.14, T1.16 and T1.5 in handler: alternative_titles cap, stripped language retry, and runtime-backed spelling', async () => {
    // T1.14: Goblin S01E01 matches Guardian via tv/67915/alternative_titles, and raw route allows alternative_titles.
    const goblinMock = mock((u) => {
        if (u.pathname.endsWith('/search/tv')) return j({ results: [show(67915, 'Guardian: The Lonely and Great God', 2016)] })
        if (u.pathname.endsWith('/tv/67915/alternative_titles')) return j({ id: 67915, results: [{ iso_3166_1: 'KR', title: 'Goblin' }] })
        return j({}, 404)
    })
    const goblinHandle = createHandler(goblinMock.deps)
    const goblinBody = await (await get(goblinHandle, '/tmdb/poster?k=show&t=Goblin&s=1')).json()
    assert.equal(goblinBody.match, true)
    assert.equal(goblinBody.id, '67915')
    assert.equal((await get(goblinHandle, '/tmdb/raw/3/tv/67915/alternative_titles')).status, 200)

    // T1.14 cap: never more than 2 alternative_titles calls across 4 same-year candidates, and wrong year skipped.
    const capMock = mock((u) => {
        if (u.pathname.endsWith('/search/movie')) {
            return j({
                results: [
                    film(10, 'Wrong Year', 2012),
                    film(11, 'First', 2024),
                    film(12, 'Second', 2024),
                    film(13, 'Third', 2024),
                ],
            })
        }
        if (u.pathname.endsWith('/search/tv')) return j({ results: [] })
        if (u.pathname.endsWith('/alternative_titles')) return j({ titles: [{ title: u.pathname.includes('/13/') ? 'Secret Alias' : 'Other' }] })
        return j({}, 404)
    })
    const capBody = await (await get(createHandler(capMock.deps), '/tmdb/poster?k=film&t=Secret+Alias&y=2024')).json()
    assert.equal(capBody.match, false)
    assert.equal(capMock.calls.filter((u) => u.pathname.endsWith('/alternative_titles')).length, 2)
    assert.equal(capMock.calls.some((u) => u.pathname.includes('/10/alternative_titles')), false)

    // T1.16: stripped soft language word ("Johnny" + l=en, d=88) fails runtime on "Johnny" (130m) and retries "Johnny English" (88m).
    const langMock = mock((u) => {
        if (u.pathname.endsWith('/search/movie')) {
            const q = u.searchParams.get('query')
            if (q === 'Johnny') return j({ results: [film(500, 'Johnny', 2010)] })
            if (q === 'Johnny English') return j({ results: [film(9486, 'Johnny English', 2003)] })
            return j({ results: [] })
        }
        if (u.pathname.endsWith('/movie/500')) return j({ ...film(500, 'Johnny', 2010), runtime: 130 })
        if (u.pathname.endsWith('/movie/9486')) return j({ ...film(9486, 'Johnny English', 2003), runtime: 88 })
        if (u.pathname.endsWith('/search/tv')) return j({ results: [] })
        return j({}, 404)
    })
    const langBody = await (await get(createHandler(langMock.deps), '/tmdb/poster?k=film&t=Johnny&l=en&d=88')).json()
    assert.equal(langBody.match, true)
    assert.equal(langBody.id, '9486')

    // T1.5: yearless spelling variant ("Manjumel Boys") matches with d=135 and rejects with d=60 or no d=.
    const spellMock = mock((u) => {
        if (u.pathname.endsWith('/search/movie')) return j({ results: [film(1122, 'Manjummel Boys', 2024, '/mb12345678.jpg', 'ml')] })
        if (u.pathname.endsWith('/movie/1122')) return j({ ...film(1122, 'Manjummel Boys', 2024), runtime: 135 })
        if (u.pathname.endsWith('/search/tv')) return j({ results: [] })
        return j({}, 404)
    })
    const spellHandle = createHandler(spellMock.deps)
    assert.equal((await (await get(spellHandle, '/tmdb/poster?k=film&t=Manjumel+Boys')).json()).match, false)
    assert.equal((await (await get(spellHandle, '/tmdb/poster?k=film&t=Manjumel+Boys&d=60')).json()).match, false)
    assert.equal((await (await get(spellHandle, '/tmdb/poster?k=film&t=Manjumel+Boys&d=135')).json()).match, true)
})

test('fanart.tv route, extras clearlogo fallback for films and TVDB shows, image proxy and unconfigured degradation', async () => {
    assert.ok(IMAGE_HOSTS.has('assets.fanart.tv'))
    const FA_KEY = 'fa-secret-999'
    const m = mock((u) => {
        if (u.pathname.endsWith('/tv/1396')) {
            return j({ id: 1396, genres: [], external_ids: { tvdb_id: 81189 }, images: { logos: [] } })
        }
        if (u.pathname.endsWith('/tv/1396/external_ids')) {
            return j({ id: 1396, tvdb_id: 81189 })
        }
        if (u.hostname === 'webservice.fanart.tv' && u.pathname.endsWith('/v3/tv/81189')) {
            return j({ hdtvlogo: [{ url: 'https://assets.fanart.tv/fanart/tv/81189/hdtvlogo/show-clear.png', lang: 'en', likes: '10' }] })
        }
        if (u.href === 'https://assets.fanart.tv/fanart/tv/81189/hdtvlogo/show-clear.png') {
            return new Response('fanart-png', { headers: { 'content-type': 'image/png' } })
        }
        return new Response('', { status: 404 })
    })
    const handle = createHandler(m.deps)

    // Without FANART_API_KEY: /tmdb/extras still succeeds with logo: null (short browser max-age), and /tmdb/fanart answers configured: false.
    const unconfExtrasRes = await handle(new Request(ORIGIN + '/tmdb/extras?k=show&id=1396'), { TMDB_API_KEY: KEY })
    assert.match(unconfExtrasRes.headers.get('cache-control') ?? '', /max-age=300\b/)
    const unconfExtras = await unconfExtrasRes.json()
    assert.equal(unconfExtras.logo, null)
    const unconfRoute = await (await handle(new Request(ORIGIN + '/tmdb/fanart?k=show&id=1396'), { TMDB_API_KEY: KEY })).json()
    assert.deepEqual(unconfRoute, { url: null, configured: false })

    // When fanart.tv is transiently unavailable (503) or its key is refused (401), /tmdb/extras does not cache logo: null at the edge.
    let fanartStatus = 503
    const flaky = mock((u) => {
        if (u.pathname.endsWith('/tv/1396')) {
            return j({ id: 1396, genres: [], external_ids: { tvdb_id: 81189 }, images: { logos: [] } })
        }
        if (u.hostname === 'graphql.anilist.co') {
            return j({ data: { Media: { idMal: 52991, genres: ['Fantasy'], averageScore: 91, duration: 24, characters: { edges: [] } } } })
        }
        if (u.hostname === 'arm.haglund.dev') return j({ myanimelist: 52991, themoviedb: 1396 })
        if (u.pathname.endsWith('/tv/1396/images')) return j({ logos: [] })
        if (u.pathname.endsWith('/tv/1396/external_ids')) return j({ id: 1396, tvdb_id: 81189 })
        if (u.hostname === 'webservice.fanart.tv') return j({}, fanartStatus)
        return new Response('', { status: 404 })
    })
    const flakyHandle = createHandler(flaky.deps)
    const flakyTmdb = await flakyHandle(new Request(ORIGIN + '/tmdb/extras?k=show&id=1396'), { TMDB_API_KEY: KEY, FANART_API_KEY: FA_KEY })
    assert.equal(flakyTmdb.headers.get('cache-control'), 'no-store')
    assert.equal((await flakyTmdb.json()).logo, null)
    const flakyAni = await flakyHandle(new Request(ORIGIN + '/tmdb/extras?k=show&id=154587&a=1'), { TMDB_API_KEY: KEY, FANART_API_KEY: FA_KEY })
    assert.equal(flakyAni.headers.get('cache-control'), 'no-store')
    fanartStatus = 401
    flaky.clock.t += 60_000
    const refusedTmdb = await flakyHandle(new Request(ORIGIN + '/tmdb/extras?k=show&id=1396'), { TMDB_API_KEY: KEY, FANART_API_KEY: FA_KEY })
    assert.equal(refusedTmdb.headers.get('cache-control'), 'no-store')
    assert.equal([...flaky.cache.keys()].filter((k) => k.includes('/tmdb/extras')).length, 0)

    // With FANART_API_KEY: /tmdb/extras resolves external_ids.tvdb_id -> fanart hdtvlogo -> /fa/... path, served by /tmdb/img/w500/fa/...
    const withFa = await (await handle(new Request(ORIGIN + '/tmdb/extras?k=show&id=1396'), { TMDB_API_KEY: KEY, FANART_API_KEY: FA_KEY })).json()
    assert.equal(withFa.logo, '/fa/tv/81189/hdtvlogo/show-clear.png')
    const imgRes = await handle(new Request(ORIGIN + `/tmdb/img/w500${withFa.logo}`), {})
    assert.equal(imgRes.status, 200)
    assert.equal(await imgRes.text(), 'fanart-png')
    assert.equal((await handle(new Request(ORIGIN + `/tmdb/img/w342${withFa.logo}`), {})).status, 404)

    // Direct /tmdb/fanart route for Kotlin apps bridges show TMDB id -> TVDB id -> fanart URL and never leaks FA_KEY.
    const directRes = await handle(new Request(ORIGIN + '/tmdb/fanart?k=show&id=1396&lang=en'), { TMDB_API_KEY: KEY, FANART_API_KEY: FA_KEY })
    const directText = await directRes.text()
    assert.ok(!directText.includes(FA_KEY))
    assert.deepEqual(JSON.parse(directText), { url: 'https://assets.fanart.tv/fanart/tv/81189/hdtvlogo/show-clear.png', configured: true })
})

test('a show answers with its first day, and junk where a date stands is left out', async () => {
    const ok = mock(() => j({ results: [show(5, 'Harbour Notes', 2019)] }))
    assert.equal((await (await get(createHandler(ok.deps), '/tmdb/poster?k=show&t=Harbour+Notes&s=1')).json()).released, '2019-01-10')
    for (const date of ['', '2019', '2019-02-30', '9999-99-99', '2019-01-10abcdefghij', 7, null]) {
        const m = mock(() => j({ results: [{ ...show(5, 'Harbour Notes', 2019), first_air_date: date }] }))
        const body = await (await get(createHandler(m.deps), '/tmdb/poster?k=show&t=Harbour+Notes&s=1')).json()
        assert.equal(body.match, true)
        assert.ok(!('released' in body), String(date))
    }
})

test('the picker carries each title\u2019s day', async () => {
    const m = mock((u) => j({ results: u.pathname.endsWith('/search/movie') ? [film(2, 'Clap', 2022)] : [] }))
    const { choices } = await (await get(createHandler(m.deps), '/tmdb/search?k=film&t=Clap&y=2022')).json()
    assert.equal(choices[0].released, '2022-05-01')
})
