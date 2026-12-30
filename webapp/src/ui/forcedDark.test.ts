// A browser's own dark mode (Chrome's Auto Dark, and the ones built on it) repaints a page unless its
// color-scheme says it is dark already, or "only light". Read from the stylesheets themselves.
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'

const read = (path: string) => readFileSync(new URL(path, import.meta.url), 'utf8')

for (const [name, path] of [['web player', '../styles.css'], ['site', '../../../site/src/styles/styles.css']] as const) {
    test(`${name}: every light theme refuses a browser's repaint, and a dark one says it is dark`, () => {
        const schemes = [...read(path).matchAll(/^\s*color-scheme:\s*([^;]+);/gm)].map((m) => m[1])
        assert.ok(schemes.includes('dark'))
        const lights = schemes.flatMap((s, i) => (s === 'light' ? [schemes[i + 1]] : []))
        assert.ok(lights.length > 0)
        // The plain line first, for engines that drop "only light"; the one after it is what counts.
        assert.deepEqual(lights, lights.map(() => 'only light'))
    })
}
