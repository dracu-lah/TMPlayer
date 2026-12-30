import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'

// The worker lives on after a sign out, so whatever library.ts keeps of one account would be shown
// to the next. Read as text: the module needs the browser's worker and cannot be loaded here.
/** Only chats being opened right now, each removed as soon as it is open. */
const EMPTIES_ITSELF = ['opening']
const source = readFileSync(new URL('./library.ts', import.meta.url), 'utf8')

test('signing out empties every map library.ts keeps', () => {
    const body = source.match(/export function forgetAll\(\) \{([\s\S]*?)\n\}/)?.[1] ?? ''
    const kept = [...source.matchAll(/^(?:export )?const (\w+)\b[^\n]*= new Map\b[^\n]*\(\)$/gm)].map((m) => m[1])
    assert.ok(kept.includes('answeredRequests') && kept.includes('searches'))
    assert.deepEqual(kept.filter((name) => !EMPTIES_ITSELF.includes(name) && !body.includes(`${name}.clear()`)), [])
})
