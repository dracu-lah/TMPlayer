import assert from 'node:assert/strict'
import { test } from 'node:test'
import * as core from '../rules/core/tmplayer-rules.mjs'
import { markCue } from './cueDirection.ts'

const R = '\u200F'
const lines = [
    'Netflix قال إنه سيعود.', 'TV را خاموش کن', 'OK, בוא נלך.', 'TV بند کرو۔', 'او گفت سلام به Tom.', 'كان ذلك عام 2023!',
    'مرحبا بك.', '- مرحبا بك.', '(يضحك) لا أعرف.', '2023 كان عاما جيدا.', '- مرحبا يا صديقي.\n- Tom هنا.',
    'He said مرحبا to everyone.', 'Hello, world.', '2023.', '♪ ♪', '', '\n\n', '\u200ENetflix قال إنه سيعود.',
    '<i>مرحبا.</i>', '<v Narrator>مرحبا.', '<i>Tom قال لا أعرف</i>', '&rlm;Tom قال لا أعرف', '<<<< مرحبا', '\uD800 مرحبا \uDC00.',
    'Netflix قال.', 'Netflix قال 2023!', '(Netflix) قال؟', 'He said مرحبا.', 'Netflix قال OK.',
]

test('a right to left line opening with a Latin word is marked, once', () => {
    assert.equal(markCue('Netflix قال إنه سيعود.'), `${R}Netflix قال إنه سيعود.`)
    assert.equal(markCue(markCue('او گفت سلام به Tom.')), `او گفت سلام به Tom.${R}`)
    assert.equal(markCue('Hello there.'), 'Hello there.')
})

test('the page and the apps mark the same lines', () => {
    for (const line of lines) assert.equal(markCue(line), core.cueMarked(line), JSON.stringify(line))
})
