// "Fix this video" on the web: what Save writes, the stored match as the apps read it, garbage.
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { AUTO, canReport, captionChoice, changes, matchOf, planOf, sameMatch, type Match } from './fix.ts'
import { decodeMatch, NO_MATCH, type Pick } from './pick.ts'

const film = { id: 123, kind: 'film' as const }
const show = { id: 77, kind: 'show' as const }
const pick = (p: Pick = film): Match => ({ kind: 'pick', pick: p })
const NONE: Match = { kind: 'none' }

test('the stored match reads as the apps read it: No match beats a pick, a pick beats automatic', () => {
    assert.deepEqual(matchOf(undefined, false), AUTO)
    assert.deepEqual(matchOf(film, false), pick())
    assert.deepEqual(matchOf(undefined, true), NONE)
    assert.deepEqual(matchOf(film, true), NONE)
    assert.equal(decodeMatch('wrong'), 'none')
    assert.equal(decodeMatch('separate\nwrong\ntitle=Night Train'), 'none')
    // A damaged value with both: "wrong" first, as rememberMatchedState has it.
    assert.equal(decodeMatch('wrong\ntmdb=film:5'), 'none')
    assert.deepEqual(decodeMatch('tmdb=show:77\ntitle=X'), show)
    assert.equal(decodeMatch('title=Only a rename'), null)
    assert.equal(NO_MATCH, 'wrong')
})

test('garbage stored matches are automatic, never a crash', () => {
    for (const bad of [undefined, null, 5, {}, [], '', 'nonsense', 'WRONG', 'wrongly', 'tmdb=film:0', 'tmdb=movie:5', 'x'.repeat(100_000), '\u0000wrong']) {
        assert.equal(decodeMatch(bad), null, String(bad).slice(0, 20))
    }
    // A "wrong" line far past what is read is not found: a huge value is read only as far as it matters.
    assert.equal(decodeMatch(`${'a'.repeat(10_000)}\nwrong`), null)
})

test('a save that touches nothing writes nothing: the match and the name stay as stored', () => {
    for (const start of [AUTO, pick(), NONE]) {
        const plan = planOf('Night Train (2019)', 'Night Train (2019)', 'Night Train (2019)', undefined, start, start)
        assert.deepEqual(plan, { rename: null, match: null })
        assert.equal(changes(plan), false)
    }
    const renamed = planOf('Mine', 'Mine', 'Night Train (2019)', 'Mine', NONE, NONE)
    assert.equal(changes(renamed), false)
})

test('each match is written as one state, and only when it changed', () => {
    assert.deepEqual(planOf('A', 'A', 'A', undefined, AUTO, NONE).match, NONE)
    assert.deepEqual(planOf('A', 'A', 'A', undefined, NONE, pick(show)).match, pick(show))
    assert.deepEqual(planOf('A', 'A', 'A', undefined, pick(), AUTO).match, AUTO)
    assert.equal(planOf('A', 'A', 'A', undefined, pick(film), pick(film)).match, null)
    assert.equal(sameMatch(pick(film), pick(show)), false)
    assert.equal(sameMatch(NONE, AUTO), false)
})

test('Use the file name on a renamed video is a reset, a new title is a save, empty or huge titles are handled', () => {
    assert.equal(planOf('Night Train (2019)', 'Mine', 'Night Train (2019)', 'Mine', AUTO, AUTO).rename, 'reset')
    assert.equal(planOf('', 'Mine', 'Night Train (2019)', 'Mine', AUTO, AUTO).rename, 'reset')
    assert.equal(planOf('Another', 'Mine', 'Night Train (2019)', 'Mine', AUTO, AUTO).rename, 'save')
    assert.equal(planOf('Another', 'Night Train (2019)', 'Night Train (2019)', undefined, AUTO, AUTO).rename, 'save')
    // Not renamed, and the field emptied: nothing to write.
    assert.equal(planOf('', 'Night Train (2019)', 'Night Train (2019)', undefined, AUTO, AUTO).rename, null)
    assert.equal(planOf('x'.repeat(5_000), 'A', 'A', undefined, AUTO, AUTO).rename, 'save')
})

test('the report can only carry a title of the viewer\'s own, never the file\'s reading', () => {
    assert.equal(canReport('Night Train (2019)', 'Night Train (2019)'), false)
    assert.equal(canReport('night train (2019)', 'Night Train (2019)'), false)
    assert.equal(canReport('   ', 'Night Train (2019)'), false)
    assert.equal(canReport('Night Train (2020)', 'Night Train (2019)'), true)
    assert.equal(canReport('Anything', ''), true)
})

test('"Use the caption" is offered only for a caption with a title the field does not already hold', () => {
    assert.equal(captionChoice('Dusk Road', 'Dusk.Road.2024.mkv'), 'Dusk Road')
    for (const none of ['', '   ', null, undefined]) assert.equal(captionChoice(none, 'Night Train'), null)
    assert.equal(captionChoice('Dusk Road', 'Dusk Road'), null)
    assert.equal(captionChoice('Dusk Road', '  Dusk Road '), null)
    // Picked, it saves like a typed name.
    assert.deepEqual(planOf('Dusk Road', 'Night Train', 'Night Train', undefined, AUTO, AUTO), { rename: 'save', match: null })
    assert.deepEqual(planOf('Night Train', 'My Train', 'Night Train', 'My Train', AUTO, AUTO), { rename: 'reset', match: null })
})
