import assert from 'node:assert/strict'
import test from 'node:test'
import type { Rules } from '../rules'
import * as built from '../rules/core/tmplayer-rules.mjs'
import { seriesTracks, storedSeriesTracks, trackAsk } from './trackPrefs.ts'

const none = { audioLanguage: '', subtitleLanguage: '', subtitleMode: 'file' }
const core = built as unknown as Rules
const plain = (n: number) => Array<boolean>(n).fill(false)

test('the preferred audio language picks its track, by either spelling', () => {
    const ask = trackAsk({ ...none, audioLanguage: 'hi' }, 'en', null)
    assert.equal(core.trackAudio(ask, ['eng', 'hin']), 1)
    assert.equal(core.trackAudio(ask, ['eng', 'und']), -1)
    assert.equal(core.trackAudio(trackAsk(none, 'en', null), ['eng', 'hin']), -1)
})

test('a series keeps the last choice over Settings, for the next episode', () => {
    const kept = storedSeriesTracks(JSON.parse(JSON.stringify(seriesTracks('jpn', { language: 'en' }))))
    const ask = trackAsk({ ...none, audioLanguage: 'hi' }, 'en', kept)
    assert.equal(core.trackAudio(ask, ['hin', 'jpn']), 1)
    assert.equal(core.trackSubtitle(ask, 'jpn', ['ml', 'eng'], plain(2), plain(2)), 1)
    const off = trackAsk({ ...none, subtitleMode: 'always' }, 'en', seriesTracks('eng', null))
    assert.equal(core.trackSubtitle(off, 'eng', ['eng'], plain(1), plain(1)), -1)
})

test('subtitle settings: the file, a language, Off, and the lists as stored', () => {
    assert.equal(core.trackSubtitle(trackAsk(none, 'en', null), 'en', ['ml'], plain(1), plain(1)), -2)
    const always = trackAsk({ ...none, subtitleLanguage: 'ml', subtitleMode: 'always' }, 'en', null)
    assert.equal(core.trackSubtitle(always, 'en', ['eng', 'mal'], plain(2), plain(2)), 1)
    assert.equal(core.trackSubtitle(trackAsk({ ...none, subtitleLanguage: 'off', subtitleMode: 'always' }, 'en', null), 'en', ['eng'], plain(1), plain(1)), -1)
    assert.equal(core.trackLanguages('hi', 'eng', false), 'hi,en')
    assert.equal(core.trackLanguages('hi,en', 'hi', true), 'en')
})

test('anything stored that is not a choice is none', () => {
    for (const bad of [null, 'x', 7, [], { subtitlesOn: 'yes' }]) assert.equal(storedSeriesTracks(bad), null)
    assert.deepEqual(storedSeriesTracks({ audioLanguage: 'x'.repeat(99), textLanguage: 4, subtitlesOn: true }), { audioLanguage: null, textLanguage: null, subtitlesOn: true })
})
