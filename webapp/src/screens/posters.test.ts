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
