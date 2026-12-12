// Manrope, the heading face: every weight the stylesheet names is a shipped file, and the notices carry its licence.
import assert from 'node:assert/strict'
import { existsSync, readFileSync } from 'node:fs'
import { test } from 'node:test'

const read = (path: string) => readFileSync(new URL(path, import.meta.url), 'utf8')

test('every Manrope weight in the stylesheet is a woff2 in public/fonts, and the headings use it', () => {
    const css = read('./styles.css')
    const files = [...css.matchAll(/url\("\/fonts\/(Manrope-\d+\.woff2)"\)/g)].map((m) => m[1])
    assert.deepEqual(files, ['Manrope-500.woff2', 'Manrope-600.woff2', 'Manrope-700.woff2', 'Manrope-800.woff2'])
    for (const file of files) assert.ok(existsSync(new URL(`../public/fonts/${file}`, import.meta.url)), file)
    assert.match(css, /--font-display: "Manrope", var\(--font\)/)
})

test('the notices list Manrope with its licence text', () => {
    assert.match(read('../notices.config.ts'), /displayFont\(\)/)
    assert.match(read('../licenses/OFL-Manrope.txt'), /The Manrope Project Authors/)
})
