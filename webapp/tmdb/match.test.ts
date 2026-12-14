// The cases of core's MetaPickTest, MetaConfidenceTest and MetaMatch, for the port in match.ts.
// `pnpm test:tmdb` (node's own runner).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import {
    accepts,
    best,
    MATCHER_VERSION,
    matchesAlias,
    normalise,
    overlap,
    parseHints,
    runtimeAgrees,
    score,
    sorensenDice,
    spellingKey,
    squash,
    tooLongForFilm,
    trusted,
    undottedAcronym,
    withLanguageName,
    type Ask,
    type Candidate,
} from './match.ts'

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

test('T1.3: dotted acronyms match both dotted and undotted titles without matching bare A B -> AB', () => {
    assert.ok(MATCHER_VERSION >= 7)
    assert.equal(undottedAcronym('A.R.M'), 'ARM')
    assert.equal(undottedAcronym('S.W.A.T.'), 'SWAT')
    assert.equal(undottedAcronym('Night Train'), null)
    assert.ok(accepts('A.R.M', 2024, ['ARM'], 2024, false))
    assert.ok(accepts('A.R.M.', 2024, ['A.R.M'], 2024, false))
    assert.ok(accepts('S.W.A.T.', null, ['SWAT'], 2017, true))
    assert.ok(accepts('SWAT', null, ['S.W.A.T.'], 2017, true))
    assert.ok(accepts('M.A.S.H.', 1970, ['M*A*S*H'], 1970, false))
    assert.ok(accepts('M.A.S.H.', 1970, ['MASH'], 1970, false))
    assert.ok(!accepts('A B', null, ['AB'], null, false))
})

test('T1.4: head before colon or dash matches when year or episode code confirms and scores below exact', () => {
    assert.equal(best(ask('Bouma', 2025), [cand('b1', 'Bouma: The Beginning', 2025)], false)?.id, 'b1')
    assert.equal(best(ask('Bouma', null, { kind: 'show', series: true }), [cand('b2', 'Bouma: The Beginning', 2025)], true)?.id, 'b2')
    assert.equal(best(ask('Pushpa 2', 2024), [cand('p2', 'Pushpa 2: The Rule', 2024)], false)?.id, 'p2')
    assert.equal(best(ask('Stree 2', 2024), [cand('s2', 'Stree 2: Sarkate Ka Aatank', 2024)], false)?.id, 's2')
    assert.equal(best(ask('Ramayana', 2026), [cand('656908', 'Ramayana: Part One', 2026)], false)?.id, '656908')
    assert.equal(
        best(ask('Kerala Crime Files', null, { kind: 'show', series: true }), [cand('kcf', 'Kerala Crime Files: Shiju, Parayil Veedu, Neendakara', 2023)], true)?.id,
        'kcf',
    )
    // False-positive guards.
    assert.equal(best(ask('Pushpa', 2024), [cand('p2', 'Pushpa 2: The Rule', 2024)], false), null)
    assert.equal(best(ask('Ramayana', 2023), [cand('656908', 'Ramayana: Part One', 2026)], false), null)
    assert.equal(best(ask('Kalki', null), [cand('k', 'Kalki: Part One', 2024)], false), null)
    // A yearless film searched against search/tv (`show = true`, `ask.series = false`) must NOT match a show head.
    assert.equal(best(ask('Kalki', null, { kind: 'film', series: false }), [cand('k', 'Kalki: The Series', 2024)], true), null)
    assert.equal(best(ask('Star', 1977), [cand('sw', 'Star: Wars', 1977)], false), null)
    assert.equal(best(ask('Part 1', 2024), [cand('pt', 'Part 1: The Dark Origin', 2024)], false), null)
    assert.equal(best(ask('The Rule', 2024), [cand('p2', 'Pushpa 2: The Rule', 2024)], false), null)

    // Exact Pushpa 2 beats Pushpa 2: The Rule.
    const q = ask('Pushpa 2', 2024, { languages: ['te'] })
    assert.equal(best(q, [cand('sub', 'Pushpa 2: The Rule', 2024, 'te'), cand('exact', 'Pushpa 2', 2024, 'en')], false)?.id, 'exact')
})

