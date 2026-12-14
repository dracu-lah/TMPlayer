// The cases of core's MetaPickTest, MetaConfidenceTest and MetaMatch, for the port in match.ts.
// `pnpm test:tmdb` (node's own runner).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { accepts, best, normalise, overlap, parseHints, runtimeAgrees, score, trusted, type Ask, type Candidate } from './match.ts'

const ask = (title: string, year: number | null, over: Partial<Ask> = {}): Ask => ({ title, year, kind: 'film', tmdbId: null, series: false, languages: [], ...over })
const cand = (id: string, title: string, year: number | null, language = ''): Candidate => ({ id, names: [title, title], year, poster: `/${id}.jpg`, originalLanguage: language })

test('normalise drops accents, punctuation, a leading article and says "and" for "&"', () => {
    assert.equal(normalise('The Fabuleux Destin d’Amélie Poulain!'), 'fabuleux destin d amelie poulain')
    assert.equal(normalise('Fast & Furious'), 'fast and furious')
    assert.equal(normalise('A  Quiet   Place'), 'quiet place')
    assert.equal(normalise('1917'), '1917')
    assert.equal(normalise('Amélie'), 'amelie')
})

test('overlap is the share of words the two titles have in common', () => {
    assert.equal(overlap('Harbour Notes', 'Harbour Notes'), 1)
    assert.equal(overlap('Harbour Notes Extended', 'Harbour Notes'), 2 / 3)
    assert.equal(overlap('', 'Harbour'), 0)
})

test('accepts: squashed words match across apostrophes, hyphens, initials and glued numbers', () => {
    const ok = (a: string, b: string, year: number | null = null) => accepts(a, year, [b], year, false)
    assert.ok(ok('Indias Got Latent', "India's Got Latent"))
    assert.ok(ok('Indias Got Latent', 'India\u2019s Got Latent'))
    assert.ok(ok('Indias Got Latent', 'India\u02BCs Got Latent'))
    assert.ok(ok('The Queens Gambit', "The Queen's Gambit"))
    assert.ok(ok('Spiderman No Way Home', 'Spider-Man: No Way Home'))
    assert.ok(ok('KGF Chapter 2', 'K.G.F: Chapter 2'))
    assert.ok(ok('Stree2', 'Stree 2', 2024))
    assert.ok(!ok('Indias Got Latent', "India's Got Talent"))
    assert.ok(!ok('A B', 'AB'))
    assert.ok(!ok('Bat Man', 'Batman'))
    assert.ok(ok('Bat Man', 'Batman', 1989))
    assert.ok(!ok('x'.repeat(300), 'y'.repeat(300)))
    assert.ok(!ok('\u{1F600}\u{1F600}', '\u{1F600}'))
    assert.equal(score(ask('Indias Got Latent', null), cand('1', "India's Got Latent", null)), 16)
})

test('accepts: the same words, or most of them with the year agreeing', () => {
    assert.ok(accepts('Clap', 2022, ['Clap', ''], 2022, false))
    assert.ok(accepts('Clap', 2022, ['Clap'], 2021, false))
    assert.ok(!accepts('Clap', 2022, ['Clap'], 2019, false))
    // With no year on either side only the same words will do.
    assert.ok(accepts('Clap', null, ['Clap'], 2019, false))
    assert.ok(!accepts('Coast walk day 2', 2023, ['Coastal Walks'], 2023, false))
    assert.ok(accepts('Quiet Valley Extended Cut', 2019, ['Quiet Valley Extended'], 2019, false))
    assert.ok(!accepts('Quiet Valley Extended Cut', null, ['Quiet Valley Extended'], 2019, false))
})

test('accepts: a show named with a later season year is still that show', () => {
    assert.ok(accepts('Loki', 2023, ['Loki'], 2021, true))
    assert.ok(!accepts('Loki', 2023, ['Loki'], 2021, false))
    assert.ok(!accepts('Loki', 2019, ['Loki'], 2021, true))
})

test('the same words come before the same year and the year before the language', () => {
    const q = ask('Clap', 2022, { languages: ['ta'] })
    assert.equal(best(q, [cand('near', 'Clap', 2021, 'ta'), cand('exact', 'Clap', 2022, 'en')], false)?.id, 'exact')
    assert.equal(best(q, [cand('first', 'Clap', 2022, 'en'), cand('tamil', 'Clap', 2022, 'ta')], false)?.id, 'tamil')
    assert.equal(best(q, [cand('first', 'Clap', 2022), cand('second', 'Clap', 2022)], false)?.id, 'first', "the provider's order breaks a tie")
})

