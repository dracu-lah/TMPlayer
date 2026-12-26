// Dates, lengths, decimals and language names follow the page's language (i18n.ts `formatNumber`,
// `formatDate`, `language()`), never English or the browser's.
import assert from 'node:assert/strict'
import { readdirSync, readFileSync } from 'node:fs'
import { test } from 'node:test'
import { scoreText } from './ui/detailRow.ts'
import { languageName } from './ui/videoFilter.ts'

/** Files whose toFixed writes a log line or a CSS length, never words on the page. */
const NOT_WORDS = ['player/engines.ts', 'player/libavcanvas.ts', 'ui/cardParallax.ts', 'ui/motion.ts']

const BANNED: [RegExp, string][] = [
    [/toLocale\w*String\(\s*(\)|\[\]|['"]en\b|navigator)/, 'a date or time in English or the browser\'s language: formatDate or language()'],
    [/DisplayNames\(\s*\[\s*(['"]en\b|navigator)/, 'a language name in English or the browser\'s language: pass language()'],
    [/\.toFixed\(/, 'a decimal point in every language: formatNumber'],
    [/\$\{\w+\} (h|min)\b/, 'a length in English: shortLength'],
]

function sources(dir = new URL('./', import.meta.url), prefix = ''): { path: string; text: string }[] {
    return readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
        if (e.isDirectory()) return prefix || e.name !== 'rules' ? sources(new URL(`${e.name}/`, dir), `${prefix}${e.name}/`) : []
        return /\.tsx?$/.test(e.name) && !e.name.endsWith('.test.ts') ? [{ path: prefix + e.name, text: readFileSync(new URL(e.name, dir), 'utf8') }] : []
    })
}

test('no words on the page are formatted for a language other than the shown one', () => {
    const bad: string[] = []
    for (const { path, text } of sources()) {
        text.split('\n').forEach((line, i) => {
            for (const [shape, why] of BANNED) {
                if (shape.source.includes('toFixed') && NOT_WORDS.includes(path)) continue
                if (shape.test(line)) bad.push(`${path}:${i + 1} ${why}`)
            }
        })
    }
    assert.deepEqual(bad, [])
})

test('a rating and a language name read as the given language writes them', () => {
    assert.equal(scoreText(7.4, 'de'), '7,4')
    assert.equal(languageName('ml', 'de'), 'Malayalam')
    assert.equal(languageName('de', 'de'), 'Deutsch')
})