test('T1.5: spellingKey and Sorensen-Dice >= 0.88 match only when backed by year, code or runtime', () => {
    assert.equal(spellingKey('Manjumel Boys'), spellingKey('Manjummel Boys'))
    assert.equal(spellingKey('Avesham'), spellingKey('Aavesham'))
    assert.equal(spellingKey('Kathanayakan'), spellingKey('Katha Nayagan'))
    assert.notEqual(spellingKey('Bad'), spellingKey('Pad'))
    assert.ok(sorensenDice('Romancham', 'Romaancham') >= 0.88)
    assert.equal(sorensenDice('Ponniyin Selvan 1', 'Ponniyin Selvan 2'), 0)

    assert.equal(best(ask('Manjumel Boys', 2024), [cand('mb', 'Manjummel Boys', 2024)], false)?.id, 'mb')
    assert.equal(best(ask('Avesham', 2024), [cand('av', 'Aavesham', 2024)], false)?.id, 'av')
    assert.equal(best(ask('Bahubali 2', 2017), [cand('bb2', 'Baahubali 2: The Conclusion', 2017)], false)?.id, 'bb2')
    assert.equal(best(ask('Romancham', 2023), [cand('rm', 'Romaancham', 2023)], false)?.id, 'rm')
    assert.equal(best(ask('Manjumel Boys', null, { kind: 'show', series: true }), [cand('mb', 'Manjummel Boys', 2024)], true)?.id, 'mb')
    assert.equal(best(ask('Manjumel Boys', null, { durationMin: 135 }), [cand('mb', 'Manjummel Boys', 2024)], false, true)?.id, 'mb')

    // False without year, code or runtime.
    assert.equal(best(ask('Manjumel Boys', null), [cand('mb', 'Manjummel Boys', 2024)], false), null)
    assert.equal(best(ask('Avesham', null), [cand('av', 'Aavesham', 2024)], false), null)
    assert.equal(best(ask('Bad', 2020), [cand('p', 'Pad', 2020)], false), null)
    assert.equal(best(ask('Ponniyin Selvan 1', 2022), [cand('ps2', 'Ponniyin Selvan 2', 2023)], false), null)
})

test('T1.14 and T1.16: matchesAlias and language-named shows', () => {
    assert.ok(matchesAlias('Goblin', null, 'Goblin', 2016, true, true))
    assert.ok(!matchesAlias('Goblin', 2022, 'Goblin', 2016, false, false))
    assert.equal(withLanguageName('Bigg Boss', 'ta'), 'Bigg Boss Tamil')
    assert.equal(withLanguageName('Bigg Boss Tamil', 'ta'), null)

    const shows = [cand('hi', 'Bigg Boss', 2006, 'hi'), cand('ta', 'Bigg Boss Tamil', 2017, 'ta')]
    assert.equal(best(ask('Bigg Boss', null, { kind: 'show', series: true, languages: ['ta'] }), shows, true)?.id, 'ta')
    assert.equal(best(ask('Bigg Boss', null, { kind: 'show', series: true }), shows, true)?.id, 'hi')

    const films = [cand('plain', 'Harbour Notes', 2022, 'ta'), cand('suffixed', 'Harbour Notes Tamil', 2022, 'ta')]
    assert.equal(best(ask('Harbour Notes', 2022, { languages: ['ta'] }), films, false)?.id, 'plain')
})

test('T1.12: roman numerals ii..xx and number words one..twenty fold in squash only', () => {
    assert.ok(accepts('Rocky 2', 1979, ['Rocky II'], 1979, false))
    assert.ok(accepts('Oceans 11', 2001, ["Ocean's Eleven"], 2001, false))
    assert.ok(accepts('Fast 12', 2026, ['Fast XII'], 2026, false))
    assert.equal(normalise('One Piece'), 'one piece')
    assert.equal(squash('I Am Legend'), 'iamlegend')
    assert.equal(squash('Se7en'), 'se7en')
    assert.ok(!accepts('1 Am Legend', 2007, ['I Am Legend'], 2007, false))
    assert.ok(!accepts('Seven', 1995, ['Se7en'], 1995, false))
})

test('T1.19: too-long film rule and season-1 premiere year check', () => {
    assert.ok(tooLongForFilm(211, 90))
    assert.ok(!tooLongForFilm(200, 90))
    assert.ok(!trusted(ask('Short Film', 2022, { durationMin: 211 }), { kind: 'film', year: 2022, runtime: 90 }))
    assert.ok(trusted(ask('Short Film', 2022, { durationMin: 200 }), { kind: 'film', year: 2022, runtime: 90 }))

    assert.ok(!trusted(ask('Loki', 2024, { kind: 'show', series: true, season: 1 }), { kind: 'show', year: 2021 }))
    assert.ok(trusted(ask('Loki', 2021, { kind: 'show', series: true, season: 1 }), { kind: 'show', year: 2021 }))
    assert.ok(trusted(ask('Loki', 2023, { kind: 'show', series: true, season: 2 }), { kind: 'show', year: 2021 }))
})
