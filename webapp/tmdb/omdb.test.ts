// /tmdb/omdb/<imdb id> over a mocked OMDb: the id check, edge cache then D1 then OMDb, an unknown title
// kept 7 days, the spent-day flag, no key, failures never kept, and garbage bodies.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { createHandler } from './handler.ts'
import { OMDB_FOUND_TTL, OMDB_MISS_TTL, readOmdb, untilMidnightUtc, validOmdbId, type OmdbD1 } from './omdb.ts'

const ORIGIN = 'https://web.example'
const ID = 'tt0111161'
const GOOD = { Response: 'True', Title: 'Ignored', Plot: 'Ignored', imdbRating: '9.3', imdbVotes: '2,900,000', Metascore: '82', Ratings: [{ Source: 'Rotten Tomatoes', Value: '89%' }] }
const SLIM = { Response: 'True', imdbRating: '9.3', imdbVotes: '2,900,000', Metascore: '82', Ratings: [{ Source: 'Rotten Tomatoes', Value: '89%' }] }
const LIMIT = { Response: 'False', Error: 'Request limit reached!' }

function setup(answer: () => Response | Promise<Response>, withKv = true, t = Date.UTC(2026, 11, 12, 22, 0, 0)) {
    const calls: URL[] = []
    const edge = new Map<string, Response>()
    const rows = new Map<string, { json: string; expires: number }>()
    const pending: Promise<unknown>[] = []
    const puts: string[] = []
    const store: OmdbD1 = {
        prepare: (q) => ({
            run: async () => undefined,
            bind: (...v) => ({
                run: async () => {
                    puts.push(q)
                    rows.set(String(v[0]), { json: String(v[1]), expires: Number(v[2]) })
                },
                first: async <T,>() => {
                    const r = rows.get(String(v[0]))
                    return (r && r.expires > Number(v[1]) ? { json: r.json } : null) as T | null
                },
            }),
        }),
    }
    const handle = createHandler({
        fetch: async (r) => {
            calls.push(new URL(r.url))
            return answer()
        },
        cache: {
            match: async (r) => edge.get(r.url)?.clone(),
            put: async (r, res) => void edge.set(r.url, res),
        },
        now: () => t,
        later: (w) => void pending.push(w),
    })
    const env = (key: string | undefined = 'omdb-key') => ({ OMDB_API_KEY: key, ...(withKv ? { RESOLVE_DB: store as never } : {}) })
    const ask = async (id = ID, key?: string) => {
        const r = await handle(new Request(`${ORIGIN}/tmdb/omdb/${id}`), env(key))
        await Promise.all(pending.splice(0))
        return r
    }
    return { calls, edge, rows, puts, ask, env, t }
}
const j = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status })

test('a good id is asked of OMDb with the key, answered slim and kept 30 days in both caches', async () => {
    const s = setup(() => j(GOOD))
    const r = await s.ask()
    assert.equal(r.status, 200)
    assert.deepEqual(await r.json(), SLIM)
    assert.equal(r.headers.get('X-Poster-Cache'), 'miss')
    assert.match(r.headers.get('cache-control')!, new RegExp(`s-maxage=${OMDB_FOUND_TTL}`))
    assert.equal(s.calls.length, 1)
    assert.equal(s.calls[0].searchParams.get('i'), ID)
    assert.equal(s.calls[0].searchParams.get('apikey'), 'omdb-key')
    assert.equal(s.rows.get(ID)?.expires, Math.floor(s.t / 1000) + OMDB_FOUND_TTL)
    assert.ok(s.edge.has(`${ORIGIN}/tmdb/omdb/${ID}`))
})

test('the key never goes back to the caller', async () => {
    const s = setup(() => j(GOOD))
    assert.ok(!(await (await s.ask()).text()).includes('omdb-key'))
})

test('an edge cache hit skips OMDb and D1', async () => {
    const s = setup(() => j(GOOD))
    await s.ask()
    s.rows.clear()
    const r = await s.ask()
    assert.equal(r.headers.get('X-Poster-Cache'), 'hit')
    assert.deepEqual(await r.json(), SLIM)
    assert.equal(s.calls.length, 1)
})

test('a D1 hit skips OMDb and fills the edge cache', async () => {
    const s = setup(() => j(GOOD))
    await s.ask()
    s.edge.clear()
    const r = await s.ask()
    assert.equal(r.headers.get('X-Poster-Cache'), 'hit')
    assert.deepEqual(await r.json(), SLIM)
    assert.equal(s.calls.length, 1)
    assert.ok(s.edge.has(`${ORIGIN}/tmdb/omdb/${ID}`))
})

test('without the D1 binding the edge cache works alone', async () => {
    const s = setup(() => j(GOOD), false)
    assert.equal((await s.ask()).status, 200)
    assert.equal((await s.ask()).headers.get('X-Poster-Cache'), 'hit')
    assert.equal(s.calls.length, 1)
})

test('an unknown title is kept 7 days', async () => {
    const s = setup(() => j({ Response: 'False', Error: 'Incorrect IMDb ID.' }))
    const r = await s.ask()
    assert.equal(r.status, 200)
    assert.equal((await r.json() as { Response: string }).Response, 'False')
    assert.match(r.headers.get('cache-control')!, new RegExp(`s-maxage=${OMDB_MISS_TTL}`))
    assert.equal(s.rows.get(ID)?.expires, Math.floor(s.t / 1000) + OMDB_MISS_TTL)
    await s.ask()
    assert.equal(s.calls.length, 1)
})

