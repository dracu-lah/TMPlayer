import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
    cleanFanartAssetUrl,
    createFanart,
    FANART_TTL,
    FANART_UNCONFIGURED_TTL,
    fanartAddress,
    fanartLogoPath,
    pickFanartLogo,
} from './fanart.ts'

test('pickFanartLogo ranks UI language, English, wordless 00, HD before SD, and likes', () => {
    const movie = {
        hdmovielogo: [
            { url: 'https://assets.fanart.tv/fanart/movies/603/hdmovielogo/ru-hd.png', lang: 'ru', likes: '20' },
            { url: 'https://assets.fanart.tv/fanart/movies/603/hdmovielogo/en-low.png', lang: 'en', likes: '1' },
            { url: 'https://assets.fanart.tv/fanart/movies/603/hdmovielogo/en-voted.png', lang: 'en', likes: '5' },
        ],
        movielogo: [
            { url: 'https://assets.fanart.tv/fanart/movies/603/movielogo/en-sd.png', lang: 'en', likes: '99' },
            { url: 'https://assets.fanart.tv/fanart/movies/603/movielogo/ml-sd.png', lang: 'ml', likes: '2' },
        ],
    }
    assert.equal(pickFanartLogo(movie, true, 'en'), 'https://assets.fanart.tv/fanart/movies/603/hdmovielogo/en-voted.png')
    // UI language ml beats English HD when ml exists in movielogo.
    assert.equal(pickFanartLogo(movie, true, 'ml-IN'), 'https://assets.fanart.tv/fanart/movies/603/movielogo/ml-sd.png')

    // TV show: hdtvlogo -> clearlogo fallback, http upgraded to https, and "00" treated as wordless.
    const tv = {
        hdtvlogo: [],
        clearlogo: [
            { url: 'http://assets.fanart.tv/fanart/tv/81189/clearlogo/wordless.png', lang: '00', likes: '4' },
            { url: 'https://assets.fanart.tv/fanart/tv/81189/clearlogo/ko.png', lang: 'ko', likes: '15' },
        ],
    }
    assert.equal(pickFanartLogo(tv, false, 'de'), 'https://assets.fanart.tv/fanart/tv/81189/clearlogo/wordless.png')
})

test('cleanFanartAssetUrl, fanartLogoPath and fanartAddress reject traversal, non-PNGs and foreign hosts', () => {
    const valid = 'https://assets.fanart.tv/fanart/movies/603/hdmovielogo/sample-logo_1.png'
    assert.equal(cleanFanartAssetUrl(valid), valid)
    assert.equal(fanartLogoPath(valid), '/fa/movies/603/hdmovielogo/sample-logo_1.png')
    assert.equal(fanartAddress('movies/603/hdmovielogo/sample-logo_1.png'), valid)

    for (const bad of [
        '',
        null,
        123,
        'https://evil.example/fanart/movies/603/hdmovielogo/a.png',
        'https://assets.fanart.tv/fanart/movies/603/hdmovielogo/../a.png',
        'https://assets.fanart.tv/fanart/movies/603/movieposter/a.png',
        'https://assets.fanart.tv/fanart/movies/603/hdmovielogo/a.jpg',
        'https://assets.fanart.tv/fanart/movies/603/hdmovielogo/a.png?x=1',
    ]) {
        assert.equal(cleanFanartAssetUrl(bad), null, String(bad))
        assert.equal(fanartLogoPath(bad), null, String(bad))
    }
    assert.equal(fanartAddress('../../etc/passwd.png'), null)
    assert.equal(pickFanartLogo(null, true), null)
    assert.equal(pickFanartLogo(['not-an-object'], false), null)
})

test('createFanart caches 30 days at the edge, shares entries across languages, and degrades when key is absent', async () => {
    const calls: URL[] = []
    const cache = new Map<string, Response>()
    let t = 1_000_000
    const fanart = createFanart({
        fetch: async (req) => {
            const u = new URL(req.url)
            calls.push(u)
            return new Response(
                JSON.stringify({
                    hdmovielogo: [
                        { url: 'https://assets.fanart.tv/fanart/movies/603/hdmovielogo/en.png', lang: 'en', likes: '8' },
                        { url: 'https://assets.fanart.tv/fanart/movies/603/hdmovielogo/fr.png', lang: 'fr', likes: '4' },
                    ],
                }),
                { status: 200, headers: { 'Content-Type': 'application/json' } },
            )
        },
        cache: {
            match: async (r) => cache.get(r.url)?.clone(),
            put: async (r, res) => void cache.set(r.url, res),
        },
        now: () => t,
        sleep: async (ms) => void (t += ms),
        mark: 'X-TMPlayer-Route',
    })

    // Unconfigured secret: graceful 200 { url: null, configured: false }, short cache, zero upstream calls.
    const unconf = await fanart.route(
        new Request('https://web.example/tmdb/fanart?k=film&id=603'),
        new URL('https://web.example/tmdb/fanart?k=film&id=603'),
        {},
        () => 0,
        async () => ({ tvdbId: null }),
    )
    assert.equal(unconf.status, 200)
    assert.deepEqual(await unconf.json(), { url: null, configured: false })
    assert.match(unconf.headers.get('cache-control')!, new RegExp(`s-maxage=${FANART_UNCONFIGURED_TTL}`))
    assert.equal(calls.length, 0)

    // Configured secret: fetches once, caches 30 days, never leaks FANART_API_KEY, and reuses upstream entries for another UI language.
    const secret = 'fanart-secret-xyz'
    const enRes = await fanart.route(
        new Request('https://web.example/tmdb/fanart?k=film&id=603&lang=en'),
        new URL('https://web.example/tmdb/fanart?k=film&id=603&lang=en'),
        { FANART_API_KEY: secret },
        () => 0,
        async () => ({ tvdbId: null }),
    )
    const enText = await enRes.text()
    assert.ok(!enText.includes(secret))
    assert.deepEqual(JSON.parse(enText), { url: 'https://assets.fanart.tv/fanart/movies/603/hdmovielogo/en.png', configured: true })
    assert.match(enRes.headers.get('cache-control')!, new RegExp(`s-maxage=${FANART_TTL}`))
    assert.equal(calls.length, 1)
    assert.equal(calls[0].hostname, 'webservice.fanart.tv')

    const frRes = await fanart.route(
        new Request('https://web.example/tmdb/fanart?k=film&id=603&lang=fr'),
        new URL('https://web.example/tmdb/fanart?k=film&id=603&lang=fr'),
        { FANART_API_KEY: secret },
        () => 0,
        async () => ({ tvdbId: null }),
    )
    assert.deepEqual(await frRes.json(), { url: 'https://assets.fanart.tv/fanart/movies/603/hdmovielogo/fr.png', configured: true })
    assert.equal(calls.length, 1, 'second UI language reuses cached fanart entries without a second upstream call')
})