test('nothing that fails the title check is picked', () => {
    assert.equal(best(ask('Coast walk day 2', 2023), [cand('x', 'Coastal Walks', 2023)], false), null)
})

test('trusted: the year within one, a later season, or a show for a file with an episode', () => {
    assert.ok(trusted(ask('Clap', 2022), { kind: 'film', year: 2022 }))
    assert.ok(trusted(ask('Clap', 2022), { kind: 'film', year: 2021 }))
    assert.ok(!trusted(ask('Night Train', null), { kind: 'film', year: 2019 }), 'a title alone is not enough')
    assert.ok(!trusted(ask('Night Train', 2015), { kind: 'film', year: 2019 }))
    assert.ok(trusted(ask('Loki', 2023, { kind: 'show', series: true }), { kind: 'show', year: 2021 }))
    assert.ok(trusted(ask('Panchayat', null, { kind: 'show', series: true }), { kind: 'show', year: 2020 }))
    assert.ok(!trusted(ask('Scam 1992', null, { kind: 'film' }), { kind: 'show', year: 2020 }), 'a show found for a name with no episode needs its year')
})

// HX24: the cases of MetaPickTest's four Bigg Boss lines, the same names and years.
const biggBoss = () => [
    cand('tamil', 'Bigg Boss', 2017, 'ta'),
    cand('malayalam', 'Bigg Boss', 2018, 'ml'),
    cand('telugu', 'Bigg Boss', 2017, 'te'),
    cand('kannada', 'Bigg Boss', 2013, 'kn'),
]

test('the chat language breaks a tie between shows of one name', () => {
    const q = ask('Bigg Boss', null, { kind: 'show', series: true })
    assert.equal(best(q, biggBoss(), true)?.id, 'tamil')
    assert.equal(best({ ...q, hints: ['ml'] }, biggBoss(), true)?.id, 'malayalam')
})

test('a hint never outweighs the file own language or the year', () => {
    const ownWords = ask('Bigg Boss', null, { kind: 'show', series: true, languages: ['te'], hints: ['ml'] })
    assert.equal(best(ownWords, biggBoss(), true)?.id, 'telugu')
    const byYear = ask('Bigg Boss', 2017, { kind: 'show', series: true, hints: ['ml'] })
    assert.equal(best(byYear, biggBoss(), true)?.id, 'tamil')
})

test('a hint is never a reason to accept a title', () => {
    const q = ask('Coast walk day 2', 2023, { hints: ['ta'] })
    assert.equal(best(q, [cand('x', 'Coastal Walks', 2023, 'ta')], false), null)
    // A chat that names a language no candidate has changes nothing.
    const none = ask('Bigg Boss', null, { kind: 'show', series: true, hints: ['fr'] })
    assert.equal(best(none, biggBoss(), true)?.id, 'tamil')
})

test('parseHints keeps up to four ISO 639-1 codes and drops the rest', () => {
    assert.deepEqual(parseHints('ml'), ['ml'])
    assert.deepEqual(parseHints('ml,ta,ml,te,hi,kn'), ['ml', 'ta', 'te', 'hi'])
    assert.deepEqual(parseHints(null), [])
    assert.deepEqual(parseHints(''), [])
    assert.deepEqual(parseHints('mal,m1,,../x,%00,\u0d2e'), [])
    assert.deepEqual(parseHints('ML'), parseHints('ml'))
    assert.deepEqual(parseHints('ml,ta'), ['ml', 'ta'])
    assert.deepEqual(parseHints('x'.repeat(100_000)), [])
    assert.deepEqual(parseHints(',,,,ta,,'), ['ta'])
})

test('runtimeAgrees and trusted back yearless films within 5% or 5 minutes and reject mismatches', () => {
    assert.ok(runtimeAgrees(120, 125))
    assert.ok(runtimeAgrees(160, 168))
    assert.ok(!runtimeAgrees(120, 140))
    assert.ok(!runtimeAgrees(0, 120))
    assert.ok(!runtimeAgrees(120, null))
    assert.ok(!runtimeAgrees(-10, 120))
    assert.ok(!runtimeAgrees(NaN, 120))

    assert.ok(trusted(ask('Night Train', null, { durationMin: 118 }), { kind: 'film', year: 2019, runtime: 116 }))
    assert.ok(!trusted(ask('Night Train', null, { durationMin: 80 }), { kind: 'film', year: 2019, runtime: 116 }))
    // A contradicted explicit year is never overridden by a matching runtime.
    assert.ok(!trusted(ask('Night Train', 2015, { durationMin: 116 }), { kind: 'film', year: 2019, runtime: 116 }))
})