test('bad ids are 400 and OMDb is never asked', async () => {
    const s = setup(() => j(GOOD))
    for (const bad of ['', 'tt123', 'tt12345678901', 'TT0111161', 'tt0111161x', 'tt0111161%2Fx', '0111161', '..%2F..', 'tt0111161/extra', 'tt01111a1']) {
        assert.equal((await s.ask(bad)).status, 400, bad)
    }
    assert.equal(s.calls.length, 0)
    assert.ok(validOmdbId('tt0111161') && validOmdbId('tt1234567890'))
})

test('no key answers 503 and asks nobody', async () => {
    const s = setup(() => j(GOOD))
    const handle = createHandler({ fetch: async () => j(GOOD), now: () => 0 })
    const r = await handle(new Request(`${ORIGIN}/tmdb/omdb/${ID}`), {})
    assert.equal(r.status, 503)
    assert.equal(s.calls.length, 0)
})

test('a refused key answers 503 and is not kept', async () => {
    const s = setup(() => j({ Response: 'False', Error: 'Invalid API key!' }, 401))
    const r = await s.ask()
    assert.equal(r.status, 503)
    assert.equal(s.rows.size, 0)
    assert.equal(s.edge.size, 0)
})

test('a spent day sets the flag, answers 429 until midnight UTC and stops asking OMDb', async () => {
    const s = setup(() => j(LIMIT, 401))
    const r = await s.ask()
    assert.equal(r.status, 429)
    assert.equal(r.headers.get('Retry-After'), String(2 * 3600))
    assert.ok(s.edge.has(`${ORIGIN}/tmdb/omdb-spent:2026-12-12`))
    assert.equal(s.rows.size, 0)
    assert.equal((await s.ask('tt7654321')).status, 429)
    assert.equal(s.calls.length, 1)
    assert.equal(s.rows.has(ID), false)
})

test('a cached title is still answered on a spent day', async () => {
    const s = setup(() => j(GOOD))
    await s.ask()
    s.edge.set(`${ORIGIN}/tmdb/omdb-spent:2026-12-12`, new Response('{}'))
    assert.equal((await s.ask()).status, 200)
})

test('a spent day works without D1 too, through the edge cache', async () => {
    const s = setup(() => j(LIMIT), false)
    assert.equal((await s.ask()).status, 429)
    assert.equal((await s.ask('tt7654321')).status, 429)
    assert.equal(s.calls.length, 1)
})

test('the flag is per UTC day', () => {
    assert.equal(untilMidnightUtc(Date.UTC(2026, 11, 12, 23, 59, 59)), 1)
    assert.equal(untilMidnightUtc(Date.UTC(2026, 11, 12, 0, 0, 0)), 86400)
})

test('a 5xx, a network error and garbage bodies are 502 and never kept', async () => {
    const bodies: (() => Response | Promise<Response>)[] = [
        () => new Response('upstream down', { status: 503 }),
        () => j({ Response: 'True' }, 500),
        () => new Response('<html>', { status: 200 }),
        () => new Response('', { status: 200 }),
        () => j(null),
        () => j([]),
        () => j('x'),
        () => j({}),
        () => j({ Response: 'Maybe' }),
        () => j({ Response: 'False', Error: 7 }),
        () => j({ Response: 'False', Error: 'Something odd' }),
        () => new Response('x'.repeat(200_000), { status: 200 }),
        () => {
            throw new Error('offline')
        },
    ]
    for (const body of bodies) {
        const s = setup(body)
        assert.equal((await s.ask()).status, 502)
        assert.equal(s.rows.size, 0)
        assert.equal(s.edge.size, 0)
    }
})

test('an oversized body is refused by its length or by the stream, and the stream is cancelled', async () => {
    const huge = new Response('x'.repeat(10), { headers: { 'content-length': '200000' } })
    assert.equal((await setup(() => huge).ask()).status, 502)
    let cancelled = false
    const stream = new ReadableStream<Uint8Array>({
        pull: (c) => c.enqueue(new TextEncoder().encode('x'.repeat(30_000))),
        cancel: () => void (cancelled = true),
    })
    const s = setup(() => new Response(stream))
    assert.equal((await s.ask()).status, 502)
    assert.ok(cancelled)
    assert.equal(s.rows.size, 0)
})

test('"Error getting data" is a failure, not an unknown title', async () => {
    const s = setup(() => j({ Response: 'False', Error: 'Error getting data.' }))
    assert.equal((await s.ask()).status, 502)
    assert.equal(s.rows.size, 0)
    assert.equal(s.edge.size, 0)
})

test('an answer filled into the edge cache from D1 stays there one day at most', async () => {
    const s = setup(() => j(GOOD))
    await s.ask()
    s.edge.clear()
    await s.ask()
    assert.match(s.edge.get(`${ORIGIN}/tmdb/omdb/${ID}`)!.headers.get('cache-control')!, /s-maxage=86400$/)
})

test('the reader keeps only the fields the apps use and survives garbage', () => {
    assert.deepEqual(readOmdb(GOOD), { kind: 'scores', body: SLIM })
    const odd = { Response: 'True', imdbRating: 9.3, imdbVotes: 'x'.repeat(500), Metascore: null, Ratings: [null, 1, 'x', { Source: 3 }, { Source: 'IMDb', Value: '9.3/10' }] }
    assert.deepEqual(readOmdb(odd), { kind: 'scores', body: { Response: 'True', Ratings: [{ Source: 'IMDb', Value: '9.3/10' }] } })
    assert.deepEqual(readOmdb({ Response: 'True', Ratings: 'nope' }), { kind: 'scores', body: { Response: 'True' } })
    for (const bad of [undefined, null, 0, NaN, '', 'x', [], {}, { Response: 1 }, { Response: 'False' }]) assert.equal(readOmdb(bad).kind, 'broken')
})
